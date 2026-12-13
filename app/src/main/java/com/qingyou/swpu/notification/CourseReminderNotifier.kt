package com.qingyou.swpu.notification

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.qingyou.swpu.MainActivity
import com.qingyou.swpu.R
import com.qingyou.swpu.domain.reminder.CourseReminderPhase
import com.qingyou.swpu.domain.reminder.CourseReminderPrefs
import com.qingyou.swpu.domain.reminder.CourseReminderState
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import com.qingyou.swpu.domain.schedule.SectionSlot
import java.time.format.DateTimeFormatter

/**
 * 实时课况系统通知渲染与权限/设置入口工具。
 *
 * 严格使用 Android 标准通知 API 与 AndroidX Core 1.19 NotificationCompat：
 * - 默认静默渠道、标准常驻倒计时通知（setWhen + setUsesChronometer + setChronometerCountDown + setTimeoutAfter）；
 * - 默认锁屏隐藏课程详情（VISIBILITY_PRIVATE + 脱敏 publicVersion）；
 * - Android 16 (API 36+) 在用户开启且系统授权时启用 setRequestPromotedOngoing(true)，否则自动回退标准常驻通知；
 * - 60 秒本地测试提醒使用独立通知 ID，遵循隐私设置，绝不调度真实课表闹钟。
 */
object CourseReminderNotifier {

    const val CHANNEL_ID = "course_live_status"
    const val NOTIFICATION_ID_LIVE = 4101
    const val NOTIFICATION_ID_TEST = 4102

    private const val REQUEST_CODE_OPEN_APP = 4100
    private const val REQUEST_CODE_MUTE_SESSION = 4103
    private const val REQUEST_CODE_DISMISS_TEST = 4104
    private const val TEST_DURATION_MS = 60_000L

    // Android 16 (API 36) Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS
    private const val ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS =
        "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** 确保通知渠道已创建（默认静默，允许状态栏展示与系统级实时更新）。 */
    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "实时课况",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "课前准备、上课中与课间休息的本地实时倒计时提醒"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(channel)
    }

    /** API 33+ 运行时通知权限是否已授予（低版本恒为 true）。 */
    fun hasPostNotificationsPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** 当前是否具备实际发送通知的能力（运行时权限 + 系统通知总开关 + 渠道未被屏蔽）。 */
    fun areNotificationsEnabled(context: Context): Boolean {
        if (!hasPostNotificationsPermission(context) ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled()
        ) {
            return false
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** 设备是否运行 Android 16 (API 36+) 以支持系统 Live Updates 升级。 */
    fun isLiveUpdateSupported(): Boolean = Build.VERSION.SDK_INT >= 36

    /** API 36+ 是否已获系统授予 Promoted Ongoing Notifications（Live Updates）资格。 */
    fun canPostPromotedNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.canPostPromotedNotifications()
    }

    /** 当前是否可使用精确闹钟（API 31+ 检查 canScheduleExactAlarms）。 */
    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /** 发布或更新当前实时课况常驻通知。 */
    fun showLiveState(
        context: Context,
        state: CourseReminderState,
        prefs: CourseReminderPrefs,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (!areNotificationsEnabled(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val deadlineEpochMs = state.deadline
            .atZone(ScheduleResolver.schoolZone)
            .toInstant()
            .toEpochMilli()
        val timeoutMs = (deadlineEpochMs - nowEpochMs).coerceAtLeast(1_000L)

        val primary = state.primarySlot
        val next = state.nextSlot
        val title: String
        val contentText: String
        val bigText: String
        val subText: String
        val publicText: String

        when (state.phase) {
            CourseReminderPhase.PRE_CLASS -> {
                title = "即将上课 · ${primary.course.name}"
                contentText = formatTimeAndLocation(primary)
                bigText = buildString {
                    append(formatTimeAndLocation(primary))
                    if (state.extraOverlapCount > 0) {
                        append("\n另有 ${state.extraOverlapCount} 门同时段课程")
                    }
                }
                subText = buildSubText(primary.section, state.extraOverlapCount)
                publicText = "即将上课，解锁查看课程详情"
            }

            CourseReminderPhase.IN_CLASS -> {
                title = "上课中 · ${primary.course.name}"
                val currentLine = formatTimeAndLocation(primary)
                val nextLine = next?.let { formatNextCompact(it) }
                contentText = if (nextLine != null) "$currentLine · $nextLine" else currentLine
                bigText = buildString {
                    append(currentLine)
                    if (next != null) {
                        append("\n下节：")
                        append(formatNextDetail(next))
                    }
                    if (state.extraOverlapCount > 0) {
                        append("\n另有 ${state.extraOverlapCount} 门同时段课程")
                    }
                }
                subText = buildSubText(primary.section, state.extraOverlapCount)
                publicText = "课程进行中，解锁查看详情"
            }

            CourseReminderPhase.SHORT_BREAK -> {
                val target = next ?: primary
                title = "课间休息 · 下节 ${target.course.name}"
                val startStr = target.start.format(TIME_FMT)
                val loc = target.course.location.trim()
                contentText = if (loc.isNotEmpty()) "$startStr 上课 · $loc" else "$startStr 上课"
                bigText = buildString {
                    append("下节：${target.course.name}（${target.start.format(TIME_FMT)}-${target.end.format(TIME_FMT)}）")
                    if (loc.isNotEmpty()) {
                        append("\n教室：$loc")
                    }
                    if (state.extraOverlapCount > 0) {
                        append("\n另有 ${state.extraOverlapCount} 门同时段课程")
                    }
                }
                subText = buildSubText(target.section, state.extraOverlapCount)
                publicText = "课间休息，解锁查看下节安排"
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_course_reminder)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSubText(subText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setWhen(deadlineEpochMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(timeoutMs)
            .setContentIntent(openAppPendingIntent(context))
            .addAction(0, "停止本次提醒", muteSessionPendingIntent(context, state.sessionKey))

        applyPrivacy(
            context = context,
            builder = builder,
            redact = prefs.redactOnLockScreen,
            publicTitle = "实时课况",
            publicText = publicText,
            deadlineEpochMs = deadlineEpochMs,
            timeoutMs = timeoutMs,
        )
        applyPromotedIfAllowed(context, builder, prefs)

        nm.notify(NOTIFICATION_ID_LIVE, builder.build())
    }

    /** 取消正在显示的实时课况常驻通知。 */
    fun cancelLive(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(NOTIFICATION_ID_LIVE)
    }

    /**
     * 发送 60 秒本地测试提醒：
     * - 使用独立通知 ID（不覆盖真实课况通知）；
     * - 遵循当前锁屏隐私与 Live Updates 选项；
     * - 绝不写入或触发任何课表闹钟调度。
     */
    fun postTestReminder(context: Context, prefs: CourseReminderPrefs): Boolean {
        if (!areNotificationsEnabled(context)) return false
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false

        val deadlineEpochMs = System.currentTimeMillis() + TEST_DURATION_MS
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_course_reminder)
            .setContentTitle("实时课况测试 · 高等数学")
            .setContentText("60 秒本地示例 · 明理楼A101")
            .setSubText("本地测试")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "60 秒后自动结束，仅用于验证通知样式与锁屏隐私设置，不会安排课程定时。\n示例地点：明理楼A101",
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setWhen(deadlineEpochMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(TEST_DURATION_MS)
            .setContentIntent(openAppPendingIntent(context))
            .addAction(0, "关闭测试", dismissTestPendingIntent(context))

        applyPrivacy(
            context = context,
            builder = builder,
            redact = prefs.redactOnLockScreen,
            publicTitle = "实时课况测试",
            publicText = "本地测试提醒，解锁查看详情",
            deadlineEpochMs = deadlineEpochMs,
            timeoutMs = TEST_DURATION_MS,
        )
        applyPromotedIfAllowed(context, builder, prefs)

        nm.notify(NOTIFICATION_ID_TEST, builder.build())
        return true
    }

    /** 取消 60 秒本地测试提醒。 */
    fun cancelTest(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(NOTIFICATION_ID_TEST)
    }

    /** 打开应用系统通知设置页。 */
    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        startSettingsActivity(context, intent) {
            openAppDetailsSettings(context)
        }
    }

    /** 打开「实时课况」通知渠道设置页（先确保渠道存在）。 */
    fun openChannelSettings(context: Context) {
        ensureChannel(context)
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
        }
        startSettingsActivity(context, intent) {
            openAppNotificationSettings(context)
        }
    }

    /** 打开 Android 16+ 实时更新（Promoted Notifications）设置页，低版本或无页面时回退应用通知设置。 */
    fun openLiveUpdateSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 36) {
            val intent = Intent(ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            startSettingsActivity(context, intent) {
                openAppNotificationSettings(context)
            }
        } else {
            openAppNotificationSettings(context)
        }
    }

    /** 打开精确闹钟权限设置页（API 31+），低版本回退应用详情页。 */
    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            startSettingsActivity(context, intent) {
                openAppDetailsSettings(context)
            }
        } else {
            openAppDetailsSettings(context)
        }
    }

    private fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        startSettingsActivity(context, intent, fallback = null)
    }

    private fun startSettingsActivity(
        context: Context,
        intent: Intent,
        fallback: (() -> Unit)?,
    ) {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            fallback?.invoke()
        }
    }

    private fun applyPrivacy(
        context: Context,
        builder: NotificationCompat.Builder,
        redact: Boolean,
        publicTitle: String,
        publicText: String,
        deadlineEpochMs: Long,
        timeoutMs: Long,
    ) {
        if (redact) {
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_course_reminder)
                .setContentTitle(publicTitle)
                .setContentText(publicText)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setWhen(deadlineEpochMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(timeoutMs)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
    }

    private fun applyPromotedIfAllowed(
        context: Context,
        builder: NotificationCompat.Builder,
        prefs: CourseReminderPrefs,
    ) {
        if (prefs.preferPromotedLiveUpdate && canPostPromotedNotifications(context)) {
            builder.setRequestPromotedOngoing(true)
        }
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun muteSessionPendingIntent(context: Context, sessionKey: String): PendingIntent {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            action = CourseReminderCoordinator.ACTION_MUTE_SESSION
            putExtra(CourseReminderCoordinator.EXTRA_SESSION_KEY, sessionKey)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_MUTE_SESSION,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun dismissTestPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            action = CourseReminderCoordinator.ACTION_DISMISS_TEST
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DISMISS_TEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun formatTimeAndLocation(slot: SectionSlot): String {
        val range = "${slot.start.format(TIME_FMT)}-${slot.end.format(TIME_FMT)}"
        val loc = slot.course.location.trim()
        return if (loc.isNotEmpty()) "$range · $loc" else range
    }

    private fun formatNextCompact(slot: SectionSlot): String {
        val start = slot.start.format(TIME_FMT)
        val loc = slot.course.location.trim()
        return if (loc.isNotEmpty()) "下节 $start $loc" else "下节 $start ${slot.course.name}"
    }

    private fun formatNextDetail(slot: SectionSlot): String {
        val range = "${slot.start.format(TIME_FMT)}-${slot.end.format(TIME_FMT)}"
        val loc = slot.course.location.trim()
        return if (loc.isNotEmpty()) {
            "${slot.course.name}（$range · $loc）"
        } else {
            "${slot.course.name}（$range）"
        }
    }

    private fun buildSubText(section: Int, extraOverlapCount: Int): String =
        if (extraOverlapCount > 0) "第${section}节 · +${extraOverlapCount}门重叠" else "第${section}节"
}
