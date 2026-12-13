package com.qingyou.swpu.ui.feature

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.schedule.SchedulePageCache
import com.qingyou.swpu.widget.WidgetPusher
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.Haptics
import com.qingyou.swpu.ui.glass.LiquidGlassSwitch
import com.qingyou.swpu.ui.settings.SettingsCard
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.settingsCardBase
import com.qingyou.swpu.ui.settings.SettingsSectionTitle
import com.qingyou.swpu.ui.update.UpdateCenter
import top.yukonga.miuix.kmp.basic.BasicComponent

/**
 * 「功能」二级页：体验分区（课表显示学生姓名 / 显示考试倒计时 等开关）+ Beta 分区。
 * 与设置主页同一 Miuix 设计语言（折叠顶栏 + 分组卡开关行）。
 */
@Composable
fun FeatureDisplayScreen(
    app: QingYouApplication,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    var loaded by remember { mutableStateOf(false) }
    var showGridLines by remember { mutableStateOf(false) }
    var showStudentName by remember { mutableStateOf(false) }
    var showTeacherName by remember { mutableStateOf(true) }
    var showExamCountdown by remember { mutableStateOf(true) }
    var autoCheckUpdate by remember { mutableStateOf(true) }
    var holidayAdjust by remember { mutableStateOf(false) }
    var hapticFeedback by remember { mutableStateOf(false) }

    // 重启确认
    var restartPromptFor by remember { mutableStateOf<String?>(null) }
    var confirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        showGridLines = app.store.loadShowGridLines()
        showStudentName = app.store.loadShowStudentName()
        showTeacherName = app.store.loadShowTeacherName()
        showExamCountdown = app.store.loadShowExamCountdown()
        autoCheckUpdate = app.store.loadAutoCheckUpdate()
        holidayAdjust = app.store.loadHolidayAdjust()
        hapticFeedback = app.store.loadHapticFeedback()
        loaded = true
    }

    // 二级页：隐藏玻璃底栏 + 玻璃对话框挂主窗口 overlay 槽
    ScreenScaffold(
        hideBottomBar = true,
        overlay = {
            GlassDialog(
                visible = confirmDialog,
                onDismissRequest = { confirmDialog = false },
                title = "重启生效",
                textString = "该设置（${restartPromptFor ?: ""}）需要重启软件后才会生效。",
                confirmText = "立即重启",
                onConfirm = {
                    confirmDialog = false
                    val act = ctx as? Activity
                    if (act != null) {
                        act.recreate()
                    } else {
                        Toast.makeText(ctx, "已保存，重启后生效", Toast.LENGTH_SHORT).show()
                    }
                },
                dismissText = "稍后",
                onDismiss = { confirmDialog = false },
            )
        },
    ) {
        SettingsPage(title = "功能", onBack = onBack) {
            Spacer(Modifier.height(8.dp))
            SettingsSectionTitle("体验")
            SettingsCard {
                ToggleRow(
                    title = "课表显示课程定位辅助线",
                    subtitle = "关闭后不显示课程之间的分界线",
                    value = showGridLines,
                    loaded = loaded,
                    onChanged = {
                        showGridLines = it
                        app.store.saveShowGridLines(it)
                    },
                )
                ToggleRow(
                    title = "课表显示学生姓名",
                    subtitle = "关闭后课表页仅显示周次，不显示姓名",
                    value = showStudentName,
                    loaded = loaded,
                    onChanged = {
                        showStudentName = it
                        app.store.saveShowStudentName(it)
                    },
                )
                ToggleRow(
                    title = "课表显示任课老师姓名",
                    subtitle = "关闭后课表仅显示课程名称和上课地点",
                    value = showTeacherName,
                    loaded = loaded,
                    onChanged = {
                        showTeacherName = it
                        app.store.saveShowTeacherName(it)
                    },
                )
                ToggleRow(
                    title = "显示考试倒计时",
                    subtitle = "关闭后考试卡片不显示剩余时间",
                    value = showExamCountdown,
                    loaded = loaded,
                    onChanged = {
                        showExamCountdown = it
                        app.store.saveShowExamCountdown(it)
                    },
                )
                ToggleRow(
                    title = "交互触感",
                    subtitle = "按钮按动、开关翻转、底部标签页切换、周次滑块跨档时给出轻微振动反馈（立即生效）",
                    value = hapticFeedback,
                    loaded = loaded,
                    onChanged = {
                        hapticFeedback = it
                        app.store.saveHapticFeedback(it)
                        // 写穿到全局触感通道：无需重启，下一次交互即生效
                        Haptics.enabled = it
                    },
                )
                ToggleRow(
                    title = "自动检查更新",
                    subtitle = "前台运行时低频自动检查更新（每 12 小时一次，网络失败后退避重试）；" +
                        "关闭后不再自动检查，仍可在「关于 → 检查更新」手动检查",
                    value = autoCheckUpdate,
                    loaded = loaded,
                    onChanged = {
                        autoCheckUpdate = it
                        app.store.saveAutoCheckUpdate(it)
                        UpdateCenter.setAutoCheckEnabled(ctx, it)
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            SettingsSectionTitle("Beta")
            SettingsCard {
                ToggleRow(
                    title = "节假日调休（Beta）",
                    subtitle = "按官方放假与调休安排重排课表：放假日课程置灰，补班日显示被调走那天的课（需重启生效）",
                    value = holidayAdjust,
                    loaded = loaded,
                    onChanged = {
                        holidayAdjust = it
                        app.store.saveHolidayAdjust(it)
                        // 小部件按推送快照自行重排：立刻用页面缓存重推一次，
                        // 不必等课表页重建（用户此刻很可能停在设置页）
                        WidgetPusher.push(
                            ctx,
                            SchedulePageCache.coursesState.value,
                            SchedulePageCache.weekDatesState.value,
                            SchedulePageCache.courseColorIndexState.value,
                            app.store.loadSkippedCourses(),
                            it,
                        )
                        restartPromptFor = "节假日调休（Beta）"
                        confirmDialog = true
                    },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    value: Boolean,
    loaded: Boolean,
    onChanged: (Boolean) -> Unit,
) {
    BasicComponent(
        title = title,
        summary = subtitle,
        endActions = {
            if (loaded) {
                LiquidGlassSwitch(
                    checked = value,
                    onCheckedChange = onChanged,
                    // 开关折射所在分组卡片色，避免捕获层自采样
                    backdropColor = settingsCardBase(),
                )
            }
        },
    )
}