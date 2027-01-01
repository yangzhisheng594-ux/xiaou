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

/** 轮询途中的临时网络错误（DNS 失败、连接重置等），由调用方提示并继续重试。 */
internal class YktTransientException(message: String, cause: Throwable? = null) : Exception(message, cause)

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
)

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

        /** Set-Cookie 里的 sessionid；OkHttp 自动跟随重定向时，中途响应的 Set-Cookie 挂在 priorResponse 链上。 */
        private fun sessionIdFromCookies(res: Response): String? {
            var cur: Response? = res
            while (cur != null) {
                for (c in cur.headers.values("Set-Cookie")) {
                    val first = c.substringBefore(';')
                    val idx = first.indexOf('=')
                    if (idx <= 0) continue
                    val name = first.substring(0, idx).trim()
                    val value = first.substring(idx + 1).trim().removePrefix("\"").removeSuffix("\"")
                    if (name.equals("sessionid", ignoreCase = true) && value.isNotEmpty()) return value
                }
                cur = cur.priorResponse
            }
            return null
        }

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

        /** 拿到 sessionid 后用最轻的已授权接口验一次：成功直接带出昵称/uid，401 说明 Cookie 不是登录态。 */
        private suspend fun verifyNewSession(region: YktRegion, sid: String, fallback: YktUser): Pair<String, YktUser> {
            val verified = try {
                verify(region, sid)
            } catch (e: YktException) {
                if (e.needLogin) throw YktException("已扫码确认，但雨课堂会话未生效，请点「刷新登录状态」或刷新二维码重试")
                null
            } catch (e: Exception) {
                null
            }
            val user = if (!verified?.name.isNullOrBlank()) verified else fallback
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
         * 服务端未确认时连接挂起，确认后返回 code=0 + data{UserID,Name} 并在 Set-Cookie 下发 sessionid。
         * 超时/网络断线返回 null 由调用方用同一 token 续上；二维码过期等业务错误抛 YktException。
         */
        suspend fun pollLogin(region: YktRegion, token: String, timeoutMs: Long = 30_000L): Pair<String, YktUser>? =
            withContext(Dispatchers.IO) {
                if (token.isBlank()) throw YktException("二维码凭据无效，请刷新二维码")
                val waitMs = timeoutMs.coerceIn(5_000L, 35_000L)
                val client = http.newBuilder()
                    .readTimeout(waitMs + 5_000, TimeUnit.MILLISECONDS)
                    .callTimeout(waitMs + 10_000, TimeUnit.MILLISECONDS)
                    .build()
                val req = Request.Builder().url(region.base + "/api/v3/user/login/app-web-login")
                    .header("Accept", "application/json,text/plain,*/*")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", UA)
                    .header("Referer", region.base + "/web")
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
                        Log.w(
                            "YuketangApi",
                            "app-web-login http=${res.code} hasSid=${!sid.isNullOrEmpty()} code=${json?.opt("code")} msg=${json?.optString("msg").orEmpty()}",
                        )
                        if (res.code != 200) return@withContext null
                        if (json == null) return@withContext null
                        if (statusOk(json)) {
                            val data = json.optJSONObject("data") ?: JSONObject()
                            val fallback = YktUser(
                                userId = jsonString(data, "UserID", "user_id", "userId"),
                                name = jsonString(data, "Name", "name", "nickname"),
                            )
                            val finalSid = sid?.takeIf { it.isNotEmpty() }
                                ?: listOf("sessionid", "sessionId", "session_id").firstNotNullOfOrNull { key ->
                                    jsonString(data, key).ifBlank { jsonString(json, key) }.takeIf { it.isNotBlank() }
                                }?.removePrefix("sessionid=")?.substringBefore(';')?.trim()
                                    ?.removePrefix("\"")?.removeSuffix("\"")
                            if (finalSid.isNullOrBlank()) throw YktException("已扫码确认，但服务端未下发会话，请刷新二维码重试")
                            return@withContext verifyNewSession(region, finalSid, fallback)
                        }
                        val msg = message(json)
                        if (msg.contains("过期") || msg.contains("失效") || msg.contains("expire", ignoreCase = true)) {
                            throw YktException("二维码已过期，请刷新二维码")
                        }
                        if (msg.contains("取消") || msg.contains("cancel", ignoreCase = true)) {
                            throw YktException("已在手机端取消登录，请重新扫码")
                        }
                        // 未确认/等待确认等非终态：保持长轮询。
                        null
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: YktException) {
                    throw e
                } catch (e: java.net.SocketTimeoutException) {
                    null
                } catch (e: java.io.InterruptedIOException) {
                    coroutineContext.ensureActive()
                    null
                } catch (e: Exception) {
                    coroutineContext.ensureActive()
                    Log.w("YuketangApi", "app-web-login 轮询异常，稍后重试：${e.javaClass.simpleName}: ${e.message}")
                    throw YktTransientException("登录网络异常，正在重试…", e)
                } finally {
                    cancelHandle?.dispose()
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

    private suspend fun call(
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: JSONObject? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = (region.base + path).toHttpUrlOrNullWithQuery(query) ?: throw YktException("地址无效")
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("Cookie", "sessionid=$sessionId")
            .header("User-Agent", UA)
            .header("xtbz", "ykt")
            .header("Referer", region.base + "/")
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

    suspend fun data(path: String, query: Map<String, String?> = emptyMap(), body: JSONObject? = null): JSONObject {
        val p = call(path, query, body)
        return p.optJSONObject("data") ?: throw YktException("响应缺少 data")
    }

    // ---------- 课程 ----------
    suspend fun courses(): List<YktCourse> {
        val data = data("/v2/api/web/courses/list", mapOf("identity" to "2"))
        val list = data.optJSONArray("list") ?: JSONArray()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val course = item.optJSONObject("course") ?: JSONObject()
            YktCourse(
                classroomId = item.opt("classroom_id")?.toString().orEmpty(),
                courseId = course.opt("id")?.toString().orEmpty(),
                name = course.optString("name").ifBlank { item.optString("name") },
                className = item.optString("name"),
                teacher = item.optJSONObject("teacher")?.optString("name").orEmpty(),
                term = item.optInt("term"),
            )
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
        val data = data(
            "/api/v3/lesson-summary/student/presentation",
            mapOf("presentation_id" to presentationId, "lesson_id" to lessonId),
        )
        val arr = data.optJSONArray("slides") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            YktSlide(
                index = s.optInt("index", i + 1).let { if (it <= 0) i + 1 else it },
                cover = s.optString("cover"),
                hasProblem = !s.isNull("problem"),
            )
        }.sortedBy { it.index }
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
