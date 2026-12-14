package com.qingyou.swpu.ui.schedule

import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.color.ensureCourseColorIndex
import com.qingyou.swpu.data.model.skipKey
import com.qingyou.swpu.ui.glass.GlassTopBar
import com.qingyou.swpu.ui.glass.LocalAppBackdrop
import com.qingyou.swpu.ui.glass.LocalDialogBackdrop
import com.qingyou.swpu.ui.glass.LocalPageBackgroundBackdrop
import com.qingyou.swpu.ui.glass.LocalTopBarBackdrop
import com.qingyou.swpu.ui.glass.LocalTopBarTitleAlphaValue
import com.qingyou.swpu.ui.glass.KyantMiuixBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton as MiuixGlassIconButton
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Loop
import com.qingyou.swpu.widget.WidgetPusher
import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.HolidayAdjustCalendar
import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.formatSectionsText
import com.qingyou.swpu.data.model.formatWeeksText
import com.qingyou.swpu.data.model.usableFor
import com.qingyou.swpu.data.net.EduException
import com.qingyou.swpu.ui.LocalHostSuppressed
import com.qingyou.swpu.ui.LocalNavRailHostsActions
import com.qingyou.swpu.ui.LocalPageHost
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.SessionGuard
import androidx.activity.compose.BackHandler
import com.qingyou.swpu.ui.sync.DailySync
import com.qingyou.swpu.ui.sync.SyncPhase
import com.qingyou.swpu.ui.wallpaper.Wallpaper
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.glass.Haptics
import com.qingyou.swpu.ui.glass.LiquidSlider
import com.qingyou.swpu.ui.theme.schedulePageBase
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** 课表页：PageView 滑动切周 + 学期/周次面板 + 更多菜单。 */
/**
 * 课表页跨切页状态缓存：AnimatedContent 切走时页面销毁、remember 全部重置，
 * 返回时会闪现"正在获取课表/本学期暂无课程"并重新走加载——数据恢复与回写
 * 都走这个缓存，切回时立即呈现上次数据（initLoad 见缓存时跳过重复加载）。
 */
internal object SchedulePageCache {
    // snapshot state：MainActivity 冷启动预热（IO 线程写入）自动驱动 UI 更新，
    // 页面销毁重建时数据天然保留，无需 remember 层与回写
    val semestersState = mutableStateOf<List<Semester>>(emptyList())
    val selectedState = mutableStateOf<Semester?>(null)
    val coursesState = mutableStateOf<List<Course>>(emptyList())
    val studentNameState = mutableStateOf("")
    val weekDatesState = mutableStateOf<WeekDates?>(null)
    val courseColorIndexState = mutableStateOf<Map<String, Int>?>(null)
    val loadedState = mutableStateOf(false)
    val loadingState = mutableStateOf(true)
    /** 全屏错误态文案（无缓存可展示时由每日同步写入；有缓存时错误只体现在底栏芯片上） */
    val errorState = mutableStateOf<String?>(null)
    /** PC 课表接口失联、备用通道只拿到当前学期：提示可完整收录（进程内只弹一次） */
    val fallbackNoticeState = mutableStateOf(false)
    /**
     * 全局「更多」菜单（侧栏右上角/顶栏）在任意页面切换学期：递增后，
     * 课表页在场则立即重载；不在场时已置 [loadedState] = false，进入时由 initLoad 接管。
     */
    val semesterVersionState = mutableIntStateOf(0)
    var semesterVersionConsumed: Int = 0
    /** 全局「更多」菜单的手动刷新请求：课表页在场强制重载，不在场时进入后补做 */
    val refreshVersionState = mutableIntStateOf(0)
    var refreshVersionConsumed: Int = 0

    /** 底栏长按快调周次：课表页到场时注册（0 = 不可用/「全部」页） */
    val quickWeekState = mutableIntStateOf(0)
    val quickWeekCountState = mutableIntStateOf(0)
    var quickWeekSelect: ((Int) -> Unit)? = null
    /** 快调条是否展开：仅此期间全量预组合周页，避免拖累主 tab 切换 */
    val quickWeekActiveState = mutableStateOf(false)

    /** 登出时清空（下个会话重新加载） */
    fun reset() {
        semestersState.value = emptyList()
        selectedState.value = null
        coursesState.value = emptyList()
        studentNameState.value = ""
        weekDatesState.value = null
        courseColorIndexState.value = null
        errorState.value = null
        fallbackNoticeState.value = false
        quickWeekState.intValue = 0
        quickWeekCountState.intValue = 0
        quickWeekSelect = null
        quickWeekActiveState.value = false
        loadedState.value = false
        loadingState.value = true
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    onLogout: () -> Unit,
    onNavigate: (Int) -> Unit = {},
    /** 每日同步判定会话已失效：芯片被点时回登录页（不清凭据，登录页会预填学号） */
    onRelogin: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    val scope = rememberCoroutineScope()

    // 数据状态直接委托页面缓存（跨切页/冷启动预热共享；登出时 reset）
    var semesters by SchedulePageCache.semestersState
    var selected by SchedulePageCache.selectedState
    var courses by SchedulePageCache.coursesState
    var studentName by SchedulePageCache.studentNameState
    var loading by SchedulePageCache.loadingState
    var error by SchedulePageCache.errorState
    var weekDates by SchedulePageCache.weekDatesState
    var courseColorIndex by SchedulePageCache.courseColorIndexState
    // 显示开关走 DataStore Flow 订阅：设置页切换后立即生效，无需重启
    var showStudentName by remember { mutableStateOf(false) }
    var showTeacherName by remember { mutableStateOf(true) }
    var showGridLines by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        app.store.displayPrefsFlow().collect { p ->
            showStudentName = p.showStudentName
            showTeacherName = p.showTeacherName
            showGridLines = p.showGridLines
        }
    }
    // 节假日调休（beta，默认关）：开启后课表按官方放假/补班重排
    var holidayAdjust by remember { mutableStateOf(false) }
    var showWeekJump by remember { mutableStateOf(false) }
    // 周次跳转对话框：先在对话框内选周次（暂存），点确认才提交
    var pendingWeekF by remember { mutableFloatStateOf(1f) }
    // 会话失效交由全局 SessionGuard 统一弹解释窗；同步失败仅在非静默时弹一次
    var showSyncFailInfo by remember { mutableStateOf(false) }
    val syncPrompt = DailySync.prompt.value
    LaunchedEffect(syncPrompt) {
        when (syncPrompt) {
            SyncPhase.NeedLogin -> {
                SessionGuard.notifyExpired()
                DailySync.prompt.value = null
            }
            SyncPhase.Failed -> {
                showSyncFailInfo = true
                DailySync.prompt.value = null
            }
            else -> {}
        }
    }
    // 每日同步的变化清单：进程级状态，切页/返回后仍会提示一次，直到用户确认
    val pendingChanges = DailySync.changed.value
    val fallbackNotice by SchedulePageCache.fallbackNoticeState

    val weekCount = weekDates?.weekCount ?: 20
    // 快调条展开时才全量预组合周页（切换 tab 时不背这份组合成本）
    val quickWeekActive by SchedulePageCache.quickWeekActiveState
    val pagerState = rememberPagerState(pageCount = { weekCount + 1 }, initialPage = 1)
    val currentPage = pagerState.currentPage // 0=全部，1..N=周
    // 学校时区（Asia/Shanghai）当天日期：前台恢复与本地零点刷新，仅更新目标周判定，不强制移动当前浏览页
    var schoolToday by remember { mutableStateOf(currentSchoolDate()) }
    val hostView = LocalView.current
    DisposableEffect(ctx, hostView) {
        val owner = hostView.findViewTreeLifecycleOwner() ?: ctx.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                schoolToday = currentSchoolDate()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(millisUntilNextSchoolMidnight() + 50L)
            schoolToday = currentSchoolDate()
        }
    }
    val backToCurrentWeek = computeBackToCurrentWeekState(
        selectedSemester = selected,
        weekDates = weekDates,
        currentPage = currentPage,
        today = schoolToday,
    )
    val thisWeek = backToCurrentWeek.targetWeek
    var backToWeekJob by remember { mutableStateOf<Job?>(null) }
    fun animateBackToCurrentWeek(withHaptic: Boolean) {
        val target = backToCurrentWeek.targetWeek ?: return
        if (pagerState.currentPage == target) return
        if (backToWeekJob?.isActive == true) return
        if (withHaptic) Haptics.tap()
        backToWeekJob = scope.launch {
            pagerState.animateScrollToPage(target)
        }
    }
    // 返回手势优先回本周课表（再次返回才交给外层：切 tab / 退出）；
    // 对话框与二级页浮层打开时让位，避免在浮层背后偷偷翻周
    val host = LocalPageHost.current
    BackHandler(
        enabled = backToCurrentWeek.visible &&
            !host.dialogActive && !LocalHostSuppressed.current,
    ) {
        animateBackToCurrentWeek(withHaptic = false)
    }

    // 定位当周：跳转不能写在取数分支里——冷启动预热（MainActivity）、缓存秒开、
    // 当日新鲜缓存直接 return 这几条路径都不经过 fetchAndApply，写漏的表现就是
    // 「打开软件停在第 1 周」。统一由这一个 effect 消费 weekDates：任何一条路径把
    // 周次日期送进状态都会定位一次，换学期（WeekDates 换实例）同理。
    // weekDates 为 null（拿不到开学日期）时不动，留在 initialPage=1。
    LaunchedEffect(weekDates) {
        val wd = weekDates ?: return@LaunchedEffect
        pagerState.scrollToPage(wd.weekOf(LocalDate.now()))
    }

    // 底栏长按快调周次：把当前周/总周数与翻页入口交给外壳底栏；
    // 「全部」页不给快调（0 = 不可用），避免长按后无位移却跳出全部页
    LaunchedEffect(currentPage, weekCount) {
        SchedulePageCache.quickWeekState.intValue =
            if (currentPage in 1..weekCount) currentPage else 0
    }
    // 快调翻页走合并管道：拖动侧可能每帧上报周次，这里每 ~16ms（一帧）
// 真正 scrollToPage 一次；周页已全量预组合，换页几乎没有组合成本
    val quickWeekCommits = remember { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(pagerState, weekCount) {
        for (target in quickWeekCommits) {
            pagerState.scrollToPage(target.coerceIn(1, weekCount))
            delay(16)
        }
    }
    DisposableEffect(pagerState, weekCount, quickWeekCommits) {
        SchedulePageCache.quickWeekCountState.intValue = weekCount
        SchedulePageCache.quickWeekSelect = { w -> quickWeekCommits.trySend(w) }
        onDispose {
            SchedulePageCache.quickWeekSelect = null
            SchedulePageCache.quickWeekCountState.intValue = 0
            SchedulePageCache.quickWeekState.intValue = 0
        }
    }

    // 打开对话框时把当前值同步为暂存初值（周次跳转：全部页归到第 1 周）
    LaunchedEffect(showWeekJump) {
        if (showWeekJump) {
            pendingWeekF = currentPage.coerceIn(1, weekCount).toFloat()
        }
    }

    suspend fun ensureColorIndex(cs: List<Course>) {
        courseColorIndex = ensureCourseColorIndex(app.store, cs)
    }

    // 「不上了」标记集（Course.skipKey()）：课表半透明 + 小部件隐藏该课该天安排
    var skippedKeys by remember {
        mutableStateOf(app.store.loadSkippedCourses())
    }

    /** 推送桌面小部件数据（课表/开学日/颜色变化后的唯一出口，失败静默）。
     *  调休开关直接同步读偏好：小部件按当天日期自行重排，必须与开关当前值一致。 */
    fun pushWidget(cs: List<Course>, wd: WeekDates?) {
        WidgetPusher.push(ctx, cs, wd, courseColorIndex, skippedKeys, app.store.loadHolidayAdjust())
    }

    /** 标记/撤销某节课「不上了」（仅该日期当天）：持久化 + 半透明 + 小部件隐藏该课当天安排。 */
    fun toggleSkip(c: Course, date: LocalDate) {
        val key = c.skipKey(date)
        val next = if (key in skippedKeys) skippedKeys - key else skippedKeys + key
        skippedKeys = next
        scope.launch { app.store.saveSkippedCourses(next) }
        pushWidget(courses, weekDates)
    }

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    suspend fun fetchAndApply(sem: Semester) {
        val prevWd = app.cache.load(sem)?.weekDates
        val (result, wd) = coroutineScope {
            val r = async { app.client.fetchSchedule(sem) }
            val w = async { app.client.fetchWeekDates(sem) }
            r.await() to w.await()
        }
        // 周次日期取失败/页面标着别的学期时沿用同学期上一份缓存：
        // 一次请求抖动不能把开学日抹掉（小部件与自动定位都靠它）
        val matchWd = wd.usableFor(sem, Semester.pickPreferred(SchedulePageCache.semestersState.value))
            ?: prevWd
        app.cache.save(sem, result, matchWd)
        val mergedCourses = app.cache.loadMergedCourses(sem, result.courses)
        courses = mergedCourses
        studentName = result.studentName
        weekDates = matchWd
        loading = false
        error = null
        ensureColorIndex(mergedCourses)
        pushWidget(mergedCourses, matchWd)
    }

    suspend fun loadSchedule(forceRefresh: Boolean = false) {
        val sem = selected ?: return
        val cached = app.cache.load(sem)
        if (!forceRefresh && cached != null && cached.fetchedAt == LocalDate.now()) {
            val mergedCourses = app.cache.loadMergedCourses(sem, cached.result.courses)
            courses = mergedCourses
            studentName = cached.result.studentName
            weekDates = cached.weekDates
            loading = false
            error = null
            ensureColorIndex(mergedCourses)
            pushWidget(mergedCourses, cached.weekDates)
            return
        }
        if (!forceRefresh && cached != null) {
            // 跨天旧缓存：先展示，非夜间维护时段再后台更新
            val mergedCourses = app.cache.loadMergedCourses(sem, cached.result.courses)
            courses = mergedCourses
            studentName = cached.result.studentName
            weekDates = cached.weekDates
            loading = false
            error = null
            ensureColorIndex(mergedCourses)
            pushWidget(mergedCourses, cached.weekDates)
            if (!DailySync.isQuietHours()) {
                scope.launch { runCatching { fetchAndApply(sem) } }
            }
            return
        }
        loading = true
        error = null
        try {
            fetchAndApply(sem)
        } catch (e: EduException) {
            loading = false
            if (DailySync.isQuietHours() && courses.isNotEmpty()) {
                toast(DailySync.QUIET_HOURS_HINT)
            } else {
                error = if (DailySync.isQuietHours()) DailySync.QUIET_HOURS_HINT else e.message
            }
        } catch (e: Exception) {
            loading = false
            if (DailySync.isQuietHours() && courses.isNotEmpty()) {
                toast(DailySync.QUIET_HOURS_HINT)
            } else {
                error = if (DailySync.isQuietHours()) DailySync.QUIET_HOURS_HINT else "网络错误：$e"
            }
        }
    }

    /**
     * 只读盘：把该学期的磁盘缓存铺到页面上。返回值表示"读到过缓存文件"，
     * 与"有没有课"无关（空课表也是有效数据，不该继续转圈）。
     * 联网一律交给 [com.qingyou.swpu.ui.sync.DailySync]，页面不再自己发请求。
     */
    suspend fun hydrateFromCache(): Boolean {
        val sems = app.cache.loadCachedSemestersWithData()
            .ifEmpty { app.cache.loadCachedSemesters() }
        if (sems.isEmpty()) return false
        semesters = sems
        val sem = selected ?: (Semester.pickPreferred(sems) ?: sems.first()).also { selected = it }
        val cached = app.cache.load(sem)
        val custom = app.cache.loadCustomCourses(sem)
        if (cached == null && custom.isEmpty()) return false
        val mergedCourses = (cached?.result?.courses.orEmpty()) + custom
        courses = mergedCourses
        studentName = cached?.result?.studentName.orEmpty()
        weekDates = cached?.weekDates
        ensureColorIndex(mergedCourses)
        pushWidget(mergedCourses, cached?.weekDates)
        return true
    }

    suspend fun initLoad() {
        holidayAdjust = app.store.loadHolidayAdjust()
        // 切页返回：数据已从页面缓存恢复，所见即缓存
        if (SchedulePageCache.loadedState.value && courses.isNotEmpty()) {
            // 冷启动预热只搬课表与 loaded，颜色映射可能为空；不补的话首屏先画课名哈希
            // 兜底色，等每日同步写回映射色时整页换色
            if (courseColorIndex == null) ensureColorIndex(courses)
            loading = false
            return
        }
        // 当天首次打开不再全屏等课表：有旧缓存就先摆旧课表，同步进度落在底栏槽的芯片上。
        // 只有"连一个缓存文件都没有"（新装/清空数据后首启）才留在全屏加载，
        // 由每日同步决定结局——成功写入课程或写入全屏错误态。
        if (hydrateFromCache()) {
            SchedulePageCache.loadedState.value = true
            error = null
            loading = false
        } else {
            loading = DailySync.isRunning
        }
    }


    // 初始化完成后消费「更多」菜单（任意页面可达）留下的换学期/刷新请求：
    // 课表页在场时立即执行；不在场时换学期已置 loadedState=false，由上面的 initLoad 接管
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        initLoad()
        initialized = true
    }
    LaunchedEffect(
        initialized,
        SchedulePageCache.semesterVersionState.value,
        SchedulePageCache.refreshVersionState.value,
    ) {
        if (!initialized) return@LaunchedEffect
        if (SchedulePageCache.semesterVersionState.value > SchedulePageCache.semesterVersionConsumed) {
            SchedulePageCache.semesterVersionConsumed = SchedulePageCache.semesterVersionState.value
            loading = true
            loadSchedule() // 换学期重载（内部可能自动定位当前周）
        }
        if (SchedulePageCache.refreshVersionState.value > SchedulePageCache.refreshVersionConsumed) {
            SchedulePageCache.refreshVersionConsumed = SchedulePageCache.refreshVersionState.value
            loadSchedule(forceRefresh = true)
        }
    }

    // 侧栏展开时搜索/设置入口在侧栏，顶栏「更多」不再重复绘制
    val railHostsActions = LocalNavRailHostsActions.current

    // 课程详情对话框的选中课程与所在日期（ScheduleGrid 点击回调提升；"全部"页日期为 null）
    var detailCourse by remember { mutableStateOf<com.qingyou.swpu.data.model.Course?>(null) }
    var detailDate by remember { mutableStateOf<LocalDate?>(null) }
    // 自定义课程编辑对话框 & 长按拖选锁定横向翻周状态
    var editingCustomCourse by remember { mutableStateOf<Course?>(null) }
    var dragSelecting by remember { mutableStateOf(false) }

    fun mutateCustomCourses(transform: (List<Course>) -> List<Course>) {
        val sem = selected ?: return
        scope.launch {
            val currentCustom = app.cache.loadCustomCourses(sem)
            val nextCustom = transform(currentCustom)
            app.cache.saveCustomCourses(sem, nextCustom)
            val official = courses.filter { !it.isCustom }
            val merged = official + nextCustom
            courses = merged
            ensureColorIndex(merged)
            pushWidget(merged, weekDates)
        }
    }

    fun openCourseClick(c: Course, d: LocalDate?) {
        if (c.isCustom) {
            editingCustomCourse = c
        } else {
            detailCourse = c
            detailDate = d
        }
    }

    ScreenScaffold(
        // 页面自己的玻璃浮层（对话框等，主窗口坐标；全局「更多」菜单由外壳提供）
        overlay = {
        // 每日同步发现数据变了：玻璃对话框（原来的 Toast 会被切页销毁、也压不住底栏）
        GlassDialog(
            visible = pendingChanges.isNotEmpty(),
            onDismissRequest = { DailySync.changed.value = emptyList() },
            title = "数据有更新",
            textString = "本次同步检测到${pendingChanges.joinToString("、")}发生变化，" +
                "请留意最新的课程与安排。",
            confirmText = "知道了",
            onConfirm = { DailySync.changed.value = emptyList() },
            dismissText = null,
            onDismiss = { DailySync.changed.value = emptyList() },
        )
        // 备用通道只拿到当前学期：提示可完整收录补齐历史学期（等课表加载完再弹，不挡加载态）
        GlassDialog(
            visible = fallbackNotice && !loading,
            onDismissRequest = { SchedulePageCache.fallbackNoticeState.value = false },
            title = "学期列表不完整",
            textString = "教务 PC 课表接口暂不可用，已改用手机版备用通道，目前只能获取当前学期。" +
                "完整收录可补齐其他学期的课程、考试与成绩。",
            confirmText = "去完整收录",
            onConfirm = {
                SchedulePageCache.fallbackNoticeState.value = false
                onNavigate(4)
            },
            dismissText = "知道了",
            onDismiss = { SchedulePageCache.fallbackNoticeState.value = false },
        )
        // 用户主动选择重新登录时保留本地课表
        GlassDialog(
            visible = showSyncFailInfo,
            onDismissRequest = { showSyncFailInfo = false },
            title = "同步失败",
            textString = "暂时无法同步教务数据。可以继续查看本地缓存。如果网络正常但仍无法同步，请重新登录。",
            confirmText = "重新登录",
            onConfirm = {
                showSyncFailInfo = false
                onRelogin()
            },
            dismissText = "关闭",
            onDismiss = { showSyncFailInfo = false },
        )
        // 周次跳转（液态玻璃对话框，两步式：先选周次，点「跳转」才提交）
        GlassDialog(
            visible = showWeekJump,
            onDismissRequest = { showWeekJump = false },
            title = "周次跳转",
            text = {
                val caption = MaterialTheme.colorScheme.onSurfaceVariant
                val week = pendingWeekF.roundToInt().coerceIn(1, weekCount)
                val currentWeek = thisWeek
                Text(
                    "周次 · 第 $week 周" + if (week == currentWeek) "（当前周）" else "",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = caption,
                )
                Spacer(Modifier.height(16.dp))
                // 采样对话框面板底色（GlassDialog 提供的纯色折射源）：
                // 滑块只折射对话框自身背景，不再透出下方课卡颜色
                LiquidSlider(
                    value = { pendingWeekF },
                    onValueChange = { v ->
                        // 每跨一整周振一次（与上方「第 N 周」读数同档位，连续拖动不会每像素都响）
                        val prev = pendingWeekF.roundToInt().coerceIn(1, weekCount)
                        val next = v.roundToInt().coerceIn(1, weekCount)
                        if (next != prev) Haptics.tick()
                        pendingWeekF = v
                    },
                    valueRange = 1f..weekCount.toFloat(),
                    visibilityThreshold = 0.01f,
                    backdrop = LocalDialogBackdrop.current ?: LocalAppBackdrop.current,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                )
            },
            confirmText = "跳转",
            onConfirm = {
                showWeekJump = false
                val targetWeek = pendingWeekF.roundToInt().coerceIn(1, weekCount)
                scope.launch { pagerState.scrollToPage(targetWeek) }
            },
            dismissText = "取消",
            onDismiss = { showWeekJump = false },
        )
    // 课程详情（玻璃对话框，从 ScheduleGrid 提升到 overlay 主窗口坐标）
    detailCourse?.let { c ->
        val date = detailDate
        val isSkipped = date != null && c.skipKey(date) in skippedKeys
        // 调休开启时该日可能整体放假/补班：手动「不上了」在放假日已无意义
        val holidayName = date?.let { if (holidayAdjust) HolidayAdjustCalendar.holidayName(it) else null }
        val makeup = date?.let { if (holidayAdjust) HolidayAdjustCalendar.makeupOf(it) else null }
        GlassDialog(
            visible = true,
            onDismissRequest = { detailCourse = null; detailDate = null },
            title = c.name,
            text = {
                val rows = mutableListOf(
                    "教师" to c.teacher,
                    "教室" to listOf(c.location, c.campus).filter { it.isNotEmpty() }.joinToString(" "),
                    "节次" to c.rawTime,
                    "周次" to c.weeksText,
                    "教学班" to c.className,
                    "课程性质" to c.type,
                    "学分" to (if (c.credit > 0) c.credit.toString() else ""),
                )
                // 按天标记：明示「不上了」只作用于这一次课
                if (date != null) {
                    rows.add(0, "本次日期" to "${date.monthValue}月${date.dayOfMonth}日")
                }
                when {
                    holidayName != null -> rows.add(0, "当天安排" to "${holidayName}放假，本节停课")
                    makeup != null -> {
                        val src = makeup.replaysDate
                        rows.add(
                            0,
                            "当天安排" to "调休补班，补 ${src.monthValue}月${src.dayOfMonth}日" +
                                "（周${"一二三四五六日"[src.dayOfWeek.value - 1]}）的课",
                        )
                    }
                }
                rows.filter { it.second.isNotEmpty() }.forEach { (label, value) ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.width(72.dp))
                        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            },
            // 「不上了」：仅该日期当天半透明 + 小部件不显示；再次点击同卡可「要上课」恢复。
            // "全部"页无具体日期，无法确定是哪一次课 → 不提供标记按钮
            neutralText = if (date == null || holidayName != null) null else if (isSkipped) "要上课" else "不上了",
            neutralColor = if (isSkipped) Color(0xFF34B87A) else Color(0xFFFC3C57),
            onNeutral = {
                if (date != null) toggleSkip(c, date)
                detailCourse = null
                detailDate = null
            },
            confirmText = "关闭",
            onConfirm = { detailCourse = null; detailDate = null },
        )
    }
    editingCustomCourse?.let { target ->
        CustomCourseEditDialog(
            course = target,
            weekCount = weekCount,
            currentWeek = if (currentPage in 1..weekCount) currentPage else thisWeek,
            onDismiss = { editingCustomCourse = null },
            onSave = { updated ->
                editingCustomCourse = null
                mutateCustomCourses { list ->
                    list.map { if (it.customId == updated.customId) updated else it }
                }
            },
            onDelete = {
                editingCustomCourse = null
                mutateCustomCourses { list ->
                    list.filterNot { it.customId == target.customId }
                }
            },
        )
    }        },
    ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(
                        if (Wallpaper.shown) Color.Transparent else schedulePageBase(),
                    ),
            ) {
                // 页内常驻顶栏（随页面参与切页/push 动画；玻璃按钮折射顶栏局部内容）。
                // 周次选择器与学期标题同行（titleTrailing），对齐紧凑顶栏
                val showBackCapsule = backToCurrentWeek.visible
                val hasTrailingSlot = !railHostsActions || thisWeek != null
                val trailingReservedWidth by animateDpAsState(
                    targetValue = when {
                        showBackCapsule && !railHostsActions -> 120.dp
                        showBackCapsule && railHostsActions -> 76.dp
                        !railHostsActions -> 48.dp
                        else -> 0.dp
                    },
                    label = "scheduleTopBarTrailingReserve",
                )
                GlassTopBar(
                    title = selected?.label ?: "课表",
                    // 壁纸显示期间顶栏不再铺不透明底：否则课表上方会出现一条实心色带
                    backgroundColor = if (Wallpaper.shown) Color.Transparent else schedulePageBase(),
                    // 顶栏直接落在壁纸上：标题/后缀按背板亮度自适应取深墨或亮墨
                    contentColor = Wallpaper.adaptiveInk(MaterialTheme.colorScheme.onSurface),
                    titleTrailing = {
                        // 侧栏折叠胶囊压在顶栏中央：后缀随标题同步淡出并按需停用点击
                        val titleAlpha = LocalTopBarTitleAlphaValue.current
                        Row(
                            Modifier
                                .clickable(enabled = titleAlpha > 0.5f) {
                                    if (semesters.isNotEmpty()) showWeekJump = true
                                }
                                .padding(vertical = 4.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val weekLabel = if (currentPage == 0) "全部课程" else "第 $currentPage 周"
                            val subInk = Wallpaper.adaptiveInk(
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                variant = true,
                            ).copy(alpha = titleAlpha)
                            if (showStudentName && studentName.isNotEmpty()) {
                                Text(
                                    studentName,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .widthIn(max = if (showBackCapsule) 56.dp else 88.dp),
                                    fontSize = 12.sp,
                                    color = subInk,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    " · ",
                                    fontSize = 12.sp,
                                    color = subInk,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Text(
                                weekLabel,
                                fontSize = 12.sp,
                                color = subInk,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Filled.UnfoldMore, null, Modifier.size(14.dp), tint = subInk)
                        }
                    },
                    // 与系统相册对齐：右侧按钮离屏幕边缘留 18dp（默认 8dp 太贴边）
                    trailingEndPadding = 18.dp,
                    trailingReservedWidth = trailingReservedWidth,
                    // 宽屏侧栏展开时「更多」入口在侧栏右上角，顶栏仅按需显示「回本周」胶囊
                    trailing = if (!hasTrailingSlot) {
                        null
                    } else {
                        {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedVisibility(
                                    visible = showBackCapsule,
                                    enter = fadeIn(animationSpec = tween(180)),
                                    exit = fadeOut(animationSpec = tween(150)),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        BackToCurrentWeekCapsule(
                                            targetWeek = thisWeek,
                                            enabled = showBackCapsule,
                                            onClick = { animateBackToCurrentWeek(withHaptic = true) },
                                        )
                                        if (!railHostsActions) {
                                            Spacer(Modifier.width(8.dp))
                                        }
                                    }
                                }
                                if (!railHostsActions) {
                                    // Miuix 玻璃按钮：既作全局菜单锚点（外壳统一创建的 host.moreAnchor），
                                    // 打开期间由 anchor 隐藏本体并绘制替身，收起时缩回原位。
                                    // 采样页面背景（底色/壁纸/压暗），不含页面内容与玻璃自身：
                                    // 顶栏局部捕获层是透明的，玻璃材质拿不到背景、深浅色都显不出来。
                                    val pageBackground = LocalPageBackgroundBackdrop.current
                                    val moreBackdrop = remember(pageBackground) {
                                        pageBackground?.let { KyantMiuixBackdrop(it) }
                                    }
                                    MiuixGlassIconButton(
                                        onClick = {
                                            Haptics.tap()
                                            host.openMore(host.moreAnchor)
                                        },
                                        modifier = Modifier.glassPopupAnchor(host.moreAnchor, cornerRadius = 18.dp),
                                        backdrop = moreBackdrop,
                                        size = 36.dp,
                                    ) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            "更多",
                                            Modifier
                                                .size(18.dp)
                                                .glassPopupAnchorContent(host.moreAnchor),
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
                // 离线不再有页内横幅：当日同步失败只由底栏那颗「同步失败」芯片说明，
                // 点它才展开说明对话框（避免横幅与芯片同时出现）。
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading -> Column(
                            Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text("正在获取课表，首次可能需检测可用学期...")
                        }
                        error != null -> Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Text(error!!, textAlign = TextAlign.Center, fontSize = 14.sp)
                            Spacer(Modifier.height(16.dp))
                            FilledTonalButton(onClick = {
                                error = null
                                loading = true
                                DailySync.start(app)
                            }) { Text("重试") }
                        }
                        courses.isEmpty() -> Column(
                            Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Outlined.EventBusy, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                            Spacer(Modifier.height(12.dp))
                            Text("本学期暂无课程")
                        }
                        else -> {
                            val wd = weekDates
                            Box(Modifier.fillMaxSize()) {
                                HorizontalPager(
                                    state = pagerState,
                                    userScrollEnabled = !dragSelecting,
                                    // 快调条展开时全量预组合所有周页（拖动换页零组合成本）；
                                    // 平时只组合相邻页，避免切 tab 回来时重组 20 个周页
                                    beyondViewportPageCount = if (quickWeekActive) weekCount else 1,
                                    modifier = Modifier.fillMaxSize(),
                                ) { page ->
                                    val defaultWeeksForPage = if (page == 0) {
                                        (1..weekCount).toList()
                                    } else {
                                        listOf(page)
                                    }
                                    val onCreateBlocks: (List<Pair<Int, List<Int>>>) -> List<Course> = { blocks ->
                                        val created = blocks.map { (day, secs) ->
                                            Course(
                                                name = "新自定义课程",
                                                teacher = "",
                                                location = "",
                                                campus = "",
                                                className = "",
                                                dayOfWeek = day,
                                                sections = secs,
                                                weeks = defaultWeeksForPage,
                                                weeksText = formatWeeksText(defaultWeeksForPage),
                                                credit = 0.0,
                                                type = "自定义",
                                                rawTime = formatSectionsText(secs),
                                                customId = java.util.UUID.randomUUID().toString(),
                                            )
                                        }
                                        mutateCustomCourses { it + created }
                                        toast("已添加 ${created.size} 个自定义方格，点击方格编辑内容")
                                        created
                                    }
                                    if (page == 0) {
                                        ScheduleGrid(
                                            courses = courses,
                                            showTeacherName = showTeacherName,
                                            showGridLines = showGridLines,
                                            courseColorIndex = courseColorIndex,
                                            skippedKeys = skippedKeys,
                                            onCourseDetail = { c, d -> openCourseClick(c, d) },
                                            allowLongPressCreate = selected != null,
                                            onDragSelectingChange = { dragSelecting = it },
                                            onCreateCustomBlocks = onCreateBlocks,
                                        )
                                    } else {
                                        val dates = wd?.let { (1..7).map { d -> it.dateOf(page, d) } }
                                        ScheduleGrid(
                                            courses = courses,
                                            currentWeek = page,
                                            currentWeekDates = dates,
                                            showTeacherName = showTeacherName,
                                            showGridLines = showGridLines,
                                            courseColorIndex = courseColorIndex,
                                            skippedKeys = skippedKeys,
                                            holidayAdjust = holidayAdjust,
                                            weekDates = wd,
                                            onCourseDetail = { c, d -> openCourseClick(c, d) },
                                            allowLongPressCreate = selected != null,
                                            onDragSelectingChange = { dragSelecting = it },
                                            onCreateCustomBlocks = onCreateBlocks,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
}

/** 顶栏「回本周」液态玻璃胶囊按钮。 */
@Composable
private fun BackToCurrentWeekCapsule(
    targetWeek: Int?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pageBackground = LocalPageBackgroundBackdrop.current
    val backdrop = pageBackground ?: LocalTopBarBackdrop.current ?: LocalAppBackdrop.current
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = if (Wallpaper.shown) 0.35f else 0.55f)
    val ink = Wallpaper.adaptiveInk(MaterialTheme.colorScheme.onSurface)
    val description = if (targetWeek != null) "回本周，第${targetWeek}周" else "回本周"

    Box(
        modifier = modifier
            .height(36.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { Capsule(style = RoundedCornerStyle.Circular) },
                effects = {
                    vibrancy()
                    blur(4f.dp.toPx())
                    lens(10f.dp.toPx(), 14f.dp.toPx())
                },
                shadow = { Shadow(radius = 4f.dp, offset = DpOffset(0f.dp, 1f.dp)) },
                onDrawSurface = { drawRect(surfaceColor) },
            )
            .semantics {
                contentDescription = description
            }
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = "回到本周",
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "回本周",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

/** 警示红：与考试页「回顾中」按钮同色（同步失败 / 重新登录芯片的底色） */
