package com.qingyou.swpu.ui.feature

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.qingyou.swpu.MainActivity
import com.qingyou.swpu.R

/** 可选桌面图标样式。 */
enum class AppIconStyle(
    val aliasSuffix: String,
    val title: String,
    val subtitle: String,
    val previewResId: Int,
) {
    CLASSIC(
        aliasSuffix = ".LauncherClassic",
        title = "经典轻柚",
        subtitle = "默认简洁图标",
        previewResId = R.mipmap.ic_launcher,
    ),
    ANIME(
        aliasSuffix = ".LauncherAnime",
        title = "小挽昼",
        subtitle = "@Master-in 贡献",
        previewResId = R.mipmap.ic_launcher_anime,
    ),
}

/**
 * 应用内动态切换桌面图标工具（通过启用/禁用 `<activity-alias>` 实现）。
 */
object AppIconManager {

    private val aliasPackage: String =
        MainActivity::class.java.name.substringBeforeLast('.')

    private fun componentName(ctx: Context, style: AppIconStyle): ComponentName =
        ComponentName(ctx.packageName, "$aliasPackage${style.aliasSuffix}")

    fun current(ctx: Context): AppIconStyle {
        val pm = ctx.packageManager
        val animeComponent = componentName(ctx, AppIconStyle.ANIME)
        return if (pm.getComponentEnabledSetting(animeComponent) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            AppIconStyle.ANIME
        } else {
            AppIconStyle.CLASSIC
        }
    }

    fun switchTo(ctx: Context, target: AppIconStyle) {
        val pm = ctx.packageManager
        // 先启用目标别名再禁用其他别名，确保桌面上任何时刻都有合法入口
        val enableName = componentName(ctx, target)
        pm.setComponentEnabledSetting(
            enableName,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        AppIconStyle.entries
            .filter { it != target }
            .forEach { other ->
                val disableName = componentName(ctx, other)
                pm.setComponentEnabledSetting(
                    disableName,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
    }
}
