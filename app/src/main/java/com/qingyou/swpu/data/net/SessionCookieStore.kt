package com.qingyou.swpu.data.net

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 本机加密会话 Cookie 存储（实现 OkHttp [CookieJar]）。
 *
 * 隐私边界：
 * - 所有教务会话 Cookie（`JSESSIONID`、`_WEU` 等）仅加密保存在本机私有存储（AES256-GCM），
 *   配合 `android:allowBackup="false"` 禁止进入系统云备份。
 * - 不上传任何服务器，也不向日志输出 Cookie 明文。
 * - 退出登录调用 [clearAll] 时同时清除本地加密存储与 WebView CookieManager。
 */
class SessionCookieStore(private val context: Context) : CookieJar {

    private val map = ConcurrentHashMap<String, CopyOnWriteArrayList<Cookie>>()

    private val securePrefs: SharedPreferences? by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREF_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Exception) {
            // 极少数设备 Keystore 不可用时退回应用私有模式，保证不阻塞登录
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    init {
        loadPersisted()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val store = map.computeIfAbsent(url.host) { CopyOnWriteArrayList() }
        val now = System.currentTimeMillis()
        for (c in cookies) {
            store.removeAll { it.name == c.name && it.path == c.path && it.domain == c.domain }
            if (c.expiresAt > now && c.value.isNotEmpty()) {
                store.add(c)
            }
        }
        store.removeAll { it.expiresAt <= now }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val store = map[url.host] ?: return emptyList()
        val now = System.currentTimeMillis()
        return store.filter { it.expiresAt > now && it.matches(url) }.sortedByDescending { it.path.length }
    }

    /** 将 WebView 登录成功后拿到的 Cookie 头写入加密存储。 */
    @Synchronized
    fun importFromWebViewCookieHeader(host: String, cookieHeader: String?) {
        if (cookieHeader.isNullOrBlank()) return
        val store = map.computeIfAbsent(host) { CopyOnWriteArrayList() }
        val expiresAt = System.currentTimeMillis() + SESSION_TTL_MS
        val pairs = cookieHeader.split(";")
        for (raw in pairs) {
            val idx = raw.indexOf('=')
            if (idx <= 0) continue
            val name = raw.substring(0, idx).trim()
            val value = raw.substring(idx + 1).trim()
            if (name.isEmpty()) continue
            val cookie = Cookie.Builder()
                .domain(host)
                .path("/")
                .name(name)
                .value(value)
                .expiresAt(expiresAt)
                .secure()
                .build()
            store.removeAll { it.name == name }
            if (value.isNotEmpty()) store.add(cookie)
        }
        persist()
    }

    /** 本机是否存有未过期的教务会话 Cookie。 */
    @Synchronized
    fun hasSession(host: String = WiseduSwpuClient.DEFAULT_HOST): Boolean {
        val store = map[host] ?: return false
        val now = System.currentTimeMillis()
        return store.any { it.expiresAt > now }
    }

    /** 清空本机保存的会话 Cookie 及 WebView 内残留的登录状态。 */
    @Synchronized
    fun clearAll() {
        map.clear()
        runCatching {
            securePrefs?.edit()?.remove(KEY_COOKIES)?.apply()
        }
        runCatching {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        }
    }

    private fun persist() {
        val sp = securePrefs ?: return
        val now = System.currentTimeMillis()
        val root = JSONObject()
        for ((host, list) in map) {
            val arr = JSONArray()
            for (c in list) {
                if (c.expiresAt <= now) continue
                arr.put(
                    JSONObject().apply {
                        put("name", c.name)
                        put("value", c.value)
                        put("domain", c.domain)
                        put("path", c.path)
                        put("expiresAt", c.expiresAt)
                        put("secure", c.secure)
                        put("httpOnly", c.httpOnly)
                        put("hostOnly", c.hostOnly)
                    },
                )
            }
            if (arr.length() > 0) root.put(host, arr)
        }
        sp.edit().putString(KEY_COOKIES, root.toString()).apply()
    }

    private fun loadPersisted() {
        val raw = runCatching { securePrefs?.getString(KEY_COOKIES, null) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        runCatching {
            val root = JSONObject(raw)
            for (host in root.keys()) {
                val arr = root.optJSONArray(host) ?: continue
                val list = CopyOnWriteArrayList<Cookie>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val expiresAt = o.optLong("expiresAt", 0L)
                    if (expiresAt <= now) continue
                    val name = o.optString("name", "")
                    val value = o.optString("value", "")
                    val domain = o.optString("domain", host)
                    val path = o.optString("path", "/")
                    if (name.isEmpty()) continue
                    val builder = Cookie.Builder()
                        .name(name)
                        .value(value)
                        .path(path)
                        .expiresAt(expiresAt)
                    if (o.optBoolean("hostOnly", false)) {
                        builder.hostOnlyDomain(domain)
                    } else {
                        builder.domain(domain)
                    }
                    if (o.optBoolean("secure", true)) builder.secure()
                    if (o.optBoolean("httpOnly", false)) builder.httpOnly()
                    list.add(builder.build())
                }
                if (list.isNotEmpty()) map[host] = list
            }
        }
    }

    companion object {
        private const val PREF_NAME = "qingyou_secure_session"
        private const val KEY_COOKIES = "cookies_json"
        private const val SESSION_TTL_MS = 7L * 24 * 3600 * 1000
    }
}
