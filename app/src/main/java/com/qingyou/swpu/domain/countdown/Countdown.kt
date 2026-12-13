package com.qingyou.swpu.domain.countdown

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.ExamRecord
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.formatExamDisplayTime
import com.qingyou.swpu.data.model.formatSectionsText
import com.qingyou.swpu.data.model.parseExamStart
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** 倒计时图标预设（纯 Kotlin 定义，UI 层映射到具体矢量图标）。 */
enum class CountdownIconPreset(val key: String, val label: String) {
    FLAG("flag", "目标"),
    SCHOOL("school", "学业"),
    CELEBRATION("celebration", "纪念"),
    FLIGHT("flight", "出行"),
    STAR("star", "重要"),
    EVENT("event", "日程");

    companion object {
        fun fromKey(raw: String?): CountdownIconPreset =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: FLAG
    }
}

/** 倒计时主题色预设（与 SettingsAccents 视觉风格一致）。 */
enum class CountdownColorPreset(val key: String, val label: String, val argb: Long) {
    BLUE("blue", "海蓝", 0xFF3482FFL),
    GREEN("green", "青绿", 0xFF1DCD3AL),
    PURPLE("purple", "星紫", 0xFF7767F9L),
    ORANGE("orange", "暖橙", 0xFFFF8A00L),
    ROSE("rose", "莓红", 0xFFE94E77L),
    TEAL("teal", "松青", 0xFF14B8A6L);

    companion object {
        fun fromKey(raw: String?): CountdownColorPreset =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: BLUE
    }
}

/** 本地自定义倒计时事件。 */
data class CustomCountdownEvent(
    val id: String,
    val title: String,
    val date: LocalDate,
    val icon: CountdownIconPreset = CountdownIconPreset.FLAG,
    val color: CountdownColorPreset = CountdownColorPreset.BLUE,
    val pinned: Boolean = false,
    val createdAtEpochMs: Long = 0L,
)

/** 自动推导的不可编辑校园倒计时类型。 */
enum class AutoCountdownKind {
    NEXT_EXAM,
    LAST_EXAM,
    LAST_COURSE,
}

/** 展示层统一的倒计时条目。 */
data class CountdownItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val date: LocalDate,
    val daysRemaining: Long,
    val icon: CountdownIconPreset,
    val color: CountdownColorPreset,
    val isAuto: Boolean,
    val autoKind: AutoCountdownKind? = null,
    val pinned: Boolean = false,
    val customEvent: CustomCountdownEvent? = null,
    val selectedForToolbox: Boolean = false,
    val matchIds: Set<String> = emptySet(),
) {
    val isToday: Boolean get() = daysRemaining == 0L
    val isPast: Boolean get() = daysRemaining < 0L
    val isUpcoming: Boolean get() = daysRemaining >= 0L

    fun matchesSelectionId(candidateId: String?): Boolean {
        val normalized = candidateId?.trim().orEmpty()
        if (normalized.isEmpty()) return false
        return id == normalized || normalized in matchIds
    }
}

/** 持久化倒计时状态（自定义事件与显式选中的工具箱条目 ID）。 */
data class CountdownSelectionState(
    val events: List<CustomCountdownEvent>,
    val selectedId: String? = null,
)

/** 倒计时页面分区结果（保证 featured / upcoming / past 之间无重复）。 */
data class CountdownBoard(
    val featured: CountdownItem?,
    val upcoming: List<CountdownItem>,
    val past: List<CountdownItem>,
    val isExplicitSelection: Boolean = false,
)

/**
 * 倒计时纯 Kotlin 领域解析器（无 Android 运行时依赖、无网络、无 I/O）。
 */
object CountdownResolver {

    private const val MAX_VALID_WEEK_COUNT = 60
    private val EXAM_HAS_TIME_RE = Regex("""\d{1,2}:\d{2}""")

    private val UPCOMING_COMPARATOR: Comparator<CountdownItem> = compareBy(
        { it.daysRemaining },
        { it.isAuto },
        { it.autoKind?.ordinal ?: -1 },
        { it.title },
        { it.id },
    )

    private val PAST_COMPARATOR: Comparator<CountdownItem> = compareByDescending<CountdownItem> {
        it.daysRemaining
    }.thenBy { it.title }.thenBy { it.id }

    /** 计算从 [today] 到 [targetDate] 的自然日差值（0 表示今天，正数为未来，负数为过去）。 */
    fun daysRemaining(targetDate: LocalDate, today: LocalDate): Long =
        ChronoUnit.DAYS.between(today, targetDate)

    /** 倒计时徽章文案：今天显示「就是今天」，未来显示剩余天数，过去显示已过去天数。 */
    fun formatCountdownBadge(daysRemaining: Long): String = when {
        daysRemaining == 0L -> "就是今天"
        daysRemaining > 0L -> "还有 $daysRemaining 天"
        else -> "已过去 ${-daysRemaining} 天"
    }

    /** 格式化中文日期与星期（如 `2026年12月20日 周日`）。 */
    fun formatCountdownDate(date: LocalDate): String {
        val weekday = when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            DayOfWeek.SUNDAY -> "周日"
        }
        return "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $weekday"
    }

    /** 计算距离下一个东八区（Asia/Shanghai）零点的毫秒数（至少 1000ms）。 */
    fun millisUntilNextSchoolMidnight(now: ZonedDateTime): Long {
        val schoolNow = now.withZoneSameInstant(ScheduleResolver.schoolZone)
        val nextMidnight = schoolNow.toLocalDate()
            .plusDays(1)
            .atStartOfDay(ScheduleResolver.schoolZone)
        return Duration.between(schoolNow, nextMidnight).toMillis().coerceAtLeast(1_000L)
    }

    /**
     * 规范化自定义事件列表：
     * - 去除空白标题或空白 id；
     * - 按 id 去重（保留首项）；
     * - 强制单置顶约束（最多保留首个 pinned=true 的条目）。
     */
    fun normalizeCustomEvents(events: List<CustomCountdownEvent>): List<CustomCountdownEvent> {
        val seenIds = HashSet<String>()
        var hasPinned = false
        val result = ArrayList<CustomCountdownEvent>(events.size)
        for (raw in events) {
            val cleanId = raw.id.trim()
            val cleanTitle = raw.title.trim()
            if (cleanId.isEmpty() || cleanTitle.isEmpty()) continue
            if (!seenIds.add(cleanId)) continue
            val keepPinned = if (raw.pinned && !hasPinned) {
                hasPinned = true
                true
            } else {
                false
            }
            result.add(
                raw.copy(
                    id = cleanId,
                    title = cleanTitle,
                    pinned = keepPinned,
                ),
            )
        }
        return result
    }

    /** 新增或更新自定义事件，并在新条目置顶时自动取消其余置顶。 */
    fun upsertCustomEvent(
        events: List<CustomCountdownEvent>,
        event: CustomCountdownEvent,
    ): List<CustomCountdownEvent> {
        val cleanId = event.id.trim()
        val cleanTitle = event.title.trim()
        if (cleanId.isEmpty() || cleanTitle.isEmpty()) return normalizeCustomEvents(events)

        val cleaned = event.copy(id = cleanId, title = cleanTitle)
        val normalized = normalizeCustomEvents(events)
        var replaced = false
        val updated = normalized.map { existing ->
            if (existing.id == cleanId) {
                replaced = true
                cleaned
            } else if (cleaned.pinned && existing.pinned) {
                existing.copy(pinned = false)
            } else {
                existing
            }
        }
        return if (replaced) {
            updated
        } else {
            val base = if (cleaned.pinned) updated.map { it.copy(pinned = false) } else updated
            base + cleaned
        }
    }

    /** 单置顶切换：已置顶则取消，未置顶则仅置顶该条目并取消其它条目置顶。 */
    fun togglePin(events: List<CustomCountdownEvent>, id: String): List<CustomCountdownEvent> {
        val normalized = normalizeCustomEvents(events)
        val target = normalized.firstOrNull { it.id == id } ?: return normalized
        val nextPinned = !target.pinned
        return normalized.map { item ->
            item.copy(pinned = nextPinned && item.id == id)
        }
    }

    /** 自定义事件的稳定条目 ID。 */
    fun customItemId(eventId: String): String = "custom:${eventId.trim()}"

    /**
     * 自动考试的稳定身份 ID（包含考试日期与具体考试信息，而非仅依赖 next/last 角色），
     * 确保所选考试在角色从「最后一场」变为「下一场」后仍保持选中。
     */
    fun autoExamId(exam: ExamRecord, date: LocalDate): String {
        val parts = listOf(exam.kcmc.trim(), exam.ksmc.trim())
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("|")
            .ifEmpty { exam.kssj.trim().ifEmpty { "exam" } }
        return "auto:exam:$date:$parts"
    }

    /**
     * 规范化持久化选择状态：
     * - 兼容 Alpha2（[hasExplicitSelection] 为 false 且无 [selectedId] 时沿用旧的自定义置顶项）；
     * - 同步所有自定义事件的 pinned 标记与 [selectedId] 一致，避免出现互相矛盾的置顶状态。
     */
    fun normalizeSelectionState(
        events: List<CustomCountdownEvent>,
        selectedId: String?,
        hasExplicitSelection: Boolean = true,
    ): CountdownSelectionState {
        val normalizedEvents = normalizeCustomEvents(events)
        val cleanSelectedId = selectedId?.trim()?.ifEmpty { null }
        val effectiveSelectedId = if (!hasExplicitSelection && cleanSelectedId == null) {
            normalizedEvents.firstOrNull { it.pinned }?.let { customItemId(it.id) }
        } else {
            cleanSelectedId
        }
        val syncedEvents = normalizedEvents.map { event ->
            event.copy(pinned = effectiveSelectedId == customItemId(event.id))
        }
        return CountdownSelectionState(
            events = syncedEvents,
            selectedId = effectiveSelectedId,
        )
    }

    /** 显式选择任意倒计时条目（自定义或自动）在工具箱展示。 */
    fun selectForToolbox(
        events: List<CustomCountdownEvent>,
        itemId: String?,
    ): CountdownSelectionState = normalizeSelectionState(
        events = events,
        selectedId = itemId,
        hasExplicitSelection = true,
    )

    /** 保存新建或编辑后的自定义事件，并按稳定 ID 选中它展示在工具箱。 */
    fun saveAndSelectCustomEvent(
        events: List<CustomCountdownEvent>,
        event: CustomCountdownEvent,
    ): CountdownSelectionState {
        val cleanId = event.id.trim()
        val cleanTitle = event.title.trim()
        if (cleanId.isEmpty() || cleanTitle.isEmpty()) {
            return normalizeSelectionState(events, selectedId = null, hasExplicitSelection = false)
        }
        val cleaned = event.copy(id = cleanId, title = cleanTitle, pinned = true)
        val updated = upsertCustomEvent(events, cleaned)
        return normalizeSelectionState(
            events = updated,
            selectedId = customItemId(cleanId),
            hasExplicitSelection = true,
        )
    }

    /** 按 id 删除自定义事件；若删除的是当前选中项则清空选中以触发自动回退。 */
    fun deleteCustomEventWithSelection(
        events: List<CustomCountdownEvent>,
        id: String,
        currentSelectedId: String?,
    ): CountdownSelectionState {
        val cleanId = id.trim()
        val remaining = deleteCustomEvent(events, cleanId)
        val nextSelectedId = if (currentSelectedId?.trim() == customItemId(cleanId)) {
            null
        } else {
            currentSelectedId
        }
        return normalizeSelectionState(
            events = remaining,
            selectedId = nextSelectedId,
            hasExplicitSelection = true,
        )
    }

    /** 按 id 删除自定义事件。 */
    fun deleteCustomEvent(events: List<CustomCountdownEvent>, id: String): List<CustomCountdownEvent> =
        normalizeCustomEvents(events).filterNot { it.id == id }

    /**
     * 从当前学期缓存考试列表推导自动倒计时：
     * - 仅保留未开始的未来考试（纯日期允许，今天含时刻且早于 [now] 的已考场次排除）；
     * - 最多生成「下一场考试」与「最后一场考试」两项，若仅有一场或全部在同一天则去重只保留一项。
     */
    fun resolveAutoExamEvents(
        exams: List<ExamRecord>,
        now: LocalDateTime,
    ): List<CountdownItem> {
        if (exams.isEmpty()) return emptyList()
        val today = now.toLocalDate()

        data class ParsedExam(
            val exam: ExamRecord,
            val start: LocalDateTime,
            val date: LocalDate,
        )

        val upcoming = exams.mapNotNull { exam ->
            val start = parseExamStart(exam.kssj) ?: return@mapNotNull null
            val date = start.toLocalDate()
            val hasExplicitTime = EXAM_HAS_TIME_RE.containsMatchIn(exam.kssj)
            val isFutureOrActive = if (hasExplicitTime) {
                !start.isBefore(now)
            } else {
                !date.isBefore(today)
            }
            if (!isFutureOrActive) return@mapNotNull null
            ParsedExam(exam = exam, start = start, date = date)
        }.sortedWith(
            compareBy<ParsedExam>({ it.start }, { it.exam.kcmc }, { it.exam.ksmc }, { it.exam.kssj }),
        )

        if (upcoming.isEmpty()) return emptyList()

        val first = upcoming.first()
        val last = upcoming.last()

        fun examTitle(prefix: String, entry: ParsedExam, sameDayCount: Int): String {
            val courseName = entry.exam.kcmc.trim().ifEmpty { entry.exam.ksmc.trim() }
            if (courseName.isEmpty()) return prefix
            return if (sameDayCount > 1) {
                "$prefix · $courseName 等${sameDayCount}场"
            } else {
                "$prefix · $courseName"
            }
        }

        fun examDetail(entry: ParsedExam, sameDayCount: Int): String {
            val label = listOf(entry.exam.kcmc.trim(), entry.exam.ksmc.trim())
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(" · ")
                .ifEmpty { "已安排考试" }
            val timeText = formatExamDisplayTime(entry.exam.kssj)
            return if (sameDayCount > 1) {
                "$label 等 $sameDayCount 场 · $timeText"
            } else {
                "$label · $timeText"
            }
        }

        val result = ArrayList<CountdownItem>(2)
        val sameDayOnly = !last.date.isAfter(first.date)
        val firstDayExams = upcoming.filter { it.date == first.date }
        val firstDayCount = if (sameDayOnly) upcoming.size else firstDayExams.size
        val firstMatchIds = firstDayExams.map { autoExamId(it.exam, it.date) }.toSet()
        result.add(
            CountdownItem(
                id = autoExamId(first.exam, first.date),
                title = examTitle("下一场考试", first, firstDayCount),
                subtitle = examDetail(first, firstDayCount),
                date = first.date,
                daysRemaining = daysRemaining(first.date, today),
                icon = CountdownIconPreset.SCHOOL,
                color = CountdownColorPreset.ORANGE,
                isAuto = true,
                autoKind = AutoCountdownKind.NEXT_EXAM,
                matchIds = firstMatchIds,
            ),
        )

        if (!sameDayOnly) {
            val lastDayExams = upcoming.filter { it.date == last.date }
            val lastMatchIds = lastDayExams.map { autoExamId(it.exam, it.date) }.toSet()
            result.add(
                CountdownItem(
                    id = autoExamId(last.exam, last.date),
                    title = examTitle("最后一场考试", last, 1),
                    subtitle = examDetail(last, 1),
                    date = last.date,
                    daysRemaining = daysRemaining(last.date, today),
                    icon = CountdownIconPreset.CELEBRATION,
                    color = CountdownColorPreset.PURPLE,
                    isAuto = true,
                    autoKind = AutoCountdownKind.LAST_EXAM,
                    matchIds = lastMatchIds,
                ),
            )
        }
        return result
    }

    /**
     * 基于已有 [ScheduleResolver.dayCourses] 推导当前学期最后一节有效排课日期
     * （使用合并后的官方+自定义课程、有效周次边界、节假日调休与跳过偏好）。
     */
    fun resolveLastScheduledCourseEvent(
        courses: List<Course>,
        weekDates: WeekDates?,
        today: LocalDate,
        skippedKeys: Set<String> = emptySet(),
        holidayAdjust: Boolean = false,
    ): CountdownItem? {
        if (courses.isEmpty() || weekDates == null) return null
        if (weekDates.weekCount !in 1..MAX_VALID_WEEK_COUNT) return null

        val firstDay = weekDates.week1Monday
        val lastDay = firstDay.plusDays(weekDates.weekCount.toLong() * 7L - 1L)
        var cursor = lastDay
        while (!cursor.isBefore(firstDay)) {
            val scheduled = ScheduleResolver.dayCourses(
                courses = courses,
                dates = weekDates,
                date = cursor,
                skippedKeys = skippedKeys,
                holidayAdjust = holidayAdjust,
            )
            if (scheduled.isNotEmpty()) {
                val lastCourse = scheduled.maxByOrNull { it.sections.maxOrNull() ?: 0 } ?: scheduled.last()
                val sectionsText = formatSectionsText(lastCourse.sections)
                val subtitle = buildString {
                    append(lastCourse.name.ifBlank { "课程安排" })
                    if (sectionsText.isNotEmpty()) {
                        append(" · ")
                        append(sectionsText)
                    }
                    if (lastCourse.location.isNotBlank()) {
                        append(" · ")
                        append(lastCourse.location)
                    }
                }
                return CountdownItem(
                    id = "auto:last_course",
                    title = "本学期最后一节课",
                    subtitle = subtitle,
                    date = cursor,
                    daysRemaining = daysRemaining(cursor, today),
                    icon = CountdownIconPreset.EVENT,
                    color = CountdownColorPreset.GREEN,
                    isAuto = true,
                    autoKind = AutoCountdownKind.LAST_COURSE,
                )
            }
            cursor = cursor.minusDays(1)
        }
        return null
    }

    /**
     * 汇总自定义与自动倒计时，生成「顶部重点 + 即将到来 + 已结束」三区，且保证全局无重复项：
     * - 存在未过期的显式选中项（或兼容 Alpha2 的未过期自定义置顶项）时，该项为 [CountdownBoard.featured]；
     * - 否则按回退顺序优先展示「下一场考试」，其次取最近的未过期项；无未过期项时返回 null；
     * - 其余未过期项按剩余天数升序进入 [CountdownBoard.upcoming]；
     * - 已过期项按结束时间由近到远进入 [CountdownBoard.past]。
     */
    fun buildBoard(
        customEvents: List<CustomCountdownEvent>,
        autoEvents: List<CountdownItem>,
        today: LocalDate,
        selectedId: String? = null,
    ): CountdownBoard {
        val cleanSelectedId = selectedId?.trim()?.ifEmpty { null }
        val normalizedCustom = normalizeCustomEvents(customEvents)
        val effectiveSelectedId = cleanSelectedId
            ?: normalizedCustom.firstOrNull { it.pinned }?.let { customItemId(it.id) }

        val customItems = normalizedCustom.map { event ->
            CountdownItem(
                id = customItemId(event.id),
                title = event.title,
                subtitle = formatCountdownDate(event.date),
                date = event.date,
                daysRemaining = daysRemaining(event.date, today),
                icon = event.icon,
                color = event.color,
                isAuto = false,
                autoKind = null,
                pinned = false,
                customEvent = event,
                selectedForToolbox = false,
            )
        }

        val seenIds = HashSet<String>()
        val all = ArrayList<CountdownItem>(customItems.size + autoEvents.size)
        for (item in customItems) {
            if (seenIds.add(item.id)) all.add(item)
        }
        for (item in autoEvents) {
            if (seenIds.add(item.id)) {
                all.add(
                    item.copy(
                        daysRemaining = daysRemaining(item.date, today),
                        pinned = false,
                        selectedForToolbox = false,
                    ),
                )
            }
        }

        val active = all.filter { !it.isPast }
        val past = all.filter { it.isPast }.sortedWith(PAST_COMPARATOR)

        if (active.isEmpty()) {
            return CountdownBoard(
                featured = null,
                upcoming = emptyList(),
                past = past,
                isExplicitSelection = false,
            )
        }

        val selectedActive = if (effectiveSelectedId != null) {
            active.firstOrNull { it.matchesSelectionId(effectiveSelectedId) }
        } else {
            null
        }
        if (selectedActive != null) {
            val featuredItem = selectedActive.copy(
                pinned = true,
                selectedForToolbox = true,
            )
            val remaining = active
                .filterNot { it.id == selectedActive.id }
                .sortedWith(UPCOMING_COMPARATOR)
            return CountdownBoard(
                featured = featuredItem,
                upcoming = remaining,
                past = past,
                isExplicitSelection = true,
            )
        }

        val nextExam = active
            .filter { it.autoKind == AutoCountdownKind.NEXT_EXAM }
            .sortedWith(UPCOMING_COMPARATOR)
            .firstOrNull()
        val fallbackFeatured = nextExam ?: active.sortedWith(UPCOMING_COMPARATOR).first()
        val remaining = active
            .filterNot { it.id == fallbackFeatured.id }
            .sortedWith(UPCOMING_COMPARATOR)
        return CountdownBoard(
            featured = fallbackFeatured,
            upcoming = remaining,
            past = past,
            isExplicitSelection = false,
        )
    }
}
