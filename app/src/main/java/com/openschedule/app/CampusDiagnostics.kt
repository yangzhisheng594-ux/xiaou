package com.openschedule.app

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * 校园网络诊断：逐个服务实测 DNS / HTTPS / HTTP 状态 / CAS 认证 / 业务页可用性 / 耗时 / 失败原因，
 * 不再只看“连没连 Wi-Fi”或“页面能不能打开”就下结论。报告只含主机、路径、状态码、耗时，绝不带 Cookie / TGC / Session / 密码。
 */
internal enum class CampusAccessRequirement(val label: String) {
    PUBLIC("公网可访问"),
    CAMPUS_NETWORK("校园网可访问"),
    ATRUST("需 aTrust（或校园网）"),
    CAMPUS_CAS("需校园网/公网 + 统一认证（CAS）"),
}

internal data class CampusService(
    val id: String,
    val name: String,
    val url: String,
    val requirement: CampusAccessRequirement,
    val casProtected: Boolean = requirement == CampusAccessRequirement.CAMPUS_CAS,
)

/** 服务注册表：每个校园服务单独登记探测入口与访问要求，互不代替。 */
internal object CampusServiceRegistry {
    val services: List<CampusService> = listOf(
        CampusService("www", "学校官网", "https://www.hzau.edu.cn/", CampusAccessRequirement.PUBLIC, casProtected = false),
        CampusService("cas", "统一身份认证（CAS）", "https://cas-paas.hzau.edu.cn/cas/login", CampusAccessRequirement.PUBLIC, casProtected = false),
        CampusService("portal", "校园门户", "https://portal-paas.hzau.edu.cn/", CampusAccessRequirement.CAMPUS_CAS),
        CampusService("jyjx", "教育教学在线（评教/选课）", "https://jyjx.hzau.edu.cn/personal-center", CampusAccessRequirement.CAMPUS_CAS),
        CampusService("ykt", "校园一卡通", "https://ykt.hzau.edu.cn/", CampusAccessRequirement.CAMPUS_NETWORK),
        CampusService("libroom", "图书馆研讨间预约", "https://libroom.hzau.edu.cn/", CampusAccessRequirement.ATRUST),
        CampusService("libseat", "图书馆座位预约", "https://libseat.hzau.edu.cn/", CampusAccessRequirement.ATRUST),
        CampusService("zhsa", "智慧食安", "https://zhsa.hzau.edu.cn/", CampusAccessRequirement.CAMPUS_NETWORK),
    )
}

internal enum class CampusCasState(val label: String) {
    SKIPPED("未检测"),
    VALID("TGC 有效"),
    EXPIRED("TGC 已失效"),
    UNKNOWN("检测异常"),
}

internal data class CampusServiceResult(
    val service: CampusService,
    val dnsOk: Boolean,
    val dnsMs: Long,
    val resolvedAddresses: Int,
    val httpsOk: Boolean,
    val httpStatus: Int?,
    val redirectToCas: Boolean,
    val casState: CampusCasState,
    /** true=业务页可直接打开；false=明确打不开；null=需 CAS 登录后才能验证（不等于坏了）。 */
    val businessAvailable: Boolean?,
    val elapsedMs: Long,
    val errorCode: String,
    val failureReason: String?,
    val lastSuccessAt: Long?,
) {
    /** 当前网络下该服务是否可直接用。 */
    val usable: Boolean get() = dnsOk && httpsOk && httpStatus != null && httpStatus < 400 && !redirectToCas
}

internal data class CampusDiagnosticState(
    val checking: Boolean = false,
    val results: List<CampusServiceResult> = emptyList(),
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
)

internal class CampusNetworkChecker(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun checkAll(services: List<CampusService>, tgc: String): List<CampusServiceResult> = services.map { check(it, tgc) }

    fun check(service: CampusService, tgc: String): CampusServiceResult {
        val started = SystemClock.elapsedRealtime()
        val host = runCatching { URL(service.url).host }.getOrDefault("")
        var dnsOk = false
        var dnsMs = 0L
        var addresses = 0
        var errorCode = "OK"
        val reasons = mutableListOf<String>()

        val dnsStart = SystemClock.elapsedRealtime()
        try {
            val list = InetAddress.getAllByName(host)
            addresses = list.size
            dnsOk = addresses > 0
            if (!dnsOk) { errorCode = "DNS_EMPTY"; reasons += "DNS 未解析出地址" }
        } catch (e: Exception) {
            errorCode = "DNS_FAIL"
            reasons += "DNS 解析失败（${e.javaClass.simpleName}）"
        }
        dnsMs = SystemClock.elapsedRealtime() - dnsStart

        var httpsOk = false
        var status: Int? = null
        var redirectToCas = false
        if (dnsOk) {
            val conn = try { URL(service.url).openConnection() as HttpURLConnection } catch (_: Exception) { null }
            if (conn != null) {
                try {
                    conn.requestMethod = "GET"
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = CONNECT_TIMEOUT_MS
                    conn.readTimeout = READ_TIMEOUT_MS
                    conn.useCaches = false
                    conn.setRequestProperty("User-Agent", "XiaoU-Diag/1.0")
                    conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                    val code = conn.responseCode
                    status = code
                    httpsOk = true
                    val location = conn.getHeaderField("Location").orEmpty()
                    redirectToCas = isCasRedirect(location)
                    if (code >= 500) {
                        errorCode = "HTTP_$code"
                        reasons += "服务端返回 $code（业务系统异常）"
                    } else if (code == 401 || (code == 403 && redirectToCas)) {
                        errorCode = "HTTP_$code"
                        reasons += "服务端返回 $code（认证未通过）"
                    } else if (code == 403) {
                        errorCode = "HTTP_403"
                        reasons += "服务端返回 403（拒绝访问/可能需校园网权限）"
                    } else if (code == 404) {
                        errorCode = "HTTP_404"
                        reasons += "探测路径返回 404（页面地址可能变更）"
                    }
                } catch (e: SSLHandshakeException) {
                    errorCode = "TLS_ERROR"
                    reasons += "HTTPS 证书/握手失败（${e.javaClass.simpleName}）"
                } catch (e: SSLException) {
                    errorCode = "TLS_ERROR"
                    reasons += "HTTPS 异常（${e.javaClass.simpleName}）"
                } catch (e: java.net.SocketTimeoutException) {
                    errorCode = "TIMEOUT"
                    reasons += "连接或读取超时（${CONNECT_TIMEOUT_MS}ms 内无响应）"
                } catch (e: java.net.UnknownHostException) {
                    errorCode = "DNS_FAIL"
                    reasons += "域名无法解析"
                } catch (e: Exception) {
                    errorCode = "CONNECT_FAIL"
                    reasons += "HTTPS 连接失败（${e.javaClass.simpleName}）"
                } finally {
                    runCatching { conn.disconnect() }
                }
            }
        }

        // CAS 认证探测：只有保存了 TGC 且服务受 CAS 保护时才测；用 TGC 换一次 Service Ticket 看是否有效（不记录任何凭据）。
        var casState = CampusCasState.SKIPPED
        if (service.casProtected && tgc.isNotBlank() && httpsOk) {
            casState = probeCasTgc(tgc, service.url)
            if (casState == CampusCasState.EXPIRED) reasons += "已保存的 TGC 已失效，需重新登录统一认证"
            if (casState == CampusCasState.UNKNOWN) reasons += "CAS 探测异常，未能确认 TGC 状态"
        }

        val businessAvailable: Boolean? = when {
            !httpsOk || status == null -> false
            redirectToCas || status == 401 -> null
            status >= 400 -> false
            else -> true
        }
        if (redirectToCas) reasons += "当前重定向到 CAS 登录页：未带子系统的浏览器会话，需在内置浏览器完成统一认证"
        if (!httpsOk && dnsOk) reasons += "HTTPS 不可达：当前网络可能不在校园网，或未连 aTrust"

        val elapsed = SystemClock.elapsedRealtime() - started
        val success = dnsOk && httpsOk && status != null && !redirectToCas && status < 400
        val lastSuccess = if (success) {
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_LAST_OK + service.id, now).apply()
            now
        } else {
            prefs.getLong(KEY_LAST_OK + service.id, 0L).takeIf { it > 0L }
        }
        return CampusServiceResult(
            service = service,
            dnsOk = dnsOk,
            dnsMs = dnsMs,
            resolvedAddresses = addresses,
            httpsOk = httpsOk,
            httpStatus = status,
            redirectToCas = redirectToCas,
            casState = casState,
            businessAvailable = businessAvailable,
            elapsedMs = elapsed,
            errorCode = if (success || businessAvailable == null) "OK" else errorCode,
            failureReason = reasons.joinToString("；").ifBlank { null },
            lastSuccessAt = lastSuccess,
        )
    }

    /** TGC 换票探测：GET CAS 登录页?service=本服务（带 TGC Cookie，不跟随重定向），302 且 Location 含 ticket= 即有效。 */
    private fun probeCasTgc(tgc: String, serviceUrl: String): CampusCasState {
        val conn = try {
            val service = URLEncoder.encode(serviceUrl, "UTF-8")
            URL("$CAS_LOGIN?service=$service").openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return CampusCasState.UNKNOWN
        }
        return try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "XiaoU-Diag/1.0")
            conn.setRequestProperty("Cookie", "TGC=$tgc")
            val code = conn.responseCode
            val location = conn.getHeaderField("Location").orEmpty()
            when {
                code in 300..399 && location.contains("ticket=", ignoreCase = true) -> CampusCasState.VALID
                code == 200 -> CampusCasState.EXPIRED
                code == 401 || code == 403 -> CampusCasState.EXPIRED
                else -> CampusCasState.UNKNOWN
            }
        } catch (_: Exception) {
            CampusCasState.UNKNOWN
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    companion object {
        private const val PREFS = "campus_diagnostics"
        private const val KEY_LAST_OK = "last_ok_"
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val CAS_LOGIN = "https://cas-paas.hzau.edu.cn/cas/login"
    }
}

/** 单个探测结果的并发执行仓库：给诊断页提供 StateFlow 状态，互不阻塞。 */
internal class CampusDiagnosticRepository(
    context: Context,
    private val tgcProvider: () -> String = {
        // TGC 只用于探测是否还能换票，不写进任何日志/报告；加密存储读取失败按未登录处理。
        runCatching { com.openschedule.core.data.CampusAccountStore(context.applicationContext).current.casTgc }.getOrDefault("")
    },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checker = CampusNetworkChecker(context)
    private val _state = MutableStateFlow(CampusDiagnosticState())
    val state: StateFlow<CampusDiagnosticState> = _state.asStateFlow()

    fun runCheck(services: List<CampusService> = CampusServiceRegistry.services) {
        if (_state.value.checking) return
        val tgc = runCatching { tgcProvider() }.getOrDefault("")
        val startedAt = System.currentTimeMillis()
        _state.value = CampusDiagnosticState(checking = true, results = emptyList(), startedAt = startedAt, finishedAt = 0L)
        scope.launch {
            val results = services.map { svc ->
                async {
                    val r = checker.check(svc, tgc)
                    // 每完成一项就追加，诊断页逐项刷新。
                    _state.value = _state.value.copy(results = _state.value.results + r)
                    r
                }
            }.awaitAll()
            _state.value = CampusDiagnosticState(checking = false, results = results, startedAt = startedAt, finishedAt = System.currentTimeMillis())
        }
    }
}

/** 汇总一句网络结论（纯函数）。 */
internal fun summarizeCampusDiagnosis(results: List<CampusServiceResult>): String {
    if (results.isEmpty()) return "尚未检测"
    val total = results.size
    val usable = results.count { it.usable }
    val needLogin = results.count { it.dnsOk && it.httpsOk && it.redirectToCas }
    val bad = total - usable - needLogin
    return when {
        usable == total -> "全部 $total 项服务当前可直接访问"
        bad == 0 && needLogin > 0 -> "基础网络通畅：$usable 项可直接访问，$needLogin 项需先完成统一认证（CAS）"
        usable == 0 -> "全部 $total 项均不可用：当前网络可能不在校园网且未连 aTrust"
        else -> "$usable 项可直接访问，$needLogin 项需统一认证，$bad 项当前网络不可达（可能需校园网 / aTrust）"
    }
}

/** URL 脱敏：只保留 scheme + host + path，丢弃 query / fragment / userinfo（可能带 ticket、token 等）。 */
internal fun sanitizeDiagnosticUrl(url: String): String = runCatching {
    val u = URL(url)
    val port = if (u.port > 0 && u.port != u.defaultPort) ":${u.port}" else ""
    "${u.protocol}://${u.host}$port${u.path.orEmpty()}"
}.getOrDefault("")

private val REPORT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

internal fun formatDiagnosticTime(epochMs: Long?): String =
    if (epochMs == null || epochMs <= 0L) "无" else REPORT_TIME.format(Instant.ofEpochMilli(epochMs))

/** 生成可复制的脱敏诊断报告（纯函数）：不含任何 Cookie、TGC、Session、验证码、密码、URL query。 */
internal fun buildDiagnosticReport(results: List<CampusServiceResult>, generatedAt: Long): String {
    val sb = StringBuilder()
    sb.appendLine("小U 校园网络诊断报告")
    sb.appendLine("生成时间：${formatDiagnosticTime(generatedAt)}")
    sb.appendLine("结论：${summarizeCampusDiagnosis(results)}")
    sb.appendLine()
    results.forEachIndexed { index, r ->
        sb.appendLine("[${index + 1}] ${r.service.name}  ${sanitizeDiagnosticUrl(r.service.url)}")
        sb.appendLine("    访问要求：${r.service.requirement.label} | 当前：${if (r.usable) "可用" else "不可用/待认证"}")
        sb.appendLine("    DNS：${if (r.dnsOk) "OK（${r.resolvedAddresses} 个地址，${r.dnsMs}ms）" else "失败（${r.dnsMs}ms）"}")
        sb.appendLine("    HTTPS：${if (r.httpsOk) "连通" else "不可达"} | HTTP 状态：${r.httpStatus ?: "无"} | 耗时：${r.elapsedMs}ms | 错误码：${r.errorCode}")
        sb.appendLine("    CAS：${r.casState.label} | 业务页：${when (r.businessAvailable) { true -> "可达"; false -> "不可达"; null -> "需 CAS 登录后验证（未带子系统会话）" }}")
        sb.appendLine("    最近一次成功：${formatDiagnosticTime(r.lastSuccessAt)}")
        sb.appendLine("    失败原因：${r.failureReason ?: "无"}")
        sb.appendLine()
    }
    return sb.toString().trimEnd()
}

/** 检测一段文本里是否混入了常见凭据字段名（供单测与自检：报告生成后必须为 false）。 */
internal fun reportLeaksSecrets(text: String): Boolean {
    val patterns = listOf(
        Regex("(?i)(tgc|sessionid|session_id|jsessionid|csrftoken|ticket|password|passwd|验证码)\\s*[=:]"),
        Regex("(?i)cookie\\s*:"),
        Regex("(?i)bearer\\s+[a-z0-9._-]{8,}"),
    )
    return patterns.any { it.containsMatchIn(text) }
}

/** 主框架跳转 Location 是否指向学校 CAS 登录页。 */
internal fun isCasRedirect(location: String): Boolean {
    if (location.isBlank()) return false
    val lower = location.lowercase()
    val idx = lower.indexOf("/cas/login")
    if (idx < 0 || !lower.contains("hzau.edu.cn")) return false
    val next = lower.getOrNull(idx + "/cas/login".length)
    return next == null || next == '?' || next == '#' || next == '/'
}
