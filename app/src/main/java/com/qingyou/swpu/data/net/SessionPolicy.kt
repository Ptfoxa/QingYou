package com.qingyou.swpu.data.net

import java.time.LocalTime
import java.time.ZoneId

/** Only explicit authentication failures should interrupt browsing cached data. */
internal object SessionPolicy {
    val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    fun quiet(now: LocalTime = LocalTime.now(zone)) = now.hour < 6
    const val NIGHT = "教务系统夜间维护时段（00:00–06:00），已暂停数据请求，请稍后刷新"
    const val UNAVAILABLE = "教务服务暂时不可用，请稍后刷新。已缓存的数据仍可查看。"

    private val maintenance = Regex("系统维护|服务维护|维护中|正在维护|暂停服务|服务暂不可用|系统升级中|service unavailable|under maintenance", RegexOption.IGNORE_CASE)
    private val loginForm = Regex("""<input\b[^>]*\btype\s*=\s*["']?password\b""", RegexOption.IGNORE_CASE)
    private val expired = Regex("未登录|未登陆|登录(已)?(失效|超时|过期)|会话(已)?(过期|超时|失效)|请重新登录|session expired", RegexOption.IGNORE_CASE)

    enum class Result { PASS, UNAVAILABLE, EXPIRED }

    fun response(code: Int, host: String, path: String, body: String): Result {
        if (code >= 500 || code == 429) return Result.UNAVAILABLE
        val sso = host.equals("sso.swpu.edu.cn", ignoreCase = true)
        val login = path.contains("/jwauthapp/login", ignoreCase = true)
        val html = body.trimStart().startsWith("<")
        if ((html || sso || login || code >= 400) && maintenance.containsMatchIn(body)) return Result.UNAVAILABLE
        if (code == 401) return Result.EXPIRED
        if (html && loginForm.containsMatchIn(body) &&
            (sso || login || body.contains("统一身份认证") || body.contains("账号登录") || body.contains("jwauthapp"))) {
            return Result.EXPIRED
        }
        if (code == 403 || sso || login) return Result.UNAVAILABLE
        return Result.PASS
    }

    fun apiExpired(code: String, message: String): Boolean =
        !maintenance.containsMatchIn(message) && (code == "401" || expired.containsMatchIn(message))
}
