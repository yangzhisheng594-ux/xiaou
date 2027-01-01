package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusBrowserRegressionTest {
    @Test fun describeWebErrorMapsNetworkFailures() {
        for (code in listOf(-2, -6, -8)) {
            assertEquals("网络不可达，校内系统需校园网或 aTrust", describeWebError(code))
        }
    }

    @Test fun describeWebErrorMapsRedirectLoop() {
        assertEquals("登录跳转循环，统一认证异常", describeWebError(-9))
    }

    @Test fun describeWebErrorFallsBackToOriginalHint() {
        assertEquals("校内系统（教务、校园卡等）在校外需先连接 aTrust", describeWebError(-1))
    }

    @Test fun handoffOnlyTakesRealWebUrls() {
        assertFalse(isCampusHandoffUrl("about:blank"))
        assertFalse(isCampusHandoffUrl("weixin://dl/scan"))
        assertFalse(isCampusHandoffUrl(""))
        assertTrue(isCampusHandoffUrl("https://portal-paas.hzau.edu.cn/main.html"))
        assertTrue(isCampusHandoffUrl("HTTP://jyjx.hzau.edu.cn/personal-center"))
    }

    @Test fun blankTgcDoesNotInjectOrReload() {
        assertFalse(shouldReloadForTgc("https://cas-paas.hzau.edu.cn/cas/login?service=x", "", null))
        assertFalse(shouldReloadForTgc("https://cas-paas.hzau.edu.cn/cas/login", "  ", "old"))
    }

    @Test fun sameTgcIsNotInjectedAgain() {
        assertFalse(shouldReloadForTgc("https://cas-paas.hzau.edu.cn/cas/login?service=x", "tgc-1", "tgc-1"))
    }

    @Test fun portalEntryGoesThroughCasWithService() {
        val sso = campusEntryUrl("https://portal-paas.hzau.edu.cn/main.html")
        assertTrue(sso.startsWith("https://cas-paas.hzau.edu.cn/cas/login?service="))
        assertTrue(sso.contains("portal-paas.hzau.edu.cn"))
        assertEquals(sso, campusEntryUrl("https://portal-paas.hzau.edu.cn/"))
    }

    @Test fun portalTicketCallbackAndOtherHostsStayUntouched() {
        val ticketUrl = "https://portal-paas.hzau.edu.cn/main.html?ticket=ST-123"
        assertEquals(ticketUrl, campusEntryUrl(ticketUrl))
        assertEquals("https://jyjx.hzau.edu.cn/personal-center", campusEntryUrl("https://jyjx.hzau.edu.cn/personal-center"))
        assertEquals("https://cas-paas.hzau.edu.cn/cas/login?service=x", campusEntryUrl("https://cas-paas.hzau.edu.cn/cas/login?service=x"))
    }

    @Test fun onlyCasLoginPageReloadsForNewTgc() {
        assertFalse(shouldReloadForTgc("https://portal-paas.hzau.edu.cn/main.html", "tgc-1", null))
        assertFalse(shouldReloadForTgc("", "tgc-1", null))
        assertTrue(shouldReloadForTgc("https://cas-paas.hzau.edu.cn/cas/login?service=x", "tgc-1", null))
        assertTrue(shouldReloadForTgc("https://cas-paas.hzau.edu.cn/cas/login?service=x", "tgc-2", "tgc-1"))
    }
}
