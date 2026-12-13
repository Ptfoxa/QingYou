package com.qingyou.swpu.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import com.qingyou.swpu.BuildConfig
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.ui.exams.ExamsScreen
import com.qingyou.swpu.ui.schedule.ScheduleScreen
import com.qingyou.swpu.ui.schedule.ScheduleSearchScreen
import com.qingyou.swpu.ui.settings.SettingsScreen
import com.qingyou.swpu.ui.tools.ToolsScreen
import com.qingyou.swpu.ui.update.WhatsNewDialog
import com.qingyou.swpu.ui.wallpaper.Wallpaper
import kotlinx.coroutines.launch

/**
 * 主界面：课表(0) / 考试(1) / 工具箱(2) 三个底栏 tab + 设置覆盖页 + 搜索浮层。
 */
@Composable
fun MainTabs(
    onLogout: () -> Unit,
    onRelogin: () -> Unit = {},
    openSettingsRequest: Int = 0,
    onSettingsRequestHandled: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var whatsNewVisible by remember { mutableStateOf(false) }
    var toolsSub by rememberSaveable { mutableStateOf<String?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (app.store.loadWhatsNewShownVersion() < BuildConfig.VERSION_CODE) {
            whatsNewVisible = true
        }
    }

    LaunchedEffect(openSettingsRequest) {
        if (openSettingsRequest > 0) {
            searchOpen = false
            settingsOpen = true
            onSettingsRequestHandled()
        }
    }

    // 导航目标：0 = 课表，1 = 考试，2 = 工具箱，3 = 设置覆盖页，4 = 课程搜索，5 = 月视图日历，6 = 教务处通知
    fun navigate(dest: Int) {
        when (dest) {
            2 -> {
                settingsOpen = false
                searchOpen = false
                toolsSub = null
                tab = 2
            }
            3 -> {
                searchOpen = false
                settingsOpen = true
            }
            4 -> searchOpen = true
            5 -> {
                settingsOpen = false
                searchOpen = false
                toolsSub = "calendar"
                tab = 2
            }
            6 -> {
                settingsOpen = false
                searchOpen = false
                toolsSub = "news"
                tab = 2
            }
            else -> {
                settingsOpen = false
                searchOpen = false
                toolsSub = null
                tab = dest
            }
        }
    }

    val overlayOpen = settingsOpen
    val isWide = TabletUi.enabled.value && LocalConfiguration.current.screenWidthDp >= 600

    @Composable
    fun MainTabBody() {
        Box(Modifier.fillMaxSize()) {
            RetainedTabPage(active = tab == 0) {
                ScheduleScreen(
                    onLogout = onLogout,
                    onNavigate = { navigate(it) },
                    onRelogin = onRelogin,
                )
            }
            RetainedTabPage(active = tab == 1) {
                ExamsScreen(onLogout = onLogout, onNavigate = { navigate(it) })
            }
            RetainedTabPage(active = tab == 2) {
                ToolsScreen(
                    sub = toolsSub,
                    onSubChange = { toolsSub = it },
                )
            }
        }
    }

    if (!overlayOpen) {
        androidx.activity.compose.BackHandler(enabled = !searchOpen && toolsSub == null && tab != 0) {
            tab = 0
        }
    } else if (isWide) {
        androidx.activity.compose.BackHandler(enabled = true) {
            settingsOpen = false
        }
    }

    AppScreen(
        selectedIndex = tab,
        onSelect = { navigate(it) },
        onSearch = { navigate(4) },
        onOpenSettings = { navigate(3) },
        onOpenTools = { navigate(2) },
        onOpenCalendar = { navigate(5) },
        onOpenNews = { navigate(6) },
        onRelogin = onRelogin,
        railSelectedIndex = if (settingsOpen) NavDests.size + 1 else null,
        bottomBarSuppressed = searchOpen,
        fullScreenOverlay = {
            ScheduleSearchScreen(
                expanded = searchOpen,
                onBack = { searchOpen = false },
                showWallpaper = Wallpaper.shown && (Wallpaper.global.value || tab == 0),
            )
            WhatsNewDialog(
                visible = whatsNewVisible,
                onDismiss = {
                    app.store.saveWhatsNewShownVersion(BuildConfig.VERSION_CODE)
                    whatsNewVisible = false
                },
            )
        },
    ) {
        if (isWide) {
            if (settingsOpen) {
                SettingsScreen(
                    onLogout = onLogout,
                    onNavigate = { navigate(it) },
                )
            } else {
                MainTabBody()
            }
        } else {
            PredictiveSlideOver<String>(
                childKey = if (settingsOpen) "settings" else null,
                onRequestClose = { settingsOpen = false },
                parent = { MainTabBody() },
                child = { key ->
                    if (key == "settings") {
                        SettingsScreen(
                            onLogout = onLogout,
                            onNavigate = { navigate(it) },
                        )
                    }
                },
            )
        }
    }
}

/**
 * 常驻主 tab 页：切页只动画透明度/缩放，不销毁页面。
 * 非活动页屏蔽触摸与无障碍语义，并抑制其 ScreenScaffold 浮层/底栏注册。
 */
@Composable
private fun RetainedTabPage(
    active: Boolean,
    content: @Composable () -> Unit,
) {
    val alpha = remember { Animatable(if (active) 1f else 0f) }
    val scale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (active) {
            scale.snapTo(0.96f)
            launch {
                scale.animateTo(1f, tween(190, easing = LinearOutSlowInEasing))
            }
            alpha.animateTo(1f, tween(190))
        } else {
            alpha.animateTo(0f, tween(90))
        }
    }
    val inheritedSuppressed = LocalHostSuppressed.current
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                this.alpha = alpha.value
                scaleX = scale.value
                scaleY = scale.value
            }
            .then(
                if (active) {
                    Modifier
                } else {
                    Modifier
                        .clearAndSetSemantics { }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial)
                                        .changes.forEach { it.consume() }
                                }
                            }
                        }
                },
            ),
    ) {
        CompositionLocalProvider(
            LocalHostSuppressed provides (inheritedSuppressed || !active),
        ) {
            content()
        }
    }
}
