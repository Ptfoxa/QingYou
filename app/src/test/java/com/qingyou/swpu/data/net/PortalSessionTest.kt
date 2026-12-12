package com.qingyou.swpu.data.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class PortalSessionTest {
    @Test fun successfulPrimarySkipsFallback() {
        assertEquals(PortalStatus.Active, portalStatus(PortalStatus.Active) { error("second call") })
    }

    @Test fun secondaryCanRecover() {
        assertEquals(PortalStatus.Active, portalStatus(PortalStatus.Expired) { PortalStatus.Active })
    }

    @Test fun onlyTwoRejectionsExpire() {
        for (a in PortalStatus.entries) for (b in PortalStatus.entries) {
            assertEquals(a == PortalStatus.Expired && b == PortalStatus.Expired,
                portalStatus(a) { b } == PortalStatus.Expired)
        }
    }

    @Test fun forbiddenAndGenericSessionMessagesAreAmbiguous() {
        assertFalse(loginRequired("403", "没有访问权限"))
        assertFalse(loginRequired("500", "会话服务维护"))
        assertTrue(loginRequired("403", "会话已过期"))
        assertTrue(loginRequired("401", ""))
    }

    @Test fun portalNavigationIsNotLoginForm() {
        assertFalse(loginPage("<a href='/jwauthapp/logout.do'>统一身份认证</a>"))
        assertTrue(loginPage("<form>账号登录<input type=password>"))
    }

    @Test fun sameNameScopedCookiesSurviveImport() {
        val host = "example.org"
        val cookies = portalCookies(host, listOf(
            "" to "SID=root",
            "/jwapp/" to "SID=portal; SID=root",
            "/jwapp/sys/homeapp/" to "SID=home; SID=portal; SID=root; token=a=b"
        ), Long.MAX_VALUE)
        assertEquals(4, cookies.size)
        fun values(path: String) = cookies.filter { it.matches("https://example.org$path".toHttpUrl()) }
            .map { it.value }
        assertEquals(listOf("root"), values("/"))
        assertEquals(listOf("root","portal"), values("/jwapp/sys/wdkb/"))
        assertEquals(listOf("root","portal","home","a=b"), values("/jwapp/sys/homeapp/api"))
    }
}
