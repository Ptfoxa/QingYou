package com.qingyou.swpu.data.net

import okhttp3.Cookie

internal fun portalCookies(host: String, headers: List<Pair<String, String>>, expiry: Long): List<Cookie> {
    val result = mutableListOf<Cookie>()
    for ((path, header) in headers) {
        val scope = when {
            path.startsWith("/jwapp/sys/homeapp/") -> "/jwapp/sys/homeapp"
            path.startsWith("/jwapp/") -> "/jwapp"
            else -> "/"
        }
        for (pair in header.split(';')) {
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "").trim()
            if (name.isBlank() || value.isBlank()) continue
            if (result.any { it.name == name && (it.value == value || it.path == scope) }) continue
            result += Cookie.Builder().hostOnlyDomain(host).path(scope).name(name)
                .value(value).expiresAt(expiry).secure().build()
        }
    }
    return result
}

internal fun loginPage(body: String): Boolean =
    body.contains("login-index.do") && !body.contains("logout.do") ||
        body.contains("账号登录") && body.contains("password", ignoreCase = true) ||
        body.contains("统一身份认证") && body.contains("<form", ignoreCase = true)

internal fun loginRequired(code: String, msg: String): Boolean =
    code == "401" || listOf("未登录", "登录超时", "重新登录", "登录失效", "登录已失效",
        "会话失效", "会话已失效", "会话过期", "会话已过期", "会话超时").any { msg.contains(it) }

internal enum class PortalStatus { Active, Expired, Unknown }

// 任一接口验证通过即可。两次都明确拒绝登录态时才提示重登。
internal fun portalStatus(first: PortalStatus, fallback: () -> PortalStatus): PortalStatus {
    if (first == PortalStatus.Active) return first
    val second = fallback()
    return if (second == PortalStatus.Active || first == second) second else PortalStatus.Unknown
}
