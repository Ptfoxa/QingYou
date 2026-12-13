package com.qingyou.swpu.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.net.ProjectRepo
import com.qingyou.swpu.domain.reminder.CourseReminderPrefs
import com.qingyou.swpu.notification.CourseReminderCoordinator
import com.qingyou.swpu.notification.CourseReminderNotifier
import com.qingyou.swpu.notification.CourseReminderStore
import com.qingyou.swpu.ui.PredictiveSlideOver
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.TabletUi
import com.qingyou.swpu.ui.feature.AccountScreen
import com.qingyou.swpu.ui.feature.FeatureDisplayScreen
import com.qingyou.swpu.ui.feature.PersonalizeScreen
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.LiquidGlassSwitch
import com.qingyou.swpu.ui.theme.appCardBase
import com.qingyou.swpu.ui.theme.appPageBase
import com.qingyou.swpu.ui.update.UpdateCenter
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.SystemPersonalization
import top.yukonga.miuix.kmp.icon.symbol.SystemUpdate
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 版本号（与 BuildConfig.VERSION_NAME 保持一致）。 */
val kAppVersion: String = "v${com.qingyou.swpu.BuildConfig.VERSION_NAME}"

/**
 * 页面基色（对照第三方设置页截图）：浅色为中性灰、深色为深灰，
 * 分组卡片在其上以近白/更亮一档浮起，形成"灰底 + 白卡"的简洁层次。
 * 浅色页面底为中性灰 [LightPageBase]，卡片为纯白；高亮屏上若分组轮廓过淡，
 * 可把页底再加深一档（如 #F0F0F0）。
 */
@Composable
internal fun settingsPageBase(): Color = appPageBase()

/** 分组卡片基色：与 [settingsPageBase] 相反的一档，构成浮起感。 */
@Composable
internal fun settingsCardBase(): Color = appCardBase()

/**
 * 设置页：账号 / 功能 入口 + 关于信息。
 * Miuix 设置语言（对照 Miuix 文档示例）：折叠大标题玻璃顶栏 + 渐进模糊带 +
 * SmallTitle 小节 + Card/BasicComponent 分组行。
 *
 * 宽屏（平板）走 Nexio 式分屏：左栏列表常驻、右栏详情随选中项切换；
 * 手机仍是覆盖式 [PredictiveSlideOver]（子页跟手预测性返回）。
 */
@Composable
fun SettingsScreen(
    onLogout: () -> Unit,
    onNavigate: (Int) -> Unit = {},
    initialSub: String? = null,
    focusAppIconRequest: Int = 0,
    onInitialSubConsumed: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    val scope = rememberCoroutineScope()
    var showProjectHomeConfirm by remember { mutableStateOf(false) }
    var showCourseReminderDialog by remember { mutableStateOf(false) }
    var reminderPrefs by remember { mutableStateOf(CourseReminderStore.loadPrefs(ctx)) }
    var notificationsAllowed by remember { mutableStateOf(CourseReminderNotifier.areNotificationsEnabled(ctx)) }
    var liveUpdatesAllowed by remember { mutableStateOf(CourseReminderNotifier.canPostPromotedNotifications(ctx)) }
    var exactAlarmAllowed by remember { mutableStateOf(CourseReminderNotifier.canScheduleExactAlarms(ctx)) }
    var permissionDeniedHint by remember { mutableStateOf(false) }
    var pendingPermissionAction by remember { mutableStateOf<String?>(null) }

    fun refreshReminderStatus() {
        reminderPrefs = CourseReminderStore.loadPrefs(ctx)
        notificationsAllowed = CourseReminderNotifier.areNotificationsEnabled(ctx)
        liveUpdatesAllowed = CourseReminderNotifier.canPostPromotedNotifications(ctx)
        exactAlarmAllowed = CourseReminderNotifier.canScheduleExactAlarms(ctx)
        if (notificationsAllowed) permissionDeniedHint = false
    }

    DisposableEffect(ctx) {
        val owner = ctx.findLifecycleOwner()
        if (owner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    refreshReminderStatus()
                    if (reminderPrefs.enabled && notificationsAllowed) {
                        CourseReminderCoordinator.triggerRefresh(ctx)
                    }
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        notificationsAllowed = CourseReminderNotifier.areNotificationsEnabled(ctx)
        if (granted) {
            permissionDeniedHint = false
            when (action) {
                "enable" -> {
                    val updated = reminderPrefs.copy(enabled = true)
                    reminderPrefs = updated
                    CourseReminderCoordinator.updatePrefsAndRefresh(ctx, updated)
                }
                "test" -> {
                    val sent = CourseReminderNotifier.postTestReminder(ctx, reminderPrefs)
                    Toast.makeText(
                        ctx,
                        if (sent) "已发送 60 秒本地测试提醒" else "系统通知未开启，无法发送测试提醒",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        } else {
            permissionDeniedHint = true
            if (action == "enable") {
                CourseReminderCoordinator.disableAndCancel(ctx)
                reminderPrefs = CourseReminderStore.loadPrefs(ctx)
            }
            Toast.makeText(ctx, "未授予通知权限，可在系统通知设置中开启", Toast.LENGTH_SHORT).show()
        }
    }

    val onToggleCourseReminder: (Boolean) -> Unit = { targetEnabled ->
        if (!targetEnabled) {
            CourseReminderCoordinator.disableAndCancel(ctx)
            reminderPrefs = CourseReminderStore.loadPrefs(ctx)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !CourseReminderNotifier.hasPostNotificationsPermission(ctx)
        ) {
            pendingPermissionAction = "enable"
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!CourseReminderNotifier.areNotificationsEnabled(ctx)) {
            notificationsAllowed = false
            permissionDeniedHint = true
            Toast.makeText(ctx, "系统通知已被关闭，请先在系统通知设置中开启", Toast.LENGTH_SHORT).show()
        } else {
            permissionDeniedHint = false
            notificationsAllowed = true
            val updated = reminderPrefs.copy(enabled = true)
            reminderPrefs = updated
            CourseReminderCoordinator.updatePrefsAndRefresh(ctx, updated)
        }
    }

    val onUpdateReminderPrefs: (CourseReminderPrefs) -> Unit = { updated ->
        reminderPrefs = updated
        CourseReminderCoordinator.updatePrefsAndRefresh(ctx, updated)
    }

    val onSendTestReminder: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !CourseReminderNotifier.hasPostNotificationsPermission(ctx)
        ) {
            pendingPermissionAction = "test"
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!CourseReminderNotifier.areNotificationsEnabled(ctx)) {
            notificationsAllowed = false
            permissionDeniedHint = true
            Toast.makeText(ctx, "系统通知未开启，无法发送测试提醒", Toast.LENGTH_SHORT).show()
        } else {
            val sent = CourseReminderNotifier.postTestReminder(ctx, reminderPrefs)
            Toast.makeText(
                ctx,
                if (sent) "已发送 60 秒本地测试提醒" else "系统通知未开启，无法发送测试提醒",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val onOpenCourseReminder: () -> Unit = {
        refreshReminderStatus()
        showCourseReminderDialog = true
    }

    val courseReminderSummary = when {
        !reminderPrefs.enabled -> "已关闭（本地课表实时倒计时）"
        !notificationsAllowed -> "已开启 · 需要通知权限"
        else -> "已开启 · 课前 ${reminderPrefs.normalizedLeadMinutes} 分钟"
    }
    // 彩蛋：连点「轻柚」5 次切换开屏摇一摇广告；两次点击间隔超过 1.5 秒重新计数
    var brandClicks by remember { mutableIntStateOf(0) }
    var brandLastClick by remember { mutableLongStateOf(0L) }
    val onBrandClick: () -> Unit = {
        val now = SystemClock.elapsedRealtime()
        brandClicks = if (now - brandLastClick > 1500L) 1 else brandClicks + 1
        brandLastClick = now
        if (brandClicks >= 5) {
            brandClicks = 0
            val enabled = !app.store.loadSplashAd()
            app.store.saveSplashAd(enabled)
            Toast.makeText(
                ctx,
                if (enabled) "开屏摇一摇广告已开启（连点 5 次可关闭）"
                else "开屏摇一摇广告已关闭",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val onProjectHome: () -> Unit = { showProjectHomeConfirm = true }
    val onClearNewsCache: () -> Unit = {
        scope.launch {
            app.newsClient.clearCache()
            Toast.makeText(ctx, "已清除教务通知公共缓存", Toast.LENGTH_SHORT).show()
        }
    }
    // 未配置 ProjectRepo.SLUG 时为 null：此时「项目主页」一行不出现
    val homeUrl = ProjectRepo.homeUrl

    // 平板端 UI（Beta）开关：关闭时即使宽屏也使用手机式覆盖页
    val isWide = TabletUi.enabled.value && LocalConfiguration.current.screenWidthDp >= 600
    if (isWide) {
        // 平板分屏：左 = 设置列表（选中高亮），右 = 详情；默认落在「账号」。
        // 左栏宽度按「屏幕宽」固定（非可用宽）：侧栏收回/展开只平移内容，
        // 内部布局不重排（对齐 Nexio 的 39% 屏宽口径），避免切换时抽搐。
        val screenWidthDp = LocalConfiguration.current.screenWidthDp
        val leftWidth = (screenWidthDp * 0.39f).dp.coerceIn(300.dp, 480.dp)
        var detailKey by rememberSaveable { mutableStateOf("account") }
        LaunchedEffect(initialSub, focusAppIconRequest) {
            if (initialSub != null) {
                detailKey = initialSub
                onInitialSubConsumed()
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(leftWidth).fillMaxHeight()) {
                ScreenScaffold(
                    hideBottomBar = true,
                    overlay = {
                        ProjectHomeConfirmDialog(
                            ctx = ctx,
                            homeUrl = homeUrl,
                            visible = showProjectHomeConfirm,
                            onDismiss = { showProjectHomeConfirm = false },
                        )
                        CourseReminderSettingsDialog(
                            ctx = ctx,
                            visible = showCourseReminderDialog,
                            prefs = reminderPrefs,
                            notificationsAllowed = notificationsAllowed,
                            permissionDeniedHint = permissionDeniedHint,
                            liveUpdatesAllowed = liveUpdatesAllowed,
                            exactAlarmAllowed = exactAlarmAllowed,
                            onToggleEnabled = onToggleCourseReminder,
                            onUpdatePrefs = onUpdateReminderPrefs,
                            onSendTest = onSendTestReminder,
                            onDismiss = { showCourseReminderDialog = false },
                        )
                    },
                ) {
                    SettingsHome(
                        updateChecking = UpdateCenter.checking,
                        onBack = { onNavigate(0) },
                        selectedKey = detailKey,
                        onOpenAccount = { detailKey = "account" },
                        onOpenFeature = { detailKey = "feature" },
                        courseReminderSummary = courseReminderSummary,
                        onOpenCourseReminder = onOpenCourseReminder,
                        onOpenPersonalization = { detailKey = "personalization" },
                        onBrandClick = onBrandClick,
                        projectHomeUrl = homeUrl,
                        onOpenProjectHome = onProjectHome,
                        onOpenLicense = { detailKey = "license" },
                        onCheckUpdate = { UpdateCenter.check(ctx, manual = true) },
                        onClearNewsCache = onClearNewsCache,
                    )
                }
            }
            // Nexio 式发丝分隔线：两栏各自独立滚动
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(0.6.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Box(Modifier.weight(1f).fillMaxHeight()) {
                CompositionLocalProvider(LocalSettingsEmbedded provides true) {
                    when (detailKey) {
                        "account" -> AccountScreen(
                            app = app,
                            onLogout = onLogout,
                            onBack = {},
                        )
                        "feature" -> FeatureDisplayScreen(app = app, onBack = {})
                        "personalization" -> PersonalizeScreen(
                            app = app,
                            onBack = {},
                            focusAppIconRequest = focusAppIconRequest,
                        )
                        "license" -> LicensesScreen(onBack = {})
                    }
                }
            }
        }
        return
    }

    // —— 手机：覆盖式设置页 ——
    var sub by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(initialSub, focusAppIconRequest) {
        if (initialSub != null) {
            sub = initialSub
            onInitialSubConsumed()
        }
    }
    // 二级子页（账号/功能）：覆盖式父页常驻 + 子页浮层，支持跟手预测性返回。
    // 主页「返回」回课表主 tab 交由 MainTabs 外层预测性返回容器接管。
    PredictiveSlideOver(
        childKey = sub,
        onRequestClose = { sub = null },
        parent = {
            ScreenScaffold(
                hideBottomBar = true,
                // 玻璃对话框必须挂主窗口 overlay 槽（Popup 取色错位、捕获层内自采样崩溃）
                overlay = {
                    ProjectHomeConfirmDialog(
                        ctx = ctx,
                        homeUrl = homeUrl,
                        visible = showProjectHomeConfirm,
                        onDismiss = { showProjectHomeConfirm = false },
                    )
                    CourseReminderSettingsDialog(
                        ctx = ctx,
                        visible = showCourseReminderDialog,
                        prefs = reminderPrefs,
                        notificationsAllowed = notificationsAllowed,
                        permissionDeniedHint = permissionDeniedHint,
                        liveUpdatesAllowed = liveUpdatesAllowed,
                        exactAlarmAllowed = exactAlarmAllowed,
                        onToggleEnabled = onToggleCourseReminder,
                        onUpdatePrefs = onUpdateReminderPrefs,
                        onSendTest = onSendTestReminder,
                        onDismiss = { showCourseReminderDialog = false },
                    )
                },
            ) {
                SettingsHome(
                    updateChecking = UpdateCenter.checking,
                    onBack = { onNavigate(0) },
                    selectedKey = null,
                    onOpenAccount = { sub = "account" },
                    onOpenFeature = { sub = "feature" },
                    courseReminderSummary = courseReminderSummary,
                    onOpenCourseReminder = onOpenCourseReminder,
                    onOpenPersonalization = { sub = "personalization" },
                    onBrandClick = onBrandClick,
                    projectHomeUrl = homeUrl,
                    onOpenProjectHome = onProjectHome,
                    onOpenLicense = { sub = "license" },
                    onCheckUpdate = { UpdateCenter.check(ctx, manual = true) },
                    onClearNewsCache = onClearNewsCache,
                )
            }
        },
        child = { key ->
            when (key) {
                "account" -> AccountScreen(
                    app = app,
                    onLogout = {
                        sub = null
                        onLogout()
                    },
                    onBack = { sub = null },
                )

                "feature" -> FeatureDisplayScreen(app = app, onBack = { sub = null })

                "personalization" -> PersonalizeScreen(
                    app = app,
                    onBack = { sub = null },
                    focusAppIconRequest = focusAppIconRequest,
                )

                "license" -> LicensesScreen(onBack = { sub = null })
            }
        },
    )
}

/** 「项目主页」确认对话框：设置主页/分屏左栏共用；未配置仓库时为 null、不弹。 */
@Composable
private fun ProjectHomeConfirmDialog(
    ctx: Context,
    homeUrl: String?,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (homeUrl == null) return
    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "项目主页",
        textString = "是否打开浏览器访问 ${homeUrl.removePrefix("https://")} ？",
        confirmText = "打开",
        onConfirm = {
            runCatching {
                ctx.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(homeUrl),
                    ),
                )
            }.onFailure {
                Toast.makeText(
                    ctx,
                    "无法打开浏览器，请手动访问 ${homeUrl.removePrefix("https://")}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            onDismiss()
        },
        dismissText = "取消",
        onDismiss = onDismiss,
    )
}

/** 设置主页内容：折叠大标题 + 通用/关于两张分组卡 + 脚注。 */
@Composable
private fun SettingsHome(
    updateChecking: Boolean,
    onBack: () -> Unit,
    selectedKey: String?,
    onOpenAccount: () -> Unit,
    onOpenFeature: () -> Unit,
    courseReminderSummary: String,
    onOpenCourseReminder: () -> Unit,
    onOpenPersonalization: () -> Unit,
    onBrandClick: () -> Unit,
    projectHomeUrl: String?,
    onOpenProjectHome: () -> Unit,
    onOpenLicense: () -> Unit,
    onCheckUpdate: () -> Unit,
    onClearNewsCache: () -> Unit,
) {
    SettingsPage(title = "设置", onBack = onBack, expandable = true) {
        Spacer(Modifier.height(8.dp))
        SettingsSectionTitle("通用")
        SettingsCard {
            SettingsMiuixRow(
                title = "账号",
                summary = "管理账号信息",
                icon = MiuixIcons.Symbol.ContactsCircle.toImageVector(),
                accent = SettingsAccents.Blue,
                selected = selectedKey == "account",
                onClick = onOpenAccount,
            )
            SettingsMiuixRow(
                title = "功能",
                summary = "管理 APP 的部分功能与 Beta 特性",
                icon = MiuixIcons.Symbol.Tune.toImageVector(),
                accent = SettingsAccents.Green,
                selected = selectedKey == "feature",
                onClick = onOpenFeature,
            )
            SettingsMiuixRow(
                title = "实时课况",
                summary = courseReminderSummary,
                icon = MiuixIcons.Symbol.Tune.toImageVector(),
                accent = SettingsAccents.Orange,
                onClick = onOpenCourseReminder,
            )
            SettingsMiuixRow(
                title = "个性化（Beta）",
                summary = "自定义壁纸与玻璃背板",
                icon = MiuixIcons.Symbol.SystemPersonalization.toImageVector(),
                accent = SettingsAccents.Purple,
                selected = selectedKey == "personalization",
                onClick = onOpenPersonalization,
            )
        }

        Spacer(Modifier.height(16.dp))
        SettingsSectionTitle("隐私与本机数据")
        SettingsCard {
            SettingsMiuixRow(
                title = "个人数据仅存本机",
                summary = "教务会话 Cookie 加密保存；课表、考试与成绩仅存本机私有目录并禁止云备份，退出登录即彻底清除",
                icon = MiuixIcons.Symbol.ContactsCircle.toImageVector(),
                accent = SettingsAccents.Blue,
                showChevron = false,
            )
            SettingsMiuixRow(
                title = "清除教务通知公共缓存",
                summary = "仅清理教务处新闻与通知缓存，不影响个人课表与登录状态",
                icon = MiuixIcons.Symbol.Document.toImageVector(),
                accent = SettingsAccents.Orange,
                showChevron = false,
                onClick = onClearNewsCache,
            )
        }

        Spacer(Modifier.height(16.dp))
        SettingsSectionTitle("关于")
        SettingsCard {
            SettingsMiuixRow(
                title = "轻柚（QingYou）",
                summary = kAppVersion,
                icon = MiuixIcons.Symbol.Info.toImageVector(),
                accent = SettingsAccents.Gray,
                showChevron = false,
                onClick = onBrandClick,
            )
            if (projectHomeUrl != null) {
                SettingsMiuixRow(
                    title = "项目主页",
                    summary = projectHomeUrl.removePrefix("https://"),
                    icon = MiuixIcons.Symbol.Link.toImageVector(),
                    accent = SettingsAccents.Blue,
                    onClick = onOpenProjectHome,
                )
            }
            SettingsMiuixRow(
                title = "开源许可",
                summary = "第三方组件、MiSans 字体与许可全文",
                icon = MiuixIcons.Symbol.Document.toImageVector(),
                accent = SettingsAccents.Orange,
                selected = selectedKey == "license",
                onClick = onOpenLicense,
            )
            SettingsMiuixRow(
                title = "检查更新",
                summary = if (updateChecking) "检查中…" else "当前 $kAppVersion",
                icon = MiuixIcons.Symbol.SystemUpdate.toImageVector(),
                accent = SettingsAccents.Green,
                onClick = onCheckUpdate,
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "轻柚为个人开源学习项目（基于 HZzzHe/GzmtuView 二次开发，遵循 Apache License 2.0），" +
                "非西南石油大学官方客户端。\n" +
                "所有个人教务数据仅保存在您的手机本地，不经过任何第三方服务器。" +
                "课表、考试、成绩缓存当天有效；如需立即同步最新变动，请在课表或考试页手动刷新。",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onBackgroundVariant,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

/** 近白圆角分组容器：裁剪子项按压高光到圆角内（捕获层子树内仅用色彩级 alpha，不用投影）。 */
@Composable
internal fun SettingsGroup(
    cardColor: Color = settingsCardBase(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cardColor),
        content = content,
    )
}

/** 组内发丝分隔线：左侧缩进对齐标题（行水平内边距）。 */
@Composable
internal fun GroupDivider() {
    HorizontalDivider(
        Modifier.padding(start = 16.dp, end = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** 分组上方的小节标题（灰字，对齐行文字左缘）。 */
@Composable
internal fun SectionLabel(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        modifier = Modifier.padding(start = 16.dp, bottom = 10.dp),
    )
}

/**
 * 纯文字设置行：标题（+可选副标题）+ 浅灰 chevron 或自定义 trailing（如开关）。
 * 点按高光用色彩级 alpha（[MutableInteractionSource] 驱动），不使用涟漪/投影。
 * [titleColor] 覆盖标题色（如退出登录用 error）。
 */
@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    titleColor: Color? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressBg by animateFloatAsState(if (pressed && onClick != null) 0.05f else 0f, tween(140))
    Row(
        Modifier
            .fillMaxWidth()
            .then(modifier)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null) { onClick() }
                } else {
                    Modifier
                },
            )
            .background(scheme.onSurface.copy(alpha = pressBg))
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor ?: scheme.onSurface,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 12.5.sp,
                    color = scheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
            }
        }
        when {
            trailing != null -> {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
            showChevron -> {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Outlined.ChevronRight,
                    null,
                    Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}

/** 复制文本到剪贴板。 */
fun Context.copyToClipboard(label: String, text: String) {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

/** 实时课况可滚动设置对话框：开关、提前量、分阶段控制、锁屏隐私、Live Updates、精确闹钟与 60 秒本地测试。 */
@Composable
private fun CourseReminderSettingsDialog(
    ctx: Context,
    visible: Boolean,
    prefs: CourseReminderPrefs,
    notificationsAllowed: Boolean,
    permissionDeniedHint: Boolean,
    liveUpdatesAllowed: Boolean,
    exactAlarmAllowed: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onUpdatePrefs: (CourseReminderPrefs) -> Unit,
    onSendTest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isLight = !isSystemInDarkTheme()
    val switchBackdrop = if (isLight) Color(0xFFFAFAFA) else Color(0xFF121212)
    val textPrimary = if (isLight) Color(0xFF111111) else Color(0xFFF5F5F5)
    val textSecondary = textPrimary.copy(alpha = 0.65f)
    val dividerColor = textPrimary.copy(alpha = 0.10f)
    val accent = MaterialTheme.colorScheme.primary
    val committedLeadMinutes = prefs.normalizedLeadMinutes
    var draftLeadMinutes by remember(visible, committedLeadMinutes) {
        mutableIntStateOf(committedLeadMinutes)
    }
    var lastPersistedLeadMinutes by remember(visible, committedLeadMinutes) {
        mutableIntStateOf(committedLeadMinutes)
    }

    fun commitLeadMinutes(target: Int) {
        val clamped = target.coerceIn(
            CourseReminderPrefs.MIN_LEAD_MINUTES,
            CourseReminderPrefs.MAX_LEAD_MINUTES,
        )
        draftLeadMinutes = clamped
        if (clamped != lastPersistedLeadMinutes) {
            lastPersistedLeadMinutes = clamped
            onUpdatePrefs(prefs.copy(leadMinutes = clamped))
        }
    }

    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "实时课况",
        textMaxHeight = 460.dp,
        confirmText = "完成",
        onConfirm = onDismiss,
        text = {
            ReminderSwitchRow(
                title = "启用实时课况",
                subtitle = "仅依据本机缓存课表展示常驻倒计时，无联网与后台轮询；关闭后立即取消全部闹钟与通知",
                checked = prefs.enabled,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = onToggleEnabled,
            )

            if (permissionDeniedHint || (prefs.enabled && !notificationsAllowed)) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                        .padding(12.dp),
                ) {
                    Text(
                        "未获得系统通知权限，实时课况无法展示。请前往系统通知设置允许本应用发送通知。",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                    ReminderActionChip(
                        label = "前往系统通知设置",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { CourseReminderNotifier.openAppNotificationSettings(ctx) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "课前提醒提前量",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = textPrimary,
                )
                Text(
                    "${draftLeadMinutes} 分钟",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "仅对每段连堂首节生效，相邻短课间不重复发送课前提醒",
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            val canDecreaseLead = draftLeadMinutes > CourseReminderPrefs.MIN_LEAD_MINUTES
            val canIncreaseLead = draftLeadMinutes < CourseReminderPrefs.MAX_LEAD_MINUTES
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReminderStepButton(
                    icon = Icons.Outlined.Remove,
                    contentDescription = "减少课前提醒提前量 1 分钟",
                    clickLabel = "减少 1 分钟",
                    enabled = canDecreaseLead,
                    tint = textPrimary,
                    onClick = { commitLeadMinutes(draftLeadMinutes - 1) },
                )
                Slider(
                    value = draftLeadMinutes.toFloat(),
                    onValueChange = { raw ->
                        draftLeadMinutes = raw.roundToInt().coerceIn(
                            CourseReminderPrefs.MIN_LEAD_MINUTES,
                            CourseReminderPrefs.MAX_LEAD_MINUTES,
                        )
                    },
                    onValueChangeFinished = { commitLeadMinutes(draftLeadMinutes) },
                    valueRange = CourseReminderPrefs.MIN_LEAD_MINUTES.toFloat()..CourseReminderPrefs.MAX_LEAD_MINUTES.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = textPrimary.copy(alpha = 0.14f),
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = "课前提醒提前量滑块"
                            stateDescription = "${draftLeadMinutes} 分钟"
                        },
                )
                ReminderStepButton(
                    icon = Icons.Outlined.Add,
                    contentDescription = "增加课前提醒提前量 1 分钟",
                    clickLabel = "增加 1 分钟",
                    enabled = canIncreaseLead,
                    tint = textPrimary,
                    onClick = { commitLeadMinutes(draftLeadMinutes + 1) },
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${CourseReminderPrefs.MIN_LEAD_MINUTES} 分钟",
                    fontSize = 11.sp,
                    color = textSecondary,
                )
                Text(
                    "${CourseReminderPrefs.MAX_LEAD_MINUTES} 分钟",
                    fontSize = 11.sp,
                    color = textSecondary,
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            Text(
                "提醒阶段",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            ReminderSwitchRow(
                title = "课前准备",
                subtitle = "首节课前或长间隔后的课前倒计时",
                checked = prefs.notifyPreClass,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(notifyPreClass = it)) },
            )
            Spacer(Modifier.height(6.dp))
            ReminderSwitchRow(
                title = "上课中",
                subtitle = "逐节显示当前课程、地点与下课倒计时",
                checked = prefs.notifyInClass,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(notifyInClass = it)) },
            )
            Spacer(Modifier.height(6.dp))
            ReminderSwitchRow(
                title = "短课间（≤20 分钟）",
                subtitle = "课间倒计时并提示下节课程与教室；长间隔保持静默",
                checked = prefs.notifyBreak,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(notifyBreak = it)) },
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            ReminderSwitchRow(
                title = "锁屏隐藏课程详情",
                subtitle = "默认开启：锁屏仅显示通用课况，隐藏课程名称与教室",
                checked = prefs.redactOnLockScreen,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(redactOnLockScreen = it)) },
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            val liveSupported = CourseReminderNotifier.isLiveUpdateSupported()
            val liveStatusText = when {
                !liveSupported -> "当前系统低于 Android 16，将自动使用标准常驻通知"
                liveUpdatesAllowed -> "Android 16 实时更新已授权，开启后将优先请求系统实时更新展示"
                else -> "Android 16 实时更新尚未授权，开启后在未授权时自动回退标准常驻通知"
            }
            ReminderSwitchRow(
                title = "系统实时更新（Live Updates）",
                subtitle = liveStatusText,
                checked = prefs.preferPromotedLiveUpdate,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(preferPromotedLiveUpdate = it)) },
            )
            if (liveSupported && !liveUpdatesAllowed) {
                Spacer(Modifier.height(6.dp))
                ReminderActionChip(
                    label = "前往实时更新设置",
                    tint = accent,
                    onClick = { CourseReminderNotifier.openLiveUpdateSettings(ctx) },
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            val exactStatusText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (exactAlarmAllowed) {
                    "系统精确闹钟已授权；关闭时使用省电定时，熄屏或省电模式下可能存在数分钟延迟"
                } else {
                    "默认使用省电定时（熄屏或省电模式下可能延迟数分钟）；尚未授予精确闹钟权限，开启后将自动回退省电定时"
                }
            } else {
                "关闭时使用省电定时，熄屏或省电模式下可能延迟数分钟；开启后使用系统精确定时"
            }
            ReminderSwitchRow(
                title = "精确定时提醒（可选）",
                subtitle = exactStatusText,
                checked = prefs.useExactAlarm,
                switchBackdrop = switchBackdrop,
                titleColor = textPrimary,
                subtitleColor = textSecondary,
                onCheckedChange = { onUpdatePrefs(prefs.copy(useExactAlarm = it)) },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactAlarmAllowed) {
                Spacer(Modifier.height(6.dp))
                ReminderActionChip(
                    label = "前往精确闹钟设置",
                    tint = accent,
                    onClick = { CourseReminderNotifier.openExactAlarmSettings(ctx) },
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReminderActionChip(
                    label = "通知渠道设置",
                    tint = textPrimary,
                    modifier = Modifier.weight(1f),
                    onClick = { CourseReminderNotifier.openChannelSettings(ctx) },
                )
                ReminderActionChip(
                    label = "系统通知设置",
                    tint = textPrimary,
                    modifier = Modifier.weight(1f),
                    onClick = { CourseReminderNotifier.openAppNotificationSettings(ctx) },
                )
            }
            Spacer(Modifier.height(8.dp))
            ReminderActionChip(
                label = "发送 60 秒本地测试提醒",
                tint = accent,
                modifier = Modifier.fillMaxWidth(),
                onClick = onSendTest,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "测试提醒使用独立通知 ID 并遵循锁屏隐私设置，不会触发或改动课程定时。",
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = textSecondary,
            )
        },
    )
}

@Composable
private fun ReminderSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    switchBackdrop: Color,
    titleColor: Color,
    subtitleColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = subtitleColor,
            )
        }
        Spacer(Modifier.width(12.dp))
        LiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            backdropColor = switchBackdrop,
        )
    }
}

@Composable
private fun ReminderStepButton(
    icon: ImageVector,
    contentDescription: String,
    clickLabel: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = if (enabled) 0.10f else 0.04f))
            .border(
                0.6.dp,
                tint.copy(alpha = if (enabled) 0.22f else 0.08f),
                RoundedCornerShape(10.dp),
            )
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = clickLabel,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = tint.copy(alpha = if (enabled) 1f else 0.30f),
        )
    }
}

@Composable
private fun ReminderActionChip(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.10f))
            .border(0.6.dp, tint.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}