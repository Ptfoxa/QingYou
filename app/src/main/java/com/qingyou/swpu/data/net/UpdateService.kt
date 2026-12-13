package com.qingyou.swpu.data.net

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.qingyou.swpu.BuildConfig
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

/** GitHub Release 最新版本信息。 */
data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val htmlUrl: String,
    val notes: String,
    /** Release 页上的资产地址（github.com；该域在部分网络下不可达） */
    val apkUrl: String?,
    /** API 资产地址（api.github.com/repos/.../releases/assets/:id，下载时优先用它） */
    val apkApiUrl: String?,
    val apkName: String?,
    val apkSize: Long,
    val sourceLabel: String = "GitHub",
    val sha256: String? = null,
)

/**
 * 更新检查与安装包下载：查询 GitHub Releases 的最新发布版本，并把 APK 下到应用缓存。
 * 仓库地址来自 [ProjectRepo.latestReleaseApi]；未配置仓库、网络失败或尚无 Release
 * 时返回 null，由调用方降级提示。
 */
object UpdateService {

    private val client = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private val downloadClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .build()

    // Cancellation on pause also interrupts a blocked socket read.
    private suspend fun <T> Call.read(block: (Response) -> T): T = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { cancel() }
            cont.resumeWith(runCatching { execute().use(block) })
        }
    }

    suspend fun fetchLatest(): ReleaseInfo? {
        val slug = ProjectRepo.SLUG
        val github = ProjectRepo.latestReleaseApi ?: return null
        val mirror = UpdateRoutes.mirrorUrl(slug)
        val sources = listOfNotNull(github, ProjectRepo.giteeLatestReleaseApi, mirror)
        val info = UpdateRoutes.firstAvailable(sources) { url ->
            val request = Request.Builder().url(url)
                .header("Accept", if (url == github) "application/vnd.github+json" else "*/*")
                .build()
            client.newCall(request).read { response ->
                if (response.code != 200) return@read null
                val source = response.body.source()
                if (source.request(256 * 1024L + 1)) return@read null
                val text = source.readUtf8()
                if (url == mirror) return@read UpdateRoutes.mirroredRelease(slug, text)
                try {
                    parseRelease(JSONObject(text), url == github)
                } catch (_: JSONException) {
                    null
                }
            }
        } ?: return null
        // Preview builds have a separate package id. Never present a stable APK as their upgrade.
        return if (BuildConfig.APPLICATION_ID.endsWith(".preview")) {
            info.copy(apkUrl = null, apkApiUrl = null)
        } else info
    }

    private fun parseRelease(obj: JSONObject, github: Boolean): ReleaseInfo? {
        val tag = obj.optString("tag_name")
        if (!UpdateRoutes.validTag(tag) || obj.optBoolean("prerelease") || obj.optBoolean("draft")) return null
        val slug = if (github) ProjectRepo.SLUG else ProjectRepo.GITEE_SLUG
        val base = if (github) "https://github.com/$slug" else "https://gitee.com/$slug"
        val assets = obj.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
            .maxByOrNull { if (it.optString("name").contains("arm64", true)) 1 else 0 }
            ?: return null
        val direct = apk.optString("browser_download_url").takeIf { it.startsWith("$base/") }
            ?: return null
        val id = apk.optLong("id")
        return ReleaseInfo(
            tagName = tag, title = obj.optString("name"), htmlUrl = "$base/releases/tag/$tag",
            notes = obj.optString("body").substringBefore("## 国内高速下载").trim(),
            apkUrl = direct,
            apkApiUrl = if (github && id > 0) "https://api.github.com/repos/$slug/releases/assets/$id" else null,
            apkName = apk.optString("name"), apkSize = apk.optLong("size"),
            sourceLabel = if (github) "GitHub" else "Gitee",
            sha256 = UpdateRoutes.parseDigest(apk.optString("digest")),
        )
    }

    /** One user-initiated transfer; an interrupted body can resume twice across all routes. */
    suspend fun downloadApk(
        ctx: Context,
        info: ReleaseInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val urls = UpdateRoutes.downloads(info, ProjectRepo.SLUG)
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val part = File.createTempFile("download-", ".apk", dir)
        val target = File(dir, "QingYou-update.apk")
        var resumesLeft = 2
        try {
            UpdateRoutes.firstAvailable(urls) { url ->
                if (part.length() != 0L) part.outputStream().close()
                onProgress(0f)
                var offset = 0L
                var total = info.apkSize.takeIf { it > 0 } ?: -1L
                while (true) {
                    val job = currentCoroutineContext()
                    job.ensureActive()
                    val req = Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
                        if (url == info.apkApiUrl) header("Accept", "application/octet-stream")
                        if (offset > 0) header("Range", "bytes=$offset-")
                    }.build()
                    try {
                        val complete = downloadClient.newCall(req).read { resp ->
                            if (offset == 0L) {
                                if (resp.code != 200) return@read false
                                if (total < 0) total = resp.body.contentLength()
                            } else if (!UpdateRoutes.acceptRange(resp.code, resp.header("Content-Range"), offset, total)) {
                                return@read false
                            }
                            if (total > UpdateRoutes.MAX_BYTES) return@read false
                            val input = resp.body.byteStream()
                            var written = offset
                            var percent = -1
                            FileOutputStream(part, offset > 0).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    job.ensureActive()
                                    val count = input.read(buf)
                                    if (count < 0) break
                                    written += count
                                    if (written > UpdateRoutes.MAX_BYTES || (total > 0 && written > total)) return@read false
                                    out.write(buf, 0, count)
                                    if (total > 0) {
                                        val next = (written * 100 / total).toInt()
                                        if (next > percent) {
                                            percent = next
                                            onProgress(next / 100f)
                                        }
                                    }
                                }
                            }
                            if (total > 0 && written < total) throw EOFException()
                            written > 0
                        }
                        if (!complete) return@firstAvailable null
                        break
                    } catch (e: IOException) {
                        job.ensureActive()
                        val received = part.length()
                        if (resumesLeft == 0 || received <= offset || received >= total) throw e
                        resumesLeft--
                        offset = received
                    }
                }
                if (info.sha256 != null && sha256(part) != info.sha256) return@firstAvailable null
                if (validateApk(ctx, part, info.tagName) != null) return@firstAvailable null
                true
            } ?: throw IOException("下载源不可用或安装包校验失败，请稍后重试")
            currentCoroutineContext().ensureActive()
            if (!part.renameTo(target)) throw IOException("无法保存安装包")
            target
        } finally {
            part.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Use the installed app's signer as trust anchor even if the mirror has no checksum. */
    @Suppress("DEPRECATION")
    fun validateApk(ctx: Context, file: File, expectedTag: String? = null): String? {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return "安装包损坏或不是 APK"
        if (archive.packageName != ctx.packageName) return "安装包不属于本应用"
        if (expectedTag != null && archive.versionName != expectedTag.removePrefix("v")) return "版本号不匹配"
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        val signers = archive.signatures?.toSet()
        if (signers.isNullOrEmpty() || signers != installed.signatures?.toSet()) return "安装包签名不一致"
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            return "安装包版本不高于当前版本"
        }
        return null
    }

    /** 系统是否已允许本应用安装未知来源应用。 */
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** 调起系统安装器；调用前需确认 [canInstall]。 */
    fun installApk(ctx: Context, file: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 打开「安装未知应用」授权页（返回后需再点一次安装）。 */
    fun openInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** [remoteTag] 是否比 [currentVersion] 新（忽略 v 前缀与预发布后缀）。 */
    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val r = parse(remoteTag)
        val c = parse(currentVersion)
        for (i in 0 until maxOf(r.size, c.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = c.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return currentVersion.contains('-') && !remoteTag.contains('-')
    }

    private fun parse(v: String): List<Int> =
        v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-').substringBefore('+').split('.')
            .mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
}
