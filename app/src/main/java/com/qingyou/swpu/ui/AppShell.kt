package com.qingyou.swpu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ViewTimeline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.Haptics
import com.qingyou.swpu.ui.wallpaper.Wallpaper
import com.qingyou.swpu.ui.glass.LocalAppBackdrop
import com.qingyou.swpu.ui.glass.KyantMiuixBackdrop
import com.qingyou.swpu.ui.glass.LocalMiuixBackdrop
import com.qingyou.swpu.ui.glass.LocalPageBackgroundBackdrop
import com.qingyou.swpu.ui.glass.PageBackgroundBackdrop
import com.qingyou.swpu.ui.glass.QuickWeekSwipeStep
import com.qingyou.swpu.ui.glass.SyncSpinnerButton
import com.qingyou.swpu.ui.glass.WeekQuickBar
import com.qingyou.swpu.ui.glass.WeekQuickBarState
import com.qingyou.swpu.ui.schedule.SchedulePageCache
import com.qingyou.swpu.ui.sync.DailySync
import com.qingyou.swpu.ui.sync.SyncPhase
import com.qingyou.swpu.ui.theme.appPageBase
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.material.GlassColorBlendMode
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import kotlin.math.roundToInt

/** 导航项定义（底栏共用；选中/未选中同一图标）。 */
data class NavDest(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

/** 底栏导航项：课表 / 考试 / 工具箱。 */
val NavDests: List<NavDest> = listOf(
    NavDest("课表", Icons.Filled.ViewTimeline, Icons.Filled.ViewTimeline),
    NavDest("考试", Icons.Filled.Assignment, Icons.Filled.Assignment),
    NavDest("工具箱", Icons.Filled.Handyman, Icons.Filled.Handyman),
)

/** 底栏尾部槽位：搜索圆钮 / 「同步中」模块（接力动画期间为空，让旧件先退场）。 */
private enum class BarTrailing { None, Search, Sync }

/** 尾部槽接力间隔：等前一件的退场弹簧大致落定，再让后一件入场。 */
private const val BarTrailingHandoffMs = 380L

/**
 * 页面 → 外壳的注册桥：页面通过 [ScreenScaffold] 把自己的浮层/底栏显隐
 * 注册到这个单例上；玻璃外壳（AppScreen）在 MainTabs 层单实例持有，
 * 因此底栏/顶栏浮层不随页面切换重建——切页动画与滑块动效互不干扰。
 */
class PageHost(
    /** 顶栏「更多」按钮的弹层锚：外壳统一创建，课表页按钮经 [glassPopupAnchor] 挂接 */
    val moreAnchor: GlassPopupAnchor = GlassPopupAnchor(),
) {
    var hideBottomBar: Boolean by mutableStateOf(false)
    /** 覆盖页在宽屏下是否铺不透明纯底（设置页 true；工具箱及子页 false，允许透出全局壁纸） */
    var opaqueBackdrop: Boolean by mutableStateOf(true)
    /** 玻璃对话框显示期间临时隐藏底栏（压暗层不覆盖玻璃浮层，直接退场更干净） */
    var dialogActive: Boolean by mutableStateOf(false)

    /** 打开全局「更多」菜单（顶栏/侧栏右上角共用），由外壳注入实现 */
    var openMore: (GlassPopupAnchor) -> Unit = {}

    // —— 浮层槽：多贡献者 ——
    // 平板分屏下左右两栏各有自己的对话框（左栏「项目主页」/右栏「退出登录」），
    // 单槽会被后注册者覆盖，故按页内实例分槽；外壳按注册顺序逐层组合。
    private val overlays = mutableMapOf<Any, @Composable () -> Unit>()
    private var overlayRevision by mutableIntStateOf(0)

    fun putOverlay(owner: Any, content: (@Composable () -> Unit)?) {
        val prev = overlays[owner]
        when {
            content == null -> if (prev != null) {
                overlays.remove(owner)
                overlayRevision++
            }
            prev !== content -> {
                overlays[owner] = content
                overlayRevision++
            }
        }
    }

    /** 外壳浮层槽：先订阅版本号，再逐层调用各页注册的浮层。 */
    @Composable
    fun OverlaySlot() {
        overlayRevision
        overlays.values.toList().forEach { it() }
    }
}

val LocalPageHost = staticCompositionLocalOf<PageHost> { error("PageHost not provided") }

/**
 * 为 true 时 [ScreenScaffold] 不从 [PageHost] 注册浮层/底栏。
 * 用于「父页常驻 + 子页浮层」的预测性返回容器：子页可见期间抑制父页注册，
 * 子页关闭后本地值翻回 false，父页 SideEffect 随之重跑并重新注册。
 */
val LocalHostSuppressed = compositionLocalOf<Boolean> { false }

/**
 * 宽屏 NavigationRail 的展开进度（0 折叠胶囊 … 1 展开面板）。
 * 顶栏标题在折叠胶囊覆盖期间按此淡出；Miuix [top.yukonga.miuix.kmp.glass.GlassTopAppBar]
 * 在绘制阶段读取，自定义玻璃顶栏在组合阶段读取。
 */
val LocalNavRailTitleAlpha = compositionLocalOf<() -> Float> { { 1f } }

/**
 * 页面级外壳：注册浮层/底栏显隐到 [PageHost]，然后直接绘制页面内容。
 * 玻璃捕获层、底栏、顶栏浮层由上层 [AppScreen] 单实例提供。
 */
@Composable
fun ScreenScaffold(
    overlay: @Composable () -> Unit = {},
    hideBottomBar: Boolean = false,
    opaqueBackdrop: Boolean = true,
    content: @Composable () -> Unit,
) {
    val host = LocalPageHost.current
    val suppressed = LocalHostSuppressed.current
    // 页内实例身份：浮层按它分槽，切页动画期间父子页各自保留、互不覆盖
    val overlayOwner = remember { Any() }
    SideEffect {
        if (!suppressed) {
            host.hideBottomBar = hideBottomBar
            host.opaqueBackdrop = opaqueBackdrop
            host.putOverlay(overlayOwner, overlay)
        } else {
            host.putOverlay(overlayOwner, null)
        }
    }
    DisposableEffect(overlayOwner) {
        onDispose { host.putOverlay(overlayOwner, null) }
    }
    content()
}

/**
 * 宽屏侧栏展开期间为 true：搜索/设置入口已由侧栏承担，页内重复入口
 * （顶栏「更多」、浮动搜索圆钮）据此让位；侧栏收起时回到页内，两种形态都可达。
 */
val LocalNavRailHostsActions = compositionLocalOf { false }

// 侧栏面板布局（对齐 Miuix GlassNavigationRail 的私有排版常量，升级 Miuix 时核对）：
// 展开面板左边距 12dp、宽 250dp；头部按钮内边距上 12dp（左右各 16dp）。
private val RailHeaderActionPaddingStart = 16.dp
private val RailHeaderActionPaddingTop = 12.dp
private val RailHeaderActionSize = 44.dp

/** 侧栏右上角「更多」的淡入起点（形变进度）：面板展开过半后随进度浮现。 */
private const val RailMoreFadeStart = 0.35f

/**
 * 玻璃外壳（MainTabs 层单实例）：捕获层 + 顶栏浮层 + 浮层槽 + 玻璃底栏。
 * [body] 为页面切换动画与页面内容（内含各页 ScreenScaffold）。
 * 注意：drawBackdrop 的玻璃组件绝不能位于捕获层(layerBackdrop 标记的子树)内部，
 * 否则渲染树自引用 → RenderThread 栈溢出 SIGSEGV。
 */
@Composable
fun AppScreen(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenTools: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onOpenNews: () -> Unit = {},
    onRelogin: () -> Unit = {},
    bottomBarSuppressed: Boolean = false,
    /** 覆盖页打开时的侧栏高亮项（如设置页高亮「设置」）；null = 跟随 [selectedIndex] */
    railSelectedIndex: Int? = null,
    items: List<NavDest> = NavDests,
    fullScreenOverlay: @Composable () -> Unit = {},
    body: @Composable () -> Unit,
) {
    // 顶栏「更多」（手机/侧栏收起）与侧栏右上角「更多」各自的弹层锚：
    // 两者共用一份全局菜单，打开时按入口切换锚点
    val topMoreAnchor = rememberGlassPopupAnchor()
    val railMoreAnchor = rememberGlassPopupAnchor()
    val host = remember(topMoreAnchor) { PageHost(topMoreAnchor) }
    val overflow = remember { OverflowMenuState() }
    SideEffect {
        host.openMore = { anchor ->
            overflow.open(
                anchor = anchor,
                // 侧栏已提供「设置」入口时，菜单里不再重复
                includeSettings = anchor !== railMoreAnchor,
            )
        }
    }
    val realBackdrop = rememberLayerBackdrop()
    // 二级页（hideBottomBar）也有玻璃对话框：必须恒用真实捕获层，
    // 空 backdrop 会让对话框玻璃全透明（退出登录对话框渲染异常的根因）
    val backdrop = realBackdrop
    // Miuix 组件直接采样同一份 kyant 捕获层，不重复录制页面
    val miuixBackdrop = remember(backdrop) { KyantMiuixBackdrop(backdrop) }
    // 宽屏（≥600dp，对齐 Nexio 的 isTabletWidth）改用玻璃侧栏：底栏整条退场，
    // 内容区在布局阶段让出展开面板；折叠胶囊居顶栏中央时页面标题淡出（官方示例同款）。
    // 默认展开口径同官方示例：≥1200dp 展开，否则折叠（竖屏平板/横屏手机收起成顶栏胶囊）。
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    // 平板端 UI 是 Beta 开关（默认关）：关闭时宽屏也保持手机式布局（底栏 + 覆盖页）
    val isWide = TabletUi.enabled.value && screenWidthDp >= 600
    val expandRailByDefault = screenWidthDp >= 1200
    val railState = rememberGlassNavigationRailState(initialExpanded = expandRailByDefault)
    LaunchedEffect(expandRailByDefault) { railState.expanded = expandRailByDefault }
    val railVisible = isWide && selectedIndex in items.indices
    // 侧栏展开时搜索/设置入口收进侧栏；收起成顶栏胶囊时（次级项不可达）回到页内入口
    val railHostsActions = railVisible && railState.expanded
    val navRailTitleAlpha: () -> Float = remember(railVisible, railState) {
        { if (railVisible) railState.progress else 1f }
    }
    // 侧栏面板与 Toggle 用同一套窗口 insets（systemBars + 说明栏 + 挖孔）
    val railInsets = WindowInsets.systemBars
        .union(WindowInsets.captionBar)
        .union(WindowInsets.displayCutout)
    // 内容让位（对齐 Nexio）：布局只按「展开布尔」重排一次，形变期间只做连续布局偏移。
    // 逐帧重排会让页面/覆盖层/捕获层在不同帧以不同宽度绘制，撕帧露出父页（闪过课表）。
    // 竖屏展开是叠层语义（面板浮在内容上），内容不让位。
    val isPortrait = LocalConfiguration.current.screenHeightDp > screenWidthDp
    val fullRailInsetPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        (GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth).toPx()
    }
    val railInsetModifier = if (railVisible) {
        Modifier
            .layout { measurable, constraints ->
                // 只跟展开布尔：一次伸缩只在这里重排一次
                val padPx = if (railState.expanded && !isPortrait) fullRailInsetPx.roundToInt() else 0
                val placeable = measurable.measure(constraints.offset(horizontal = -padPx))
                layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(padPx, 0) }
            }
            .offset {
                // 视觉左缘随形变进度连续滑动；减去当前布局让位补掉状态切换那一帧的跳变
                // （正反两个方向都成立）。竖屏不让位，恒为 0。
                val layoutPadPx = if (railState.expanded && !isPortrait) fullRailInsetPx.roundToInt() else 0
                val visualLeftPx = if (isPortrait) 0f else fullRailInsetPx * railState.progress.coerceIn(0f, 1f)
                IntOffset((visualLeftPx - layoutPadPx).roundToInt(), 0)
            }
    } else {
        Modifier
    }
    // 尾部槽位（搜索 / 同步中）接力：手机挂在玻璃底栏，宽屏挂在右下浮动圆钮
    val syncing = DailySync.phase.value == SyncPhase.Syncing
    var trailingMode by remember { mutableStateOf(BarTrailing.Search) }
    LaunchedEffect(syncing) {
        if (syncing) {
            if (trailingMode != BarTrailing.Sync) {
                trailingMode = BarTrailing.None
                delay(BarTrailingHandoffMs)
                trailingMode = BarTrailing.Sync
            }
        } else if (trailingMode == BarTrailing.Sync) {
            trailingMode = BarTrailing.None
            delay(BarTrailingHandoffMs)
            trailingMode = BarTrailing.Search
        }
    }
    // 此刻屏幕下缘画的是不是壁纸：底栏的深浅样式跟着它。
    // 未开全局背板且不在课表页时底栏背后是页面实底，必须回落到系统主题。
    val backdropIsWallpaper =
        Wallpaper.shown && (Wallpaper.global.value || selectedIndex == 0)
    // 页面内玻璃（顶栏「更多」）的采样源：底色/壁纸/压暗与背板同构，
    // 不在一棵捕获层里，玻璃材质才有真实背景可配色（深色模式不再是一块灰）。
    val scheme = MaterialTheme.colorScheme
    val bgBaseColor = rememberUpdatedState(appPageBase())
    // 程序化背板用「展示用壁纸」（预烘模糊）：与页面同一张图，模糊口径一致
    val bgWallpaper = rememberUpdatedState(
        if (backdropIsWallpaper) {
            Wallpaper.displayBitmap.value ?: Wallpaper.bitmap.value
        } else {
            null
        },
    )
    val windowSizePx = LocalWindowInfo.current.containerSize
    val pageBackgroundBackdrop = remember(windowSizePx) {
        PageBackgroundBackdrop(
            windowSizePx = windowSizePx,
            baseColor = { bgBaseColor.value },
            wallpaper = { bgWallpaper.value },
            dim = { Wallpaper.dim.value },
        )
    }
    // 覆盖页的侧栏底色：页面此时是中性基色（设置族/工具箱），不带壁纸。
    // 空 backdrop 会让 Miuix 退回 surfaceContainer（偏蓝灰，与页面底色明显不同），
    // 这里喂一份「纯页面基色」背景，让侧栏玻璃与页面同底。
    val chromeSolidBackdrop = remember(windowSizePx) {
        PageBackgroundBackdrop(
            windowSizePx = windowSizePx,
            baseColor = { bgBaseColor.value },
            wallpaper = { null },
            dim = { 0f },
        )
    }
    val chromeSolidMiui = remember(chromeSolidBackdrop) {
        KyantMiuixBackdrop(chromeSolidBackdrop)
    }
    // 覆盖页（设置/工具箱）统一「不显示背景」：侧栏换页面基色实底材质——不折射内容、
    // 与页面同一底色（玻璃纯色层 alpha=1 直接覆盖采样，只保留边缘光与阴影）。
    val chromePageBase = appPageBase()
    val solidRailMaterial = remember(chromePageBase) {
        GlassMaterial(
            blurRadius = 0.dp,
            first = GlassColorLayer(chromePageBase, GlassColorBlendMode.SrcOver),
        )
    }

    CompositionLocalProvider(
        LocalPageHost provides host,
        LocalAppBackdrop provides backdrop,
        LocalMiuixBackdrop provides miuixBackdrop,
        LocalPageBackgroundBackdrop provides pageBackgroundBackdrop,
        LocalNavRailTitleAlpha provides navRailTitleAlpha,
        LocalNavRailHostsActions provides railHostsActions,
    ) {
        Box(Modifier.fillMaxSize()) {
            // 捕获层：页面内容。白底必须作为捕获层的【子节点】绘制——挂在
            // layerBackdrop 同一节点之前的 background 不会被记录，
            // 底栏区域透明像素会被亮度映射判为"黑"致玻璃发灰
            Box(Modifier.fillMaxSize().layerBackdrop(realBackdrop)) {
                val wp = if (backdropIsWallpaper) {
                    Wallpaper.displayBitmap.value ?: Wallpaper.bitmap.value
                } else {
                    null
                }
                // 必须是【不透明底 → 壁纸图 → 色彩级压暗遮罩】三层正常绘制：
                // 遮罩不能用 Modifier.alpha/离屏层（HyperOS 3 会丢），也不能留透明像素。
                // 壁纸模糊已在 [Wallpaper.displayBitmap] 预烘，这里不做逐帧 GPU 模糊。
                Box(Modifier.fillMaxSize().background(appPageBase()))
                if (wp != null) {
                    Image(
                        bitmap = wp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // 压暗遮罩恒为黑色：浅色下拿 surface 会变成「压白」，壁纸直接洗成白雾
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = Wallpaper.dim.value)))
                }
                // 覆盖页（设置/工具箱）统一「不显示背景」：页面底色铺满全屏（含侧栏下），
                // 只有内容避让（Nexio 同款）——侧栏展开/收起时露出的区域与页面同色，不突兀。
                // 只在侧栏在场（平板形态）时铺实底：手机布局的覆盖页靠页面自身实底，
                // 若这里按 hideBottomBar 立即盖底，覆盖页滑动进出期间壁纸会被整屏瞬隐/回弹。
                if (host.hideBottomBar && railVisible && host.opaqueBackdrop) {
                    Box(Modifier.fillMaxSize().background(chromePageBase))
                }
    // 顶栏已合并进页面 body（GlassTopBar 页内常驻），body 恒全屏：
                // 消除"独立顶部区域"，push/切页动画时顶栏跟随页面运动
                Box(
                    Modifier.fillMaxSize().then(railInsetModifier),
                    contentAlignment = Alignment.TopStart,
                ) {
                    // 页面切换动画在此层内：底栏/顶栏浮层不受动画影响
                    body()
                }
            }
            // 宽屏玻璃侧栏：覆盖页面的浮层（在捕获层之外采样），展开时内容已让位；
            // 排在浮层槽之前，菜单/对话框盖住侧栏（对齐 Nexio 的层序）。
            if (railVisible) {
                // 次级分区（搜索/设置）：Miuix 组件在展开面板内以分隔线隔开主分区，
                // 排布对齐 Nexio 的分区式侧栏；收起成胶囊时次项不可达，入口回落到页内。
                // 图标用 Miuix 变量符号，与侧栏和底栏的组件语言一致。
                val searchSymbol = MiuixIcons.Symbol.Search.toImageVector()
                val settingsSymbol = MiuixIcons.Symbol.Settings.toImageVector()
                val secondaryItems = remember(items.size, searchSymbol, settingsSymbol) {
                    buildList {
                        add(
                            GlassNavigationItem(
                                icon = searchSymbol,
                                label = "搜索",
                                contentDescription = "搜索",
                            )
                        )
                        add(
                            GlassNavigationItem(
                                icon = settingsSymbol,
                                label = "设置",
                                contentDescription = "设置",
                            )
                        )
                    }
                }
                GlassNavigationRail(
                    items = items.map {
                        GlassNavigationItem(
                            icon = it.icon,
                            label = it.label,
                            contentDescription = it.label,
                        )
                    },
                    secondaryItems = secondaryItems,
                    // 覆盖页打开时按调用方指定的次级项高亮（设置页 → 「设置」项）
                    selectedIndex = railSelectedIndex ?: selectedIndex,
                    onSelect = { index ->
                        when (index) {
                            items.size -> {
                                Haptics.tap()
                                onSearch()
                            }
                            items.size + 1 -> {
                                Haptics.tap()
                                onOpenSettings()
                            }
                            else -> {
                                if (index != selectedIndex) Haptics.tap()
                                onSelect(index)
                            }
                        }
                    },
                    // 覆盖页（设置/工具箱）统一不显示背景：喂纯基色采样 + 页面基色实底材质，
                    // 不折射背景、与页面同底；普通页面仍采样实时内容（玻璃折射）。
                    backdrop = if (host.hideBottomBar && host.opaqueBackdrop) chromeSolidMiui else miuixBackdrop,
                    material = if (host.hideBottomBar && host.opaqueBackdrop) {
                        solidRailMaterial
                    } else {
                        GlassNavigationRailDefaults.material()
                    },
                    state = railState,
                    modifier = Modifier.fillMaxSize(),
                    // 与底栏同一套中性墨色：选中靠指示器，未选中降一档透明度
                    selectedColor = MiuixTheme.colorScheme.onSurfaceContainer,
                    unselectedColor = MiuixTheme.colorScheme.onSurfaceContainer.copy(alpha = 0.6f),
                )
                // 面板右上角「更多」：对齐 Nexio 侧栏右上角的头部动作位（Toggle 在左上，
                // 更多在对称的右上角）。全局菜单入口——考试等任意页面都能打开。
                // 与 Nexio 同款机制：按钮全程随展开进度沿面板右缘行进（layout 期读进度），
                // 后半段随进度淡入——不再等形变落定才突然出现。
                val railMoreComposed by remember(railState) {
                    derivedStateOf { railState.progress > RailMoreFadeStart }
                }
                if (railMoreComposed) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val expandedStartPx = with(density) {
                        GlassNavigationRailDefaults.Margin.toPx()
                    }
                    val expandedWidthPx = with(density) {
                        GlassNavigationRailDefaults.ExpandedWidth.toPx()
                    }
                    val rightInsetPx = with(density) {
                        (RailHeaderActionPaddingStart + RailHeaderActionSize).toPx()
                    }
                    val topPx = with(density) {
                        (GlassNavigationRailDefaults.CollapsedTop +
                            RailHeaderActionPaddingTop).toPx()
                    }
                    Box(Modifier.fillMaxSize().windowInsetsPadding(railInsets)) {
                        Box(
                            Modifier
                                .offset {
                                    val p = railState.progress.coerceIn(0f, 1f)
                                    val collapsedStartPx = railState.collapsedStart.toPx()
                                    val collapsedWidthPx = railState.collapsedWidth.toPx()
                                    val panelStartPx = collapsedStartPx +
                                        (expandedStartPx - collapsedStartPx) * p
                                    val panelWidthPx = collapsedWidthPx +
                                        (expandedWidthPx - collapsedWidthPx) * p
                                    IntOffset(
                                        (panelStartPx + panelWidthPx - rightInsetPx).roundToInt(),
                                        topPx.roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    val p = railState.progress.coerceIn(0f, 1f)
                                    alpha = ((p - RailMoreFadeStart) / (1f - RailMoreFadeStart))
                                        .coerceIn(0f, 1f)
                                },
                        ) {
                            GlassIconButton(
                                onClick = {
                                    Haptics.tap()
                                    host.openMore(railMoreAnchor)
                                },
                                modifier = Modifier.glassPopupAnchor(
                                    railMoreAnchor,
                                    cornerRadius = RailHeaderActionSize / 2,
                                ),
                                // 面板已是玻璃：按钮只留图标与按压反馈，不再叠一层表面
                                inheritTopBarMaterial = false,
                                surfaceAlpha = 0f,
                                shadow = null,
                                size = RailHeaderActionSize,
                            ) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    "更多",
                                    Modifier
                                        .size(24.dp)
                                        .glassPopupAnchorContent(railMoreAnchor),
                                    tint = MiuixTheme.colorScheme.onSurfaceContainer,
                                )
                            }
                        }
                    }
                }
            }
            // 通用玻璃浮层槽（菜单/对话框等，主窗口坐标）：多页多槽，
            // 全局「更多」菜单叠在最上层（盖住侧栏与页面浮层）
            Box(Modifier.fillMaxSize()) {
                host.OverlaySlot()
                AppOverflowMenu(
                    state = overflow,
                    topAnchor = topMoreAnchor,
                    railAnchor = railMoreAnchor,
                    onDismiss = { overflow.close() },
                    onOpenSettings = onOpenSettings,
                    onOpenTools = onOpenTools,
                    onOpenCalendar = onOpenCalendar,
                    onOpenNews = onOpenNews,
                )
                GlassDialog(
                    visible = SessionGuard.expiredPrompt.value,
                    onDismissRequest = { SessionGuard.clear() },
                    title = "登录已失效，请重新登录",
                    textString = "教务会话可能因长时间未使用、系统维护或其他设备登录而失效。\\n\\n" +
                        "重新登录即可恢复同步课表、考试、成绩与查询空闲教室，本机已缓存的数据不会丢失。",
                    confirmText = "去重新登录",
                    onConfirm = {
                        SessionGuard.clear()
                        onRelogin()
                    },
                    dismissText = "稍后",
                    onDismiss = { SessionGuard.clear() },
                )
            }
            // 玻璃底栏（单实例，不随页面切换重建）：Miuix GlassNavigationBar，
            // 排版对齐 Nexio——居中「胶囊 + 间距 + 圆钮」组，单 tab 占屏 0.21，
            // 胶囊 2 tab、右侧独立搜索圆钮；玻璃直接采样页面捕获层，滚动内容可折射。
            // 工具箱不在底栏（selectedIndex 越界即整条退场），视觉上仍是全屏页。
            // 宽屏整条替换为 GlassNavigationRail（上方浮层），底栏只在手机宽度绘制。
            if (!isWide) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                val searchSize = 54.dp
                val actionGap = GlassNavigationBarDefaults.ActionSpacing
                val barWidth = (maxWidth * 0.62f + actionGap + searchSize).coerceAtMost(maxWidth - 24.dp)
                val barVisible = !host.hideBottomBar && !host.dialogActive && !bottomBarSuppressed &&
                    selectedIndex in items.indices
                // 课表页（selectedIndex == 0）默认把底栏收成右下角「三」圆钮，避免遮挡 10-12 节晚课；
                // 点击圆钮弹性展开完整底栏，点空白处、切换页面或按返回自动收起；其他主页面常驻展开。
                var scheduleBarExpanded by remember { mutableStateOf(false) }
                LaunchedEffect(selectedIndex, barVisible) {
                    if (selectedIndex != 0 || !barVisible) {
                        scheduleBarExpanded = false
                    }
                }
                val fullBarVisible = barVisible && (selectedIndex != 0 || scheduleBarExpanded)
                // 官方组件把缩小/淡出/模糊做在整条布局的离屏层里，层边界会把阴影裁成方框，
                // 动画结束、层释放时整块阴影才出现（和对话框阴影同源）。这里由外层统一
                // 驱动动画，并给离屏层设 outsets：记录范围包含阴影（≈8dp）与模糊半径。
                val layerOutsets = remember {
                    val reach = 26.dp
                    LayerOutsets(left = reach, top = reach, right = reach, bottom = reach)
                }
                val showScale = remember {
                    Animatable(if (fullBarVisible) 1f else GlassMotion.NAV_HIDE_SCALE)
                }
                var barInteractive by remember { mutableStateOf(fullBarVisible) }
                LaunchedEffect(fullBarVisible) {
                    if (fullBarVisible) {
                        barInteractive = true
                        delay(GlassMotion.NAV_SHOW_DELAY_MS)
                        showScale.animateTo(1f, GlassMotion.navShowHide())
                    } else {
                        showScale.animateTo(GlassMotion.NAV_HIDE_SCALE, GlassMotion.navShowHide())
                        barInteractive = false
                    }
                }
                // ---- 长按底栏：玻璃胶囊原位拉长为周次快调条 ----
                val quickWeekCount = SchedulePageCache.quickWeekCountState.intValue
                val quickWeekStart = SchedulePageCache.quickWeekState.intValue
                val quickWeekEnabled = fullBarVisible && selectedIndex == 0 &&
                    quickWeekStart > 0 && quickWeekCount > 0
                var weekBarActive by remember { mutableStateOf(false) }
                val weekBarState = remember { WeekQuickBarState() }
                val weekMorph = remember { Animatable(0f) }
                val fabVisible = barVisible && selectedIndex == 0 && !scheduleBarExpanded && !weekBarActive
                val fabScale = remember { Animatable(if (fabVisible) 1f else 0f) }
                LaunchedEffect(fabVisible) {
                    if (fabVisible) {
                        fabScale.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 460f))
                    } else {
                        fabScale.animateTo(0f, tween(140))
                    }
                }
                if (selectedIndex == 0 && scheduleBarExpanded && !weekBarActive && barVisible) {
                    BackHandler { scheduleBarExpanded = false }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable(interactionSource = null, indication = null) {
                                scheduleBarExpanded = false
                            },
                    )
                }
                // 快调条展开/收起时，底栏按自身隐藏语汇退场/出现（缩小 + 淡出 + 模糊）
                val navExit = remember { Animatable(0f) }
                LaunchedEffect(weekBarActive) {
                    navExit.animateTo(
                        if (weekBarActive) 1f else 0f,
                        GlassMotion.navShowHide(),
                    )
                }
                // 周页全量预组合只在快调条展开期间开启；平时保持相邻页，
                // 否则 AnimatedContent 每次切回课表都要重组所有周页（切 tab 卡顿）。
                // 收合后延迟释放，避免收合动画期间集中销毁周页
                LaunchedEffect(weekBarActive) {
                    if (weekBarActive) {
                        SchedulePageCache.quickWeekActiveState.value = true
                    } else {
                        delay(240)
                        SchedulePageCache.quickWeekActiveState.value = false
                    }
                }
                LaunchedEffect(weekBarActive) {
                    if (weekBarActive) {
                        weekMorph.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 450f))
                    } else {
                        weekMorph.animateTo(0f, tween(180))
                    }
                }
                val quickThisWeek = remember(SchedulePageCache.weekDatesState.value) {
                    SchedulePageCache.weekDatesState.value?.weekOf(LocalDate.now()) ?: 0
                }
                // 页面/底栏状态变化导致不可用时强制收回
                LaunchedEffect(quickWeekEnabled) {
                    if (!quickWeekEnabled) weekBarActive = false
                }
                if (weekBarActive) {
                    BackHandler { weekBarActive = false }
                }
                // 关闭动画期间保留组合，alpha 到 0 后再离场，避免突然消失
                val weekBarComposed by remember {
                    derivedStateOf { weekBarActive || weekMorph.value > 0.001f }
                }
                // 与 GlassNavigationBar 内部同口径的底部留白（导航条/手势条 + 浮动边距），
                // 快调条与底栏胶囊落在同一基线上
                val density = LocalDensity.current
                val systemBottom = with(density) {
                    maxOf(
                        WindowInsets.navigationBars.getBottom(this),
                        WindowInsets.captionBar.getBottom(this),
                    ).toDp()
                }
                val quickBarBottom = when {
                    systemBottom <= 16.dp -> 20.dp
                    systemBottom >= 28.dp -> systemBottom
                    else -> 12.dp + systemBottom
                }
                // 触控板步长（px）：手指横移这段距离 = 前进/后退 1 周
                val quickSwipeStepPx = with(density) { QuickWeekSwipeStep.toPx() }
                // 快调条展开宽度：手机上接近全宽；平板（≥600dp）封顶为底栏实际长度，
                // 避免整条胶囊在宽屏上拉得过长
                val quickExpandedWidth = if (screenWidthDp >= 600) {
                    barWidth
                } else {
                    (maxWidth - 32.dp).coerceAtLeast(barWidth)
                }
                // 快调模式：点空白处退出，并挡住页面误触
                if (weekBarActive) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable(interactionSource = null, indication = null) {
                                weekBarActive = false
                            },
                    )
                }
                if (barInteractive || showScale.value > GlassMotion.NAV_HIDE_SCALE + 0.002f) {
                Box(
                    modifier = Modifier
                        .width(barWidth)
                        .then(
                            if (barInteractive) {
                                Modifier
                            } else {
                                Modifier.clearAndSetSemantics { }
                            },
                        )
                        .then(
                            // 激活后仍保持手势节点在场：本链一旦变化会取消进行中的
                            // 长按直拖协程（此前同指直拖失效的根因）。激活后窄条被
                            // 快调条/遮罩盖住，不会再次命中这里
                            if (quickWeekEnabled) {
                                Modifier.pointerInput(Unit) {
                                    // 长按激活后，同一根手指继续拖动也能调周
                                    detectQuickWeekLongPress(
                                        onActivate = {
                                            Haptics.tap()
                                            val count =
                                                SchedulePageCache.quickWeekCountState.intValue
                                            val start = SchedulePageCache.quickWeekState.intValue
                                            weekBarState.value =
                                                start.coerceIn(1, count).toFloat()
                                            weekBarState.dragging = false
                                            weekBarState.interactions = 0
                                            weekBarState.moved = false
                                            weekBarActive = true
                                        },
                                        onDrag = { dx ->
                                            val count =
                                                SchedulePageCache.quickWeekCountState.intValue
                                            if (count > 1) {
                                                val prevWeek =
                                                    weekBarState.value.roundToInt()
                                                val next = (
                                                    weekBarState.value +
                                                        dx / quickSwipeStepPx
                                                    ).coerceIn(1f, count.toFloat())
                                                if (next != weekBarState.value) {
                                                    weekBarState.value = next
                                                    weekBarState.dragging = true
                                                    weekBarState.moved = true
                                                    val week = next.roundToInt()
                                                    if (week != prevWeek) {
                                                        Haptics.tick()
                                                        // 实时上报，课表页合并后跟周
                                                        SchedulePageCache.quickWeekSelect
                                                            ?.invoke(week)
                                                    }
                                                }
                                            }
                                        },
                                        onRelease = {
                                            weekBarState.dragging = false
                                            if (weekBarState.moved) {
                                                weekBarState.interactions++
                                            }
                                            // 松手一次性提交周次：拖动期间不切页，
                                            // 避免页面切换反复拖慢滑块
                                            val count =
                                                SchedulePageCache.quickWeekCountState.intValue
                                            if (count > 0) {
                                                SchedulePageCache.quickWeekSelect?.invoke(
                                                    weekBarState.value.roundToInt()
                                                        .coerceIn(1, count)
                                                )
                                            }
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    GlassNavigationBar(
                        items = items.map {
                            GlassNavigationItem(
                                icon = it.icon,
                                label = it.label,
                                contentDescription = it.label,
                            )
                        },
                        selectedIndex = selectedIndex,
                        onSelect = { index ->
                            if (index != selectedIndex) Haptics.tap()
                            scheduleBarExpanded = false
                            onSelect(index)
                        },
                        backdrop = miuixBackdrop,
                        // 入场/退场由外层驱动，避免组件内部离屏层裁掉阴影
                        visible = true,
                        // 缩放/淡出/模糊放在视觉层内层：外层保留独立手势坐标系，
                        // 防止退场缩放把静止手指的局部坐标漂移当成拖动
                        modifier = Modifier
                            .width(barWidth)
                            .graphicsLayer {
                                outsets = layerOutsets
                                val show = showScale.value +
                                    (GlassMotion.NAV_HIDE_SCALE - showScale.value) * navExit.value
                                val visibility =
                                    ((show - GlassMotion.NAV_HIDE_SCALE) /
                                        (1f - GlassMotion.NAV_HIDE_SCALE))
                                        .coerceIn(0f, 1f)
                                scaleX = show
                                scaleY = show
                                alpha = visibility
                                val blurPx =
                                    ((1f - visibility) * GlassMotion.NAV_HIDE_BLUR_DP).dp.toPx()
                                renderEffect = if (blurPx > 0.5f) {
                                    BlurEffect(blurPx, blurPx, TileMode.Decal)
                                } else {
                                    null
                                }
                            },
                        // 图标/文字统一中性墨色（对齐 Nexio 底栏）：选中不靠颜色，
                        // 由玻璃指示器表达；未选中降一档透明度形成层次。
                        selectedColor = MiuixTheme.colorScheme.onSurfaceContainer,
                        unselectedColor = MiuixTheme.colorScheme.onSurfaceContainer.copy(alpha = 0.6f),
                        // 尾部槽位（搜索 / 同步中）由外层状态机接力；null 期间组件自带
                        // 宽度/间距/缩放/透明度退场动画，胶囊自动补位
                        trailingAction = when (trailingMode) {
                            BarTrailing.None -> null
                            BarTrailing.Search -> {
                                {
                                    GlassIconButton(
                                        onClick = {
                                            Haptics.tap()
                                            scheduleBarExpanded = false
                                            onSearch()
                                        },
                                        backdrop = miuixBackdrop,
                                        size = searchSize,
                                    ) {
                                        Icon(
                                            Icons.Outlined.Search,
                                            "搜索",
                                            Modifier.size(24.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceContainer,
                                        )
                                    }
                                }
                            }
                            BarTrailing.Sync -> {
                                {
                                    SyncSpinnerButton(
                                        size = searchSize,
                                        tint = MiuixTheme.colorScheme.onSurfaceContainer,
                                        backdrop = miuixBackdrop,
                                    )
                                }
                            }
                        },
                    )
                }
                }
                if (fabVisible || fabScale.value > 0.01f) {
                    val s = fabScale.value.coerceIn(0f, 1f)
                    val barInk = MiuixTheme.colorScheme.onSurfaceContainer
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 16.dp, bottom = 16.dp)
                            .graphicsLayer {
                                scaleX = 0.72f + 0.28f * s
                                scaleY = 0.72f + 0.28f * s
                                alpha = s
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassIconButton(
                            onClick = {
                                Haptics.tap()
                                scheduleBarExpanded = true
                            },
                            backdrop = miuixBackdrop,
                            size = 54.dp,
                        ) {
                            // 等长三横线（类似汉字「三」），代表展开底部导航栏
                            Canvas(Modifier.size(20.dp)) {
                                val sw = 2.2.dp.toPx()
                                val inset = sw / 2f
                                val ys = listOf(0.20f, 0.50f, 0.80f)
                                ys.forEach { frac ->
                                    val y = size.height * frac
                                    drawLine(
                                        color = barInk,
                                        start = Offset(inset, y),
                                        end = Offset(size.width - inset, y),
                                        strokeWidth = sw,
                                        cap = StrokeCap.Round,
                                    )
                                }
                            }
                        }
                        if (syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(54.dp),
                                strokeWidth = 2.dp,
                                color = barInk.copy(alpha = 0.55f),
                            )
                        }
                    }
                }
                if (weekBarComposed && quickWeekCount > 0) {
                    WeekQuickBar(
                        weekCount = quickWeekCount,
                        state = weekBarState,
                        thisWeek = quickThisWeek,
                        morph = { weekMorph.value },
                        initialWidth = barWidth,
                        expandedWidth = quickExpandedWidth,
                        bottomPadding = quickBarBottom,
                        backdrop = miuixBackdrop,
                        onWeekCommit = { SchedulePageCache.quickWeekSelect?.invoke(it) },
                        onClose = { weekBarActive = false },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
            } else if (railVisible && !host.hideBottomBar && !host.dialogActive &&
                !(railHostsActions && trailingMode == BarTrailing.Search)
            ) {
                // 宽屏浮动圆钮：搜索入口在侧栏展开后移入侧栏，这里只在侧栏收起时兜底；
                // 同步进度始终在这里表达（接力状态机与手机底栏共用），浮在右下
                Box(
                    Modifier.fillMaxSize().navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    when (trailingMode) {
                        BarTrailing.Search -> GlassIconButton(
                            onClick = {
                                Haptics.tap()
                                onSearch()
                            },
                            backdrop = miuixBackdrop,
                            size = 54.dp,
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                "搜索",
                                Modifier.size(24.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceContainer,
                            )
                        }
                        BarTrailing.Sync -> SyncSpinnerButton(
                            size = 54.dp,
                            tint = MiuixTheme.colorScheme.onSurfaceContainer,
                            backdrop = miuixBackdrop,
                        )
                        BarTrailing.None -> {}
                    }
                }
            }
            // 全屏浮层（搜索等）：画在底栏之后，原生展开/收起时能挡住底栏
            fullScreenOverlay()
        }
    }
}

/**
 * 底栏长按手势：在 Initial 阶段观察、不消费；超时（且未移动/抬起）即激活。
 * 激活后同一根手指继续拖动按水平位移回调 [onDrag]，松手回调 [onRelease]；
 * 全程消费事件，避免把底栏 tab 的点击带出来。
 */
private suspend fun PointerInputScope.detectQuickWeekLongPress(
    onActivate: () -> Unit,
    onDrag: (dx: Float) -> Unit,
    onRelease: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                    ?: return@withTimeoutOrNull
                if (!change.pressed) return@withTimeoutOrNull
                if ((change.position - down.position).getDistance() >
                    viewConfiguration.touchSlop
                ) {
                    return@withTimeoutOrNull
                }
            }
        }
        if (endedEarly == null) {
            onActivate()
            var lastX = down.position.x
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) break
                val dx = change.position.x - lastX
                lastX = change.position.x
                if (dx != 0f) onDrag(dx)
            }
            onRelease()
        }
    }
}
