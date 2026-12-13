package com.qingyou.swpu.ui.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.net.ReleaseInfo
import com.qingyou.swpu.data.net.UpdateService
import com.qingyou.swpu.ui.LocalPageHost
import com.qingyou.swpu.ui.PageHost
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.LocalAppBackdrop
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class UpdatePhase { AVAILABLE, DOWNLOADING, READY, FAILED, CHECK_FAILED, MESSAGE }

internal data class UpdateUiState(
    val visible: Boolean = false,
    val phase: UpdatePhase = UpdatePhase.MESSAGE,
    val info: ReleaseInfo? = null,
    val progress: Float = 0f,
    val message: String? = null,
    val apk: File? = null,
)

/**
 * 应用内更新的状态机与前台低频调度器：
 * - 仅在前台安排单一定时器（按到期时间计算，不轮询、无后台任务、不持有 Activity）
 * - 成功检查（含手动）12 小时冷却；失败退避 30 分钟 -> 2 小时 -> 12 小时，跨重启持久化
 * - 同一版本 24 小时内不重复自动弹窗，手动检查始终可再次展示
 * - 仅在用户确认后下载与调起系统安装器
 */
object UpdateCenter {

    private const val PREFS_NAME = "qingyou_update_cadence"
    private const val KEY_NEXT_DUE_AT = "next_due_at_ms"
    private const val KEY_FAILURES = "consecutive_failures"
    private const val KEY_LAST_PROMPT_TAG = "last_prompt_tag"
    private const val KEY_LAST_PROMPT_AT = "last_prompt_at_ms"
    private const val AUTO_CHECK_RESERVE_MS = 5L * 60 * 1000

    internal var state by mutableStateOf(UpdateUiState())
        private set

    /** 手动检查时设置页的行副标题跟着变成「检查中…」。 */
    var checking by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var isForeground = false
    private var autoCheckEnabled: Boolean? = null
    private var cadenceState: UpdateCadenceState? = null
    private var scheduleToken = 0L
    private var timerJob: Job? = null
    private var checkJob: Job? = null
    private var inFlightManual = false
    private var downloadJob: Job? = null

    /**
     * 绑定前台生命周期（非挂起）：进入前台时按到期时间立即检查一次或挂起单一定时器；
     * 退到后台或销毁时立刻取消前台定时器与自动检查，不留后台任务，也不持有 Activity。
     */
    fun setForeground(ctx: Context, foreground: Boolean) {
        val appCtx = ctx.applicationContext
        scope.launch {
            appContext = appCtx
            if (!foreground) {
                isForeground = false
                cancelTimerLocked()
                cancelAutoCheckLocked()
                return@launch
            }
            if (isForeground && (timerJob?.isActive == true || checkJob?.isActive == true)) {
                return@launch
            }
            isForeground = true
            scheduleForegroundLocked(appCtx)
        }
    }

    /** 设置页「自动检查更新」开关即时生效入口。 */
    fun setAutoCheckEnabled(ctx: Context, enabled: Boolean) {
        val appCtx = ctx.applicationContext
        scope.launch {
            appContext = appCtx
            autoCheckEnabled = enabled
            if (!enabled) {
                cancelTimerLocked()
                cancelAutoCheckLocked()
            } else if (isForeground) {
                scheduleForegroundLocked(appCtx)
            }
        }
    }

    /** 兼容旧调用入口，主路径由 AppRoot 生命周期驱动 [setForeground]。 */
    fun autoCheck(ctx: Context) {
        setForeground(ctx, true)
    }

    fun check(ctx: Context, manual: Boolean) {
        val appCtx = ctx.applicationContext
        scope.launch {
            appContext = appCtx
            // 下载中或已有弹窗时不覆盖当前状态
            if (downloadJob?.isActive == true || state.visible) return@launch
            if (checkJob?.isActive == true) {
                // 单飞复用：自动检查进行中若用户手动触发，提升为手动展示结果
                if (manual && !inFlightManual) {
                    inFlightManual = true
                    checking = true
                }
                return@launch
            }
            startCheckLocked(appCtx, manual)
        }
    }

    fun retryManualCheck(ctx: Context) {
        val appCtx = ctx.applicationContext
        scope.launch {
            if (downloadJob?.isActive == true) return@launch
            state = UpdateUiState()
            check(appCtx, manual = true)
        }
    }

    private fun cancelTimerLocked() {
        scheduleToken++
        val activeTimer = timerJob
        timerJob = null
        activeTimer?.cancel()
    }

    private fun cancelAutoCheckLocked() {
        val activeAuto = checkJob?.takeIf { !inFlightManual } ?: return
        checkJob = null
        checking = false
        inFlightManual = false
        activeAuto.cancel()
    }

    private fun scheduleForegroundLocked(appCtx: Context) {
        cancelTimerLocked()
        if (!isForeground || autoCheckEnabled == false) return
        val token = scheduleToken
        timerJob = scope.launch {
            val enabled = autoCheckEnabled ?: withContext(Dispatchers.IO) {
                runCatching { QingYouApplication.deps(appCtx).store.loadAutoCheckUpdate() }.getOrDefault(true)
            }.also { loaded ->
                if (autoCheckEnabled == null) autoCheckEnabled = loaded
            }
            if (!isForeground || token != scheduleToken || !enabled) return@launch

            val nowMs = System.currentTimeMillis()
            val normalized = loadAndNormalizeCadence(appCtx, nowMs)
            if (!isForeground || token != scheduleToken || autoCheckEnabled != true) return@launch

            if (checkJob?.isActive == true) return@launch

            val delayMs = UpdateCadence.delayUntilDueMs(cadenceState ?: normalized, nowMs)
            if (delayMs > 0L) {
                delay(delayMs)
            }
            if (!isForeground || token != scheduleToken || autoCheckEnabled != true) return@launch
            if (downloadJob?.isActive == true || state.visible || checkJob?.isActive == true) return@launch
            if (timerJob === coroutineContext[Job]) {
                timerJob = null
            }
            startCheckLocked(appCtx, manual = false)
        }
    }

    private fun startCheckLocked(appCtx: Context, manual: Boolean) {
        inFlightManual = manual
        if (manual) checking = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            var cancelled = false
            try {
                if (!inFlightManual) {
                    val startAt = System.currentTimeMillis()
                    val initialCadence = loadAndNormalizeCadence(appCtx, startAt)
                    if (checkJob !== self || !isActive) return@launch
                    if (!inFlightManual) {
                        if (!isForeground || autoCheckEnabled == false) return@launch
                        val reservedDue = maxOf(initialCadence.nextDueAtMs, startAt + AUTO_CHECK_RESERVE_MS)
                        saveCadence(appCtx, initialCadence.copy(nextDueAtMs = reservedDue))
                    }
                }
                val info = try {
                    UpdateService.fetchLatest()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (checkJob !== self || !isActive) return@launch

                val finishedAt = System.currentTimeMillis()
                val baseCadence = loadAndNormalizeCadence(appCtx, finishedAt)
                if (checkJob !== self || !isActive) return@launch

                val effectiveManual = inFlightManual
                if (!effectiveManual && (!isForeground || autoCheckEnabled == false)) return@launch

                if (info == null || info.tagName.isEmpty()) {
                    val failedCadence = UpdateCadence.recordFailure(baseCadence, finishedAt)
                    saveCadence(appCtx, failedCadence)
                    if (effectiveManual && downloadJob?.isActive != true && !state.visible) {
                        state = UpdateUiState(
                            visible = true,
                            phase = UpdatePhase.CHECK_FAILED,
                            message = "暂无法获取更新信息，请检查网络连接后重试。",
                        )
                    }
                    return@launch
                }

                val succeededCadence = UpdateCadence.recordSuccess(baseCadence, finishedAt)
                saveCadence(appCtx, succeededCadence)

                val current = installedVersion(appCtx)
                if (!UpdateService.isNewer(info.tagName, current)) {
                    if (effectiveManual && downloadJob?.isActive != true && !state.visible) {
                        val source = info.sourceLabel.trim()
                        val detail = buildString {
                            append("当前已是最新版本（").append(current).append("）。")
                            append("\n最新标签：").append(info.tagName)
                            if (source.isNotEmpty()) {
                                append("\n检查来源：").append(source)
                            }
                        }
                        state = UpdateUiState(
                            visible = true,
                            phase = UpdatePhase.MESSAGE,
                            message = detail,
                        )
                    }
                    return@launch
                }

                if (downloadJob?.isActive == true || state.visible) return@launch

                if (effectiveManual) {
                    val prompted = UpdateCadence.recordPromptShown(succeededCadence, info.tagName, finishedAt)
                    saveCadence(appCtx, prompted)
                    state = UpdateUiState(
                        visible = true,
                        phase = UpdatePhase.AVAILABLE,
                        info = info,
                    )
                } else {
                    maybeShowAutoAvailable(appCtx, info, finishedAt)
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } finally {
                if (checkJob === self) {
                    checkJob = null
                    checking = false
                    inFlightManual = false
                    if (!cancelled && self?.isCancelled != true && isForeground && autoCheckEnabled != false) {
                        scheduleForegroundLocked(appCtx)
                    }
                }
            }
        }
        checkJob = job
        job.start()
    }

    private fun maybeShowAutoAvailable(appCtx: Context, info: ReleaseInfo, nowMs: Long) {
        if (state.visible || downloadJob?.isActive == true) return
        val current = cadenceState ?: UpdateCadenceState()
        if (UpdateCadence.shouldSuppressAutoPrompt(current, info.tagName, nowMs)) return
        val prompted = UpdateCadence.recordPromptShown(current, info.tagName, nowMs)
        saveCadence(appCtx, prompted)
        state = UpdateUiState(
            visible = true,
            phase = UpdatePhase.AVAILABLE,
            info = info,
        )
    }

    private suspend fun loadAndNormalizeCadence(appCtx: Context, nowMs: Long): UpdateCadenceState {
        val raw = cadenceState ?: withContext(Dispatchers.IO) {
            readCadenceFromPrefs(appCtx)
        }
        val normalized = UpdateCadence.normalizeClock(raw, nowMs)
        cadenceState = normalized
        if (normalized != raw) {
            writeCadenceToPrefs(appCtx, normalized)
        }
        return normalized
    }

    private fun saveCadence(appCtx: Context, updated: UpdateCadenceState) {
        cadenceState = updated
        writeCadenceToPrefs(appCtx, updated)
    }

    private fun readCadenceFromPrefs(appCtx: Context): UpdateCadenceState {
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return UpdateCadenceState(
            nextDueAtMs = prefs.getLong(KEY_NEXT_DUE_AT, 0L),
            consecutiveFailures = prefs.getInt(KEY_FAILURES, 0).coerceAtLeast(0),
            lastPromptTag = prefs.getString(KEY_LAST_PROMPT_TAG, "").orEmpty(),
            lastPromptAtMs = prefs.getLong(KEY_LAST_PROMPT_AT, 0L),
        )
    }

    private fun writeCadenceToPrefs(appCtx: Context, cadence: UpdateCadenceState) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_NEXT_DUE_AT, cadence.nextDueAtMs)
            .putInt(KEY_FAILURES, cadence.consecutiveFailures)
            .putString(KEY_LAST_PROMPT_TAG, cadence.lastPromptTag)
            .putLong(KEY_LAST_PROMPT_AT, cadence.lastPromptAtMs)
            .apply()
    }

    fun download(ctx: Context) {
        val appCtx = ctx.applicationContext
        val info = state.info ?: return
        if (downloadJob?.isActive == true) return
        state = state.copy(phase = UpdatePhase.DOWNLOADING, progress = 0f, message = null)
        downloadJob = scope.launch {
            try {
                val file = UpdateService.downloadApk(appCtx, info) { p ->
                    // 进度回调在 IO 线程，回到主线程写状态
                    scope.launch { state = state.copy(progress = p) }
                }
                val invalid = withContext(Dispatchers.IO) {
                    UpdateService.validateApk(appCtx, file)
                }
                if (invalid != null) {
                    state = state.copy(phase = UpdatePhase.FAILED, message = "安装包校验失败：$invalid")
                    return@launch
                }
                state = state.copy(phase = UpdatePhase.READY, apk = file, progress = 1f)
                // 已授权就直接拉起系统安装器；未授权则停在 READY，按钮先带用户去授权
                if (UpdateService.canInstall(appCtx)) {
                    if (UpdateService.installApk(appCtx, file)) {
                        dismiss()
                    } else {
                        state = state.copy(phase = UpdatePhase.FAILED, message = "无法调起系统安装程序。")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(
                    phase = UpdatePhase.FAILED,
                    message = "下载失败：${e.message ?: "网络异常"}",
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        state = UpdateUiState()
        val appCtx = appContext
        if (isForeground && autoCheckEnabled != false && appCtx != null && timerJob?.isActive != true && checkJob?.isActive != true) {
            scheduleForegroundLocked(appCtx)
        }
    }

    fun install(ctx: Context) {
        val appCtx = ctx.applicationContext
        val file = state.apk ?: return
        if (!UpdateService.canInstall(appCtx)) {
            UpdateService.openInstallPermission(appCtx)
            state = state.copy(
                message = "已打开系统设置：请允许本应用安装未知应用，返回后再次点击「安装」。",
            )
            return
        }
        if (UpdateService.installApk(appCtx, file)) {
            dismiss()
        } else {
            state = state.copy(phase = UpdatePhase.FAILED, message = "无法调起系统安装程序。")
        }
    }

    fun dismiss() {
        if (downloadJob?.isActive == true) downloadJob?.cancel()
        downloadJob = null
        state = UpdateUiState()
        val appCtx = appContext
        if (isForeground && autoCheckEnabled != false && appCtx != null && timerJob?.isActive != true && checkJob?.isActive != true) {
            scheduleForegroundLocked(appCtx)
        }
    }

    fun openReleasePage(ctx: Context, url: String) {
        val appCtx = ctx.applicationContext
        if (url.isNotEmpty()) {
            runCatching {
                appCtx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        dismiss()
    }

    fun installedVersion(ctx: Context): String {
        val appCtx = ctx.applicationContext
        return runCatching {
            appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.0"
    }
}

/**
 * 全局更新对话框：挂在 AppRoot 内容之上、崩溃日志之下。
 * 与崩溃对话框一样位于 AppScreen 之外，必须就地提供 PageHost 与背板。
 */
@Composable
fun UpdateDialogHost() {
    val st = UpdateCenter.state
    if (!st.visible) return
    val ctx = LocalContext.current
    val host = remember { PageHost() }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val backdrop = rememberCanvasBackdrop { drawRect(surfaceColor) }
    val info = st.info
    val hasApk = !info?.apkApiUrl.isNullOrEmpty() || !info?.apkUrl.isNullOrEmpty()

    CompositionLocalProvider(
        LocalPageHost provides host,
        LocalAppBackdrop provides backdrop,
    ) {
        GlassDialog(
            visible = true,
            onDismissRequest = {
                if (st.phase != UpdatePhase.DOWNLOADING) UpdateCenter.dismiss()
            },
            title = when (st.phase) {
                UpdatePhase.AVAILABLE -> "发现新版本 ${info?.tagName.orEmpty()}"
                UpdatePhase.DOWNLOADING -> "正在下载更新"
                UpdatePhase.READY -> "更新已下载"
                UpdatePhase.FAILED -> "更新失败"
                UpdatePhase.CHECK_FAILED -> "检查更新失败"
                UpdatePhase.MESSAGE -> "检查更新"
            },
            text = {
                when (st.phase) {
                    UpdatePhase.AVAILABLE -> ReleaseNotes(info)
                    UpdatePhase.DOWNLOADING -> DownloadProgress(st.progress, info)
                    UpdatePhase.READY -> Text(
                        st.message ?: "安装包已下载完成。点击「安装」打开系统安装界面；" +
                            "若系统不允许安装未知应用，请允许后返回再次点击「安装」。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                    )
                    UpdatePhase.FAILED, UpdatePhase.CHECK_FAILED, UpdatePhase.MESSAGE -> Text(
                        st.message ?: "",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                    )
                }
            },
            confirmText = when (st.phase) {
                UpdatePhase.AVAILABLE -> if (hasApk) "下载更新" else "打开发布页"
                UpdatePhase.DOWNLOADING -> null
                UpdatePhase.READY -> "安装"
                UpdatePhase.FAILED -> if (hasApk) "重试" else "知道了"
                UpdatePhase.CHECK_FAILED -> "重试"
                UpdatePhase.MESSAGE -> "知道了"
            },
            onConfirm = {
                when (st.phase) {
                    UpdatePhase.AVAILABLE -> if (hasApk) {
                        UpdateCenter.download(ctx)
                    } else {
                        UpdateCenter.openReleasePage(ctx, info?.htmlUrl.orEmpty())
                    }
                    UpdatePhase.READY -> UpdateCenter.install(ctx)
                    UpdatePhase.FAILED -> if (hasApk) UpdateCenter.download(ctx) else UpdateCenter.dismiss()
                    UpdatePhase.CHECK_FAILED -> UpdateCenter.retryManualCheck(ctx)
                    else -> UpdateCenter.dismiss()
                }
            },
            dismissText = when (st.phase) {
                UpdatePhase.AVAILABLE, UpdatePhase.READY -> "稍后"
                UpdatePhase.DOWNLOADING -> "取消"
                UpdatePhase.FAILED, UpdatePhase.CHECK_FAILED -> "关闭"
                UpdatePhase.MESSAGE -> null
            },
            onDismiss = {
                if (st.phase == UpdatePhase.DOWNLOADING) UpdateCenter.cancelDownload() else UpdateCenter.dismiss()
            },
        )
    }
}

@Composable
private fun ReleaseNotes(info: ReleaseInfo?) {
    val ctx = LocalContext.current
    // 版本号取一次即可（安装更新会杀掉进程，不存在运行中变化的场景）
    val current = remember { UpdateCenter.installedVersion(ctx) }
    val source = info?.sourceLabel?.trim().orEmpty()
    val meta = if (source.isNotEmpty()) "当前版本 $current · 来源：$source" else "当前版本 $current"
    Column {
        Text(
            meta,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            formatNotes(info?.notes.orEmpty()),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
        )
    }
}

@Composable
private fun DownloadProgress(progress: Float, info: ReleaseInfo?) {
    val scheme = MaterialTheme.colorScheme
    val sizeMb = (info?.apkSize ?: 0L) / 1024.0 / 1024.0
    val source = info?.sourceLabel?.trim().orEmpty()
    val label = if (source.isNotEmpty()) "正在从 $source 下载安装包…" else "正在下载安装包…"
    Column {
        Text(
            label,
            fontSize = 14.sp,
            color = scheme.onSurface.copy(alpha = 0.78f),
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.onSurface.copy(alpha = 0.10f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(scheme.primary),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${(progress.coerceIn(0f, 1f) * 100).roundToInt()}%" +
                if (sizeMb >= 0.1) " · %.1f MB".format(sizeMb) else "",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface.copy(alpha = 0.55f),
        )
    }
}

private val markdownLink = Regex("\\[([^]]+)]\\(([^)]+)\\)")

/**
 * Release 说明可能是 Markdown：只做轻量整形（标题去 #、列表换 •、去粗体标记），
 * 不引入 Markdown 渲染库——更新说明以可读文本呈现即可。
 */
private fun formatNotes(raw: String): String {
    if (raw.isBlank()) return "该版本没有填写更新说明。"
    val text = markdownLink.replace(raw.replace("\r\n", "\n"), "$1")
    val out = StringBuilder()
    for (line in text.split('\n')) {
        val t = line.trim()
        when {
            t.isEmpty() -> if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
            t.startsWith("#") -> {
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
                out.append(t.trimStart('#').trim()).append('\n')
            }
            t.startsWith("- ") || t.startsWith("* ") ->
                out.append("• ").append(t.drop(2).trim()).append('\n')
            else -> out.append(t).append('\n')
        }
    }
    return out.toString().replace("**", "").replace("`", "").trim()
}
