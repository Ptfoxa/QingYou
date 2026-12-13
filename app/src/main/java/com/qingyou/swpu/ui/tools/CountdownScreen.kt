package com.qingyou.swpu.ui.tools

import android.app.DatePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.util.AtomicFile
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.usableFor
import com.qingyou.swpu.domain.countdown.CountdownBoard
import com.qingyou.swpu.domain.countdown.CountdownColorPreset
import com.qingyou.swpu.domain.countdown.CountdownIconPreset
import com.qingyou.swpu.domain.countdown.CountdownItem
import com.qingyou.swpu.domain.countdown.CountdownResolver
import com.qingyou.swpu.domain.countdown.CountdownSelectionState
import com.qingyou.swpu.domain.countdown.CustomCountdownEvent
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.settings.SettingsAccents
import com.qingyou.swpu.ui.settings.SettingsCard
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.SettingsSectionTitle
import com.qingyou.swpu.ui.settings.wallpaperAwareCardColor
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.squircle.squircleSurface

private data class CountdownLoadResult(
    val events: List<CustomCountdownEvent>,
    val selectedId: String? = null,
    val error: String? = null,
)

/** 工具箱与倒计时页共享的只读视图快照；[board] 仅在状态变化时重建，避免重组重复计算。 */
internal data class CountdownSnapshot(
    val customEvents: List<CustomCountdownEvent> = emptyList(),
    val selectedId: String? = null,
    val autoEvents: List<CountdownItem> = emptyList(),
    val today: LocalDate = LocalDate.now(ScheduleResolver.schoolZone),
    val storageError: String? = null,
    val loaded: Boolean = false,
    val saving: Boolean = false,
) {
    val board: CountdownBoard = CountdownResolver.buildBoard(
        customEvents = customEvents,
        autoEvents = autoEvents,
        today = today,
        selectedId = selectedId,
    )
}

/**
 * 自定义倒计时本地持久化：
 * 路径固定为 `filesDir/schedule_cache/countdown.v1`（不可使用 `.json` 后缀，以免误触发课表缓存存在判定；
 * 退出登录时会随 `schedule_cache` 目录一并清理，同时清空工具箱选中项）。
 */
private class CountdownLocalStore(private val context: Context) {

    private val mutex = Mutex()

    private fun targetFile(): File =
        File(File(context.filesDir, "schedule_cache"), "countdown.v1")

    suspend fun load(): CountdownLoadResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val file = targetFile()
            val atomic = AtomicFile(file)
            val raw = try {
                atomic.readFully().toString(Charsets.UTF_8)
            } catch (_: FileNotFoundException) {
                return@withContext CountdownLoadResult(emptyList(), selectedId = null)
            } catch (_: Exception) {
                return@withContext CountdownLoadResult(
                    events = emptyList(),
                    selectedId = null,
                    error = "自定义倒计时读取失败，请稍后重试",
                )
            }
            if (raw.isBlank()) {
                return@withContext CountdownLoadResult(emptyList(), selectedId = null)
            }
            try {
                val root = JSONObject(raw)
                val items = root.optJSONArray("items") ?: JSONArray()
                val parsed = ArrayList<CustomCountdownEvent>(items.length())
                var skippedCorrupt = false
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i)
                    if (obj == null) {
                        skippedCorrupt = true
                        continue
                    }
                    val id = obj.optString("id", "").trim()
                    val title = obj.optString("title", "").trim()
                    val date = runCatching { LocalDate.parse(obj.optString("date", "")) }.getOrNull()
                    if (id.isEmpty() || title.isEmpty() || date == null) {
                        skippedCorrupt = true
                        continue
                    }
                    parsed.add(
                        CustomCountdownEvent(
                            id = id,
                            title = title,
                            date = date,
                            icon = CountdownIconPreset.fromKey(obj.optString("icon", "")),
                            color = CountdownColorPreset.fromKey(obj.optString("color", "")),
                            pinned = obj.optBoolean("pinned", false),
                            createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
                        ),
                    )
                }
                val hasSelectedKey = root.has("selectedId")
                val rawSelectedId = if (!hasSelectedKey || root.isNull("selectedId")) {
                    null
                } else {
                    root.optString("selectedId", "").trim().ifEmpty { null }
                }
                val normalized = CountdownResolver.normalizeSelectionState(
                    events = parsed,
                    selectedId = rawSelectedId,
                    hasExplicitSelection = hasSelectedKey,
                )
                CountdownLoadResult(
                    events = normalized.events,
                    selectedId = normalized.selectedId,
                    error = if (skippedCorrupt) "部分异常倒计时条目已自动跳过" else null,
                )
            } catch (_: Exception) {
                CountdownLoadResult(
                    events = emptyList(),
                    selectedId = null,
                    error = "本地倒计时文件已损坏，可重新添加事件",
                )
            }
        }
    }

    suspend fun save(state: CountdownSelectionState): Result<Unit> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val normalized = CountdownResolver.normalizeSelectionState(
                    events = state.events,
                    selectedId = state.selectedId,
                    hasExplicitSelection = true,
                )
                val arr = JSONArray()
                for (event in normalized.events) {
                    arr.put(
                        JSONObject().apply {
                            put("id", event.id)
                            put("title", event.title)
                            put("date", event.date.toString())
                            put("icon", event.icon.key)
                            put("color", event.color.key)
                            put("pinned", event.pinned)
                            put("createdAtEpochMs", event.createdAtEpochMs)
                        },
                    )
                }
                val payload = JSONObject().apply {
                    put("version", 1)
                    put("selectedId", normalized.selectedId ?: JSONObject.NULL)
                    put("items", arr)
                }.toString()

                val file = targetFile()
                val parent = file.parentFile
                if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
                    throw java.io.IOException("无法创建倒计时存储目录")
                }
                val atomic = AtomicFile(file)
                var stream: FileOutputStream? = null
                try {
                    stream = atomic.startWrite()
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                    atomic.finishWrite(stream)
                    stream = null
                } catch (e: Exception) {
                    if (stream != null) {
                        atomic.failWrite(stream)
                    }
                    throw e
                }
            }
        }
    }
}

/** 工具箱卡片与倒计时详情页共用的单一本地事件仓库（无网络、IO 全在后台线程）。 */
internal object CountdownRepository {

    private val ioMutex = Mutex()
    private val _snapshot = MutableStateFlow(CountdownSnapshot())
    val snapshot: StateFlow<CountdownSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var localStore: CountdownLocalStore? = null

    private fun storeFor(context: Context): CountdownLocalStore =
        localStore ?: synchronized(this) {
            localStore ?: CountdownLocalStore(context.applicationContext).also { localStore = it }
        }

    suspend fun refresh(context: Context) {
        val appContext = context.applicationContext
        val store = storeFor(appContext)
        ioMutex.withLock {
            val currentNow = LocalDateTime.now(ScheduleResolver.schoolZone)
            val today = currentNow.toLocalDate()
            val loadedCustom = store.load()
            val derivedAuto = withContext(Dispatchers.IO) {
                runCatching {
                    val app = QingYouApplication.deps(appContext)
                    val sem = Semester.currentForDate(today)
                    val cachedSchedule = app.cache.load(sem)
                    val officialCourses = cachedSchedule?.result?.courses.orEmpty()
                    val mergedCourses = app.cache.loadMergedCourses(sem, officialCourses)
                    val validWeekDates = cachedSchedule?.weekDates?.usableFor(sem, sem)
                    val exams = app.cache.loadExams(sem)?.items.orEmpty()
                    val skippedKeys = app.store.loadSkippedCourses()
                    val holidayAdjust = app.store.loadHolidayAdjust()

                    buildList {
                        addAll(CountdownResolver.resolveAutoExamEvents(exams, currentNow))
                        CountdownResolver.resolveLastScheduledCourseEvent(
                            courses = mergedCourses,
                            weekDates = validWeekDates,
                            today = today,
                            skippedKeys = skippedKeys,
                            holidayAdjust = holidayAdjust,
                        )?.let { add(it) }
                    }
                }.getOrDefault(emptyList())
            }
            val current = _snapshot.value
            _snapshot.value = current.copy(
                customEvents = loadedCustom.events,
                selectedId = loadedCustom.selectedId,
                autoEvents = derivedAuto,
                today = today,
                storageError = loadedCustom.error,
                loaded = true,
                saving = false,
            )
        }
    }

    suspend fun commit(context: Context, nextState: CountdownSelectionState): Boolean {
        val appContext = context.applicationContext
        val store = storeFor(appContext)
        return ioMutex.withLock {
            withContext(NonCancellable) {
                val previous = _snapshot.value
                val normalized = CountdownResolver.normalizeSelectionState(
                    events = nextState.events,
                    selectedId = nextState.selectedId,
                    hasExplicitSelection = true,
                )
                _snapshot.value = previous.copy(
                    customEvents = normalized.events,
                    selectedId = normalized.selectedId,
                    saving = true,
                )
                var committed = false
                try {
                    val result = store.save(normalized)
                    committed = result.isSuccess
                } finally {
                    _snapshot.value = if (committed) {
                        _snapshot.value.copy(
                            saving = false,
                            storageError = null,
                            loaded = true,
                        )
                    } else {
                        previous.copy(
                            saving = false,
                            storageError = "保存倒计时失败，请检查存储空间后重试",
                        )
                    }
                }
                committed
            }
        }
    }

    /** 退出登录时调用：串行等待未完成 IO 后清空全局内存快照，避免新会话首帧闪现上一账号数据。 */
    internal suspend fun resetAfterLogout() {
        ioMutex.withLock {
            _snapshot.value = CountdownSnapshot()
        }
    }

    fun dismissStorageError() {
        val current = _snapshot.value
        if (current.storageError != null) {
            _snapshot.value = current.copy(storageError = null)
        }
    }
}

/** 共享的后台刷新钩子：初始/返回刷新、前台 ON_RESUME 刷新与东八区跨日自动刷新。 */
@Composable
internal fun CountdownRefreshEffect(
    active: Boolean,
    refreshKey: Any? = Unit,
) {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(active, refreshKey) {
        if (active) {
            CountdownRepository.refresh(ctx)
        }
    }

    DisposableEffect(active, hostView, ctx) {
        if (!active) {
            onDispose {}
        } else {
            val owner = hostView.findViewTreeLifecycleOwner() ?: ctx.findLifecycleOwner()
            var needsResumeRefresh = false
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> needsResumeRefresh = true
                    Lifecycle.Event.ON_RESUME -> {
                        if (needsResumeRefresh) {
                            needsResumeRefresh = false
                            scope.launch { CountdownRepository.refresh(ctx) }
                        }
                    }
                    else -> Unit
                }
            }
            owner?.lifecycle?.addObserver(observer)
            onDispose { owner?.lifecycle?.removeObserver(observer) }
        }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            val waitMs = CountdownResolver.millisUntilNextSchoolMidnight(
                ZonedDateTime.now(ScheduleResolver.schoolZone),
            )
            delay(waitMs)
            CountdownRepository.refresh(ctx)
        }
    }
}

@Composable
fun CountdownScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val snapshot by CountdownRepository.snapshot.collectAsState()

    var showEditor by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CustomCountdownEvent?>(null) }
    var deletingEvent by remember { mutableStateOf<CustomCountdownEvent?>(null) }

    CountdownRefreshEffect(active = true)

    fun persistState(next: CountdownSelectionState, successToast: String? = null) {
        if (snapshot.saving) return
        val appCtx = ctx.applicationContext
        scope.launch {
            val ok = CountdownRepository.commit(appCtx, next)
            if (ok) {
                if (successToast != null) {
                    Toast.makeText(appCtx, successToast, Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(appCtx, "保存失败，已恢复原数据", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun selectForToolbox(item: CountdownItem) {
        if (!item.isUpcoming || snapshot.saving) return
        if (item.selectedForToolbox) {
            Toast.makeText(ctx, "当前已在工具箱显示", Toast.LENGTH_SHORT).show()
            return
        }
        val next = CountdownResolver.selectForToolbox(snapshot.customEvents, item.id)
        persistState(next, "已显示在工具箱")
    }

    val today = snapshot.today
    val board = snapshot.board
    val saving = snapshot.saving

    if (showEditor) {
        CountdownEditorDialog(
            initial = editingEvent,
            today = today,
            onDismiss = {
                showEditor = false
                editingEvent = null
            },
            onSave = { event ->
                val wasEditing = editingEvent != null
                showEditor = false
                editingEvent = null
                val next = CountdownResolver.saveAndSelectCustomEvent(snapshot.customEvents, event)
                persistState(
                    next,
                    if (wasEditing) "已更新并显示在工具箱" else "已添加并显示在工具箱",
                )
            },
        )
    }

    deletingEvent?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingEvent = null },
            title = { Text("删除倒计时") },
            text = { Text("确认删除「${target.title}」吗？删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingEvent = null
                        val next = CountdownResolver.deleteCustomEventWithSelection(
                            events = snapshot.customEvents,
                            id = target.id,
                            currentSelectedId = snapshot.selectedId,
                        )
                        persistState(next, "已删除倒计时")
                    },
                ) {
                    Text("删除", color = Color(0xFFE53935), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingEvent = null }) { Text("取消") }
            },
        )
    }

    ScreenScaffold(hideBottomBar = true, opaqueBackdrop = false) {
        SettingsPage(
            title = "倒计时",
            onBack = onBack,
            allowWallpaper = true,
            actions = {
                IconButton(
                    enabled = !saving,
                    onClick = {
                        editingEvent = null
                        showEditor = true
                    },
                ) {
                    Icon(Icons.Filled.Add, "新建倒计时")
                }
            },
        ) {
            Spacer(Modifier.height(8.dp))

            snapshot.storageError?.let { msg ->
                SettingsCard(transparentForWallpaper = true) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            null,
                            Modifier.size(18.dp),
                            tint = SettingsAccents.Orange,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            msg,
                            fontSize = 12.5.sp,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { CountdownRepository.dismissStorageError() }) {
                            Text("知道了", fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (board.featured != null) {
                FeaturedCountdownCard(
                    item = board.featured,
                    saving = saving,
                    onSelectForToolbox = ::selectForToolbox,
                    onEdit = { event ->
                        editingEvent = event
                        showEditor = true
                    },
                    onDelete = { event -> deletingEvent = event },
                )
            } else if (board.past.isEmpty()) {
                SettingsCard(transparentForWallpaper = true) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .squircleSurface(color = SettingsAccents.Blue, cornerRadius = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Timer, null, Modifier.size(28.dp), tint = Color.White)
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "还没有倒计时",
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "添加考试、比赛、出行或纪念日，也可自动展示当前学期缓存的考试与最后一节课。",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                editingEvent = null
                                showEditor = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SettingsAccents.Blue,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("新建倒计时", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (board.featured != null || board.past.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        enabled = !saving,
                        onClick = {
                            editingEvent = null
                            showEditor = true
                        },
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.Add, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建自定义倒计时", fontSize = 13.sp)
                    }
                }
            }

            if (board.upcoming.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                SettingsSectionTitle("即将到来", onWallpaper = true)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    board.upcoming.forEach { item ->
                        CountdownItemCard(
                            item = item,
                            muted = false,
                            saving = saving,
                            onSelectForToolbox = ::selectForToolbox,
                            onEdit = { event ->
                                editingEvent = event
                                showEditor = true
                            },
                            onDelete = { event -> deletingEvent = event },
                        )
                    }
                }
            }

            if (board.past.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SettingsSectionTitle("已结束", onWallpaper = true)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    board.past.forEach { item ->
                        CountdownItemCard(
                            item = item,
                            muted = true,
                            saving = saving,
                            onSelectForToolbox = ::selectForToolbox,
                            onEdit = { event ->
                                editingEvent = event
                                showEditor = true
                            },
                            onDelete = { event -> deletingEvent = event },
                        )
                    }
                }
            }

            if (snapshot.autoEvents.isEmpty()) {
                Spacer(Modifier.height(14.dp))
                SettingsCard(transparentForWallpaper = true) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            null,
                            Modifier.size(17.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "暂无当前学期的本地考试或排课缓存；同步课表或考试后将自动显示校园日程，不影响自定义倒计时。",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(100.dp))
        }
    }
}

@Composable
private fun FeaturedCountdownCard(
    item: CountdownItem,
    saving: Boolean,
    onSelectForToolbox: (CountdownItem) -> Unit,
    onEdit: (CustomCountdownEvent) -> Unit,
    onDelete: (CustomCountdownEvent) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = Color(item.color.argb)
    val baseCard = wallpaperAwareCardColor(transparentForWallpaper = true)
    val shape = RoundedCornerShape(22.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(baseCard)
            .border(1.dp, accent.copy(alpha = 0.28f), shape)
            .then(
                if (item.customEvent != null) {
                    Modifier.clickable { onEdit(item.customEvent) }
                } else {
                    Modifier
                },
            )
            .padding(18.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .squircleSurface(color = accent, cornerRadius = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(countdownIconVector(item.icon), null, Modifier.size(22.dp), tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TagChip(
                        text = if (item.selectedForToolbox) "工具箱显示" else "默认展示",
                        color = accent,
                    )
                    if (item.isAuto) {
                        TagChip(text = "自动", color = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    item.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(accent.copy(alpha = 0.11f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    CountdownResolver.formatCountdownDate(item.date),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                if (item.subtitle != CountdownResolver.formatCountdownDate(item.date)) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        item.subtitle,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            if (item.isToday) {
                Text(
                    "就是今天",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent,
                )
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        item.daysRemaining.toString(),
                        fontSize = 36.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "天",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val custom = item.customEvent
        val compactPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                enabled = !saving,
                contentPadding = compactPadding,
                onClick = { onSelectForToolbox(item) },
            ) {
                Icon(
                    if (item.selectedForToolbox) Icons.Filled.Check else Icons.Outlined.PushPin,
                    null,
                    Modifier.size(16.dp),
                    tint = accent,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (item.selectedForToolbox) "已在工具箱显示" else "显示在工具箱",
                    fontSize = 12.5.sp,
                    fontWeight = if (item.selectedForToolbox) FontWeight.SemiBold else FontWeight.Medium,
                    color = accent,
                    maxLines = 1,
                )
            }
            if (custom != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(contentPadding = compactPadding, onClick = { onEdit(custom) }) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                        Spacer(Modifier.width(3.dp))
                        Text("编辑", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                    TextButton(contentPadding = compactPadding, onClick = { onDelete(custom) }) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = Color(0xFFE53935))
                        Spacer(Modifier.width(3.dp))
                        Text("删除", fontSize = 12.5.sp, color = Color(0xFFE53935), maxLines = 1)
                    }
                }
            }
        }
        if (custom == null) {
            Text(
                "根据当前学期本地缓存自动计算 · 不可编辑",
                fontSize = 11.5.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CountdownItemCard(
    item: CountdownItem,
    muted: Boolean,
    saving: Boolean,
    onSelectForToolbox: (CountdownItem) -> Unit,
    onEdit: (CustomCountdownEvent) -> Unit,
    onDelete: (CustomCountdownEvent) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = Color(item.color.argb)
    val cardColor = wallpaperAwareCardColor(transparentForWallpaper = true)
    val shape = RoundedCornerShape(18.dp)
    val custom = item.customEvent

    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (muted) 0.78f else 1f)
            .clip(shape)
            .background(cardColor)
            .then(
                if (custom != null) Modifier.clickable { onEdit(custom) } else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .squircleSurface(
                        color = if (muted) accent.copy(alpha = 0.55f) else accent,
                        cornerRadius = 11.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(countdownIconVector(item.icon), null, Modifier.size(20.dp), tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        item.title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.isAuto) {
                        TagChip(text = "自动", color = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    item.subtitle,
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (muted) scheme.onSurface.copy(alpha = 0.06f)
                        else accent.copy(alpha = 0.13f),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    CountdownResolver.formatCountdownBadge(item.daysRemaining),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (muted) scheme.onSurfaceVariant else accent,
                )
            }
        }

        if (!muted || custom != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (!muted) Arrangement.SpaceBetween else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!muted) {
                    TextButton(
                        enabled = !saving,
                        onClick = { onSelectForToolbox(item) },
                    ) {
                        Icon(
                            Icons.Outlined.PushPin,
                            null,
                            Modifier.size(15.dp),
                            tint = accent,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "显示在工具箱",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = accent,
                        )
                    }
                }
                if (custom != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onEdit(custom) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Edit,
                                "编辑",
                                Modifier.size(17.dp),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onDelete(custom) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                "删除",
                                Modifier.size(17.dp),
                                tint = Color(0xFFE53935),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagChip(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@Composable
private fun CountdownEditorDialog(
    initial: CustomCountdownEvent?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: (CustomCountdownEvent) -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var date by remember(initial, today) { mutableStateOf(initial?.date ?: today.plusDays(7)) }
    var icon by remember(initial) { mutableStateOf(initial?.icon ?: CountdownIconPreset.FLAG) }
    var color by remember(initial) { mutableStateOf(initial?.color ?: CountdownColorPreset.BLUE) }

    val accent = Color(color.argb)
    val canSave = title.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建倒计时" else "编辑倒计时") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(30) },
                    label = { Text("事件名称") },
                    placeholder = { Text("例如：四六级考试、放假回家") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 原生系统日期选择器
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "目标日期",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.onSurface.copy(alpha = 0.06f))
                            .clickable {
                                DatePickerDialog(
                                    ctx,
                                    { _, year, month, dayOfMonth ->
                                        date = LocalDate.of(year, month + 1, dayOfMonth)
                                    },
                                    date.year,
                                    date.monthValue - 1,
                                    date.dayOfMonth,
                                ).show()
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            null,
                            Modifier.size(18.dp),
                            tint = accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            CountdownResolver.formatCountdownDate(date),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            CountdownResolver.formatCountdownBadge(
                                CountdownResolver.daysRemaining(date, today),
                            ),
                            fontSize = 12.sp,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // 图标预设
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "图标",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CountdownIconPreset.entries.forEach { preset ->
                            val selected = preset == icon
                            val chipShape = RoundedCornerShape(12.dp)
                            Row(
                                Modifier
                                    .clip(chipShape)
                                    .background(
                                        if (selected) accent.copy(alpha = 0.15f)
                                        else scheme.onSurface.copy(alpha = 0.05f),
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) accent else Color.Transparent,
                                        shape = chipShape,
                                    )
                                    .clickable { icon = preset }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    countdownIconVector(preset),
                                    null,
                                    Modifier.size(16.dp),
                                    tint = if (selected) accent else scheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    preset.label,
                                    fontSize = 12.sp,
                                    color = if (selected) accent else scheme.onSurface,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                // 主题色预设
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "主题色",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CountdownColorPreset.entries.forEach { preset ->
                            val swatch = Color(preset.argb)
                            val selected = preset == color
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(
                                        width = if (selected) 2.5.dp else 0.dp,
                                        color = if (selected) scheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable { color = preset },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Icons.Filled.Check, preset.label, Modifier.size(16.dp), tint = Color.White)
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        null,
                        Modifier.size(15.dp),
                        tint = scheme.onSurfaceVariant,
                    )
                    Text(
                        "保存后将自动显示在工具箱",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        CustomCountdownEvent(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            title = title.trim(),
                            date = date,
                            icon = icon,
                            color = color,
                            pinned = true,
                            createdAtEpochMs = initial?.createdAtEpochMs ?: System.currentTimeMillis(),
                        ),
                    )
                },
            ) { Text("保存", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

internal fun countdownIconVector(preset: CountdownIconPreset): ImageVector = when (preset) {
    CountdownIconPreset.FLAG -> Icons.Filled.Flag
    CountdownIconPreset.SCHOOL -> Icons.Filled.School
    CountdownIconPreset.CELEBRATION -> Icons.Filled.Celebration
    CountdownIconPreset.FLIGHT -> Icons.Filled.Flight
    CountdownIconPreset.STAR -> Icons.Filled.Star
    CountdownIconPreset.EVENT -> Icons.Filled.Event
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}
