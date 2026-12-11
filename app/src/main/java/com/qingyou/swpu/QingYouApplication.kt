package com.qingyou.swpu

import android.app.Application
import android.content.Context
import com.qingyou.swpu.data.cache.ScheduleCache
import com.qingyou.swpu.data.net.EduClient
import com.qingyou.swpu.data.net.ElectricityClient
import com.qingyou.swpu.data.net.SessionCookieStore
import com.qingyou.swpu.data.net.SwpuDeanNewsClient
import com.qingyou.swpu.data.net.WiseduSwpuClient
import com.qingyou.swpu.data.pref.SettingsStore
import com.qingyou.swpu.ui.TabletUi
import com.qingyou.swpu.ui.glass.Haptics
import com.qingyou.swpu.ui.wallpaper.Wallpaper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 应用级依赖容器（单例）。 */
class QingYouApplication : Application() {

    lateinit var store: SettingsStore
        private set
    lateinit var cache: ScheduleCache
        private set
    lateinit var cookieStore: SessionCookieStore
        private set
    lateinit var client: EduClient
        private set
    lateinit var newsClient: SwpuDeanNewsClient
        private set
    lateinit var electricityClient: ElectricityClient
        private set

    /** 每日同步专用作用域（应用级）：页面切换时不随界面协程取消。 */
    val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashGuard.install(this)
        store = SettingsStore(applicationContext)
        cache = ScheduleCache(applicationContext)
        cookieStore = SessionCookieStore(applicationContext)
        Haptics.attach(applicationContext)
        Haptics.enabled = store.loadHapticFeedback()
        Wallpaper.attach(applicationContext)
        TabletUi.attach(applicationContext)
        client = WiseduSwpuClient(
            cookieStore = cookieStore,
            semesterCache = store,
        )
        newsClient = SwpuDeanNewsClient(applicationContext.cacheDir)
        electricityClient = ElectricityClient(applicationContext.cacheDir)
    }

    companion object {
        lateinit var instance: QingYouApplication
            private set

        fun deps(context: Context): QingYouApplication =
            context.applicationContext as QingYouApplication
    }
}
