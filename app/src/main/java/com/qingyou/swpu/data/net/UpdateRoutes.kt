package com.qingyou.swpu.data.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** Ordered routes. An alternate source is contacted only after the previous one fails. */
internal object UpdateRoutes {
    const val MAX_BYTES = 64L * 1024 * 1024

    fun acceptRange(code: Int, header: String?, offset: Long, total: Long): Boolean =
        code == 206 && offset in 1 until total && total <= MAX_BYTES &&
            header == "bytes $offset-${total - 1}/$total"

    private val stableTag = Regex("""v[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}""")
    private val digestPattern = Regex("[a-fA-F0-9]{64}")

    fun validTag(tag: String) = stableTag.matches(tag)

    fun mirrorUrl(slug: String) =
        "https://cdn.jsdmirror.com/gh/$slug@latest/app/src/main/assets/whats_new.md"

    // Use only the version from the mirror. Never trust mirror-provided links, APK names or UI copy.
    fun mirroredRelease(slug: String, body: String): ReleaseInfo? {
        val heading = body.lineSequence().first().trimEnd()
        val tag = heading.removePrefix("## ").removeSuffix(" 更新一览")
        if (!validTag(tag) || heading != "## $tag 更新一览" ||
            body.lineSequence().none { it.startsWith("- ") }) return null
        val base = "https://github.com/$slug/releases"
        val name = "QingYou-$tag-arm64-v8a.apk"
        return ReleaseInfo(
            tagName = tag, title = "轻柚 $tag", htmlUrl = "$base/tag/$tag",
            notes = "GitHub 暂时无法连接，版本号来自国内镜像，可能有延迟。安装前将校验应用签名和版本。",
            apkUrl = "$base/download/$tag/$name", apkApiUrl = null,
            apkName = name, apkSize = 0L, sourceLabel = "国内镜像 · JSDMirror",
        )
    }

    fun downloads(info: ReleaseInfo, slug: String): List<String> {
        val direct = info.apkUrl
        val proxy = direct?.takeIf {
            it.startsWith("https://github.com/$slug/releases/download/") && validTag(info.tagName)
        }?.let { "https://ghproxy.net/$it" }
        return listOfNotNull(info.apkApiUrl, direct, proxy).distinct()
    }

    fun parseDigest(raw: String): String? = raw.removePrefix("sha256:")
        .takeIf { digestPattern.matches(it) }?.lowercase()

    suspend fun <T> firstAvailable(
        sources: List<String>, request: suspend (String) -> T?,
    ): T? {
        for (url in sources.distinct()) {
            currentCoroutineContext().ensureActive()
            val result = try {
                request(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (result != null) return result
        }
        return null
    }
}
