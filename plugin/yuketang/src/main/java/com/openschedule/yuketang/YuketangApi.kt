package com.openschedule.yuketang

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 华中高校统一走长江雨课堂，其他分区不再展示。 */
enum class YktRegion(val host: String, val label: String) {
    CHANGJIANG("changjiang.yuketang.cn", "长江雨课堂");

    val base: String get() = "https://$host"
}

class YktException(message: String, val needLogin: Boolean = false) : Exception(message)

/** 二维码已过期/已失效：与普通失败区分，UI 直接引导刷新二维码。 */
internal class YktExpiredException(message: String) : Exception(message)

/** 轮询途中的临时网络错误（DNS 失败、连接重置等），由调用方提示并继续重试。 */
internal class YktTransientException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 雨课堂扫码登录的显式阶段；未知业务码一律落到 FAILED，不允许被当成“还在等待”。 */
enum class YktLoginStage {
    IDLE,
    WAITING_SCAN,
    TOTP_REQUIRED,
    TOTP_BIND_REQUIRED,
    VERIFYING,
    EXCHANGING_SESSION,
    VALIDATING_SESSION,
    AUTHENTICATED,
    EXPIRED,
    FAILED,
}

/** /app-web-login 一次长轮询的明确结果。 */
sealed interface YktPollResult {
    data object Pending : YktPollResult
    data class Approved(val sessionId: String, val user: YktUser) : YktPollResult
    data class TotpChallenge(val challengeToken: String) : YktPollResult
    data class TotpBindRequired(val bindToken: String) : YktPollResult
}

data class YktUser(val userId: String, val name: String)

/**
 * 雨课堂网页版扫码登录票据。
 * token 是 /app-web-login 长轮询凭据；image 是本地用 qrContent 渲染出的二维码图片字节（JPEG）。
 */
class YktQrTicket(val token: String, val image: ByteArray)

data class YktCourse(
    val classroomId: String,
    val courseId: String,
    val name: String,
    val className: String,
    val teacher: String,
    val term: Int,
    val universityId: String = "",
    val platformId: Int = 0,
    val teacherAvatar: String = "",
    val colorCode: Int = 1,
    val role: Int = 0,
    val logo: String = "",
)

data class YktCourseware(
    val lessonId: String,
    val name: String,
    val presentationIds: List<String>,
    val cover: String = "",
)

private val CHECKIN_NAME = Regex("(考勤|签到|签退|点名|到课|出勤)")

data class YktActivity(
    val id: String,
    val type: Int,
    val title: String,
    val coursewareId: String,
    val createTime: Long,
    val finished: Boolean,
)

data class YktPresentation(val id: String, val title: String, val cover: String, val slidesCount: Int)
data class YktSlide(val index: Int, val cover: String, val hasProblem: Boolean)
data class YktScorePart(val name: String, val percent: Double)
data class YktScoreDetail(val studentScore: Double, val parts: List<YktScorePart>)
data class YktReplayEvent(val kind: String, val slideIndex: Int, val atMs: Long, val code: String, val title: String)
data class YktReplay(val durationMs: Long, val events: List<YktReplayEvent>, val shownSlides: List<Int>)
data class YktLeaf(
    val name: String,
    val leafId: String,
    val leafType: Int,
    val locked: Boolean,
    val deadlineSec: Long,
    val status: String,
    val userScore: Double?,
    val totalScore: Double?,
    val done: Int?,
    val total: Int?,
)
data class YktProgress(val skuId: Int?, val leaves: List<YktLeaf>)
data class YktLiveLesson(
    val classroomId: String,
    val courseId: String,
    val courseName: String,
    val classroomName: String,
    val lessonId: String,
)
data class YktLive(val lessons: List<YktLiveLesson>, val upcomingExamCount: Int)
data class YktAnnouncement(val title: String, val content: String, val time: String)
data class YktTopic(val title: String, val content: String, val author: String, val replies: Int, val time: String)

/** sessionid 落盘加密：Android Keystore AES/GCM，不把登录 Cookie 明文写进 SharedPreferences。 */
internal object YktSecret {
    private const val KEY_ALIAS = "xiaou_ykt_session_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? javax.crypto.SecretKey)?.let { return it }
        val kg = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    fun encrypt(plain: String): String? = runCatching {
        val cipher = javax.crypto.Cipher.getInstance(TRANSFORMATION)
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        android.util.Base64.encodeToString(iv + body, android.util.Base64.NO_WRAP)
    }.getOrNull()

    fun decrypt(encoded: String): String? = runCatching {
        val raw = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
        if (raw.size <= 12) return@runCatching null
        val cipher = javax.crypto.Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            key(),
            javax.crypto.spec.GCMParameterSpec(128, raw, 0, 12),
        )
        String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }.getOrNull()
}

/** 本机保存的雨课堂会话（只存 sessionid 与账号显示信息，sessionid 经 Keystore 加密）。 */
class YktSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("yuketang_session", Context.MODE_PRIVATE)

    var region: YktRegion
        get() = YktRegion.entries.firstOrNull { it.name == prefs.getString("region", null) } ?: YktRegion.CHANGJIANG
        set(value) = prefs.edit().putString("region", value.name).apply()

    val sessionId: String get() {
        val enc = prefs.getString("sessionid_enc", "").orEmpty()
        if (enc.isNotBlank()) {
            val plain = YktSecret.decrypt(enc)
            if (!plain.isNullOrBlank()) return plain
        }
        // 旧版本明文迁移：读到后立刻改写成密文并删掉明文。
        val legacy = prefs.getString("sessionid", "").orEmpty()
        if (legacy.isNotBlank()) {
            val migrated = YktSecret.encrypt(legacy)
            if (migrated != null) {
                prefs.edit().putString("sessionid_enc", migrated).remove("sessionid").apply()
            }
            return legacy
        }
        return ""
    }
    val userName: String get() = prefs.getString("name", "").orEmpty()
    val userId: String get() = prefs.getString("uid", "").orEmpty()
    val loggedIn: Boolean get() = sessionId.isNotEmpty()

    /** 网页扫码登录触发雨课堂动态码 2FA 时，用本机自动绑定的 TOTP 密钥静默完成验证。 */
    val totpSecret: String get() {
        val enc = prefs.getString("totp_secret_enc", "").orEmpty()
        if (enc.isNotBlank()) {
            val plain = YktSecret.decrypt(enc)
            if (!plain.isNullOrBlank()) return plain
        }
        val legacy = prefs.getString("totp_secret", "").orEmpty()
        if (legacy.isNotBlank()) {
            saveTotpSecret(legacy)
            prefs.edit().remove("totp_secret").apply()
        }
        return legacy
    }

    fun saveTotpSecret(secret: String) {
        if (secret.isBlank()) return
        val enc = YktSecret.encrypt(secret)
        val ed = prefs.edit()
        if (enc != null) ed.putString("totp_secret_enc", enc).remove("totp_secret")
        else ed.putString("totp_secret", secret).remove("totp_secret_enc")
        ed.commit()
    }

    fun save(region: YktRegion, sessionId: String, name: String, userId: String) {
        val enc = YktSecret.encrypt(sessionId)
        val editor = prefs.edit()
            .putString("region", region.name).putString("name", name).putString("uid", userId)
            .putBoolean("login_unseen", true)
        if (enc != null) editor.putString("sessionid_enc", enc).remove("sessionid")
        else editor.putString("sessionid", sessionId).remove("sessionid_enc")
        // 用 commit 同步落盘：从微信回来后系统随时可能回收进程，apply 的异步入盘会丢掉刚拿到的登录态。
        editor.commit()
    }

    fun clear() = prefs.edit().remove("sessionid").remove("sessionid_enc").remove("name").remove("uid")
        .remove("pending_token").remove("pending_region").remove("pending_at")
        .remove("login_unseen").commit().also { clearPendingImage() }

    /** 后台轮询完成登录后留给前台的一次性提示：回到 App 时自动打开雨课堂展示结果。 */
    fun hasUnseenLogin(): Boolean = prefs.getBoolean("login_unseen", false)

    fun clearUnseenLogin() = prefs.edit().remove("login_unseen").apply()

    private val pendingImageFile: java.io.File
        get() = java.io.File(appContext.filesDir, "ykt_pending_qr.jpg")

    /** 扫码登录 pending 的 uid|state 与微信二维码图片：切去微信授权时 App 被回收，回来还能接着轮询并继续显示原二维码。 */
    fun savePending(region: YktRegion, token: String, image: ByteArray) {
        runCatching { pendingImageFile.outputStream().use { it.write(image) } }
        prefs.edit().putString("pending_region", region.name).putString("pending_token", token)
            .putLong("pending_at", System.currentTimeMillis()).commit()
    }

    fun pendingQrImage(): ByteArray? = runCatching {
        pendingImageFile.takeIf { it.exists() && it.length() > 0 }?.readBytes()
    }.getOrNull()

    private fun clearPendingImage() = runCatching { pendingImageFile.delete() }

    fun pendingLogin(): Pair<YktRegion, String>? {
        val token = prefs.getString("pending_token", "").orEmpty()
        val at = prefs.getLong("pending_at", 0L)
        val now = System.currentTimeMillis()
        if (token.isBlank() || at <= 0L || now < at || now - at > 290_000L) return null
        val r = runCatching { YktRegion.valueOf(prefs.getString("pending_region", "")!!) }.getOrNull() ?: return null
        return r to token
    }

    fun clearPending() = prefs.edit().remove("pending_token").remove("pending_region").remove("pending_qr").remove("pending_at").commit().also { clearPendingImage() }
}

/** RFC 6238 TOTP（6 位 / 30 秒 / SHA1），用于静默完成雨课堂网页登录的动态码绑定与验证。 */
internal object YktTotp {
    private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun secretFromQr(qr: String): String {
        if (qr.isBlank()) return ""
        return runCatching {
            val query = java.net.URI(qr).rawQuery.orEmpty()
            query.split('&').firstOrNull { it.substringBefore('=') == "secret" }
                ?.substringAfter('=').orEmpty()
        }.getOrDefault("")
    }

    fun code(secret: String, nowMs: Long, stepOffset: Int = 0, digits: Int = 6, periodSec: Long = 30L): String {
        val key = decodeBase32(secret)
        require(key.isNotEmpty()) { "TOTP secret 为空" }
        val counter = Math.floorDiv(nowMs / 1000L, periodSec) + stepOffset
        val msg = ByteArray(8)
        var v = counter
        for (i in 7 downTo 0) {
            msg[i] = (v and 0xffL).toByte()
            v = v ushr 8
        }
        val mac = javax.crypto.Mac.getInstance("HmacSHA1")
        mac.init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA1"))
        val hash = mac.doFinal(msg)
        val off = hash[hash.size - 1].toInt() and 0x0f
        val bin = ((hash[off].toInt() and 0x7f) shl 24) or
            ((hash[off + 1].toInt() and 0xff) shl 16) or
            ((hash[off + 2].toInt() and 0xff) shl 8) or
            (hash[off + 3].toInt() and 0xff)
        var mod = 1
        repeat(digits) { mod *= 10 }
        return (bin % mod).toString().padStart(digits, '0')
    }

    private fun decodeBase32(s: String): ByteArray {
        val clean = s.trim().replace(" ", "").replace("-", "").replace("=", "").uppercase()
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val idx = B32.indexOf(c)
            if (idx < 0) continue
            buffer = (buffer shl 5) or idx
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }
}

/**
 * 切去微信再回来时，ColorOS 偶尔会让小U进程内的系统 DNS 短暂解析失败（UnknownHostException），
 * 但此前二维码请求已经成功拿到过 IP。缓存最近一次成功解析的地址，DNS 失败时兜底直连同一主机；
 * TLS 仍按原域名校验证书，不降低安全性。
 */
internal object YktDns : Dns {
    private val cache = ConcurrentHashMap<String, List<InetAddress>>()

    override fun lookup(hostname: String): List<InetAddress> {
        return try {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.isNotEmpty()) cache[hostname] = addresses
            addresses
        } catch (e: UnknownHostException) {
            val cached = cache[hostname]?.takeIf { it.isNotEmpty() } ?: throw e
            Log.w("YuketangApi", "DNS 解析失败，使用缓存 IP：$hostname ${cached.joinToString { it.hostAddress.orEmpty() }}")
            cached
        }
    }

    fun seed(hostname: String) {
        runCatching { InetAddress.getAllByName(hostname).toList() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { cache[hostname] = it }
    }
}

class YktClient(val region: YktRegion, private val sessionId: String) {
    @Volatile private var activeHeaders: Map<String, String> = emptyMap()

    companion object {
        internal const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val ANDROID_UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        val http: OkHttpClient = OkHttpClient.Builder()
            .dns(YktDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .build()

        /** 回到前台/切换网络后丢弃旧连接池，避免复用已经死掉的微信后台 socket。 */
        fun resetConnections() {
            http.connectionPool.evictAll()
        }

        private fun statusOk(p: JSONObject): Boolean {
            if (p.has("success") && p.opt("success") is Boolean) return p.optBoolean("success")
            if (p.has("errcode") && !p.isNull("errcode")) {
                val v = p.opt("errcode")
                return v == 0 || v == "0"
            }
            val v = p.opt("code")
            return v == 0 || v == "0"
        }

        private fun message(p: JSONObject): String =
            p.optString("msg").ifBlank { p.optString("errmsg") }.ifBlank { p.optString("message") }

        private fun isLoginCode(p: JSONObject): Boolean {
            val v = when {
                p.has("code") && !p.isNull("code") -> p.opt("code")
                p.has("errcode") -> p.opt("errcode")
                else -> p.opt("error_code")
            }
            val n = when (v) { is Number -> v.toInt(); is String -> v.toIntOrNull(); else -> null }
            return n == 50000 || n == 401002 || n == 10005 || n == 401
        }

        /** Set-Cookie 里的指定 Cookie；OkHttp 自动跟随重定向时，中途响应的 Set-Cookie 挂在 priorResponse 链上。 */
        private fun cookieFrom(res: Response, cookieName: String): String? {
            var cur: Response? = res
            while (cur != null) {
                for (c in cur.headers.values("Set-Cookie")) {
                    val first = c.substringBefore(';')
                    val idx = first.indexOf('=')
                    if (idx <= 0) continue
                    val name = first.substring(0, idx).trim()
                    val value = first.substring(idx + 1).trim().removePrefix("\"").removeSuffix("\"")
                    if (name.equals(cookieName, ignoreCase = true) && value.isNotEmpty()) return value
                }
                cur = cur.priorResponse
            }
            return null
        }

        private fun sessionIdFromCookies(res: Response): String? = cookieFrom(res, "sessionid")

        private fun jsonString(obj: JSONObject?, vararg keys: String): String {
            if (obj == null) return ""
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.opt(k)?.toString()?.trim().orEmpty()
                    if (v.isNotEmpty() && v != "null") return v
                }
            }
            return ""
        }

        /**
         * 拿到 sessionid 后必须验两次：basic-info 能取到身份，且课程接口（已授权业务接口）确实可访问。
         * 不再把“basic-info 异常但没报 401”当成登录成功，也不接受未验证的会话。
         */
        private suspend fun verifyNewSession(
            region: YktRegion,
            sid: String,
            fallback: YktUser,
            onStage: (YktLoginStage) -> Unit = {},
        ): Pair<String, YktUser> {
            onStage(YktLoginStage.VALIDATING_SESSION)
            val verified = try {
                verify(region, sid)
            } catch (e: YktException) {
                if (e.needLogin) throw YktException("已扫码确认，但雨课堂会话未生效，请刷新二维码重试")
                throw YktException("无法验证雨课堂会话：${e.message ?: "网络异常"}，请刷新二维码重试")
            } catch (e: YktTransientException) {
                throw e
            } catch (e: Exception) {
                throw YktTransientException("无法验证雨课堂会话，正在重试…", e)
            }
            try {
                YktClient(region, sid).courses()
            } catch (e: YktException) {
                if (e.needLogin) throw YktException("雨课堂会话无法访问课程接口，请刷新二维码重试")
                // 课程接口非鉴权类异常（服务端临时错误）时，basic-info 已证明身份有效，保留登录态。
            } catch (e: YktTransientException) {
                throw e
            } catch (_: Exception) {
            }
            val user = if (!verified.name.isNullOrBlank()) verified else fallback
            return sid to user
        }

        /**
         * 申请扫码登录二维码：GET /api/v3/user/login/app-web-pre-info → { qrContent, token }。
         * qrContent 是二维码内容串，需要用 zxing 本地渲染；token 交给 /app-web-login 长轮询。
         */
        suspend fun requestQr(region: YktRegion): YktQrTicket = withContext(Dispatchers.IO) {
            val body = http.newCall(
                Request.Builder().url(region.base + "/api/v3/user/login/app-web-pre-info")
                    .header("Accept", "application/json,text/plain,*/*")
                    .header("User-Agent", UA)
                    .header("Referer", region.base + "/web")
                    .build(),
            ).execute().use { res ->
                val text = res.body.string()
                if (!res.isSuccessful) throw YktException("获取二维码失败：HTTP ${res.code}")
                runCatching { JSONObject(text) }.getOrElse { throw YktException("二维码响应格式异常") }
            }
            if (!statusOk(body)) throw YktException(message(body).ifBlank { "获取二维码被拒绝" })
            val data = body.optJSONObject("data") ?: throw YktException("二维码响应缺少 data")
            val qrContent = data.optString("qrContent")
            val token = data.optString("token")
            if (qrContent.isBlank() || token.isBlank()) throw YktException("二维码字段缺失，请重试")
            YktDns.seed(region.host)
            val bitmap = qrBitmap(qrContent, 640) ?: throw YktException("生成二维码失败")
            val image = java.io.ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.toByteArray()
            }
            if (image.isEmpty()) throw YktException("二维码图片为空")
            Log.w("YuketangApi", "app-web 二维码已生成 tokenLen=${token.length} bytes=${image.size}")
            YktQrTicket(token = token, image = image)
        }

        /**
         * 网页版扫码登录长轮询：POST /api/v3/user/login/app-web-login，body {token}。
         * 未确认时连接挂起；确认后按业务码返回明确结果：
         *   code=0 → Approved（已换到 sessionid 并通过 basic-info + 课程接口双重验证）
         *   50201 → TotpChallenge（交还 challengeToken，由调用方决定自动密钥或人工 6 位码）
         *   50202 → TotpBindRequired（不自动调用 totp/bind 系列接口，必须用户去官方渠道绑定）
         *   其它码 → 明确抛出，不再静默当作等待；过期/取消单独识别。
         */
        suspend fun pollLogin(
            region: YktRegion,
            token: String,
            timeoutMs: Long = 30_000L,
            onStage: (YktLoginStage) -> Unit = {},
        ): YktPollResult =
            withContext(Dispatchers.IO) {
                if (token.isBlank()) throw YktException("二维码凭据无效，请刷新二维码")
                val waitMs = timeoutMs.coerceIn(5_000L, 185_000L)
                val client = http.newBuilder()
                    .readTimeout(waitMs + 5_000, TimeUnit.MILLISECONDS)
                    .callTimeout(waitMs + 10_000, TimeUnit.MILLISECONDS)
                    .build()
                val req = Request.Builder().url(region.base + "/api/v3/user/login/app-web-login")
                    .header("Accept", "application/json,text/plain,*/*")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", UA)
                    .header("Referer", region.base + "/web")
                    .header("xtbz", "ykt")
                    .header("x-client", "web")
                    .header("Xt-Agent", "h5")
                    .post(JSONObject().put("token", token).toString()
                        .toRequestBody("application/json;charset=UTF-8".toMediaType()))
                    .build()
                val call = client.newCall(req)
                // 取消协程（换码/手动刷新）时立刻掐掉底层 socket，避免旧连接继续挂着并把一次性确认结果抢走。
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
                try {
                    call.execute().use { res ->
                        val text = res.body.string()
                        val json = runCatching { JSONObject(text) }.getOrNull()
                        val sid = sessionIdFromCookies(res)
                        val code = json?.let { responseCode(it) } ?: -1
                        val msg = json?.let { message(it) }.orEmpty()
                        Log.w(
                            "YuketangApi",
                            "app-web-login http=${res.code} hasSid=${!sid.isNullOrEmpty()} code=$code msg=$msg",
                        )
                        if (res.code >= 500 || res.code == 429) {
                            throw YktTransientException("登录服务暂时不可用（HTTP ${res.code}），正在重试…")
                        }
                        if (res.code != 200) throw YktException("登录请求被拒绝（HTTP ${res.code}）")
                        if (json == null) throw YktTransientException("登录响应异常，正在重试…")
                        val data = json.optJSONObject("data") ?: JSONObject()
                        when (code) {
                            0 -> {
                                onStage(YktLoginStage.EXCHANGING_SESSION)
                                return@withContext completeAppWebLogin(region, data, sid, onStage)
                            }
                            50201 -> {
                                val challengeToken = data.optString("challengeToken")
                                if (challengeToken.isBlank()) throw YktException("需要动态码验证，但服务端未返回 challengeToken，请刷新二维码重试")
                                return@withContext YktPollResult.TotpChallenge(challengeToken)
                            }
                            50202 -> {
                                val bindToken = data.optString("bindToken")
                                return@withContext YktPollResult.TotpBindRequired(bindToken)
                            }
                            else -> {
                                if (msg.contains("过期") || msg.contains("失效") || msg.contains("expire", ignoreCase = true)) {
                                    throw YktExpiredException("二维码已过期，请刷新二维码")
                                }
                                if (msg.contains("取消") || msg.contains("cancel", ignoreCase = true)) {
                                    throw YktException("已在手机端取消登录，请重新扫码")
                                }
                                // 未知业务码（含非 JSON 的 code=-1）：明确报错，绝不静默当等待。
                                throw YktException("雨课堂返回未识别状态（code=$code）：${msg.ifBlank { "无说明" }}")
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: YktException) {
                    throw e
                } catch (e: YktExpiredException) {
                    throw e
                } catch (e: YktTransientException) {
                    throw e
                } catch (e: java.net.SocketTimeoutException) {
                    YktPollResult.Pending
                } catch (e: java.io.InterruptedIOException) {
                    coroutineContext.ensureActive()
                    YktPollResult.Pending
                } catch (e: Exception) {
                    coroutineContext.ensureActive()
                    Log.w("YuketangApi", "app-web-login 轮询异常，稍后重试：${e.javaClass.simpleName}: ${e.message}")
                    throw YktTransientException("登录网络异常，正在重试…", e)
                } finally {
                    cancelHandle?.dispose()
                }
            }

        private fun responseCode(p: JSONObject): Int = when (val v = p.opt("code")) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: -1
            else -> -1
        }

        /** 服务端确认后的 UserID/Auth：若响应已直接带 sessionid 就用，否则走官方 /pc/web_login 换 Cookie。 */
        private suspend fun completeAppWebLogin(
            region: YktRegion,
            data: JSONObject,
            cookieSid: String?,
            onStage: (YktLoginStage) -> Unit,
        ): YktPollResult.Approved {
            val fallback = YktUser(
                userId = jsonString(data, "UserID", "user_id", "userId"),
                name = jsonString(data, "Name", "name", "nickname"),
            )
            val inlineSid = cookieSid?.takeIf { it.isNotEmpty() }
                ?: listOf("sessionid", "sessionId", "session_id").firstNotNullOfOrNull { key ->
                    jsonString(data, key).ifBlank { jsonString(data, key) }.takeIf { it.isNotBlank() }
                }?.removePrefix("sessionid=")?.substringBefore(';')?.trim()
                    ?.removePrefix("\"")?.removeSuffix("\"")
            val pair = if (!inlineSid.isNullOrBlank()) {
                verifyNewSession(region, inlineSid, fallback, onStage)
            } else {
                exchangeWebLogin(region, data, fallback, onStage)
            }
            return YktPollResult.Approved(pair.first, pair.second)
        }

        private suspend fun postLoginJson(region: YktRegion, path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url(region.base + path)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Content-Type", "application/json;charset=UTF-8")
                    .header("User-Agent", UA)
                    .header("Referer", region.base + "/web")
                    .header("xtbz", "ykt")
                    .header("x-client", "web")
                    .header("Xt-Agent", "h5")
                    .post(body.toString().toRequestBody("application/json;charset=UTF-8".toMediaType()))
                    .build(),
            ).execute().use { res ->
                val text = res.body.string()
                runCatching { JSONObject(text) }.getOrElse { throw YktException("雨课堂响应异常（HTTP ${res.code}）") }
            }
        }

        /**
         * 50201 且本机存过密钥（仅旧版本自动绑定时留存）：静默用密钥生成 6 位码试一次。
         * 全部被服务端拒绝时返回 null，交回 UI 进入人工输入 6 位动态码；只有网络/协议异常才抛出。
         */
        suspend fun tryTotpSecret(
            region: YktRegion,
            challengeToken: String,
            secret: String,
            onStage: (YktLoginStage) -> Unit = {},
        ): Pair<String, YktUser>? = withContext(Dispatchers.IO) {
            if (secret.isBlank() || challengeToken.isBlank()) return@withContext null
            var lastMsg = ""
            for (offset in intArrayOf(0, -1, 1)) {
                val code = runCatching { YktTotp.code(secret, System.currentTimeMillis(), offset) }.getOrNull() ?: continue
                val p = postLoginJson(
                    region,
                    "/api/v3/user/login/totp/verify",
                    JSONObject().put("challengeToken", challengeToken).put("code", code),
                )
                Log.w("YuketangApi", "totp verify(secret) offset=$offset code=${responseCode(p)} msg=${message(p)}")
                if (statusOk(p)) {
                    val data = p.optJSONObject("data") ?: JSONObject()
                    onStage(YktLoginStage.EXCHANGING_SESSION)
                    return@withContext exchangeWebLogin(
                        region,
                        data,
                        YktUser(jsonString(data, "UserID", "user_id", "userId"), jsonString(data, "Name", "name", "nickname")),
                        onStage,
                    )
                }
                lastMsg = message(p)
            }
            Log.w("YuketangApi", "totp 密钥自动验证未通过：$lastMsg")
            null
        }

        /**
         * 50201 人工兜底：用户输入 6 位动态码，POST /totp/verify {challengeToken, code}，
         * 通过后拿 UserID/Auth 走 /pc/web_login 换 sessionid 并双重验证。
         */
        suspend fun verifyTotp(
            region: YktRegion,
            challengeToken: String,
            code: String,
            onStage: (YktLoginStage) -> Unit = {},
        ): Pair<String, YktUser> = withContext(Dispatchers.IO) {
            val clean = code.trim()
            if (challengeToken.isBlank()) throw YktException("动态码验证会话已失效，请刷新二维码重试")
            if (!Regex("\\d{6}").matches(clean)) throw YktException("请输入 6 位数字动态码")
            onStage(YktLoginStage.VERIFYING)
            val p = postLoginJson(
                region,
                "/api/v3/user/login/totp/verify",
                JSONObject().put("challengeToken", challengeToken).put("code", clean),
            )
            Log.w("YuketangApi", "totp verify(manual) code=${responseCode(p)} msg=${message(p)}")
            if (!statusOk(p)) throw YktException(message(p).ifBlank { "动态码不正确或已过期，请重新输入" })
            val data = p.optJSONObject("data") ?: throw YktException("动态码验证响应缺少 data")
            onStage(YktLoginStage.EXCHANGING_SESSION)
            exchangeWebLogin(
                region,
                data,
                YktUser(jsonString(data, "UserID", "user_id", "userId"), jsonString(data, "Name", "name", "nickname")),
                onStage,
            )
        }

        /** 用 UserID+Auth 调官方 /pc/web_login（带 csrftoken）换 sessionid，再 basic-info + 课程接口验证。 */
        private suspend fun exchangeWebLogin(
            region: YktRegion,
            data: JSONObject,
            fallback: YktUser,
            onStage: (YktLoginStage) -> Unit = {},
        ): Pair<String, YktUser> = withContext(Dispatchers.IO) {
            val userId = jsonString(data, "UserID", "user_id", "userId")
            val auth = jsonString(data, "Auth", "auth")
            if (userId.isBlank() || auth.isBlank()) throw YktException("已确认登录，但雨课堂未返回会话凭据，请刷新二维码重试")
            val csrf = runCatching {
                http.newCall(
                    Request.Builder().url(region.base + "/v/course_meta/user_info")
                        .header("Accept", "application/json, text/plain, */*")
                        .header("User-Agent", UA)
                        .header("Referer", region.base + "/web")
                        .build(),
                ).execute().use { cookieFrom(it, "csrftoken").orEmpty() }
            }.getOrDefault("")
            val form = FormBody.Builder().add("UserID", userId).add("Auth", auth).build()
            val builder = Request.Builder().url(region.base + "/pc/web_login")
                .header("Accept", "text/javascript, */*; q=0.01")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("User-Agent", UA)
                .header("Referer", region.base + "/web")
                .header("xtbz", "ykt")
                .header("x-client", "web")
                .header("Xt-Agent", "h5")
                .post(form)
            if (csrf.isNotBlank()) builder.header("X-CSRFToken", csrf).header("Cookie", "csrftoken=$csrf")
            val noRedirect = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
            noRedirect.newCall(builder.build()).execute().use { res ->
                val text = res.body.string()
                val sid = sessionIdFromCookies(res)
                Log.w(
                    "YuketangApi",
                    "pc/web_login http=${res.code} hasSid=${!sid.isNullOrEmpty()} body=${text.take(120).replace("\n", " ")}",
                )
                if (!sid.isNullOrBlank()) return@withContext verifyNewSession(region, sid, fallback.copy(userId = fallback.userId.ifBlank { userId }), onStage)
                val json = runCatching { JSONObject(text) }.getOrNull()
                throw YktException(json?.let { message(it) }.orEmpty().ifBlank { "雨课堂网页登录失败（HTTP ${res.code}）" })
            }
        }

        suspend fun verify(region: YktRegion, sessionId: String): YktUser {
            val data = YktClient(region, sessionId).data("/api/v3/user/basic-info")
            return YktUser(
                userId = (data.opt("user_id") ?: data.opt("userId") ?: data.opt("UserID"))?.toString().orEmpty(),
                name = data.optString("name").ifBlank { data.optString("nickname") }.ifBlank { data.optString("user_name") },
            )
        }
    }

    private fun cookieFor(headers: Map<String, String>): String = buildString {
        append("sessionid=$sessionId; xtbz=ykt; django_language=zh-cn")
        headers["classroom-id"]?.let { append("; classroomId=$it; classroom_id=$it") }
        headers["uv-id"]?.let { append("; uv_id=$it; university_id=$it") }
        headers["platform-id"]?.let { append("; platform_id=$it") }
    }

    private suspend fun call(
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: JSONObject? = null,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = (region.base + path).toHttpUrlOrNullWithQuery(query) ?: throw YktException("地址无效")
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("Cookie", cookieFor(headers))
            .header("User-Agent", UA)
            .header("xtbz", "ykt")
            .header("Xt-Agent", "web")
            .header("Referer", region.base + "/")
        headers.forEach { (k, v) -> if (v.isNotBlank()) builder.header(k, v) }
        if (body != null) builder.post(body.toString().toRequestBody("application/json;charset=UTF-8".toMediaType()))
        http.newCall(builder.build()).execute().use { res ->
            val text = res.body.string()
            if (!res.isSuccessful) throw YktException(if (res.code == 401) "登录已失效，请重新扫码" else "请求失败：HTTP ${res.code}", res.code == 401)
            if (text.isBlank()) throw YktException("空响应")
            val p = runCatching { JSONObject(text) }.getOrElse { throw YktException("响应不是 JSON") }
            if (!statusOk(p)) {
                val m = message(p).ifBlank { "业务错误" }
                val needLogin = isLoginCode(p) || m.contains("登录")
                throw YktException(if (needLogin) "登录已失效，请重新扫码登录" else m, needLogin)
            }
            p
        }
    }

    private fun String.toHttpUrlOrNullWithQuery(query: Map<String, String?>): okhttp3.HttpUrl? {
        val base = this.toHttpUrlOrNull() ?: return null
        val b = base.newBuilder()
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build()
    }

    suspend fun data(
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: JSONObject? = null,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject {
        val p = call(path, query, body, headers)
        return p.optJSONObject("data") ?: throw YktException("响应缺少 data")
    }

    private fun chapterHeaders(classroomId: String, universityId: String = "", platformId: Int = 0): Map<String, String> = buildMap {
        if (classroomId.isNotBlank()) put("classroom-id", classroomId)
        if (universityId.isNotBlank()) put("uv-id", universityId)
        if (platformId > 0) put("platform-id", platformId.toString())
    }

    // ---------- 课程 ----------
    suspend fun courses(identity: Int = 2): List<YktCourse> {
        val data = data("/v2/api/web/courses/list", mapOf("identity" to identity.toString()))
        val list = data.optJSONArray("list") ?: JSONArray()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val course = item.optJSONObject("course") ?: JSONObject()
            val teacherObj = item.optJSONObject("teacher")
            YktCourse(
                classroomId = item.opt("classroom_id")?.toString().orEmpty(),
                courseId = course.opt("id")?.toString().orEmpty(),
                name = course.optString("name").ifBlank { item.optString("name") },
                className = item.optString("name"),
                teacher = teacherObj?.optString("name").orEmpty(),
                term = item.optInt("term"),
                universityId = item.opt("university_id")?.toString().orEmpty(),
                platformId = course.optInt("platform", item.optInt("platform", 0)),
                teacherAvatar = normalizeUrl(teacherObj?.optString("avatar").orEmpty()),
                colorCode = item.optInt("color_code", 1),
                role = item.optInt("role", 0),
                logo = normalizeUrl(course.optString("university_mini_logo")),
            )
        }
    }

    private fun normalizeUrl(raw: String): String {
        val s = raw.trim()
        return when {
            s.startsWith("//") -> "https:$s"
            s.startsWith("http://") -> "https://" + s.removePrefix("http://")
            else -> s
        }
    }

    // ---------- 正在上的课 / 待开始考试 ----------
    suspend fun live(): YktLive {
        val data = data("/api/v3/classroom/on-lesson-upcoming-exam")
        val arr = data.optJSONArray("onLessonClassrooms") ?: JSONArray()
        val lessons = (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            YktLiveLesson(
                classroomId = l.opt("classroomId")?.toString().orEmpty(),
                courseId = l.opt("courseId")?.toString().orEmpty(),
                courseName = l.optString("courseName"),
                classroomName = l.optString("classroomName"),
                lessonId = l.opt("lessonId")?.toString().orEmpty(),
            )
        }.filter { it.classroomId.isNotBlank() }
        return YktLive(lessons, data.optJSONArray("upcomingExam")?.length() ?: 0)
    }

    // ---------- 课堂活动时间轴 ----------
    suspend fun activities(classroomId: String, page: Int = 0, size: Int = 50): List<YktActivity> {
        val data = data(
            "/v2/api/web/logs/learn/$classroomId",
            mapOf("actype" to "-1", "page" to page.toString(), "offset" to size.toString(), "sort" to "-1"),
        )
        val arr = data.optJSONArray("activities") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val a = arr.optJSONObject(i) ?: return@mapNotNull null
            YktActivity(
                id = a.opt("id")?.toString().orEmpty(),
                type = a.optInt("type"),
                title = a.optString("title"),
                coursewareId = a.opt("courseware_id")?.toString().orEmpty(),
                createTime = a.optLong("create_time"),
                finished = a.optBoolean("is_finished", false),
            )
        }
    }

    // ---------- 课件 ----------
    suspend fun lessonSummary(lessonId: String): List<YktPresentation> {
        val data = data("/api/v3/lesson-summary/student", mapOf("lesson_id" to lessonId))
        val arr = data.optJSONArray("presentations") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            YktPresentation(
                id = p.opt("id")?.toString().orEmpty(),
                title = p.optString("title"),
                cover = p.optString("cover"),
                slidesCount = p.optInt("slidesCount"),
            )
        }
    }

    suspend fun slides(presentationId: String, lessonId: String): List<YktSlide> {
        val primary = yktRunCatching {
            val data = data(
                "/api/v3/lesson-summary/student/presentation",
                mapOf("presentation_id" to presentationId, "lesson_id" to lessonId),
            )
            parseSlides(data.optJSONArray("slides"))
        }.getOrDefault(emptyList())
        if (primary.isNotEmpty()) return primary
        // 课堂报告接口：课件（leaf_type=8）对应 PPT 页，字段为 data.slideList
        val report = yktRunCatching {
            val data = data(
                "/api/v3/classroom-report/student/ppt",
                mapOf("lesson_id" to lessonId, "presentationId" to presentationId),
                headers = activeHeaders,
            )
            val arr = data.optJSONArray("slideList") ?: JSONArray()
            parseSlides(arr, data)
        }.getOrDefault(emptyList())
        return report
    }

    private fun parseSlides(arr: JSONArray?, data: JSONObject? = null): List<YktSlide> =
        (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val s = arr?.optJSONObject(i) ?: return@mapNotNull null
            if (s.has("visible") && !s.optBoolean("visible", true)) return@mapNotNull null
            val cover = s.optString("cover")
            if (cover.isBlank()) return@mapNotNull null
            YktSlide(
                index = s.optInt("index", i + 1).let { if (it <= 0) i + 1 else it },
                cover = cover,
                hasProblem = !s.isNull("problem") || !s.isNull("problem_id"),
            )
        }.sortedBy { it.index }

    private suspend fun yktRunCatching(block: suspend () -> List<YktSlide>): Result<List<YktSlide>> = try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---------- 课件目录（学习树 leaf_type=8 → lesson-info） ----------
    suspend fun courseware(
        classroomId: String,
        universityId: String = "",
        platformId: Int = 0,
    ): List<YktCourseware> {
        val h = chapterHeaders(classroomId, universityId, platformId)
        activeHeaders = h
        val tree = data("/mooc-api/v1/lms/learn/course/chapter", mapOf("cid" to classroomId), headers = h)
        val leaves = mutableListOf<Pair<String, String>>()
        collectLessonLeaves(tree, leaves)
        val out = mutableListOf<YktCourseware>()
        for ((leafId, leafName) in leaves) {
            val lessonId = yktSuspendCatching {
                val info = data(
                    "/c27/online_courseware/instance/resource_tree/leaf_level_info/",
                    mapOf("leaf_level_id" to leafId, "no_loading" to "false"),
                    headers = h,
                )
                info.opt("leaf_type_id")?.toString().orEmpty()
            }.getOrDefault("")
            if (lessonId.isBlank()) continue
            val info = yktSuspendCatching {
                data(
                    "/api/v3/classroom-report/student/lesson-info",
                    mapOf("lesson_id" to lessonId),
                    headers = h,
                )
            }.getOrNull() ?: continue
            val name = info.optString("lessonName").ifBlank { leafName }
            if (CHECKIN_NAME.containsMatchIn(name)) continue
            val ids = info.optJSONArray("presentationIds")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.opt(i)?.toString()?.takeIf { it.isNotBlank() } }
            }.orEmpty()
            if (ids.isEmpty()) continue
            out += YktCourseware(lessonId = info.opt("lessonId")?.toString()?.takeIf { it.isNotBlank() } ?: lessonId, name = name, presentationIds = ids)
        }
        return out
    }

    private fun collectLessonLeaves(node: Any?, out: MutableList<Pair<String, String>>) {
        when (node) {
            is JSONObject -> {
                if (node.optInt("leaf_type", -1) == 8) {
                    val id = node.opt("id")?.toString().orEmpty()
                    if (id.isNotBlank()) out += id to node.optString("name")
                }
                val it = node.keys()
                while (it.hasNext()) collectLessonLeaves(node.opt(it.next()), out)
            }
            is JSONArray -> for (i in 0 until node.length()) collectLessonLeaves(node.opt(i), out)
        }
    }

    private suspend fun <T> yktSuspendCatching(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---------- 成绩 / 学情 ----------
    suspend fun scoreDetail(lessonId: String): YktScoreDetail {
        val data = data("/api/v3/classroom-report/student/score-detail", mapOf("lesson_id" to lessonId))
        val arr = data.optJSONArray("score_detail") ?: JSONArray()
        return YktScoreDetail(
            studentScore = data.optDouble("student_score", 0.0).let { if (it.isNaN()) 0.0 else it },
            parts = (0 until arr.length()).mapNotNull { i ->
                val p = arr.optJSONObject(i) ?: return@mapNotNull null
                YktScorePart(p.optString("name"), p.optDouble("percent", 0.0).let { if (it.isNaN()) 0.0 else it })
            },
        )
    }

    suspend fun courseProgress(classroomId: String, courseId: String): YktProgress {
        val data = data(
            "/c27/online_courseware/schedule/course/progress/",
            mapOf("classroom_id" to classroomId, "course_id" to courseId),
        )
        val leaves = mutableListOf<YktLeaf>()
        val sections = data.optJSONArray("course_progress") ?: JSONArray()
        for (i in 0 until sections.length()) {
            val leavesArr = sections.optJSONObject(i)?.optJSONArray("section_leaf_list") ?: continue
            for (j in 0 until leavesArr.length()) {
                val lf = leavesArr.optJSONObject(j) ?: continue
                val prog = lf.optJSONObject("progress") ?: JSONObject()
                leaves += YktLeaf(
                    name = lf.optString("name"),
                    leafId = lf.opt("id")?.toString().orEmpty(),
                    leafType = lf.optInt("leaf_type"),
                    locked = lf.optBoolean("is_locked", false),
                    deadlineSec = lf.optLong("score_deadline", 0L),
                    status = prog.optString("status"),
                    userScore = if (prog.has("user_score")) prog.optDouble("user_score") else null,
                    totalScore = if (prog.has("total_score")) prog.optDouble("total_score") else null,
                    done = if (prog.has("done")) prog.optInt("done") else null,
                    total = if (prog.has("total")) prog.optInt("total") else null,
                )
            }
        }
        return YktProgress(skuId = if (data.has("sku_id")) data.optInt("sku_id") else null, leaves = leaves)
    }

    // ---------- 回放时间线 ----------
    suspend fun replay(lessonId: String): YktReplay {
        val data = data("/api/v3/lesson-summary/replay", mapOf("lesson_id" to lessonId))
        val tl = data.optJSONArray("timeLine") ?: JSONArray()
        val events = mutableListOf<YktReplayEvent>()
        for (i in 0 until tl.length()) {
            val e = tl.optJSONObject(i) ?: continue
            if (e.optString("type") == "slide") {
                events += YktReplayEvent("slide", e.optInt("si"), e.optLong("dt"), "", "")
            } else {
                events += YktReplayEvent("event", 0, e.optLong("dt"), e.optString("code"), e.optString("title"))
            }
        }
        events.sortBy { it.atMs }
        val shown = events.filter { it.kind == "slide" && it.slideIndex > 0 }.map { it.slideIndex }.distinct().sorted()
        return YktReplay(data.optLong("lessonDuration", 0L), events, shown)
    }

    // ---------- 讨论区 ----------
    suspend fun announcements(classroomId: String, limit: Int = 20, offset: Int = 0): List<YktAnnouncement> {
        val data = data(
            "/v/discussion/v2/announcements/",
            mapOf("cid" to classroomId, "limit" to limit.toString(), "offset" to offset.toString(), "type" to "9"),
        )
        val arr = data.optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val a = arr.optJSONObject(i) ?: return@mapNotNull null
            YktAnnouncement(
                title = a.optString("title").ifBlank { a.optString("content").take(30) },
                content = a.optString("content"),
                time = a.optString("created_at").ifBlank { a.optString("create_time") },
            )
        }
    }

    suspend fun topics(classroomId: String, limit: Int = 20, offset: Int = 0): List<YktTopic> {
        val data = data(
            "/v/discussion/v2/topics/",
            mapOf("cid" to classroomId, "limit" to limit.toString(), "offset" to offset.toString()),
        )
        val arr = data.optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val user = t.optJSONObject("user") ?: t.optJSONObject("creator") ?: JSONObject()
            YktTopic(
                title = t.optString("title").ifBlank { t.optString("subject") },
                content = t.optString("content").ifBlank { t.optString("body") },
                author = user.optString("name").ifBlank { user.optString("nickname") },
                replies = t.optInt("reply_count", t.optInt("comment_count", 0)),
                time = t.optString("created_at").ifBlank { t.optString("create_time") },
            )
        }
    }
}

/** 不依赖三方库的二维码生成（zxing-core）。 */
fun qrBitmap(content: String, sizePx: Int = 640): Bitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val offset = y * w
        for (x in 0 until w) pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
    }
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(pixels, 0, w, 0, 0, w, h) }
}.getOrNull()
