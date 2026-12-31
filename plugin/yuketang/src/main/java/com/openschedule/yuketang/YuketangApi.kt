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
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 华中高校统一走长江雨课堂，其他分区不再展示。 */
enum class YktRegion(val host: String, val label: String) {
    CHANGJIANG("changjiang.yuketang.cn", "长江雨课堂");

    val base: String get() = "https://$host"
}

class YktException(message: String, val needLogin: Boolean = false) : Exception(message)

data class YktUser(val userId: String, val name: String)

/**
 * 微信开放平台扫码登录票据。
 * token = "uid|state"：uid 是微信 qrconnect 二维码标识（轮询用），state 是回调校验串；
 * image 是微信返回的二维码图片字节（JPEG），直接展示/保存，不再本地重画。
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
data class YktAnnouncement(val title: String, val content: String, val time: String)
data class YktTopic(val title: String, val content: String, val author: String, val replies: Int, val time: String)

/** 本机保存的雨课堂会话（只存 sessionid 与账号显示信息，存 App 私有目录）。 */
class YktSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("yuketang_session", Context.MODE_PRIVATE)

    var region: YktRegion
        get() = YktRegion.entries.firstOrNull { it.name == prefs.getString("region", null) } ?: YktRegion.CHANGJIANG
        set(value) = prefs.edit().putString("region", value.name).apply()

    val sessionId: String get() = prefs.getString("sessionid", "").orEmpty()
    val userName: String get() = prefs.getString("name", "").orEmpty()
    val userId: String get() = prefs.getString("uid", "").orEmpty()
    val loggedIn: Boolean get() = sessionId.isNotEmpty()

    fun save(region: YktRegion, sessionId: String, name: String, userId: String) {
        // 用 commit 同步落盘：从微信回来后系统随时可能回收进程，apply 的异步入盘会丢掉刚拿到的登录态。
        prefs.edit().putString("region", region.name).putString("sessionid", sessionId)
            .putString("name", name).putString("uid", userId)
            .putBoolean("login_unseen", true).commit()
    }

    fun clear() = prefs.edit().remove("sessionid").remove("name").remove("uid")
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

class YktClient(val region: YktRegion, private val sessionId: String) {
    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val ANDROID_UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()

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

        /**
         * 扫码确认后服务端只返回 UserID/Auth（不再直接下发 sessionid），
         * 必须再 POST /pc/web_login 用这两个凭据换 sessionid Cookie；这是网页版官方登录的第二步。
         */
        private fun exchangeWebLogin(region: YktRegion, userId: String, auth: String, name: String): Pair<String, YktUser> {
            // 官方网页版用 jQuery.ajax 的 data 提交表单（application/x-www-form-urlencoded），不是 JSON；
            // 发 JSON 时服务端不会下发 sessionid，表现为扫码确认后一直等不到登录。
            val form = FormBody.Builder()
                .add("UserID", userId)
                .add("Auth", auth)
                .build()
            val req = Request.Builder().url(region.base + "/pc/web_login")
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("User-Agent", UA)
                .header("Origin", region.base)
                .header("Referer", region.base + "/web")
                .header("X-Requested-With", "XMLHttpRequest")
                .post(form)
                .build()
            try {
                // 跟随重定向：真实 Set-Cookie 可能挂在 302 或最终 200 上，sessionIdFromCookies 会遍历整条 priorResponse 链。
                http.newCall(req).execute().use { res ->
                    val sid = sessionIdFromCookies(res)
                    val text = runCatching { res.body.string() }.getOrNull().orEmpty()
                    val json = runCatching { JSONObject(text) }.getOrNull()
                    if (!sid.isNullOrEmpty()) return sid to YktUser(userId = userId, name = name)
                    val bodySid = listOf("sessionid", "sessionId", "session_id")
                        .map { key -> json?.optJSONObject("data")?.optString(key).orEmpty().ifBlank { json?.optString(key).orEmpty() } }
                        .firstOrNull { it.isNotBlank() }
                    if (bodySid != null) {
                        return bodySid.removePrefix("sessionid=").substringBefore(';').trim().removePrefix("\"").removeSuffix("\"") to
                            YktUser(userId = userId, name = name)
                    }
                    val msg = json?.optString("msg").orEmpty().ifBlank { json?.optString("message").orEmpty() }
                    Log.w(
                        "YuketangApi",
                        "web_login http=${res.code} redirected=${res.priorResponse != null} setCookie=${res.headers.values("Set-Cookie").joinToString()} body=${text.take(200)}",
                    )
                    val detail = msg.ifBlank {
                        when {
                            res.code != 200 -> "已确认登录，但换取雨课堂会话失败"
                            json?.optBoolean("success") == true -> "已确认登录，服务端已确认但未下发会话 Cookie"
                            else -> "已确认登录，但未取回雨课堂会话 Cookie"
                        }
                    }
                    throw YktException("$detail（HTTP ${res.code}）")
                }
            } catch (e: YktException) {
                throw e
            } catch (e: Exception) {
                // 已拿到 UserID/Auth 说明扫码确认已经成功，这一步失败必须明确报错，不能被当作长轮询超时吞掉重试。
                throw YktException("已扫码确认，但换取雨课堂会话失败：${e.message ?: "网络异常"}")
            }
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

        private fun cookieFromSetCookie(res: Response, name: String): String? {
            for (c in res.headers.values("Set-Cookie")) {
                val first = c.substringBefore(';')
                val idx = first.indexOf('=')
                if (idx <= 0) continue
                if (first.substring(0, idx).trim().equals(name, ignoreCase = true)) {
                    val v = first.substring(idx + 1).trim().removePrefix("\"").removeSuffix("\"")
                    if (v.isNotEmpty()) return v
                }
            }
            return null
        }

        /**
         * 申请扫码登录二维码：走官方微信开放平台 qrconnect 流程（旧 app-web-pre-info 的 qrContent 已 404 失效）。
         * ① GET /v/course_meta/user_info 取 csrftoken；
         * ② POST /api/v3/user/login/wechat-auth-param 取 appId/state/redirectUri；
         * ③ GET open.weixin.qq.com/connect/qrconnect 取页面里的二维码 uid；
         * ④ GET open.weixin.qq.com/connect/qrcode/{uid} 拿到二维码图片。
         */
        suspend fun requestQr(region: YktRegion): YktQrTicket = withContext(Dispatchers.IO) {
            val csrf = http.newCall(
                Request.Builder().url(region.base + "/v/course_meta/user_info")
                    .header("Accept", "application/json, text/plain, */*")
                    .header("User-Agent", UA)
                    .header("xtbz", "ykt")
                    .header("Referer", region.base + "/web")
                    .build(),
            ).execute().use { res ->
                if (!res.isSuccessful) throw YktException("获取登录配置失败：HTTP ${res.code}")
                cookieFromSetCookie(res, "csrftoken") ?: throw YktException("获取登录配置失败：缺少 csrftoken")
            }
            val paramText = http.newCall(
                Request.Builder().url(region.base + "/api/v3/user/login/wechat-auth-param")
                    .header("Accept", "application/json, text/plain, */*")
                    .header("User-Agent", UA)
                    .header("xtbz", "ykt")
                    .header("X-CSRFToken", csrf)
                    .header("Referer", region.base + "/web")
                    .post(ByteArray(0).toRequestBody(null))
                    .build(),
            ).execute().use { res ->
                val text = res.body.string()
                if (!res.isSuccessful) throw YktException("获取微信登录配置失败：HTTP ${res.code}")
                text
            }
            val paramBody = runCatching { JSONObject(paramText) }.getOrElse { throw YktException("微信登录配置响应格式异常") }
            if (!statusOk(paramBody)) throw YktException(message(paramBody).ifBlank { "获取微信登录配置被拒绝" })
            val data = paramBody.optJSONObject("data") ?: throw YktException("微信登录配置缺少 data")
            val appId = data.optString("appId")
            val state = data.optString("state")
            val redirectUri = data.optString("redirectUri")
            if (appId.isBlank() || state.isBlank() || redirectUri.isBlank()) throw YktException("微信登录配置字段缺失")
            val qrconnect = ("https://open.weixin.qq.com/connect/qrconnect").toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("appid", appId)
                .addQueryParameter("scope", "snsapi_login")
                .addQueryParameter("redirect_uri", redirectUri)
                .addQueryParameter("state", state)
                .addQueryParameter("login_type", "jssdk")
                .addQueryParameter("self_redirect", "true")
                .addQueryParameter("styletype", "")
                .addQueryParameter("sizetype", "")
                .addQueryParameter("bgcolor", "")
                .addQueryParameter("rst", "")
                .addQueryParameter("ts", "")
                .addQueryParameter("stylelite", "1")
                .build()
            val html = http.newCall(
                Request.Builder().url(qrconnect)
                    .header("User-Agent", UA)
                    .header("Accept", "text/html,application/xhtml+xml,*/*")
                    .build(),
            ).execute().use { res ->
                if (!res.isSuccessful) throw YktException("获取微信扫码页失败：HTTP ${res.code}")
                res.body.string()
            }
            val uid = Regex("/connect/qrcode/([A-Za-z0-9]+)").find(html)?.groupValues?.getOrNull(1)
                ?: throw YktException("微信扫码页未返回二维码")
            val image = http.newCall(
                Request.Builder().url("https://open.weixin.qq.com/connect/qrcode/$uid")
                    .header("User-Agent", UA)
                    .build(),
            ).execute().use { res ->
                val type = res.header("Content-Type").orEmpty()
                if (!res.isSuccessful || !type.startsWith("image")) throw YktException("下载微信二维码失败：HTTP ${res.code}")
                res.body.bytes()
            }
            if (image.isEmpty()) throw YktException("微信二维码图片为空")
            Log.w("YuketangApi", "wx qrconnect 二维码已生成 uidLen=${uid.length} bytes=${image.size}")
            YktQrTicket(token = "$uid|$state", image = image)
        }

        /**
         * 微信扫码回调换雨课堂 sessionid。
         * GET /api/v3/user/login/wechat-web-callback?path=...&code=<wxcode>&state=<state>，期望 302 且 Set-Cookie 带 sessionid。
         */
        private fun exchangeWechatCallback(region: YktRegion, state: String, wxCode: String): Pair<String, YktUser> {
            val url = (region.base + "/api/v3/user/login/wechat-web-callback").toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("path", "/authorize/wx-qrlogin?success=1")
                .addQueryParameter("code", wxCode)
                .addQueryParameter("state", state)
                .build()
            val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
            val req = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .header("Referer", region.base + "/authorize/wx-qrlogin")
                .build()
            client.newCall(req).execute().use { res ->
                val sid = sessionIdFromCookies(res)
                val text = runCatching { res.body.string() }.getOrNull().orEmpty()
                Log.w(
                    "YuketangApi",
                    "wechat-web-callback http=${res.code} location=${res.header("Location")} setCookie=${res.headers.values("Set-Cookie").joinToString()} body=${text.take(200)}",
                )
                if (!sid.isNullOrEmpty()) return sid to YktUser(userId = "", name = "")
                if (res.code == 302 || res.code == 303) {
                    throw YktException("已确认微信授权，但雨课堂未下发会话，请刷新二维码重试")
                }
                if (res.code == 200) throw YktException("微信授权已失效，请点击刷新二维码重试")
                throw YktException("换取雨课堂会话失败（HTTP ${res.code}）")
            }
        }

        /**
         * 长轮询微信扫码状态：GET https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid={uid}，单条连接约挂 30 秒。
         * 返回 wx_errcode=405 + wx_code 表示已确认 → 回调换 sessionid；
         * 404 已扫码待确认、408 超时/未扫码返回 null 继续轮询；402 二维码过期、403 已取消直接报错。
         */
        suspend fun pollLogin(region: YktRegion, token: String, timeoutMs: Long = 30_000L): Pair<String, YktUser>? =
            withContext(Dispatchers.IO) {
                val parts = token.split('|', limit = 2)
                val uid = parts[0]
                val state = parts.getOrElse(1) { "" }
                if (uid.isBlank() || state.isBlank()) throw YktException("二维码凭据无效，请刷新二维码")
                val waitMs = timeoutMs.coerceIn(5_000L, 35_000L)
                val client = http.newBuilder()
                    .readTimeout(waitMs + 5_000, TimeUnit.MILLISECONDS)
                    .callTimeout(waitMs + 10_000, TimeUnit.MILLISECONDS)
                    .build()
                val req = Request.Builder().url("https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid=$uid")
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .build()
                val call = client.newCall(req)
                // 取消协程（换码/手动刷新）时立刻掐掉底层 socket，避免旧连接继续挂着并把一次性确认结果抢走。
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
                try {
                    call.execute().use { res ->
                        val text = res.body.string()
                        val errcode = Regex("wx_errcode=(\\d+)").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        val wxCode = Regex("wx_code='([^']*)'").find(text)?.groupValues?.getOrNull(1).orEmpty()
                        Log.w("YuketangApi", "wx qrconnect 轮询 http=${res.code} errcode=$errcode hasCode=${wxCode.isNotEmpty()}")
                        if (res.code != 200) return@withContext null
                        when (errcode) {
                            405 -> {
                                if (wxCode.isBlank()) throw YktException("微信授权码为空，请刷新二维码重试")
                                val (sid, user) = exchangeWechatCallback(region, state, wxCode)
                                return@withContext verifyNewSession(region, sid, user)
                            }
                            402 -> throw YktException("二维码已过期，请重新获取")
                            403 -> throw YktException("已在微信取消授权，请重新扫码")
                            404 -> null // 已扫码，等待手机端确认
                            else -> null // 408 长轮询超时 / 未扫码
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: YktException) {
                    throw e
                } catch (e: java.net.SocketTimeoutException) {
                    null
                } catch (e: java.io.InterruptedIOException) {
                    null
                } catch (e: Exception) {
                    Log.w("YuketangApi", "wx qrconnect 轮询异常，按超时重试：${e.javaClass.simpleName}: ${e.message}")
                    null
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
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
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
