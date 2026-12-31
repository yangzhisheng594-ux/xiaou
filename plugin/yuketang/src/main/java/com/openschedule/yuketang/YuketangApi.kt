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
data class YktQrTicket(val qrContent: String, val token: String)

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
    private val prefs = context.applicationContext.getSharedPreferences("yuketang_session", Context.MODE_PRIVATE)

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
        .remove("pending_token").remove("pending_region").remove("pending_qr").remove("pending_at")
        .remove("login_unseen").commit()

    /** 后台轮询完成登录后留给前台的一次性提示：回到 App 时自动打开雨课堂展示结果。 */
    fun hasUnseenLogin(): Boolean = prefs.getBoolean("login_unseen", false)

    fun clearUnseenLogin() = prefs.edit().remove("login_unseen").apply()

    /** 扫码登录 pending 的 token 和二维码内容：切去微信授权时 App 被回收，回来还能接着轮询并继续显示原二维码。 */
    fun savePending(region: YktRegion, token: String, qrContent: String) =
        prefs.edit().putString("pending_region", region.name).putString("pending_token", token)
            .putString("pending_qr", qrContent)
            .putLong("pending_at", System.currentTimeMillis()).commit()

    fun pendingQr(): String = prefs.getString("pending_qr", "").orEmpty()

    fun pendingLogin(): Pair<YktRegion, String>? {
        val token = prefs.getString("pending_token", "").orEmpty()
        val at = prefs.getLong("pending_at", 0L)
        val now = System.currentTimeMillis()
        if (token.isBlank() || at <= 0L || now < at || now - at > 290_000L) return null
        val r = runCatching { YktRegion.valueOf(prefs.getString("pending_region", "")!!) }.getOrNull() ?: return null
        return r to token
    }

    fun clearPending() = prefs.edit().remove("pending_token").remove("pending_region").remove("pending_qr").remove("pending_at").commit()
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

        /** 申请扫码登录二维码：GET /api/v3/user/login/app-web-pre-info。 */
        suspend fun requestQr(region: YktRegion): YktQrTicket = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(region.base + "/api/v3/user/login/app-web-pre-info")
                .header("Accept", "application/json,text/plain,*/*")
                .header("User-Agent", UA)
                .header("Referer", region.base + "/web")
                .build()
            http.newCall(req).execute().use { res ->
                val text = res.body.string()
                if (!res.isSuccessful) throw YktException("获取二维码失败：HTTP ${res.code}")
                val body = runCatching { JSONObject(text) }.getOrElse { throw YktException("二维码响应格式异常") }
                if (!statusOk(body)) throw YktException(message(body).ifBlank { "获取二维码被拒绝" })
                val data = body.optJSONObject("data") ?: throw YktException("二维码响应缺少 data")
                val qr = data.optString("qrContent")
                val token = data.optString("token")
                if (qr.isBlank() || token.isBlank()) throw YktException("二维码字段缺失")
                YktQrTicket(qr, token)
            }
        }

        /**
         * 长轮询等待扫码：POST /api/v3/user/login/app-web-login {token}。
         * 对齐官方网页版：一条连接最长挂 180 秒（timeout=180000），扫码确认后返回 {code:0,data:{UserID,Auth}}，
         * 再用表单 POST /pc/web_login 换 sessionid，并立刻用 /api/v3/user/basic-info 校验会话可用。
         * 纯网络超时/断连返回 null（外层用同一 token 重连）；已拿到确认但换会话失败会抛 YktException，不能吞。
         */
        suspend fun pollLogin(region: YktRegion, token: String, timeoutMs: Long = 180_000L): Pair<String, YktUser>? =
            withContext(Dispatchers.IO) {
                val waitMs = timeoutMs.coerceIn(5_000L, 180_000L)
                val client = http.newBuilder()
                    .readTimeout(waitMs + 10_000, TimeUnit.MILLISECONDS)
                    .callTimeout(waitMs + 15_000, TimeUnit.MILLISECONDS)
                    .build()
                val req = Request.Builder().url(region.base + "/api/v3/user/login/app-web-login")
                    .header("Accept", "application/json,text/plain,*/*")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", UA)
                    .header("Referer", region.base + "/web")
                    .post(JSONObject().put("token", token).toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val call = client.newCall(req)
                // 取消协程（换码/手动刷新）时立刻掐掉底层 socket，避免旧连接继续挂着并把一次性确认结果抢走。
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
                try {
                    call.execute().use { res ->
                        val sidFromCookie = sessionIdFromCookies(res)
                        val text = res.body.string()
                        val body = if (text.isBlank()) null else runCatching { JSONObject(text) }.getOrNull()
                        val data = body?.optJSONObject("data")
                        val userId = jsonString(data, "UserID", "user_id", "userId")
                        val auth = jsonString(data, "Auth", "auth")
                        val name = jsonString(data, "Name", "name", "nickname")
                        val user = YktUser(userId = userId, name = name)
                        val codeVal = body?.opt("code")
                        val codeZero = codeVal == 0 || codeVal == "0"
                        val noCode = body == null || !body.has("code") || body.isNull("code")
                        // 少数区域/旧接口会直接带 sessionid Cookie
                        if (!sidFromCookie.isNullOrEmpty() && (noCode || codeZero)) {
                            return@withContext verifyNewSession(region, sidFromCookie, user)
                        }
                        if (body != null && (codeZero || statusOk(body))) {
                            // 官方网页版流程：先拿 UserID + Auth，再表单 POST /pc/web_login 换 sessionid
                            if (userId.isNotEmpty() && auth.isNotEmpty()) {
                                val exchanged = exchangeWebLogin(region, userId, auth, name)
                                return@withContext verifyNewSession(region, exchanged.first, exchanged.second)
                            }
                            val fromBody = listOf("sessionid", "sessionId", "session_id", "cookie")
                                .map { data?.optString(it).orEmpty().trim() }
                                .firstOrNull { it.isNotBlank() }
                            if (fromBody != null) {
                                val sid = fromBody.removePrefix("sessionid=").substringBefore(';').trim()
                                return@withContext verifyNewSession(region, sid, user)
                            }
                            throw YktException("已确认登录，但服务端未返回登录凭据，请刷新二维码重试")
                        }
                        // 服务端明确返回业务错误（如 50400 二维码已过期 / 50000 需额外验证）
                        if (body != null && !noCode) {
                            val hint = when {
                                codeVal == 50400 || codeVal == "50400" -> "二维码已过期，请刷新后重试"
                                codeVal == 50000 || codeVal == "50000" || codeVal == 50080 || codeVal == "50080" -> "雨课堂要求额外验证，请改用账号密码登录"
                                codeVal == 50201 || codeVal == "50201" || codeVal == 50202 || codeVal == "50202" -> "雨课堂要求额外验证或绑定，请改用账号密码登录"
                                else -> message(body).ifBlank { "二维码已过期，请刷新后重试" }
                            }
                            throw YktException(hint)
                        }
                        null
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
                    // 长轮询超时/网络抖动当作本轮超时，由外层继续下一轮；非超时类异常先落日志便于真机对号。
                    Log.w("YuketangApi", "app-web-login 轮询异常，按超时重试：${e.javaClass.simpleName}: ${e.message}")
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
