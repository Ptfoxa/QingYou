package com.qingyou.swpu.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyou.swpu.ui.ScreenScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val APACHE_ASSET = "licenses/Apache-2.0.txt"
private const val MISANS_ASSET = "licenses/MiSans-LICENSE.txt"
private const val BOUNCY_CASTLE_ASSET = "licenses/BouncyCastle-LICENSE.txt"

/** 许可全文段落：空行分块，正文折行合并，短小的编号/大写标题单独加粗。 */
private data class LicenseBlock(val text: String, val heading: Boolean)

private fun parseLicense(text: String): List<LicenseBlock> {
    if (text.isBlank()) return emptyList()
    return text.split(Regex("\n\\s*\n"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { block ->
            val singleLine = block.lines().size == 1
            val isNumberedHead = singleLine && Regex("^\\d+\\.\\s+\\S.{0,70}$").matches(block)
            val isCapsHead = singleLine && block.length < 64 &&
                block.all { it.isUpperCase() || it.isDigit() || it in " .,:()/-" }
            val heading = isNumberedHead || isCapsHead ||
                block.startsWith("APPENDIX") || block.startsWith("END OF TERMS")
            LicenseBlock(
                text = if (heading) block else block.lines().joinToString(" ") { it.trim() },
                heading = heading,
            )
        }
}

/** 从 assets 读许可全文（IO 线程），读不到则返回空串。 */
@Composable
private fun rememberAssetText(path: String): String {
    val ctx = LocalContext.current
    val text by produceState("", path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.assets.open(path).bufferedReader().use { it.readText() }
            }.getOrDefault("")
        }
    }
    return text
}

@Composable
private fun LicenseTextCard(blocks: List<LicenseBlock>) {
    if (blocks.isEmpty()) return
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            blocks.forEachIndexed { index, block ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                Text(
                    block.text,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontWeight = if (block.heading) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (block.heading) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MiuixTheme.colorScheme.onBackgroundVariant
                    },
                )
            }
        }
    }
}

/** 第三方组件说明行：名称 + 许可 + 一句话说明。 */
@Composable
private fun ComponentRow(title: String, summary: String) {
    BasicComponent(title = title, summary = summary)
}

/**
 * 设置 → 开源许可：完整页仿 NexioSchedule 的协议页——摘要在上、全文在下。
 * 内容覆盖：本应用 Apache-2.0、全部第三方组件、MiSans 字体声明与协议全文（许可要求
 * 「在软件中特别注明使用了 MiSans 字体」），以及 Apache-2.0 协议全文。
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val apache = rememberAssetText(APACHE_ASSET)
    val miSans = rememberAssetText(MISANS_ASSET)
    val bouncyCastle = rememberAssetText(BOUNCY_CASTLE_ASSET)

    ScreenScaffold(hideBottomBar = true) {
        SettingsPage(title = "开源许可", onBack = onBack) {
            Spacer(Modifier.height(8.dp))
            SettingsSectionTitle("本应用")
            LicenseTextCard(
                listOf(
                    LicenseBlock(
                        "轻柚（QingYou）基于开源项目 HZzzHe/GzmtuView（Copyright 2026 HZzzHe）" +
                            "以 Apache License 2.0 二次开发：你可以自由使用、修改、再分发（含商用），无需申请授权。",
                        heading = false,
                    ),
                    LicenseBlock(
                        "再分发时请保留版权声明、本许可副本与 NOTICE；如修改过文件，" +
                            "需在作品中注明改动；软件按「现状」提供，不附带任何担保。",
                        heading = false,
                    ),
                ),
            )

            Spacer(Modifier.height(16.dp))
            SettingsSectionTitle("上游项目与第三方组件")
            SettingsCard {
                ComponentRow(
                    "GZMTU View（HZzzHe）· Apache-2.0",
                    "本项目基于 HZzzHe/GzmtuView 二次开发，复用其课表网格、缓存、" +
                        "调休引擎与桌面小组件框架，并重写教务对接与西柚专属模块",
                )
                ComponentRow(
                    "AndroidLiquidGlass（Kyant0）· Apache-2.0",
                    "ui/glass 下 LiquidSlider、LiquidBottomTab(s)、LiquidGlassSwitch、" +
                        "DampedDragAnimation、DragGestureInspector、Coroutines、" +
                        "InteractiveHighlight 派生自该项目并已按本项目需要修改",
                )
                ComponentRow(
                    "backdrop / shapes（Kyant0）· Apache-2.0",
                    "玻璃折射采样与形状库",
                )
                ComponentRow(
                    "NexioUI（HaoZai000）· Apache-2.0",
                    "登录页动态流光背景（OS3 光点着色器与 BgEffect 绘制管线）派生自" +
                        "该项目，已按本项目需要修改（品牌配色与 miuix RuntimeShader 适配）",
                )
                ComponentRow(
                    "Miuix（yukonga）· Apache-2.0",
                    "界面组件库（miuix-ui / miuix-glass / miuix-icons-symbol）",
                )
                ComponentRow(
                    "Jetpack Compose · Material 3 · AndroidX · Apache-2.0",
                    "界面框架、生命周期、DataStore、Security-Crypto、NavigationEvent 等",
                )
                ComponentRow(
                    "OkHttp（Square）· Apache-2.0",
                    "网络请求与 Cookie 会话",
                )
                ComponentRow(
                    "Bouncy Castle Java · Bouncy Castle Licence（MIT）",
                    "宿舍电费查询使用的 SM2 / SM4 加密库",
                )
                ComponentRow(
                    "Kotlin / kotlinx.coroutines · Apache-2.0",
                    "语言运行时与协程",
                )
            }

            Spacer(Modifier.height(16.dp))
            SettingsSectionTitle("MiSans 字体")
            LicenseTextCard(
                listOf(
                    LicenseBlock(
                        "本应用使用了 MiSans 字体（小米科技有限责任公司）。仅以未修改的" +
                            "字体文件内嵌用于界面渲染（含运行时的可变字重轴取值），不对字体" +
                            "进行改编或二次开发，也不单独分发或售卖字体文件。",
                        heading = false,
                    ),
                ),
            )
            Spacer(Modifier.height(8.dp))
            LicenseTextCard(parseLicense(miSans))

            Spacer(Modifier.height(16.dp))
            SettingsSectionTitle("Bouncy Castle 许可全文")
            LicenseTextCard(parseLicense(bouncyCastle))

            Spacer(Modifier.height(16.dp))
            SettingsSectionTitle("Apache License 2.0 全文")
            LicenseTextCard(parseLicense(apache))
            Spacer(Modifier.height(24.dp))
            Text(
                "第三方开源组件的完整许可文本见项目仓库 third_party/ 目录。",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}
