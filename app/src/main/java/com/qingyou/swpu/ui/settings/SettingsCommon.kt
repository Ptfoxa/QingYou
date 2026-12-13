package com.qingyou.swpu.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.qingyou.swpu.ui.LocalNavRailTitleAlpha
import com.qingyou.swpu.ui.glass.KyantMiuixBackdrop
import com.qingyou.swpu.ui.glass.LayeredBackdrop
import com.qingyou.swpu.ui.glass.PageBackgroundBackdrop
import com.qingyou.swpu.ui.wallpaper.Wallpaper
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassIconButton as MiuixGlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分屏设置右栏（嵌入态）标记：二级页不再画返回按钮、标题锁定折叠态，
 * 左栏列表负责导航——对齐 Nexio 平板设置的分屏语义。
 */
internal val LocalSettingsEmbedded = staticCompositionLocalOf { false }

/**
 * 设置族页面统一外壳：折叠大标题玻璃顶栏 + 渐进模糊带 + 内容捕获层。
 * 主页 [expandable] = true（大标题随滚动折叠）；二级页 false（常驻折叠栏）。
 * 页面恒为实底基色（不显示壁纸背景）：与侧栏的实底材质同色，
 * 覆盖页上的侧栏因此不需要（也无法）折射背景。
 *
 * 配色不走 Miuix 的 surface/surfaceContainer 语义：本应用的 Miuix 映射沿用
 * 旧 Flutter 色板（surface 近白、surfaceContainer 浅灰蓝，已全面中性化），明暗关系与 Miuix 默认
 * （页面灰、卡片白）相反，直接照搬会得到「白底灰卡」。这里固定用设置族色板：
 * 浅色 = 灰底 + 近白卡片，深色 = 主题 surface。
 */
@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    expandable: Boolean = false,
    showBack: Boolean? = null,
    allowWallpaper: Boolean = false,
    scrollState: ScrollState = rememberScrollState(),
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val embedded = LocalSettingsEmbedded.current
    val showBackButton = showBack ?: !embedded
    val pageBase = if (allowWallpaper) com.qingyou.swpu.ui.theme.appPageBase() else settingsPageBase()
    val showWallpaper = allowWallpaper && Wallpaper.shownGlobally
    val expandableNow = expandable && !embedded
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 非展开页的顶栏高度是常量（状态栏 + 折叠栏）：内容顶距首帧即终值，
    // 分屏右栏整页切换（账号 → 功能）时不依赖测量、不闪跳。
    // 展开页（设置主页大标题）仍由实测高度驱动滚动折叠。
    val collapsedTopPad = statusBarTop + TopAppBarDefaults.CollapsedHeight
    var headerPx by remember {
        mutableIntStateOf(
            with(density) { collapsedTopPad.toPx() }.toInt(),
        )
    }
    val headerTopPad = if (expandableNow) with(density) { headerPx.toDp() } else collapsedTopPad
    val contentBackdrop = rememberLayerBackdrop()
    val bgBaseColor = rememberUpdatedState(pageBase)
    val bgWallpaper = rememberUpdatedState(
        if (showWallpaper) {
            Wallpaper.displayBitmap.value ?: Wallpaper.bitmap.value
        } else {
            null
        },
    )
    // 设置页恒铺实底（wallpaper=null），工具箱与子页在开启全局壁纸时透出同一张壁纸与压暗层。
    val windowSizePx = LocalWindowInfo.current.containerSize
    val pageBackground = remember(windowSizePx) {
        PageBackgroundBackdrop(
            windowSizePx = windowSizePx,
            baseColor = { bgBaseColor.value },
            wallpaper = { bgWallpaper.value },
            dim = { Wallpaper.dim.value },
        )
    }
    val barBackdrop = remember(pageBackground, contentBackdrop) {
        KyantMiuixBackdrop(LayeredBackdrop(pageBackground, contentBackdrop))
    }
    val bandColor = if (showWallpaper) Wallpaper.effectiveBackdropColor(pageBase) else pageBase
    val bandBrush = remember(bandColor) {
        GlassTopAppBarDefaults.bandBrush(bandColor.copy(alpha = 0.30f))
    }
    val blurBandHeight = statusBarTop + TopAppBarDefaults.CollapsedHeight + 10.dp
    val blurGradient = remember(blurBandHeight) {
        ProgressiveBlur.Top.copy(curve = 0.6f)
    }
    val blurColors = remember(bandColor) {
        BlurColors(
            blendColors = listOf(
                BlendColorEntry(bandColor.copy(alpha = 0.20f), BlurBlendMode.SrcOver),
            ),
        )
    }
    val scrollBehavior = MiuixScrollBehavior()
    val backTint = if (showWallpaper) {
        Wallpaper.adaptiveInk(MiuixTheme.colorScheme.onSurface)
    } else {
        MiuixTheme.colorScheme.onSurface
    }

    Box(Modifier.fillMaxSize().background(if (showWallpaper) Color.Transparent else pageBase)) {
        Column(
            Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(top = headerTopPad)
                .padding(bottom = 40.dp),
            content = content,
        )
        // 只采样内容、不含顶栏自身；画在顶栏之下、列表之上
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(blurBandHeight)
                .progressiveTextureBlur(
                    backdrop = barBackdrop,
                    shape = RectangleShape,
                    blurRadius = 12f,
                    gradient = blurGradient,
                    colors = blurColors,
                ),
        )
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerPx = it.height },
        ) {
            GlassTopAppBar(
                title = title,
                largeTitle = title,
                expandable = expandableNow,
                backdrop = barBackdrop,
                scrollBehavior = scrollBehavior,
                bandBrush = bandBrush,
                // 宽屏侧栏折叠胶囊覆盖顶栏中央：标题按 rail 进度淡出（绘制阶段读取）
                titleAlpha = LocalNavRailTitleAlpha.current,
                actions = { actions() },
                navigationIcon = if (!showBackButton) {
                    {}
                } else {
                    {
                        MiuixGlassIconButton(
                            onClick = onBack,
                            inheritTopBarMaterial = false,
                            backdrop = barBackdrop,
                        ) {
                            Icon(
                                MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                "返回",
                                tint = backTint,
                            )
                        }
                    }
                },
            )
        }
    }
}

/** 计算适配壁纸的卡片底色：在开启全局壁纸时略带通透感，保证底下文字和边界仍清晰可读。 */
@Composable
internal fun wallpaperAwareCardColor(transparentForWallpaper: Boolean): Color {
    val base = settingsCardBase()
    return if (transparentForWallpaper && Wallpaper.shownGlobally) {
        base.copy(alpha = if (isSystemInDarkTheme()) 0.78f else 0.86f)
    } else {
        base
    }
}

/** 设置分组卡：近白（浅色）/ 一档浮起（深色），不走 Miuix surfaceContainer 映射。 */
@Composable
internal fun SettingsCard(
    modifier: Modifier = Modifier,
    transparentForWallpaper: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.defaultColors(
            color = wallpaperAwareCardColor(transparentForWallpaper),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        content = content,
    )
}

/** 小节标题：左缘对齐卡片行的图标列（页边距 16 + 卡片内边距 16）。 */
@Composable
internal fun SettingsSectionTitle(text: String, onWallpaper: Boolean = false) {
    if (onWallpaper && Wallpaper.shownGlobally) {
        androidx.compose.material3.Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = Wallpaper.adaptiveInk(MiuixTheme.colorScheme.onBackgroundVariant, variant = true),
            modifier = Modifier.padding(start = 32.dp, top = 8.dp, bottom = 8.dp),
        )
    } else {
        SmallTitle(
            text = text,
            insideMargin = PaddingValues(start = 32.dp, top = 8.dp, bottom = 8.dp),
        )
    }
}

/** 设置入口图标底色（叠色底板）：固定色板，不随深浅模式变化。 */
internal object SettingsAccents {
    val Blue = Color(0xFF3482FF)
    val Green = Color(0xFF1DCD3A)
    val Purple = Color(0xFF7767F9)
    val Orange = Color(0xFFFF8A00)
    val Gray = Color(0xFF8E8E8E)
}

/** 叠色图标：色块底板 + 白色字形（参考 Nexio 设置页入口图标）。 */
@Composable
internal fun SettingsEntryIcon(icon: ImageVector, accent: Color) {
    Box(
        Modifier
            .size(28.dp)
            .squircleSurface(color = accent, cornerRadius = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
    }
}

/** 设置分组行：Miuix BasicComponent 形态（叠色图标 + 标题/说明 + 右箭头）。 */
@Composable
internal fun SettingsMiuixRow(
    title: String,
    summary: String,
    icon: ImageVector,
    accent: Color,
    showChevron: Boolean = true,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    // 分屏左栏的当前详情项：浅高亮色块（色彩级 alpha，捕获层子树内安全）
    val rowBg = if (selected) {
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }
    Box(Modifier.fillMaxWidth().background(rowBg)) {
        BasicComponent(
            title = title,
            summary = summary,
            startAction = { SettingsEntryIcon(icon, accent) },
            endActions = if (showChevron) {
                {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        null,
                        Modifier.size(17.dp),
                        tint = MiuixTheme.colorScheme.onBackgroundVariant,
                    )
                }
            } else {
                null
            },
            onClick = onClick,
        )
    }
}