package com.qingyou.swpu

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.qingyou.swpu.data.net.PortalStatus
import com.qingyou.swpu.data.net.WiseduSwpuClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** 系统可推迟执行。仅检测当前用户，不取课表，不发 UI 事件，不自动重登。 */
class SessionCheckJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = QingYouApplication.deps(this)
        if (!enabled(app) || !app.cookieStore.hasSession()) return false
        running = app.syncScope.launch(Dispatchers.Main) {
            val status = withContext(Dispatchers.IO) {
                (app.client as WiseduSwpuClient).checkInBackground()
            }
            val message = when (status) {
                PortalStatus.Active -> "会话有效"
                PortalStatus.Unknown -> "未能确认，可能断网或维护"
                PortalStatus.Expired -> "需前台复核，已暂停后台校验"
            }
            val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            prefs(app).edit().putString("last", "$time · $message").apply()
            jobFinished(params, false)
            if (status == PortalStatus.Expired) stop(app)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }

    companion object {
        private const val ID = 7021
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("session_check", Context.MODE_PRIVATE)
        fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", true)
        fun last(ctx: Context) = prefs(ctx).getString("last", null) ?: "等待首次校验"

        fun setEnabled(ctx: Context, value: Boolean) {
            prefs(ctx).edit().putBoolean("enabled", value).apply()
            if (value) schedule(ctx) else stop(ctx)
        }

        fun schedule(ctx: Context) {
            if (!enabled(ctx)) return
            val scheduler = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(ID) != null) return
            val job = JobInfo.Builder(ID, ComponentName(ctx, SessionCheckJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TimeUnit.MINUTES.toMillis(20))
                .setPersisted(true)
                .build()
            val result = runCatching { scheduler.schedule(job) }.getOrNull()
            if (result != JobScheduler.RESULT_SUCCESS) {
                prefs(ctx).edit().putString("last", "系统未安排后台校验").apply()
            }
        }

        fun stop(ctx: Context, clear: Boolean = false) {
            ctx.getSystemService(JobScheduler::class.java)?.cancel(ID)
            if (clear) prefs(ctx).edit().remove("last").apply()
        }
    }
}
