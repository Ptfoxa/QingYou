package com.qingyou.swpu.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.cache.EmptyClassroomCache
import com.qingyou.swpu.notification.CourseReminderCoordinator
import com.qingyou.swpu.ui.exams.ExamPageCache
import com.qingyou.swpu.CrashGuard
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.LocalAppBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.qingyou.swpu.ui.schedule.SchedulePageCache
import com.qingyou.swpu.ui.splash.SplashAdOverlay
import com.qingyou.swpu.ui.sync.DailySync
import com.qingyou.swpu.ui.tools.CountdownRepository
import com.qingyou.swpu.ui.login.LoginScreen
import com.qingyou.swpu.ui.update.UpdateCenter
import com.qingyou.swpu.ui.update.UpdateDialogHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only accessed on Main. Activity recreation must also wait for the previous account's cleanup.
private var pendingLogout: Job? = null

/**
 * 应用根：启动恢复会话 → 登录页或课表页。
 *
 * 当天首次打开不再拿全屏加载页拦人：本机有课表缓存就直接进课表看旧数据，
 * 「课表 + 周次日期 + 考试 + 成绩」的一次合并同步由 [DailySync] 在应用级作用域里跑，
 * 进度落在底栏尾部槽的同步圆钮上（见 AppShell 的 BarTrailing）。
 * 只有「本机一点数据都没有」（新装/清空数据）才需要联网确认会话，此时才显示启动加载页。
 */
@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    var restoring by remember { mutableStateOf(true) }
    var loggedIn by remember { mutableStateOf(false) }
    // 恢复态文案：只有「新装/清空数据」才会在这一段联网校验会话，那句话术对应的才是真实等待；
    // 有本机缓存时进门不请求网络，转圈只是磁盘读的时间。此段绝不能只剩一个光转圈。
    var restoringHint by remember { mutableStateOf("正在启动…") }
    // 会话失效被芯片送回登录页时的说明（主动退出登录不带这句）
    var reloginHint by remember { mutableStateOf<String?>(null) }
    // 开屏彩蛋广告（进程内只弹一次）与「摇一摇 → 设置页」请求计数
    var splashAdVisible by remember { mutableStateOf(false) }
    var openSettingsRequest by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        pendingLogout?.join()
        val cache = app.cache
        val freshToday = cache.hasFreshCacheToday()
        restoringHint = if (freshToday) "正在加载本地课表…" else "今日首次打开，正在获取最新数据…"
        loggedIn = runCatching {
            when {
                // 有本地课表/缓存先放进去看，同步在后台跑；断网/会话失效都不拦进门
                freshToday || cache.hasAnyCache() -> true
                !app.cookieStore.hasSession() -> false
                DailySync.isQuietHours() -> {
                    reloginHint = "本机暂无课表缓存，夜间暂停自动校验。请在 06:00 后重新打开轻柚。"
                    false
                }
                else -> trySession(app)
            }
        }.getOrDefault(false)
        restoring = false
    }

    if (loggedIn) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, app) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        DailySync.resumeIfDeferred(app)
                        UpdateCenter.setForeground(app, true)
                    }
                    Lifecycle.Event.ON_PAUSE -> UpdateCenter.setForeground(app, false)
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                UpdateCenter.setForeground(app, false)
            }
        }
    }

    // 上次崩溃日志展示（远程无 adb：用户截图即可反馈）
    var lastCrash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            DailySync.start(app)
            // 开屏广告只在进入主界面的首次启动弹：Activity 重建、登出再登录都不重复
            if (!SplashAdGate.shown) {
                SplashAdGate.shown = true
                splashAdVisible = app.store.loadSplashAd()
            }
            val f = CrashGuard.lastCrashFile(app)
            if (f.exists()) {
                lastCrash = runCatching { f.readText() }.getOrNull()
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            restoring -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text(
                    restoringHint,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            !loggedIn -> LoginScreen(
                hint = reloginHint,
                onLoggedIn = {
                    SessionGuard.clear()
                    reloginHint = null
                    loggedIn = true
                },
            )
            else -> MainTabs(
                onLogout = {
                    // 退出登录：彻底清除本机加密会话 Cookie、本地课表/考试/成绩缓存与页面状态
                    SessionGuard.clear()
                    DailySync.cancel()
                    CourseReminderCoordinator.disableAndCancel(app)
                    restoringHint = "正在退出并清理本地数据…"
                    restoring = true
                    EmptyClassroomCache.clear(app.cacheDir)
                    SchedulePageCache.reset()
                    ExamPageCache.reset()
                    loggedIn = false
                    pendingLogout = CoroutineScope(Dispatchers.Main).launch {
                        try {
                            withContext(Dispatchers.IO) {
                                runCatching { app.electricityClient.clearCache() }
                                CountdownRepository.resetAfterLogout()
                                runCatching { app.cache.clear() }
                                runCatching { app.client.logout() }
                            }
                        } finally {
                            app.cookieStore.clearAll()
                            restoring = false
                            pendingLogout = null
                        }
                    }
                },
                onRelogin = {
                    // 会话失效：不动本地缓存，只把用户送回登录页刷新会话
                    SessionGuard.clear()
                    DailySync.cancel()
                    SchedulePageCache.errorState.value = null
                    reloginHint = "教务平台要求重新验证身份，请登录后继续同步。已缓存的数据仍保留在本机。"
                    loggedIn = false
                },
                openSettingsRequest = openSettingsRequest,
                onSettingsRequestHandled = { openSettingsRequest = 0 },
            )
        }

        // 更新对话框：全屏浮层，内容之上、崩溃日志之下
        UpdateDialogHost()

        // 彩蛋开屏广告：5 秒文字画面；摇一摇关闭并直达设置页
        AnimatedVisibility(
            visible = splashAdVisible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220)),
        ) {
            SplashAdOverlay(
                onFinished = { splashAdVisible = false },
                onShake = {
                    splashAdVisible = false
                    openSettingsRequest++
                },
            )
        }

        // 崩溃日志对话框必须【最后】组合才绘制在内容之上；且它位于 AppScreen 之外，
        // 必须就地提供 PageHost 与背板——否则 LocalPageHost 默认值抛错 → 每次启动死循环
        lastCrash?.let { stack ->
            val crashHost = remember { PageHost() }
            val surfaceColor = MaterialTheme.colorScheme.surface
            val crashBackdrop = rememberCanvasBackdrop {
                drawRect(surfaceColor)
            }
            CompositionLocalProvider(
                LocalPageHost provides crashHost,
                LocalAppBackdrop provides crashBackdrop,
            ) {
                GlassDialog(
                    visible = true,
                    onDismissRequest = {
                        CrashGuard.clear(app)
                        lastCrash = null
                    },
                    title = "检测到上次异常退出",
                    text = {
                        Text(
                            stack.take(1800),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface.copy(0.75f),
                        )
                    },
                    confirmText = "复制日志",
                    onConfirm = {
                        runCatching {
                            val cm = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", lastCrash ?: ""))
                        }
                        CrashGuard.clear(app)
                        lastCrash = null
                    },
                )
            }
        }
    }
}

/**
 * 本机一点缓存都没有时（新装/清空数据）才走这里：校验证书会话是否有效。
 */
private suspend fun trySession(app: QingYouApplication): Boolean =
    runCatching { app.client.checkSession() }.getOrDefault(false)

/** 开屏广告进程级门闩：一次进程启动只弹一次（Activity 重建、登出再登录都不重复）。 */
private object SplashAdGate {
    var shown = false
}
