package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusTaskBCTest {
    @Test fun casLoginUrlOnlyMatchesHzauCasLogin() {
        assertTrue(isCasLoginUrl("https://cas-paas.hzau.edu.cn/cas/login?service=x"))
        assertFalse(isCasLoginUrl("https://portal-paas.hzau.edu.cn/main.html"))
        assertFalse(isCasLoginUrl("https://evil.example.com/hzau.edu.cn/cas/login"))
        assertFalse(isCasLoginUrl("https://cas-paas.hzau.edu.cn/other"))
    }

    @Test fun enrollGuideEntryOnlyOnJyjxHost() {
        assertTrue(isEnrollSystemHost("jyjx.hzau.edu.cn"))
        assertFalse(isEnrollSystemHost("portal-paas.hzau.edu.cn"))
        assertFalse(isEnrollSystemHost("jyjx.hzau.edu.cn.evil.com"))
    }

    @Test fun webViewErrorClassifiesNetworkAuthSecurity() {
        assertEquals(CampusPageErrorKind.NETWORK, classifyWebViewError(-2, "https://jyjx.hzau.edu.cn/x", "jyjx.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.NETWORK, classifyWebViewError(-6, "https://jyjx.hzau.edu.cn/x", "jyjx.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.AUTH, classifyWebViewError(-9, "https://cas-paas.hzau.edu.cn/cas/login", "cas-paas.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.SECURITY, classifyWebViewError(android.webkit.WebViewClient.ERROR_FAILED_SSL_HANDSHAKE, "https://x.hzau.edu.cn", "x.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.NETWORK, classifyWebViewError(-1, "https://x.hzau.edu.cn", "x.hzau.edu.cn").kind)
    }

    @Test fun httpErrorSeparatesAuthBusiness() {
        assertEquals(CampusPageErrorKind.AUTH, classifyHttpError(401, "https://jyjx.hzau.edu.cn/personal-center", "jyjx.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.AUTH, classifyHttpError(403, "https://cas-paas.hzau.edu.cn/cas/login", "cas-paas.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.AUTH, classifyHttpError(403, "https://jyjx.hzau.edu.cn/a", "jyjx.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.BUSINESS, classifyHttpError(404, "https://jyjx.hzau.edu.cn/a", "jyjx.hzau.edu.cn").kind)
        assertEquals(CampusPageErrorKind.BUSINESS, classifyHttpError(503, "https://jyjx.hzau.edu.cn/a", "jyjx.hzau.edu.cn").kind)
    }

    @Test fun enrollGuideHasVersionAndUpdateTime() {
        val guide = EnrollGuideRepository.current
        assertTrue(guide.version.isNotBlank())
        assertTrue(guide.updatedAt.isNotBlank())
        assertTrue(guide.steps.isNotEmpty())
        assertTrue(guide.notes.isNotEmpty())
    }

    @Test fun diagnosticUrlStripsQueryAndFragment() {
        assertEquals(
            "https://portal-paas.hzau.edu.cn/main.html",
            sanitizeDiagnosticUrl("https://user:pw@portal-paas.hzau.edu.cn/main.html?ticket=ST-1#frag"),
        )
    }

    @Test fun reportIsRedactedAndComplete() {
        val service = CampusServiceRegistry.services.first { it.id == "portal" }
        val result = CampusServiceResult(
            service = service,
            dnsOk = true, dnsMs = 12, resolvedAddresses = 2,
            httpsOk = true, httpStatus = 302, redirectToCas = true,
            casState = CampusCasState.VALID, businessAvailable = null,
            elapsedMs = 321, errorCode = "OK", failureReason = "当前重定向到 CAS 登录页",
            lastSuccessAt = 1_767_225_600_000L,
        )
        val report = buildDiagnosticReport(listOf(result), generatedAt = 1_767_225_600_000L)
        assertTrue(report.contains("校园门户"))
        assertTrue(report.contains("DNS"))
        assertTrue(report.contains("HTTP 状态：302"))
        assertTrue(report.contains("耗时：321ms"))
        assertTrue(report.contains("错误码：OK"))
        assertTrue(report.contains("TGC 有效"))
        assertTrue(report.contains("需 CAS 登录后验证"))
        assertTrue(report.contains("最近一次成功"))
        assertFalse(reportLeaksSecrets(report))
        assertTrue(reportLeaksSecrets("cookie: a=b"))
        assertTrue(reportLeaksSecrets("tgc=abc"))
        assertTrue(reportLeaksSecrets("Bearer abcdefgh123"))
    }

    @Test fun summaryDistinguishesPublicCampusAuthAndOffline() {
        fun r(id: String, status: Int?, httpsOk: Boolean, redirect: Boolean): CampusServiceResult {
            val svc = CampusServiceRegistry.services.first { it.id == id }
            return CampusServiceResult(
                svc, dnsOk = httpsOk, dnsMs = 1, resolvedAddresses = 1, httpsOk = httpsOk,
                httpStatus = status, redirectToCas = redirect, casState = CampusCasState.SKIPPED,
                businessAvailable = if (!httpsOk) false else if (redirect) null else true,
                elapsedMs = 1, errorCode = if (httpsOk) "OK" else "TIMEOUT",
                failureReason = null, lastSuccessAt = null,
            )
        }
        val allOk = listOf(r("www", 200, true, false), r("cas", 200, true, false))
        assertTrue(summarizeCampusDiagnosis(allOk).contains("可直接访问"))
        val withAuth = listOf(r("www", 200, true, false), r("portal", 302, true, true))
        assertTrue(summarizeCampusDiagnosis(withAuth).contains("统一认证"))
        val offline = listOf(r("www", null, false, false), r("ykt", null, false, false))
        assertTrue(summarizeCampusDiagnosis(offline).contains("不在校园网"))
        assertNotNull(summarizeCampusDiagnosis(emptyList()))
    }

    @Test fun casRedirectDetection() {
        assertTrue(isCasRedirect("https://cas-paas.hzau.edu.cn/cas/login?service=https%3A%2F%2Fjyjx.hzau.edu.cn"))
        assertEquals(false, isCasRedirect("https://jyjx.hzau.edu.cn/personal-center"))
        assertEquals(false, isCasRedirect(""))
        assertEquals(false, isCasRedirect("https://cas-paas.hzau.edu.cn/cas/loginx"))
    }

    @Test fun registryCoversAllAccessClasses() {
        val reqs = CampusServiceRegistry.services.map { it.requirement }.toSet()
        assertEquals(CampusAccessRequirement.entries.toSet(), reqs)
        assertTrue(CampusServiceRegistry.services.any { it.casProtected })
        assertEquals(CampusServiceRegistry.services.size, CampusServiceRegistry.services.map { it.id }.toSet().size)
    }
}
