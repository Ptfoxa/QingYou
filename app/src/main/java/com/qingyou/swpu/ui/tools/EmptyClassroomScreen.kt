package com.qingyou.swpu.ui.tools

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NightlightRound
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.cache.EmptyClassroomCache
import com.qingyou.swpu.data.model.BuildingOption
import com.qingyou.swpu.data.model.CampusOption
import com.qingyou.swpu.data.model.EmptyClassroom
import com.qingyou.swpu.data.model.EmptyClassroomQuery
import com.qingyou.swpu.data.model.floorSortKey
import com.qingyou.swpu.data.net.EduException
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.SessionGuard
import com.qingyou.swpu.ui.glass.GlassDialog
import com.qingyou.swpu.ui.settings.GroupDivider
import com.qingyou.swpu.ui.settings.SettingsAccents
import com.qingyou.swpu.ui.settings.SettingsCard
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.SettingsSectionTitle
import com.qingyou.swpu.ui.sync.DailySync
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.max

private data class SectionBlockPreset(
    val label: String,
    val sections: Set<Int>,
)

private val SectionPresets = listOf(
    SectionBlockPreset("1-2节", setOf(1, 2)),
    SectionBlockPreset("3-5节", setOf(3, 4, 5)),
    SectionBlockPreset("6-7节", setOf(6, 7)),
    SectionBlockPreset("8-9节", setOf(8, 9)),
    SectionBlockPreset("10-12节", setOf(10, 11, 12)),
)

private val WeekdayNames = listOf("一", "二", "三", "四", "五", "六", "日")

private fun defaultDateAndSections(
    nowDate: LocalDate = LocalDate.now(),
    nowTime: LocalTime = LocalTime.now(),
): Pair<LocalDate, Set<Int>> = when {
    nowTime.isBefore(LocalTime.of(9, 35)) -> nowDate to setOf(1, 2)
    nowTime.isBefore(LocalTime.of(12, 15)) -> nowDate to setOf(3, 4, 5)
    nowTime.isBefore(LocalTime.of(16, 5)) -> nowDate to setOf(6, 7)
    nowTime.isBefore(LocalTime.of(17, 55)) -> nowDate to setOf(8, 9)
    nowTime.isBefore(LocalTime.of(21, 25)) -> nowDate to setOf(10, 11, 12)
    else -> nowDate.plusDays(1) to setOf(1, 2)
}

private fun splitContiguousRanges(sections: Set<Int>): List<IntRange> {
    val sorted = sections.filter { it in 1..12 }.distinct().sorted()
    if (sorted.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val cur = sorted[i]
        if (cur == prev + 1) {
            prev = cur
        } else {
            out.add(start..prev)
            start = cur
            prev = cur
        }
    }
    out.add(start..prev)
    return out
}

/**
 * 空闲教室查询（西南石油大学本科教学服务平台 `运行 -> 教室借用 -> 空闲教室查询` 原生实现）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmptyClassroomScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()

    val (initDate, initSections) = remember { defaultDateAndSections() }
    var campuses by remember {
        mutableStateOf(
            listOf(
                CampusOption("02", "成都校区"),
                CampusOption("01", "南充校区"),
            ),
        )
    }
    var selectedCampusId by remember { mutableStateOf("02") }
    var buildings by remember { mutableStateOf<List<BuildingOption>>(emptyList()) }
    var buildingsLoading by remember { mutableStateOf(false) }
    var selectedBuildingId by remember { mutableStateOf<String?>(null) }

    var selectedDate by remember { mutableStateOf(initDate) }
    var selectedSections by remember { mutableStateOf(initSections) }
    var filterKeyword by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quietNotice by remember { mutableStateOf(false) }
    var hasQueried by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<EmptyClassroom>>(emptyList()) }
    var showFirstNotice by remember { mutableStateOf(false) }
    var lastNetworkQueryMs by remember { mutableLongStateOf(0L) }

    fun loadBuildingsFor(campusId: String) {
        scope.launch {
            val cached = EmptyClassroomCache.loadBuildings(app.cacheDir, campusId)
            if (cached != null) {
                if (selectedCampusId == campusId) {
                    buildings = cached
                    if (selectedBuildingId != null && cached.none { it.id == selectedBuildingId }) {
                        selectedBuildingId = null
                    }
                }
                return@launch
            }
            buildingsLoading = true
            runCatching { app.client.fetchBuildings(campusId) }
                .onSuccess { list ->
                    if (list.isNotEmpty()) {
                        EmptyClassroomCache.saveBuildings(app.cacheDir, campusId, list)
                    }
                    if (selectedCampusId == campusId) {
                        buildings = list
                        if (selectedBuildingId != null && list.none { it.id == selectedBuildingId }) {
                            selectedBuildingId = null
                        }
                    }
                }
            buildingsLoading = false
        }
    }

    fun executeQuery(isManual: Boolean = false) {
        if (selectedSections.isEmpty()) {
            error = "请至少选择一个节次"
            return
        }
        val campus = selectedCampusId
        val building = selectedBuildingId
        val date = selectedDate
        val sortedSections = selectedSections.sorted()
        val cacheKey = EmptyClassroomCache.QueryCacheKey(
            campusId = campus,
            buildingId = building,
            date = date,
            sections = sortedSections,
        )
        val cached = EmptyClassroomCache.getCachedResult(cacheKey)
        if (cached != null) {
            results = cached
            hasQueried = true
            quietNotice = false
            error = null
            loading = false
            if (isManual) {
                Toast.makeText(ctx, "已展示 5 分钟内的缓存结果", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (DailySync.isQuietHours()) {
            quietNotice = true
            error = null
            loading = false
            return
        }
        val nowMs = System.currentTimeMillis()
        if (isManual && nowMs - lastNetworkQueryMs < 3000L) {
            Toast.makeText(ctx, "操作太快啦，请稍等几秒再查", Toast.LENGTH_SHORT).show()
            return
        }
        lastNetworkQueryMs = nowMs
        quietNotice = false
        loading = true
        error = null
        val ranges = splitContiguousRanges(selectedSections)
        scope.launch {
            runCatching {
                if (ranges.size == 1) {
                    val r = ranges.first()
                    app.client.fetchEmptyClassrooms(
                        EmptyClassroomQuery(
                            campusId = campus,
                            buildingId = building,
                            date = date,
                            startSection = r.first,
                            endSection = r.last,
                        ),
                    )
                } else {
                    val lists = mutableListOf<List<EmptyClassroom>>()
                    for ((idx, r) in ranges.withIndex()) {
                        if (idx > 0) delay(250)
                        lists.add(
                            app.client.fetchEmptyClassrooms(
                                EmptyClassroomQuery(
                                    campusId = campus,
                                    buildingId = building,
                                    date = date,
                                    startSection = r.first,
                                    endSection = r.last,
                                ),
                            ),
                        )
                    }
                    // 多段不连续节次取交集：只有每一段都空闲的教室才保留
                    val commonNames = lists.drop(1).fold(lists.first().map { it.name }.toSet()) { acc, l ->
                        acc intersect l.map { it.name }.toSet()
                    }
                    lists.first().filter { it.name in commonNames }
                }
            }.onSuccess { list ->
                EmptyClassroomCache.putCachedResult(cacheKey, list)
                results = list
                hasQueried = true
                loading = false
            }.onFailure { e ->
                loading = false
                if (e is EduException && e.sessionExpired) {
                    SessionGuard.notifyExpired()
                    error = "登录状态已失效（可能已在其他设备登录），请重新登录后重试"
                } else {
                    error = when {
                        DailySync.isQuietHours() -> DailySync.QUIET_HOURS_HINT
                        e is EduException -> e.message ?: "空闲教室查询失败"
                        else -> "网络请求异常，请检查网络或重新登录后再试"
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!app.store.loadEmptyClassroomNoticeShown()) {
            showFirstNotice = true
        }
        val cachedCampuses = EmptyClassroomCache.loadCampuses(app.cacheDir)
        if (cachedCampuses != null) {
            campuses = cachedCampuses
            if (cachedCampuses.none { it.id == selectedCampusId }) {
                selectedCampusId = cachedCampuses.first().id
            }
        } else if (!DailySync.isQuietHours()) {
            runCatching { app.client.fetchCampuses() }
                .onSuccess { fetched ->
                    if (fetched.isNotEmpty()) {
                        EmptyClassroomCache.saveCampuses(app.cacheDir, fetched)
                        campuses = fetched
                        if (fetched.none { it.id == selectedCampusId }) {
                            selectedCampusId = fetched.first().id
                        }
                    }
                }
        }
        loadBuildingsFor(selectedCampusId)
        if (!DailySync.isQuietHours()) {
            executeQuery(isManual = false)
        } else {
            quietNotice = true
        }
    }

    val filteredResults = remember(results, filterKeyword) {
        val kw = filterKeyword.trim().lowercase()
        if (kw.isEmpty()) results
        else results.filter {
            it.name.lowercase().contains(kw) ||
                it.building.lowercase().contains(kw) ||
                it.type.lowercase().contains(kw)
        }
    }
    val groupedByBuilding = remember(filteredResults) {
        filteredResults.groupBy { it.building }
    }

    val dateLabel = remember(selectedDate) {
        val wk = WeekdayNames[selectedDate.dayOfWeek.value - 1]
        String.format("%04d年%02d月%02d日 周%s", selectedDate.year, selectedDate.monthValue, selectedDate.dayOfMonth, wk)
    }

    ScreenScaffold(
        hideBottomBar = true,
        opaqueBackdrop = false,
        overlay = {
            GlassDialog(
                visible = showFirstNotice,
                onDismissRequest = {
                    showFirstNotice = false
                    app.store.saveEmptyClassroomNoticeShown(true)
                },
                title = "空闲教室查询说明",
                textString = "1. 西南石油大学教务服务器每晚约 00:00–06:00 会进行夜间维护并关闭访问，该时段无法查询空闲教室。\n\n" +
                    "2. 为减轻学校服务器负担，同一条件 5 分钟内将自动复用本地缓存结果，请勿短时间频繁刷新。",
                confirmText = "知道了",
                onConfirm = {
                    showFirstNotice = false
                    app.store.saveEmptyClassroomNoticeShown(true)
                },
                dismissText = null,
            )
        },
    ) {
        SettingsPage(title = "空闲教室查询", onBack = onBack, allowWallpaper = true) {
            Spacer(Modifier.height(8.dp))
            SettingsSectionTitle("筛选条件", onWallpaper = true)
            SettingsCard(transparentForWallpaper = true) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 校区
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("校区", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            campuses.forEach { campus ->
                                FilterPill(
                                    label = campus.name,
                                    selected = selectedCampusId == campus.id,
                                    onClick = {
                                        if (selectedCampusId != campus.id) {
                                            selectedCampusId = campus.id
                                            selectedBuildingId = null
                                            buildings = emptyList()
                                            loadBuildingsFor(campus.id)
                                            executeQuery(
                                                isManual = false,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 教学楼
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("教学楼", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
                            if (buildingsLoading) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp)
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterPill(
                                label = "全部教学楼",
                                selected = selectedBuildingId == null,
                                onClick = { selectedBuildingId = null },
                            )
                            buildings.forEach { b ->
                                FilterPill(
                                    label = b.name,
                                    selected = selectedBuildingId == b.id,
                                    onClick = {
                                        selectedBuildingId = if (selectedBuildingId == b.id) null else b.id
                                    },
                                )
                            }
                        }
                    }

                    // 日期
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("日期", fontSize = 12.5.sp, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { selectedDate = selectedDate.minusDays(1) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "前一天")
                            }
                            Text(
                                dateLabel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { selectedDate = selectedDate.plusDays(1) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "后一天")
                            }
                        }
                        val today = remember { LocalDate.now() }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("今天" to today, "明天" to today.plusDays(1), "后天" to today.plusDays(2))
                                .forEach { (label, d) ->
                                    FilterPill(
                                        label = label,
                                        selected = selectedDate == d,
                                        onClick = { selectedDate = d },
                                    )
                                }
                        }
                    }

                    // 节次（快捷大节 + 1..12 单节多选）
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "节次（可多选，不连续节次将取共同空闲教室）",
                            fontSize = 12.5.sp,
                            color = scheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SectionPresets.forEach { preset ->
                                FilterPill(
                                    label = preset.label,
                                    selected = selectedSections == preset.sections,
                                    onClick = { selectedSections = preset.sections },
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (sec in 1..12) {
                                val chosen = sec in selectedSections
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (chosen) SettingsAccents.Blue
                                            else scheme.onSurface.copy(alpha = if (isDark) 0.08f else 0.06f),
                                        )
                                        .clickable {
                                            selectedSections = if (chosen) {
                                                selectedSections - sec
                                            } else {
                                                selectedSections + sec
                                            }
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "第${sec}节",
                                        fontSize = 12.sp,
                                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (chosen) Color.White else scheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    // 查询按钮
                    Button(
                        onClick = { executeQuery(isManual = true) },
                        enabled = !loading,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SettingsAccents.Blue,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在查询空闲教室…", fontSize = 14.sp)
                        } else {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("查询空闲教室", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (quietNotice) {
                Spacer(Modifier.height(14.dp))
                SettingsCard(transparentForWallpaper = true) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.NightlightRound,
                            null,
                            Modifier.size(34.dp),
                            tint = SettingsAccents.Blue,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "当前处于夜间保护时段（00:00–06:00），仅显示已有缓存，请在 06:00 后重新查询。",
                            fontSize = 13.5.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (error != null) {
                Spacer(Modifier.height(14.dp))
                SettingsCard(transparentForWallpaper = true) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(34.dp), tint = scheme.error)
                        Spacer(Modifier.height(8.dp))
                        Text(error!!, fontSize = 13.5.sp, color = scheme.error)
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { executeQuery(isManual = true) }) {
                            Text("重试")
                        }
                    }
                }
            } else if (hasQueried) {
                Spacer(Modifier.height(14.dp))
                SettingsSectionTitle(
                    "查询结果 · 共 ${filteredResults.size} 间",
                    onWallpaper = true,
                )
                if (results.isNotEmpty()) {
                    SettingsCard(transparentForWallpaper = true) {
                        OutlinedTextField(
                            value = filterKeyword,
                            onValueChange = { filterKeyword = it },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(18.dp)) },
                            placeholder = { Text("按教室名或类型过滤，如 明辨楼C / 智慧教室", fontSize = 13.sp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (filteredResults.isEmpty()) {
                    SettingsCard(transparentForWallpaper = true) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.MeetingRoom,
                                null,
                                Modifier.size(36.dp),
                                tint = scheme.outline,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (results.isEmpty()) "该时段暂无符合条件的空闲教室"
                                else "没有匹配「$filterKeyword」的教室",
                                fontSize = 13.5.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    groupedByBuilding.forEach { (buildingName, rooms) ->
                        SettingsSectionTitle("$buildingName（${rooms.size} 间）", onWallpaper = true)
                        SettingsCard(transparentForWallpaper = true) {
                            val sortedRooms = rooms.sortedWith(
                                compareBy<EmptyClassroom>({ floorSortKey(it.floor) }, { it.name }),
                            )
                            sortedRooms.forEachIndexed { idx, room ->
                                if (idx > 0) GroupDivider()
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                room.name,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (room.floor.isNotEmpty() && room.floor != "其他") {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    room.floor,
                                                    fontSize = 11.sp,
                                                    color = SettingsAccents.Blue,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(SettingsAccents.Blue.copy(alpha = 0.12f))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        val meta = listOfNotNull(
                                            room.type.takeIf { it.isNotEmpty() },
                                            room.freeSections.takeIf { it.isNotEmpty() },
                                            room.freeTime.takeIf { it.isNotEmpty() },
                                        ).joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Spacer(Modifier.height(3.dp))
                                            Text(
                                                meta,
                                                fontSize = 12.sp,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    val seatCount = max(room.seats, 0)
                                    if (seatCount > 0) {
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            "${seatCount}座",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) SettingsAccents.Blue.copy(alpha = 0.14f)
                else scheme.onSurface.copy(alpha = 0.05f),
            )
            .border(
                width = 1.dp,
                color = if (selected) SettingsAccents.Blue else Color.Transparent,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) SettingsAccents.Blue else scheme.onSurface,
        )
    }
}
