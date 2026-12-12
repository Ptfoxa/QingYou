package com.qingyou.swpu.ui.feature

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.SessionCheckJob
import com.qingyou.swpu.ui.glass.LiquidGlassSwitch
import com.qingyou.swpu.ui.settings.settingsCardBase
import com.qingyou.swpu.data.net.WiseduSwpuClient
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.settings.SettingsAccents
import com.qingyou.swpu.ui.settings.SettingsCard
import com.qingyou.swpu.ui.settings.SettingsEntryIcon
import com.qingyou.swpu.ui.settings.SettingsMiuixRow
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.copyToClipboard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账号二级页：会话状态、西南石油大学教务系统地址（可复制）、退出登录并清空本机个人数据。
 */
@Composable
fun AccountScreen(
    app: QingYouApplication,
    onLogout: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val hasSession = remember { app.cookieStore.hasSession() }
    var checks by remember { mutableStateOf(SessionCheckJob.enabled(ctx)) }
    val baseUrl = WiseduSwpuClient.DEFAULT_BASE_URL
    var showLogoutConfirm by remember { mutableStateOf(false) }

    ScreenScaffold(
        hideBottomBar = true,
        overlay = {
            GlassDialog(
                visible = showLogoutConfirm,
                onDismissRequest = { showLogoutConfirm = false },
                title = "退出登录",
                textString = "将彻底清除本机保存的加密登录会话、个人课表、考试与成绩缓存，确定退出吗？",
                confirmText = "退出并清除",
                onConfirm = {
                    showLogoutConfirm = false
                    onLogout()
                },
                dismissText = "取消",
                onDismiss = { showLogoutConfirm = false },
            )
        },
    ) {
        SettingsPage(title = "账号", onBack = onBack) {
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                SettingsMiuixRow(
                    title = if (hasSession) "已保存教务会话" else "离线缓存模式（会话未激活）",
                    summary = "西南石油大学 · 金智本科教学服务平台（本机加密会话，不保存密码）",
                    icon = MiuixIcons.Symbol.ContactsCircle.toImageVector(),
                    accent = SettingsAccents.Blue,
                    showChevron = false,
                )
                BasicComponent(
                    title = "后台校验教务会话",
                    summary = if (checks) "约每 20 分钟联网一次，系统休眠时可能延后。\\n${SessionCheckJob.last(ctx)}"
                        else "已关闭，仅在使用教务功能时验证",
                    endActions = {
                        LiquidGlassSwitch(
                            checked = checks,
                            onCheckedChange = {
                                checks = it
                                SessionCheckJob.setEnabled(ctx, it)
                            },
                            backdropColor = settingsCardBase(),
                        )
                    },
                )
                BasicComponent(
                    title = "教务系统地址",
                    summary = baseUrl,
                    startAction = {
                        SettingsEntryIcon(
                            MiuixIcons.Symbol.Link.toImageVector(),
                            SettingsAccents.Blue,
                        )
                    },
                    endActions = {
                        Icon(
                            MiuixIcons.Symbol.Copy.toImageVector(),
                            "复制",
                            Modifier.size(17.dp),
                            tint = MiuixTheme.colorScheme.onBackgroundVariant,
                        )
                    },
                    onClick = {
                        ctx.copyToClipboard("教务系统地址", baseUrl)
                        Toast.makeText(ctx, "教务系统地址已复制", Toast.LENGTH_SHORT).show()
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            SettingsCard {
                BasicComponent(
                    title = "退出登录并清除本机个人数据",
                    titleColor = BasicComponentDefaults.titleColor(
                        color = MiuixTheme.colorScheme.error,
                    ),
                    onClick = { showLogoutConfirm = true },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
