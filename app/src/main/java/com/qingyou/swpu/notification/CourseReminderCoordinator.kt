package com.qingyou.swpu.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.usableFor
import com.qingyou.swpu.domain.reminder.CourseReminderPlanner
import com.qingyou.swpu.domain.reminder.CourseReminderPrefs
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicLong

/**
 * 实时课况本地调度协调器。
 *
 * - 全程离线：仅读取本机当前学期课表缓存与偏好设置，不发起任何网络请求或常驻服务；
 * - 串行刷新：所有重算在 IO 调度器经 [refreshMutex] 串行执行，并用 [generation] 拦截过期任务（如登出或关闭瞬间）；
 * - 单闹钟模型：仅维护一个显式不可变 PendingIntent（AlarmManager.RTC_WAKEUP）指向下一个状态边界，
 *   默认使用 setAndAllowWhileIdle，用户主动开启精确闹钟且系统授权时升级为 setExactAndAllowWhileIdle 并保留异常回退。
 */
object CourseReminderCoordinator {

    const val ACTION_ALARM_TICK = "com.qingyou.swpu.action.COURSE_REMINDER_TICK"
    const val ACTION_MUTE_SESSION = "com.qingyou.swpu.action.COURSE_REMINDER_MUTE_SESSION"
    const val ACTION_DISMISS_TEST = "com.qingyou.swpu.action.COURSE_REMINDER_DISMISS_TEST"
    const val EXTRA_SESSION_KEY = "session_key"

    private const val ALARM_REQUEST_CODE = 0x5152

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val generation = AtomicLong(0L)

    /** 异步触发一次本地实时课况重算（安全幂等，可在主线程直接调用）。 */
    fun triggerRefresh(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            runCatching { refreshNow(appCtx) }
        }
    }

    /** 保存更新后的偏好并立即生效；关闭总开关时立即取消通知与闹钟并阻断旧任务。 */
    fun updatePrefsAndRefresh(context: Context, prefs: CourseReminderPrefs) {
        val appCtx = context.applicationContext
        generation.incrementAndGet()
        CourseReminderStore.savePrefs(appCtx, prefs)
        if (!prefs.enabled) {
            CourseReminderStore.saveMutedSessionKey(appCtx, null)
            cancelAlarm(appCtx)
            CourseReminderNotifier.cancelLive(appCtx)
            CourseReminderNotifier.cancelTest(appCtx)
        } else {
            triggerRefresh(appCtx)
        }
    }

    /** 立即关闭实时课况、取消全部闹钟与通知并递增代际，防止在途协程回写旧状态（用于登出与关闭）。 */
    fun disableAndCancel(context: Context) {
        val appCtx = context.applicationContext
        generation.incrementAndGet()
        CourseReminderStore.disableAndClearMute(appCtx)
        cancelAlarm(appCtx)
        CourseReminderNotifier.cancelLive(appCtx)
        CourseReminderNotifier.cancelTest(appCtx)
    }

    /** 关闭 60 秒测试提醒（不影响真实课表闹钟）。 */
    fun dismissTestReminder(context: Context) {
        CourseReminderNotifier.cancelTest(context.applicationContext)
    }

    /** 静音当前连续课段并立即重算下一未静音课段的唤醒时间。 */
    suspend fun muteSession(context: Context, sessionKey: String?) {
        val appCtx = context.applicationContext
        if (!sessionKey.isNullOrBlank()) {
            CourseReminderStore.saveMutedSessionKey(appCtx, sessionKey)
        }
        CourseReminderNotifier.cancelLive(appCtx)
        refreshNow(appCtx)
    }

    /** 在 IO 线程串行重算当前实时课况并更新单个下一边界闹钟。 */
    suspend fun refreshNow(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        refreshMutex.withLock {
            val token = generation.get()
            val prefs = CourseReminderStore.loadPrefs(appCtx)
            if (!prefs.enabled || !prefs.hasAnyPhaseEnabled || !CourseReminderNotifier.areNotificationsEnabled(appCtx)) {
                if (token == generation.get()) {
                    cancelAlarm(appCtx)
                    CourseReminderNotifier.cancelLive(appCtx)
                }
                return@withLock
            }

            val nowZoned = ZonedDateTime.now(ScheduleResolver.schoolZone)
            val now = nowZoned.toLocalDateTime()
            val today = now.toLocalDate()
            val sem = Semester.currentForDate(today)

            val app = QingYouApplication.deps(appCtx)
            val cached = app.cache.load(sem)
            val weekDates = cached?.weekDates.usableFor(sem, sem)
            if (cached == null || weekDates == null) {
                if (token == generation.get()) {
                    cancelAlarm(appCtx)
                    CourseReminderNotifier.cancelLive(appCtx)
                }
                return@withLock
            }

            val mergedCourses = app.cache.loadMergedCourses(sem, cached.result.courses)
            val skippedKeys = app.store.loadSkippedCourses()
            val holidayAdjust = app.store.loadHolidayAdjust()

            var mutedSessionKey = CourseReminderStore.loadMutedSessionKey(appCtx)
            if (mutedSessionKey != null) {
                val mutedDate = runCatching { LocalDateTime.parse(mutedSessionKey).toLocalDate() }.getOrNull()
                if (mutedDate != null && mutedDate.isBefore(today)) {
                    CourseReminderStore.saveMutedSessionKey(appCtx, null)
                    mutedSessionKey = null
                }
            }

            val plan = CourseReminderPlanner.planAcrossTerm(
                courses = mergedCourses,
                weekDates = weekDates,
                now = now,
                prefs = prefs,
                skippedKeys = skippedKeys,
                holidayAdjust = holidayAdjust,
                mutedSessionKey = mutedSessionKey,
            )

            // 过期任务保护：在磁盘读取期间若已登出、关闭或偏好变更，直接放弃写通知与排闹钟
            if (token != generation.get() || !CourseReminderStore.loadPrefs(appCtx).enabled) {
                return@withLock
            }

            val active = plan.active
            if (active != null) {
                CourseReminderNotifier.showLiveState(
                    context = appCtx,
                    state = active,
                    prefs = prefs,
                    nowEpochMs = nowZoned.toInstant().toEpochMilli(),
                )
            } else {
                CourseReminderNotifier.cancelLive(appCtx)
            }

            val nextTrigger = plan.nextTriggerAt
            if (nextTrigger != null) {
                val triggerEpochMs = nextTrigger
                    .atZone(ScheduleResolver.schoolZone)
                    .toInstant()
                    .toEpochMilli()
                scheduleNextAlarm(appCtx, triggerEpochMs, prefs.useExactAlarm)
            } else {
                cancelAlarm(appCtx)
            }

            // 二次过期保护：在发通知/排闹钟期间若被关闭或登出，立即清理刚写入的闹钟与常驻通知
            val latestPrefs = CourseReminderStore.loadPrefs(appCtx)
            if (token != generation.get() || !latestPrefs.enabled) {
                if (!latestPrefs.enabled || !latestPrefs.hasAnyPhaseEnabled) {
                    cancelAlarm(appCtx)
                    CourseReminderNotifier.cancelLive(appCtx)
                }
            }
        }
    }

    private fun scheduleNextAlarm(context: Context, targetEpochMs: Long, useExactAlarm: Boolean) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmPendingIntent(context)
        val triggerAtMs = maxOf(targetEpochMs, System.currentTimeMillis() + 1_000L)
        if (useExactAlarm && CourseReminderNotifier.canScheduleExactAlarms(context)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    private fun cancelAlarm(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(alarmPendingIntent(context))
        }
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, CourseReminderReceiver::class.java).setAction(ACTION_ALARM_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
