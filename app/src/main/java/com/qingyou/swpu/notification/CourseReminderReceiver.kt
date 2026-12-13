package com.qingyou.swpu.notification

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 实时课况非导出广播接收器。
 *
 * 响应单次闹钟边界、通知操作（停止本次提醒 / 关闭测试）、开机、应用更新、时间/时区变更及精确闹钟授权变更；
 * 统一在 goAsync 内切至 IO 按当前真实时间重算（无历史补发），并在 finally 中保证 finish()。
 */
class CourseReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == CourseReminderCoordinator.ACTION_DISMISS_TEST) {
            CourseReminderCoordinator.dismissTestReminder(context)
            return
        }

        val isExactAlarmPermChanged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        val supportedReplanAction = action == CourseReminderCoordinator.ACTION_ALARM_TICK ||
            action == CourseReminderCoordinator.ACTION_MUTE_SESSION ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            isExactAlarmPermChanged
        if (!supportedReplanAction) return

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        val sessionKey = if (action == CourseReminderCoordinator.ACTION_MUTE_SESSION) {
            intent.getStringExtra(CourseReminderCoordinator.EXTRA_SESSION_KEY)
        } else {
            null
        }
        receiverScope.launch {
            try {
                if (action == CourseReminderCoordinator.ACTION_MUTE_SESSION) {
                    CourseReminderCoordinator.muteSession(appCtx, sessionKey)
                } else {
                    CourseReminderCoordinator.refreshNow(appCtx)
                }
            } catch (_: Exception) {
                // 广播内静默容错，避免异常阻断后续系统调度
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
