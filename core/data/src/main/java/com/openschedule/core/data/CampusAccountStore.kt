package com.openschedule.core.data

import android.content.Context
import android.util.Base64
import android.util.Log
import com.openschedule.core.model.Course
import com.openschedule.core.model.Timetable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.time.DayOfWeek
import java.time.LocalDate
import java.security.spec.X509EncodedKeySpec
import java.util.Base64 as JdkBase64
import javax.crypto.Cipher

data class CampusAccount(
    val username: String = "",
    val password: String = "",
    val portalToken: String = "",
    val jwxtToken: String = "",
    val displayName: String = "",
    val casTgc: String = "",
    val casIdToken: String = "",
    val phone: String = "",
) {
    val isConfigured: Boolean
        get() = username.isNotBlank() && (password.isNotBlank() || casTgc.isNotBlank() || portalToken.isNotBlank())
    val isAuthorized: Boolean
        get() = portalToken.isNotBlank() || casTgc.isNotBlank()
    val isSmsLoginOnly: Boolean
        get() = casTgc.isNotBlank() && password.isBlank()
}

data class CasTicketIdentity(
    val username: String,
    val displayName: String,
    val idToken: String,
)

sealed interface CampusLoginResult {
    data class Success(val displayName: String) : CampusLoginResult
    data class MfaRequired(val sessionId: String, val phone: String) : CampusLoginResult
    data class Error(val message: String) : CampusLoginResult
}

/** 从一条 Set-Cookie 里解析过期时间戳（毫秒）：Max-Age 优先，其次 Expires；解析不到返回 null（不猜默认有效期）。 */
internal fun parseCookieExpiresAt(setCookie: String, nowMs: Long): Long? {
    val maxAge = Regex("(?i)(?:^|;)\\s*Max-Age\\s*=\\s*(-?\\d+)").find(setCookie)?.groupValues?.getOrNull(1)?.toLongOrNull()
    if (maxAge != null) return if (maxAge <= 0) nowMs - 1 else nowMs + maxAge * 1000L
    val expires = Regex("(?i)(?:^|;)\\s*Expires\\s*=\\s*([^;]+)").find(setCookie)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (expires.isBlank()) return null
    val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
    return runCatching { fmt.parse(expires)?.time }.getOrNull()
}

/** TGC 本地过期判断：0 表示未知有效期（保守视为未过期，交给服务器判定）。 */
internal fun isTgcExpired(expiresAtMs: Long, nowMs: Long): Boolean = expiresAtMs > 0 && nowMs >= expiresAtMs

@kotlinx.serialization.Serializable
data class LionScoreItem(
    val name: String,
    val credit: Double,
    val score: Double?,
    val rawScore: String,
    val term: String,
)

/**
 * 统一校园账号存储：在「设置」中登录一次后，所有原生插件通过 `campus.*` 键自动共享，无需重复登录。
 */
class CampusAccountStore(context: Context) {

    private val prefs = securePreferences(context, PREFS_NAME + "_secure")

    private val _account = MutableStateFlow(readFromPrefs())
    val account: StateFlow<CampusAccount> = _account.asStateFlow()

    val current: CampusAccount get() = _account.value

    private val _scores = MutableStateFlow(runCatching {
        Json.decodeFromString<ScoreSnapshot>(prefs.getString("schoolScores", null) ?: "{}")
    }.getOrDefault(ScoreSnapshot()))
    val scores = _scores.asStateFlow()
    private val scoreLock = kotlinx.coroutines.sync.Mutex()
    private val autoImportLock = Mutex()
    private val casTgcLock = Mutex()

    /** casRequest 最近一次收到 TGC Set-Cookie 时解析出的过期时间（0=未给出有效期属性）。 */
    @Volatile
    private var lastTgcExpiresAt: Long = 0L

    private fun tgcExpiresAt(): Long = prefs.getLong(K_CAS_TGC_EXPIRES, 0L)

    @Synchronized
    private fun updateScores(transform: (ScoreSnapshot) -> ScoreSnapshot) {
        val next = transform(_scores.value)
        if (next == _scores.value) return
        prefs.edit().putString("schoolScores", Json.encodeToString(next)).apply()
        _scores.value = next
    }

    fun enableScoreChecks(enabled: Boolean) = updateScores { it.copy(enabled = enabled) }
    fun markScoresRead() = updateScores { it.copy(unread = false) }

    private fun readFromPrefs(): CampusAccount = CampusAccount(
        username = prefs.getString(K_USERNAME, "").orEmpty(),
        password = prefs.getString(K_PASSWORD, "").orEmpty(),
        portalToken = prefs.getString(K_PORTAL_TOKEN, "").orEmpty(),
        jwxtToken = prefs.getString(K_JWXT_TOKEN, "").orEmpty(),
        displayName = prefs.getString(K_DISPLAY_NAME, "").orEmpty(),
        casTgc = prefs.getString(K_CAS_TGC, "").orEmpty(),
        casIdToken = prefs.getString(K_CAS_ID_TOKEN, "").orEmpty(),
        phone = prefs.getString(K_PHONE, "").orEmpty(),
    )

    @Synchronized
    fun save(
        username: String,
        password: String,
        portalToken: String? = null,
        jwxtToken: String? = null,
        displayName: String? = null,
        casTgc: String? = null,
        casIdToken: String? = null,
        phone: String? = null,
    ) {
        val newUsername = username.trim()
        val sameUser = newUsername == current.username
        val fallback = current.takeIf { sameUser }
        val next = CampusAccount(
            username = newUsername,
            password = password,
            portalToken = portalToken ?: fallback?.portalToken.orEmpty(),
            jwxtToken = jwxtToken ?: fallback?.jwxtToken.orEmpty(),
            displayName = (displayName ?: fallback?.displayName.orEmpty()).trim(),
            casTgc = (casTgc ?: fallback?.casTgc.orEmpty()).trim(),
            casIdToken = (casIdToken ?: fallback?.casIdToken.orEmpty()).trim(),
            phone = (phone ?: fallback?.phone.orEmpty()).trim(),
        )
        val switched = !sameUser
        val editor = prefs.edit()
            .putString(K_USERNAME, next.username)
            .putString(K_PASSWORD, next.password)
            .putString(K_PORTAL_TOKEN, next.portalToken)
            .putString(K_JWXT_TOKEN, next.jwxtToken)
            .putString(K_DISPLAY_NAME, next.displayName)
            .putString(K_CAS_TGC, next.casTgc)
            .putString(K_CAS_ID_TOKEN, next.casIdToken)
            .putString(K_PHONE, next.phone)
        if (switched) {
            editor.remove("schoolScores").remove(K_EXAMS_JSON)
            _scores.value = ScoreSnapshot()
        }
        // TGC 过期时间跟着 TGC 走：换了新 TGC 记下这次 Set-Cookie 给的过期时间；清空 TGC 时一并清掉。
        if (next.casTgc.isBlank()) {
            editor.remove(K_CAS_TGC_EXPIRES)
        } else if (next.casTgc != fallback?.casTgc) {
            editor.putLong(K_CAS_TGC_EXPIRES, lastTgcExpiresAt)
        }
        editor.apply()
        _account.value = next
    }

    @Synchronized
    fun clear() {
        pendingCasSms = null
        prefs.edit().clear().apply()
        _scores.value = ScoreSnapshot()
        _account.value = CampusAccount()
    }

    fun getSharedKey(key: String): String? = when (key) {
        KEY_USERNAME -> current.username
        KEY_PASSWORD -> current.password
        KEY_PORTAL_TOKEN -> current.portalToken
        KEY_JWXT_TOKEN -> current.jwxtToken
        KEY_DISPLAY_NAME -> current.displayName
        KEY_CAS_TGC -> current.casTgc
        KEY_CAS_ID_TOKEN -> current.casIdToken
        KEY_PHONE -> current.phone
        KEY_EXAMS_JSON -> prefs.getString(K_EXAMS_JSON, "").orEmpty()
        else -> null
    }

    fun putSharedKey(key: String, value: String): Boolean {
        if (key == KEY_EXAMS_JSON) {
            prefs.edit().putString(K_EXAMS_JSON, value).apply()
            return true
        }
        val cur = current
        val next = when (key) {
            KEY_USERNAME -> cur.copy(username = value.trim())
            KEY_PASSWORD -> cur.copy(password = value)
            KEY_PORTAL_TOKEN -> cur.copy(portalToken = value)
            KEY_JWXT_TOKEN -> cur.copy(jwxtToken = value)
            KEY_DISPLAY_NAME -> cur.copy(displayName = value.trim())
            KEY_CAS_TGC -> cur.copy(casTgc = value.trim())
            KEY_CAS_ID_TOKEN -> cur.copy(casIdToken = value.trim())
            KEY_PHONE -> cur.copy(phone = value.trim())
            else -> return false
        }
        save(
            username = next.username,
            password = next.password,
            portalToken = next.portalToken,
            jwxtToken = next.jwxtToken,
            displayName = next.displayName,
            casTgc = next.casTgc,
            casIdToken = next.casIdToken,
            phone = next.phone,
        )
        return true
    }

    fun removeSharedKey(key: String): Boolean = when (key) {
        KEY_EXAMS_JSON -> {
            prefs.edit().remove(K_EXAMS_JSON).apply()
            true
        }
        KEY_USERNAME, KEY_PASSWORD, KEY_PORTAL_TOKEN, KEY_JWXT_TOKEN, KEY_DISPLAY_NAME,
        KEY_CAS_TGC, KEY_CAS_ID_TOKEN, KEY_PHONE -> {
            putSharedKey(key, "")
            true
        }
        else -> false
    }

    private class CasSmsSession(
        val phone: String,
        val cookiesByHost: MutableMap<String, MutableMap<String, String>> = linkedMapOf(),
        var execution: String = "",
    )

    @Volatile
    private var pendingCasSms: CasSmsSession? = null

    /**
     * 华农统一身份认证（CAS）手机验证码登录 — 步骤 1：发送动态短信验证码。
     * 先访问 `/cas/login` 建立会话并抓取 `execution`，再调用 `/cas/passwordlessTokenSend`。
     */
    suspend fun sendCasSmsCode(phone: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mobile = phone.filter(Char::isDigit)
            if (!MOBILE_REGEX.matches(mobile)) {
                error("请输入 11 位有效手机号")
            }
            val session = CasSmsSession(phone = mobile)
            val (_, loginHtml) = casRequest(
                method = "GET",
                url = CAS_PORTAL_LOGIN_URL,
                cookiesByHost = session.cookiesByHost,
            )
            val exec = extractCasExecution(loginHtml)
                ?: error("未能连接统一身份认证，请检查校园网或网络连接")
            session.execution = exec

            val (_, sendBody) = casRequest(
                method = "POST",
                url = CAS_SEND_SMS_URL,
                cookiesByHost = session.cookiesByHost,
                formBody = "username=${URLEncoder.encode(mobile, "UTF-8")}",
            )
            val obj = runCatching { JSONObject(sendBody) }.getOrNull()
                ?: error("发送验证码失败，请稍后重试")
            val dataObj = obj.optJSONObject("data")
            val errMsg = dataObj?.optString("error").orEmpty().trim()
                .ifBlank { obj?.optString("error").orEmpty().trim() }
            if (errMsg.isNotBlank()) {
                error(errMsg)
            }
            val okMsg = dataObj?.optString("success").orEmpty().trim()
                .ifBlank { "验证码已发送，请查收短信" }
            pendingCasSms = session
            okMsg
        }
    }

    /**
     * 华农统一身份认证（CAS）手机验证码登录 — 步骤 2：提交手机号与动态码（#fm2 / currentMenu=2）。
     * 登录成功后自动从门户票据 JWT 解出真实学号、姓名与学院，并保存 CAS TGC 会话供全插件免密使用。
     */
    suspend fun loginWithCasSms(phone: String, smsCode: String): CampusLoginResult =
        withContext(Dispatchers.IO) {
            lastTgcExpiresAt = 0L
            val mobile = phone.filter(Char::isDigit)
            val code = smsCode.trim()
            if (!MOBILE_REGEX.matches(mobile)) {
                return@withContext CampusLoginResult.Error("请输入 11 位有效手机号")
            }
            if (code.isBlank()) {
                return@withContext CampusLoginResult.Error("请输入短信验证码")
            }
            try {
                val session = pendingCasSms?.takeIf { it.phone == mobile && it.execution.isNotBlank() }
                    ?: CasSmsSession(phone = mobile).also { fresh ->
                        val (_, html) = casRequest("GET", CAS_PORTAL_LOGIN_URL, fresh.cookiesByHost)
                        fresh.execution = extractCasExecution(html)
                            ?: return@withContext CampusLoginResult.Error("未能获取认证参数，请重试")
                    }

                val form = listOf(
                    "username" to mobile,
                    "password" to code,
                    "currentMenu" to "2",
                    "failN" to "-1",
                    "execution" to session.execution,
                    "_eventId" to "submitPasswordlessToken",
                    "geolocation" to "",
                    "fpVisitorId" to "",
                ).joinToString("&") { (k, v) ->
                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                }

                val (finalUrl, respHtml) = casRequest(
                    method = "POST",
                    url = CAS_PORTAL_LOGIN_URL,
                    cookiesByHost = session.cookiesByHost,
                    formBody = form,
                )

                if (finalUrl.contains("/cas/login")) {
                    // 保留最新 execution 便于直接重输验证码
                    extractCasExecution(respHtml)?.let { session.execution = it }
                    pendingCasSms = session
                    val reason = extractCasSmsError(respHtml)
                    return@withContext CampusLoginResult.Error(reason)
                }

                val tgc = session.cookiesByHost["cas-paas.hzau.edu.cn"]?.get("TGC").orEmpty()
                val ticketRaw = Regex("[?&]ticket=([^&#]+)").find(finalUrl)?.groupValues?.getOrNull(1).orEmpty()
                val ticket = if (ticketRaw.isNotBlank()) {
                    runCatching { URLDecoder.decode(ticketRaw, "UTF-8") }.getOrDefault(ticketRaw)
                } else {
                    ""
                }
                val identity = decodeCasPortalTicket(ticket)
                val studentNo = identity?.username?.takeIf { it.isNotBlank() } ?: mobile
                val displayName = identity?.displayName.orEmpty().ifBlank { studentNo }
                val idToken = identity?.idToken.orEmpty()

                if (tgc.isBlank() && idToken.isBlank()) {
                    return@withContext CampusLoginResult.Error("登录成功但未获取到认证凭据，请重试")
                }

                val sameUser = current.username == studentNo
                save(
                    username = studentNo,
                    password = if (sameUser) current.password else "",
                    portalToken = if (sameUser) current.portalToken else "",
                    jwxtToken = if (sameUser) current.jwxtToken else "",
                    displayName = displayName,
                    casTgc = tgc,
                    casIdToken = idToken,
                    phone = mobile,
                )
                pendingCasSms = null
                CampusLoginResult.Success(displayName)
            } catch (e: Exception) {
                CampusLoginResult.Error(e.message ?: "短信验证码登录失败")
            }
        }

    private fun extractCasExecution(html: String): String? =
        Regex("name=[\"']execution[\"']\\s+value=[\"']([^\"']+)[\"']").find(html)?.groupValues?.getOrNull(1)

    private fun extractCasSmsError(html: String): String {
        val err2 = Regex("id=[\"']loginError2[\"'][^>]*>([\\s\\S]*?)</div>", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        if (err2.isNotBlank()) return err2
        val jsErr = Regex("errors\\s*=\\s*\\[\\s*[\"']([^\"']+)[\"']").find(html)?.groupValues?.getOrNull(1)
            ?.trim().orEmpty()
        if (jsErr.isNotBlank()) return jsErr
        return when {
            html.contains("过期") -> "短信验证码已过期，请重新获取"
            html.contains("验证码") || html.contains("动态码") -> "短信验证码不正确或已失效"
            else -> "手机验证码登录失败，请确认手机号已绑定华农账号"
        }
    }

    /**
     * 打开内嵌网页前确保手上有 CAS TGC：有就直接复用；没有则用已保存的学号密码走一次
     * 原生 HTTP 统一认证，拿到 TGC 后缓存共享，避免教务/门户 WebView 再弹一次登录页。
     */
    suspend fun ensureCasTgc(): String = casTgcLock.withLock { ensureCasTgcLocked() }

    private suspend fun ensureCasTgcLocked(): String = withContext(Dispatchers.IO) {
        val acc = current
        if (acc.casTgc.isNotBlank() && !isTgcExpired(tgcExpiresAt(), System.currentTimeMillis())) return@withContext acc.casTgc
        // TGC 为空或已过本地记录的过期时间：有学号密码就重登换新票；没密码或重登失败时仍拿旧 TGC 交给服务器判定
        if (acc.username.isBlank() || acc.password.isBlank()) return@withContext acc.casTgc
        runCatching { loginCasByPassword(acc.username.trim(), acc.password) }
            .onSuccess { putSharedKey(KEY_CAS_TGC, it) }
            .onFailure { Log.w("CampusAccountStore", "CAS TGC 获取失败", it) }
            .getOrDefault(acc.casTgc)
    }

    /**
     * 给系统浏览器生成 CAS 免密登录地址（评教等 CAS 站点）：
     * 用本机 TGC 访问统一认证入口，拿带 ST 票据的 302 目标地址交给浏览器，打开即登录态，不再手填学号密码。
     * TGC 失效时用已保存学号密码重登一次；未绑定账号或失败返回 null，调用方回退为直接打开原地址。
     */
    suspend fun casSsoUrl(targetUrl: String): String? = casTgcLock.withLock {
        withContext(Dispatchers.IO) {
            var tgc = ensureCasTgcLocked()
            if (tgc.isBlank()) return@withContext null
            repeat(2) { round ->
                casTicketUrl(targetUrl, tgc)?.let { return@withContext it }
                if (round > 0) return@withContext null
                putSharedKey(KEY_CAS_TGC, "")
                val acc = current
                if (acc.username.isBlank() || acc.password.isBlank()) return@withContext null
                tgc = runCatching { loginCasByPassword(acc.username.trim(), acc.password) }
                    .onSuccess { putSharedKey(KEY_CAS_TGC, it) }
                    .onFailure { Log.w("CampusAccountStore", "CAS TGC 重登失败", it) }
                    .getOrDefault("")
                if (tgc.isBlank()) return@withContext null
            }
            null
        }
    }

    private fun casTicketUrl(targetUrl: String, tgc: String): String? {
        // 目标站未登录时会 302 到统一认证并带上它自己要的 service，必须原样复用否则票据校验不通过；拿不到就退回目标地址本身
        val service = runCatching {
            val (st, loc) = singleHop("GET", targetUrl, null)
            if (st !in 300..399 || loc.isNullOrBlank()) "" else {
                val raw = Regex("[?&]service=([^&#]+)").find(loc)?.groupValues?.getOrNull(1).orEmpty()
                if (raw.isBlank()) "" else URLDecoder.decode(raw, "UTF-8")
            }
        }.getOrDefault("")
        val svc = service.ifBlank { targetUrl }
        val loginUrl = "https://cas-paas.hzau.edu.cn/cas/login?service=" + URLEncoder.encode(svc, "UTF-8")
        val (st, loc) = singleHop("GET", loginUrl, "TGC=$tgc")
        if (st !in 300..399 || loc.isNullOrBlank() || !loc.contains("ticket=")) return null
        return URL(URL(loginUrl), loc).toString()
    }

    private fun singleHop(method: String, url: String, cookie: String?): Pair<Int, String?> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
        }
        return try {
            conn.responseCode to conn.getHeaderField("Location")
        } finally {
            conn.disconnect()
        }
    }

    private fun loginCasByPassword(username: String, password: String): String {
        lastTgcExpiresAt = 0L
        val cookies = linkedMapOf<String, MutableMap<String, String>>()
        val (_, loginHtml) = casRequest(
            "GET", CAS_PORTAL_LOGIN_URL, cookies,
            connectTimeoutMs = 5_000, readTimeoutMs = 5_000,
        )
        val execution = extractCasExecution(loginHtml)
            ?: error("未能获取 CAS 认证参数")
        val (_, pubPem) = casRequest(
            "GET", "https://cas-paas.hzau.edu.cn/cas/jwt/publicKey", cookies,
            connectTimeoutMs = 5_000, readTimeoutMs = 5_000,
        )
        val encPwd = encryptCasPassword(password, pubPem)
        val form = listOf(
            "username" to username,
            "password" to encPwd,
            "execution" to execution,
            "currentMenu" to "1",
            "failN" to "-1",
            "_eventId" to "submit",
        ).joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }
        val (finalUrl, _) = casRequest(
            "POST", CAS_PORTAL_LOGIN_URL, cookies, form,
            connectTimeoutMs = 5_000, readTimeoutMs = 5_000,
        )
        if (finalUrl.contains("/cas/login")) error("CAS 密码登录未通过，可能需要二次验证")
        val tgc = cookies["cas-paas.hzau.edu.cn"]?.get("TGC").orEmpty()
        if (tgc.isBlank()) error("CAS 登录未返回 TGC")
        return tgc
    }

    private fun encryptCasPassword(plain: String, pemPublicKey: String): String {
        val clean = pemPublicKey
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        val keyBytes = Base64.decode(clean, Base64.DEFAULT)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return "__RSA__" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun casRequest(
        method: String,
        url: String,
        cookiesByHost: MutableMap<String, MutableMap<String, String>>,
        formBody: String? = null,
        maxRedirects: Int = 10,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 15_000,
    ): Pair<String, String> {
        var currentUrl = url
        var currentMethod = method
        var currentBody = formBody
        repeat(maxRedirects) {
            val u = URL(currentUrl)
            val conn = (u.openConnection() as HttpURLConnection).apply {
                requestMethod = currentMethod
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0")
                val merged = linkedMapOf<String, String>()
                cookiesByHost.forEach { (h, map) ->
                    if (u.host == h || u.host.endsWith(".$h")) merged.putAll(map)
                }
                if (merged.isNotEmpty()) {
                    setRequestProperty("Cookie", merged.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
                if (currentBody != null) {
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
            }
            val status: Int
            val location: String?
            val bodyText: String
            try {
                if (currentBody != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(currentBody!!.toByteArray(StandardCharsets.UTF_8)) }
                }
                status = conn.responseCode
                val setCookies = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"]
                if (!setCookies.isNullOrEmpty()) {
                    val jar = cookiesByHost.getOrPut(u.host) { linkedMapOf() }
                    setCookies.forEach { raw ->
                        val pair = raw.substringBefore(";").trim()
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val k = pair.substring(0, eq).trim()
                            val v = pair.substring(eq + 1).trim()
                            if (v.isNotEmpty() && v != "\"\"") jar[k] = v
                            if (k == "TGC") lastTgcExpiresAt = parseCookieExpiresAt(raw, System.currentTimeMillis()) ?: 0L
                        }
                    }
                }
                location = conn.getHeaderField("Location")
                val stream = if (status in 200..399) conn.inputStream else conn.errorStream
                bodyText = stream?.use {
                    BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
                }.orEmpty()
            } finally {
                conn.disconnect()
            }
            if (status in listOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()) {
                currentUrl = URL(u, location).toString()
                if (status != 307 && status != 308) {
                    currentMethod = "GET"
                    currentBody = null
                }
            } else {
                return currentUrl to bodyText
            }
        }
        error("统一认证重定向次数过多")
    }

    /** 使用学号密码直连狮山有你统一认证登录，自动获取姓名与令牌。 */
    suspend fun loginAndVerify(username: String, password: String): CampusLoginResult =
        loginAndVerify(username, password, null)

    private suspend fun loginAndVerify(username: String, password: String, expected: CampusAccount?): CampusLoginResult =
        withContext(Dispatchers.IO) {
            val u = username.trim()
            if (u.isBlank() || password.isBlank()) {
                return@withContext CampusLoginResult.Error("请输入学号和密码")
            }
            try {
                val enc = encryptLionPassword(password)
                val resp = postJson(
                    "$LION_BASE/bind",
                    JSONObject().put("username", u).put("password", enc).put("type", 1),
                )
                handleLoginResp(u, password, resp, expected)
            } catch (e: Exception) {
                CampusLoginResult.Error(e.message ?: "网络连接失败")
            }
        }

    suspend fun sendSmsCode(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = postJson("$LION_BASE/sendCode", JSONObject().put("sessionId", sessionId))
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "发送短信验证码失败" })
            }
        }
    }

    suspend fun submitSmsCode(
        username: String,
        password: String,
        sessionId: String,
        smsCode: String,
    ): CampusLoginResult = withContext(Dispatchers.IO) {
        try {
            val resp = postJson(
                "$LION_BASE/submitCode",
                JSONObject().put("sessionId", sessionId).put("smsCode", smsCode.trim()),
            )
            handleLoginResp(username.trim(), password, resp)
        } catch (e: Exception) {
            CampusLoginResult.Error(e.message ?: "短信验证失败")
        }
    }

    private fun handleLoginResp(u: String, p: String, resp: JSONObject, expected: CampusAccount? = null): CampusLoginResult {
        val code = resp.optInt("code", -1)
        val rawData = resp.opt("data")
        val data = when (rawData) {
            is JSONObject -> rawData
            is String -> runCatching { JSONObject(rawData) }.getOrNull() ?: JSONObject()
            else -> JSONObject()
        }
        if (code == 22) {
            val sessionId = data.optString("sessionId")
            if (sessionId.isBlank()) {
                return CampusLoginResult.Error("短信验证会话缺失，请重新登录")
            }
            return CampusLoginResult.MfaRequired(
                sessionId = sessionId,
                phone = data.optString("phone"),
            )
        }
        if (code != 2) {
            return CampusLoginResult.Error(resp.optString("msg").ifBlank { "登录失败（code=$code）" })
        }
        val token = data.optString("portalToken")
        if (token.isBlank()) return CampusLoginResult.Error("登录失败：未返回令牌")

        val name = runCatching {
            val sl = postJson(
                "$LION_BASE/southlake",
                JSONObject().put("username", u).put("portalToken", token),
            )
            val d = sl.optJSONObject("data")
            listOf(d?.optString("name").orEmpty(), d?.optString("className").orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" · ")
        }.getOrDefault("")

        synchronized(this) {
            if (expected != null && (current.username != expected.username || !current.isConfigured)) {
                return CampusLoginResult.Error("账号状态已变化，请重试")
            }
            val same = u == current.username
            save(username = u, password = p, portalToken = token, jwxtToken = "", displayName = name,
                casTgc = if (same) current.casTgc else "", casIdToken = if (same) current.casIdToken else "",
                phone = if (same) current.phone else "")
        }
        return CampusLoginResult.Success(name.ifBlank { u })
    }

    /** 直接使用已登录的统一账号从智慧狮山获取全学期课程成绩。 */
    suspend fun fetchScoresFromLion(): Result<List<LionScoreItem>> = scoreLock.withLock {
        readScores(current, automatic = false)
    }

    suspend fun checkScoreUpdates() = scoreLock.withLock {
        val acc = current
        if (acc.isConfigured && (acc.portalToken.isNotBlank() || acc.password.isNotBlank()) &&
            scores.value.due(System.currentTimeMillis())
        ) {
            readScores(acc, automatic = true)
        }
    }

    private suspend fun readScores(acc: CampusAccount, automatic: Boolean): Result<List<LionScoreItem>> = withContext(Dispatchers.IO) {
        val result = requestScores(acc, automatic)
        synchronized(this@CampusAccountStore) {
            if (current.username != acc.username || !current.isConfigured) {
                return@synchronized Result.failure(IllegalStateException("账号已变化，请重新查询"))
            }
            if (!automatic || scores.value.enabled) {
                val now = System.currentTimeMillis()
                updateScores { snapshot -> result.fold(
                    onSuccess = { snapshot.refreshed(it, now) },
                    onFailure = { snapshot.failedAt(now, it.message.orEmpty()) },
                ) }
            }
            result
        }
    }

    private suspend fun requestScores(acc: CampusAccount, automatic: Boolean): Result<List<LionScoreItem>> = withContext(Dispatchers.IO) {
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            if (acc.password.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("教务直连需要学号密码授权，请在「设置」使用学号密码登录一次"),
                )
            }
            when (val res = loginAndVerify(acc.username, acc.password, acc)) {
                is CampusLoginResult.Success -> {
                    if (current.username != acc.username) return@withContext Result.failure(IllegalStateException("账号已变化"))
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("xnm", "0")
                    .put("xqm", "0")
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/score", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2 && !automatic && acc.portalToken.isNotBlank() && acc.password.isNotBlank()) {
                when (val relogin = loginAndVerify(acc.username, acc.password, acc)) {
                    is CampusLoginResult.Success -> {
                        check(current.username == acc.username) { "账号已变化" }
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "成绩接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            synchronized(this@CampusAccountStore) {
                check(current.username == acc.username && current.portalToken == token) { "账号状态已变化，请重试" }
                if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                    save(current.username, current.password, jwxtToken = newJwxt)
                }
            }
            val arr = resp.optJSONArray("data") ?: error("成绩接口未返回列表，已保留上次结果")
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("kcmc").trim()
                    if (name.isBlank()) continue
                    val credit = obj.optString("xf").trim().toDoubleOrNull()
                        ?: obj.optDouble("xf", 0.0).takeIf { !it.isNaN() }
                        ?: 0.0
                    val rawScore = if (obj.isNull("cj")) "" else obj.optString("cj").trim()
                    val numScore = rawScore.toDoubleOrNull()?.takeIf { it.isFinite() }
                    val xnm = obj.optString("xnm").trim()
                    val xqmLabel = when (obj.optString("xqm").trim()) {
                        "3" -> "1"
                        "12" -> "2"
                        "16" -> "3"
                        else -> obj.optString("xqmmc").trim()
                    }
                    val term = if (xnm.isNotBlank() && xqmLabel.isNotBlank()) "$xnm-$xqmLabel" else xnm
                    add(LionScoreItem(name = name, credit = credit, score = numScore, rawScore = rawScore, term = term))
                }
            }
        }
    }

    /** 直接使用已登录的统一账号从智慧狮山获取个人考试安排，并同步写入 shared KEY_EXAMS_JSON。 */
    suspend fun fetchExamsFromLion(): Result<String> = withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            if (acc.password.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("教务直连需要学号密码授权，请在「设置」使用学号密码登录一次"),
                )
            }
            when (val res = loginAndVerify(acc.username, acc.password, acc)) {
                is CampusLoginResult.Success -> {
                    if (current.username != acc.username) {
                        return@withContext Result.failure(IllegalStateException("账号已变化，请重新查询"))
                    }
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("xnm", "0")
                    .put("xqm", "0")
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/exam", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2 && acc.password.isNotBlank()) {
                when (val relogin = loginAndVerify(acc.username, acc.password, acc)) {
                    is CampusLoginResult.Success -> {
                        check(current.username == acc.username) { "账号已变化，请重新查询" }
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "考试接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            val arrJson = (resp.optJSONArray("data") ?: org.json.JSONArray()).toString()
            synchronized(this@CampusAccountStore) {
                check(current.username == acc.username && current.isConfigured) { "账号已变化，请重新查询" }
                if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                    save(
                        username = current.username,
                        password = current.password,
                        portalToken = token,
                        jwxtToken = newJwxt,
                        displayName = current.displayName,
                    )
                }
                prefs.edit().putString(K_EXAMS_JSON, arrJson).apply()
            }
            arrJson
        }
    }

    /** 登录成功后自动导入当前学期课表：写入课表库，已有空课表/同名课表直接替换，其它来源课表按课程去重合并。 */
    suspend fun importCurrentTimetableInto(store: TimetableStore): Result<Timetable> = autoImportLock.withLock {
        withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先登录华农统一账号"))
        }
        if (acc.portalToken.isBlank() && acc.password.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("验证码登录不含教务授权，请用「学号密码」登录一次以自动导入课表"),
            )
        }
        val (year, term) = currentAcademicTerm()
        val candidates = listOf(
            year to term,
            if (term == 1) (year - 1) to 2 else (year - 1) to 1,
        )
        var lastError: Throwable? = null
        for ((y, t) in candidates) {
            val result = fetchTimetableFromLion(y, t)
            if (result.isSuccess) {
                if (current.username != acc.username || !current.isConfigured) {
                    return@withContext Result.failure(IllegalStateException("账号已变化，请重新导入课表"))
                }
                val fetched = result.getOrThrow()
                val existing = store.active
                val next = when {
                    existing.courses.isEmpty() -> fetched
                    existing.name == fetched.name -> fetched
                    else -> existing.copy(
                        courses = (existing.courses + fetched.courses)
                            .distinctBy { courseSignature(it) },
                        semesterStart = existing.semesterStart.ifBlank { fetched.semesterStart },
                        totalWeeks = maxOf(existing.totalWeeks, fetched.totalWeeks),
                    )
                }
                store.save(next)
                return@withContext Result.success(fetched)
            }
            lastError = result.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("未查询到当前学期课表"))
        }
    }

    private fun courseSignature(course: Course): String = listOf(
        course.name.trim(),
        course.day.toString(),
        course.startPeriod.toString(),
        course.endPeriod.toString(),
        course.teacher.trim(),
        course.location.trim(),
        course.weeks.sorted().joinToString(","),
    ).joinToString("|")

    /** 直接使用已登录的统一账号从智慧狮山拉取指定学年学期课表（无需打开浏览器手动选择）。 */
    suspend fun fetchTimetableFromLion(year: Int, term: Int): Result<Timetable> = withContext(Dispatchers.IO) {
        val acc = current
        if (!acc.isConfigured) {
            return@withContext Result.failure(IllegalStateException("请先在「设置」登录华农统一账号"))
        }
        var token = acc.portalToken
        var jwxt = acc.jwxtToken
        if (token.isBlank()) {
            if (acc.password.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("教务直连需要学号密码授权，请在「设置」使用学号密码登录一次"),
                )
            }
            when (val res = loginAndVerify(acc.username, acc.password, acc)) {
                is CampusLoginResult.Success -> {
                    if (current.username != acc.username) {
                        return@withContext Result.failure(IllegalStateException("账号已变化，请重新查询"))
                    }
                    token = current.portalToken
                    jwxt = current.jwxtToken
                }
                is CampusLoginResult.MfaRequired -> {
                    return@withContext Result.failure(IllegalStateException("需在设置完成短信验证 (${res.phone})"))
                }
                is CampusLoginResult.Error -> {
                    return@withContext Result.failure(IllegalStateException(res.message))
                }
            }
        }
        runCatching {
            fun requestOnce(pTok: String, jTok: String): JSONObject {
                val body = JSONObject()
                    .put("year", year.toString())
                    .put("term", term.toString())
                    .put("username", acc.username)
                    .put("yhm", acc.username)
                    .put("portalToken", pTok)
                    .put("jwxtToken", jTok)
                return postJson("$LION_BASE/timetable", body)
            }

            var resp = requestOnce(token, jwxt)
            if (resp.optInt("code", -1) != 2 && acc.password.isNotBlank()) {
                when (val relogin = loginAndVerify(acc.username, acc.password, acc)) {
                    is CampusLoginResult.Success -> {
                        check(current.username == acc.username) { "账号已变化，请重新查询" }
                        token = current.portalToken
                        jwxt = current.jwxtToken
                        resp = requestOnce(token, jwxt)
                    }
                    is CampusLoginResult.MfaRequired -> error("登录态已失效，请在设置完成短信验证")
                    is CampusLoginResult.Error -> error(relogin.message)
                }
            }
            if (resp.optInt("code", -1) != 2) {
                error(resp.optString("msg").ifBlank { "课表接口返回异常（code=${resp.optInt("code")}）" })
            }
            val newJwxt = resp.optString("token").trim()
            if (newJwxt.isNotBlank() && newJwxt != current.jwxtToken) {
                synchronized(this@CampusAccountStore) {
                    check(current.username == acc.username && current.isConfigured) { "账号已变化，请重新查询" }
                    save(
                        username = current.username,
                        password = current.password,
                        portalToken = token,
                        jwxtToken = newJwxt,
                        displayName = current.displayName,
                    )
                }
            }
            check(current.username == acc.username && current.isConfigured) { "账号已变化，请重新查询" }

            val dataObj = resp.optJSONObject("data") ?: JSONObject()
            val models = dataObj.optJSONArray("timetableModels") ?: org.json.JSONArray()
            val colorByName = linkedMapOf<String, Int>()
            val courses = buildList {
                for (i in 0 until models.length()) {
                    val m = models.optJSONObject(i) ?: continue
                    val name = m.optString("name").trim()
                    if (name.isBlank()) continue
                    val day = m.optInt("day", 1).coerceIn(1, 7)
                    val start = m.optInt("start", 1).coerceIn(1, 12)
                    val step = m.optInt("step", 2).coerceAtLeast(1)
                    val end = (start + step - 1).coerceIn(start, 12)
                    val room = m.optString("room").trim()
                    val teacher = m.optString("teacher").trim()
                    val weeksArr = m.optJSONArray("weekList")
                    val weeks = linkedSetOf<Int>()
                    if (weeksArr != null) {
                        for (w in 0 until weeksArr.length()) {
                            val wk = weeksArr.optInt(w, -1)
                            if (wk in 1..30) weeks.add(wk)
                        }
                    }
                    val color = colorByName.getOrPut(name) {
                        val rawColor = m.optInt("colorRandom", colorByName.size)
                        ((rawColor % 16) + 16) % 16
                    }
                    add(
                        Course(
                            id = "lion_${year}_${term}_${i}_${name.hashCode().and(0xFFFF)}",
                            name = name,
                            teacher = teacher,
                            location = room,
                            day = day,
                            startPeriod = start,
                            endPeriod = end,
                            weeks = weeks,
                            color = color,
                            note = m.optString("weeks").trim(),
                        ),
                    )
                }
            }
            if (courses.isEmpty()) {
                error("该学期（$year-$term）未查询到课程，请尝试切换其他学期")
            }
            val semStart = semesterStartFor(year, term).orEmpty()
            Timetable(
                name = "华农 $year-$term 课表",
                semesterStart = semStart,
                // 统一至少 20 周，避免仅按结课周（如第 16 周）截断而遗漏后续考试周
                totalWeeks = resolveImportedTotalWeeks(courses),
                courses = courses,
            )
        }
    }

    private fun encryptLionPassword(plain: String): String {
        val keyBytes = Base64.decode(LION_PUBLIC_KEY_B64, Base64.DEFAULT)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP) + "_RSA"
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText() }.orEmpty()
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** 当前学年学期：8–12 月为当年第 1 学期，2–7 月为上一学年第 2 学期，1 月为上一学年第 1 学期。 */
        fun currentAcademicTerm(today: LocalDate = LocalDate.now()): Pair<Int, Int> = when (today.monthValue) {
            8, 9, 10, 11, 12 -> today.year to 1
            2, 3, 4, 5, 6, 7 -> (today.year - 1) to 2
            else -> (today.year - 1) to 1
        }

        /**
         * 一键导入课表时统一至少保留 20 周，防止仅按最后结课周（如第 16 周）截断而丢失后续考试周。
         */
        fun resolveImportedTotalWeeks(courses: List<Course>): Int {
            val maxCourseWeek = courses.flatMap { it.weeks }.maxOrNull() ?: 0
            return maxOf(Timetable.DEFAULT_TOTAL_WEEKS, maxCourseWeek).coerceAtMost(30)
        }

        /** 已有校方依据的开学日期（第一周周一）。新增学期核对后可补到这里，其余学期走估算并提示用户核对。 */
        private val CONFIRMED_SEMESTER_STARTS = mapOf(
            (2025 to 1) to "2025-09-01",
            (2025 to 2) to "2026-03-02",
            (2026 to 1) to "2026-08-31",
        )

        /** 返回某学年学期的开学日（第一周周一，ISO），学期参数非法时返回 null。 */
        fun semesterStartFor(year: Int, term: Int): String? {
            if (year !in 2000..2100 || term !in 1..2) return null
            CONFIRMED_SEMESTER_STARTS[year to term]?.let { return it }
            return estimatedSemesterStart(year, term).toString()
        }

        /** true 表示该学期没有已确认的开学日期，当前值按往年规律估算，应提示用户核对。 */
        fun isEstimatedSemesterStart(year: Int, term: Int): Boolean =
            term in 1..2 && year in 2000..2100 && (year to term) !in CONFIRMED_SEMESTER_STARTS

        /**
         * 按华农往年校历规律估算第一周周一：
         * 秋季学期取 9 月 1 日当天或之前最近的周一（2025→09-01，2026→08-31）；
         * 春季学期取 3 月 1 日当天或之后最近的周一（2026 春→03-02）。
         */
        private fun estimatedSemesterStart(year: Int, term: Int): LocalDate {
            val anchor = if (term == 1) LocalDate.of(year, 9, 1) else LocalDate.of(year + 1, 3, 1)
            val shift = if (term == 1) {
                (anchor.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
            } else {
                (8 - anchor.dayOfWeek.value) % 7
            }
            return if (term == 1) anchor.minusDays(shift.toLong()) else anchor.plusDays(shift.toLong())
        }

        /**
         * 解析华农统一认证跳转到 `portal-paas.hzau.edu.cn/main.html?ticket=<JWT>` 返回的票据，
         * 自动提取真实学号、姓名·学院与内部 `idToken`。
         */
        fun decodeCasPortalTicket(ticket: String): CasTicketIdentity? {
            if (ticket.isBlank()) return null
            val outer = decodeJwtPayload(ticket) ?: return null
            val innerToken = outer.str("idToken")
            val inner = if (innerToken.isNotBlank()) decodeJwtPayload(innerToken) else null
            val userNo = inner?.str("ATTR_userNo").orEmpty()
                .ifBlank { inner?.str("sub").orEmpty() }
                .ifBlank { outer.str("sub") }
            val name = inner?.str("ATTR_name").orEmpty()
                .ifBlank { inner?.str("ATTR_userName").orEmpty() }
            val org = inner?.str("ATTR_organizationName").orEmpty()
            val display = listOf(name, org).filter { it.isNotBlank() }.joinToString(" · ")
            if (userNo.isBlank() && innerToken.isBlank()) return null
            return CasTicketIdentity(
                username = userNo,
                displayName = display.ifBlank { userNo },
                idToken = innerToken.ifBlank { ticket },
            )
        }

        private fun JsonObject.str(key: String): String =
            this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        private fun decodeJwtPayload(jwt: String): JsonObject? {
            val parts = jwt.split('.')
            if (parts.size < 2) return null
            return runCatching {
                val bytes = JdkBase64.getUrlDecoder().decode(parts[1])
                Json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8)).jsonObject
            }.getOrNull()
        }

        private const val PREFS_NAME = "openschedule_campus_account"
        private const val LION_BASE = "https://lion.hzau.edu.cn/app/v2"
        private const val CAS_PORTAL_LOGIN_URL =
            "https://cas-paas.hzau.edu.cn/cas/login?service=https%3A%2F%2Fportal-paas.hzau.edu.cn%2Fmain.html"
        private const val CAS_SEND_SMS_URL = "https://cas-paas.hzau.edu.cn/cas/passwordlessTokenSend"
        private val MOBILE_REGEX = Regex("^1\\d{10}$")
        private const val LION_PUBLIC_KEY_B64 =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC4juOc5iyP+n1xZCtEtT4lZNeZ" +
                "9UsFMla+t/+wIEx62Kwej7fiMZq04XfeS9yJQ1yTIT+08xezGGOo06H9OeKXy4et" +
                "WZ/tRqrSp8Qv/IOJO+RxgcarrZqdSKZaoygscePqWaZzWv0z26vkY43z5tdm7MSC" +
                "CAwbgL5zteyGGD5gmQIDAQAB"

        private const val K_USERNAME = "username"
        private const val K_PASSWORD = "password"
        private const val K_PORTAL_TOKEN = "portal_token"
        private const val K_JWXT_TOKEN = "jwxt_token"
        private const val K_DISPLAY_NAME = "display_name"
        private const val K_CAS_TGC = "cas_tgc"
        private const val K_CAS_TGC_EXPIRES = "cas_tgc_expires_at"
        private const val K_CAS_ID_TOKEN = "cas_id_token"
        private const val K_PHONE = "phone"
        private const val K_EXAMS_JSON = "exams_json"

        const val KEY_USERNAME = "campus.username"
        const val KEY_PASSWORD = "campus.password"
        const val KEY_PORTAL_TOKEN = "campus.portal_token"
        const val KEY_JWXT_TOKEN = "campus.jwxt_token"
        const val KEY_DISPLAY_NAME = "campus.display_name"
        const val KEY_CAS_TGC = "campus.cas_tgc"
        const val KEY_CAS_ID_TOKEN = "campus.cas_id_token"
        const val KEY_PHONE = "campus.phone"
        const val KEY_EXAMS_JSON = "campus.exams_json"
        const val EVENT_ACCOUNT_UPDATED = "campus.account.updated"
        const val EVENT_SYNC_EXAMS = "campus.sync_exams"
        const val EVENT_EXAMS_UPDATED = "campus.exams_updated"
        const val EVENT_ADD_COURSE = "timetable.add_course"
        const val EVENT_MERGE_CALENDAR = "timetable.merge_calendar"
        const val EVENT_REMOVE_CALENDAR = "timetable.remove_calendar"
        const val EVENT_OPEN_SETTINGS = "host.open_settings"
    }
}
