package com.qingyou.swpu.ui.tools

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyou.swpu.ui.PredictiveSlideOver
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.TabletUi
import com.qingyou.swpu.ui.calendar.MiniCalendarScreen
import com.qingyou.swpu.ui.news.DeanNewsScreen
import com.qingyou.swpu.ui.settings.SettingsAccents
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.SettingsSectionTitle
import com.qingyou.swpu.ui.settings.wallpaperAwareCardColor
import top.yukonga.miuix.kmp.squircle.squircleSurface

/**
 * 工具箱页（2×2 两列网格）：
 * - 月视图日历（节假日调休 + 个人课表 + 考试日期联动）
 * - 教务处通知（西南石油大学教务处官网通知公告 & 新闻报道）
 * - 空闲教室查询（西南石油大学实时空闲教室查询）
 * - 宿舍电费（农业银行缴费中心查询剩余度数并充值跳转，不在本地存任何凭据）
 */
@Composable
fun ToolsScreen(
    sub: String? = null,
    onSubChange: (String?) -> Unit = {},
) {
    val ctx = LocalContext.current
    val isWide = TabletUi.enabled.value && LocalConfiguration.current.screenWidthDp >= 600


    @Composable
    fun ToolListPage() {
        ScreenScaffold(hideBottomBar = false, opaqueBackdrop = false) {
            SettingsPage(
                title = "工具箱",
                onBack = {},
                expandable = true,
                showBack = false,
                allowWallpaper = true,
            ) {
                Spacer(Modifier.height(8.dp))
                SettingsSectionTitle("校园服务与日程", onWallpaper = true)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ToolTile(
                            title = "月视图日历",
                            subtitle = "节假日调休与课程考试联动",
                            icon = Icons.Filled.CalendarMonth,
                            accent = SettingsAccents.Blue,
                            onClick = { onSubChange("calendar") },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ToolTile(
                            title = "教务处通知",
                            subtitle = "官网公告正文与附件下载",
                            icon = Icons.Filled.Campaign,
                            accent = SettingsAccents.Green,
                            onClick = { onSubChange("news") },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ToolTile(
                            title = "空闲教室",
                            subtitle = "按校区教学楼查自习空教室",
                            icon = Icons.Filled.MeetingRoom,
                            accent = SettingsAccents.Purple,
                            onClick = { onSubChange("empty_classroom") },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ToolTile(
                            title = "宿舍电费",
                            subtitle = "按校区查剩余度数并充值",
                            icon = Icons.Filled.Bolt,
                            accent = SettingsAccents.Orange,
                            onClick = { onSubChange("electricity") },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
                Spacer(Modifier.height(100.dp))
            }
        }
    }

    if (isWide) {
        androidx.activity.compose.BackHandler(enabled = sub != null) { onSubChange(null) }
        when (sub) {
            "calendar" -> MiniCalendarScreen(onBack = { onSubChange(null) })
            "news" -> DeanNewsScreen(onBack = { onSubChange(null) })
            "empty_classroom" -> EmptyClassroomScreen(onBack = { onSubChange(null) })
            "electricity" -> ElectricityScreen(onBack = { onSubChange(null) })
            else -> ToolListPage()
        }
    } else {
        PredictiveSlideOver(
            childKey = sub,
            onRequestClose = { onSubChange(null) },
            transparentForWallpaper = true,
            parent = { ToolListPage() },
            child = { key ->
                when (key) {
                    "calendar" -> MiniCalendarScreen(onBack = { onSubChange(null) })
                    "news" -> DeanNewsScreen(onBack = { onSubChange(null) })
                    "empty_classroom" -> EmptyClassroomScreen(onBack = { onSubChange(null) })
                    "electricity" -> ElectricityScreen(onBack = { onSubChange(null) })
                }
            },
        )
    }
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "toolTilePress",
    )
    val cardColor = wallpaperAwareCardColor(transparentForWallpaper = true)
    Column(
        modifier
            .heightIn(min = 128.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(20.dp))
            .background(if (pressed) lerp(cardColor, scheme.onSurface, 0.05f) else cardColor)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .squircleSurface(color = accent, cornerRadius = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(scheme.onSurface.copy(alpha = 0.05f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.ChevronRight,
                    null,
                    Modifier.size(15.dp),
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            subtitle,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}
