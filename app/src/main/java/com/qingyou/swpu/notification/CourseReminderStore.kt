package com.qingyou.swpu.notification

import android.content.Context
import com.qingyou.swpu.domain.reminder.CourseReminderPrefs

/**
 * 实时课况本地偏好存储（独立 SharedPreferences，仅存本机，不备份）。
 * 供 UI 与非导出 BroadcastReceiver 轻量同步读写。
 */
object CourseReminderStore {

    private const val PREFS_NAME = "course_reminder_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LEAD_MINUTES = "lead_minutes"
    private const val KEY_NOTIFY_PRE_CLASS = "notify_pre_class"
    private const val KEY_NOTIFY_IN_CLASS = "notify_in_class"
    private const val KEY_NOTIFY_BREAK = "notify_break"
    private const val KEY_REDACT_LOCKSCREEN = "redact_lockscreen"
    private const val KEY_PREFER_PROMOTED = "prefer_promoted_live_update"
    private const val KEY_USE_EXACT_ALARM = "use_exact_alarm"
    private const val KEY_MUTED_SESSION_KEY = "muted_session_key"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPrefs(context: Context): CourseReminderPrefs {
        val sp = prefs(context)
        val rawLead = sp.getInt(KEY_LEAD_MINUTES, CourseReminderPrefs.DEFAULT_LEAD_MINUTES)
        val lead = CourseReminderPrefs.normalizeLeadMinutes(rawLead)
        return CourseReminderPrefs(
            enabled = sp.getBoolean(KEY_ENABLED, false),
            leadMinutes = lead,
            notifyPreClass = sp.getBoolean(KEY_NOTIFY_PRE_CLASS, true),
            notifyInClass = sp.getBoolean(KEY_NOTIFY_IN_CLASS, true),
            notifyBreak = sp.getBoolean(KEY_NOTIFY_BREAK, true),
            redactOnLockScreen = sp.getBoolean(KEY_REDACT_LOCKSCREEN, true),
            preferPromotedLiveUpdate = sp.getBoolean(KEY_PREFER_PROMOTED, false),
            useExactAlarm = sp.getBoolean(KEY_USE_EXACT_ALARM, false),
        )
    }

    fun savePrefs(context: Context, value: CourseReminderPrefs) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, value.enabled)
            .putInt(KEY_LEAD_MINUTES, value.normalizedLeadMinutes)
            .putBoolean(KEY_NOTIFY_PRE_CLASS, value.notifyPreClass)
            .putBoolean(KEY_NOTIFY_IN_CLASS, value.notifyInClass)
            .putBoolean(KEY_NOTIFY_BREAK, value.notifyBreak)
            .putBoolean(KEY_REDACT_LOCKSCREEN, value.redactOnLockScreen)
            .putBoolean(KEY_PREFER_PROMOTED, value.preferPromotedLiveUpdate)
            .putBoolean(KEY_USE_EXACT_ALARM, value.useExactAlarm)
            .apply()
    }

    fun loadMutedSessionKey(context: Context): String? =
        prefs(context).getString(KEY_MUTED_SESSION_KEY, null)?.takeIf { it.isNotBlank() }

    fun saveMutedSessionKey(context: Context, sessionKey: String?) {
        val editor = prefs(context).edit()
        if (sessionKey.isNullOrBlank()) {
            editor.remove(KEY_MUTED_SESSION_KEY)
        } else {
            editor.putString(KEY_MUTED_SESSION_KEY, sessionKey)
        }
        editor.apply()
    }

    /** 立即关闭实时课况并清空静音课段标记（登出或总开关关闭时调用）。 */
    fun disableAndClearMute(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, false)
            .remove(KEY_MUTED_SESSION_KEY)
            .apply()
    }
}
