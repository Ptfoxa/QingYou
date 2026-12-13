package com.qingyou.swpu.data.net

import com.qingyou.swpu.data.net.SessionPolicy.Result
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class SessionPolicyTest {
    private fun classify(code: Int, body: String, host: String = "deanservices.swpu.edu.cn") =
        SessionPolicy.response(code, host, "/jwapp/sys/homeapp", body)

    @Test fun quietWindowIsInSchoolTime() {
        assertEquals("Asia/Shanghai", SessionPolicy.zone.id)
        assertFalse(SessionPolicy.quiet(LocalTime.of(23,59)))
        assertTrue(SessionPolicy.quiet(LocalTime.MIDNIGHT))
        assertTrue(SessionPolicy.quiet(LocalTime.of(5,59)))
        assertFalse(SessionPolicy.quiet(LocalTime.of(6,0)))
    }

    @Test fun outagesAreNotLogout() {
        for (code in listOf(403,429,500,502,503,504)) {
            assertEquals(Result.UNAVAILABLE, classify(code, ""))
        }
        assertEquals(Result.UNAVAILABLE, classify(200, "<h1>统一身份认证正在维护</h1>", "sso.swpu.edu.cn"))
        assertEquals(Result.UNAVAILABLE, classify(200, "<html>系统维护中</html>"))
        assertEquals(Result.UNAVAILABLE, classify(200, "暂时无法提供服务", "sso.swpu.edu.cn"))
        assertEquals(Result.PASS, classify(200, "<script src='/jwauthapp/foo'></script>"))
        assertEquals(Result.PASS, classify(200, """{"code":200,"msg":"统一身份认证"}"""))
    }

    @Test fun onlyPositiveLoginSignalsExpireSession() {
        assertEquals(Result.EXPIRED, classify(401, ""))
        assertEquals(Result.EXPIRED, classify(200, "<form>账号登录<input type='password'></form>"))
        assertEquals(Result.EXPIRED, classify(200, "<input type=password>", "sso.swpu.edu.cn"))
        assertFalse(SessionPolicy.apiExpired("403", "无权限访问"))
        assertFalse(SessionPolicy.apiExpired("403", "会话服务维护中，请重新登录"))
        assertFalse(SessionPolicy.apiExpired("500", "获取会话失败"))
        assertTrue(SessionPolicy.apiExpired("401", ""))
        assertTrue(SessionPolicy.apiExpired("403", "会话已失效"))
        assertTrue(SessionPolicy.apiExpired("1", "请重新登录"))
    }
}
