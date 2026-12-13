package com.qingyou.swpu.domain.schedule

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.ExamRecord
import com.qingyou.swpu.data.model.HolidayAdjustCalendar
import com.qingyou.swpu.data.model.MakeupDay
import com.qingyou.swpu.data.model.SectionTime
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.kDefaultSectionTimes
import com.qingyou.swpu.data.model.skipKey
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 某自然日在教学日历上的有效授课来源。
 *
 * - 学期外或放假日：`sourceDate` / `sourceWeek` / `sourceDayOfWeek` 均为 null，`hasTeaching == false`。
 * - 调休补班日：`sourceDate` 指向被重放的日期，`sourceWeek` / `sourceDayOfWeek` 取该日期对应周次与星期；
 *   若被重放日期落在学期外，同样视为无课。
 */
data class EffectiveTeachingDay(
    val actualDate: LocalDate,
    val actualWeek: Int?,
    val sourceDate: LocalDate?,
    val sourceWeek: Int?,
    val sourceDayOfWeek: Int?,
    val holidayName: String? = null,
    val makeup: MakeupDay? = null,
) {
    val isHolidayOff: Boolean get() = holidayName != null && makeup == null && sourceDate == null
    val isMakeup: Boolean get() = makeup != null
    val hasTeaching: Boolean get() = sourceDate != null && sourceWeek != null && sourceDayOfWeek != null
}

/**
 * 课程按单个节次展开后的起止时间槽。
 * [classIndex] 标识该槽所属的独立课程条目，用于避免多节连堂课被重复计数，同时保留同名独立场次与重叠课程。
 */
data class SectionSlot(
    val course: Course,
    val section: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val classIndex: Int = 0,
)

/** 指定时刻当天的上课进度快照。 */
data class DayScheduleStatus(
    val currentSlot: SectionSlot?,
    val currentSlots: List<SectionSlot>,
    val nextSlot: SectionSlot?,
    val remainingClasses: List<Course>,
) {
    val remainingClassCount: Int get() = remainingClasses.size
}

/** 指定时刻完整日程解析结果。 */
data class DayScheduleSnapshot(
    val teachingDay: EffectiveTeachingDay,
    val courses: List<Course>,
    val slots: List<SectionSlot>,
    val status: DayScheduleStatus,
) {
    val currentSlot: SectionSlot? get() = status.currentSlot
    val currentSlots: List<SectionSlot> get() = status.currentSlots
    val nextSlot: SectionSlot? get() = status.nextSlot
    val remainingClasses: List<Course> get() = status.remainingClasses
    val remainingClassCount: Int get() = status.remainingClassCount
}

/**
 * 纯本地课表与考试时间解析器（无 Android 运行时依赖、无 I/O）。
 */
object ScheduleResolver {

    /** 学校所在时区（西南石油大学：东八区 Asia/Shanghai）。 */
    val schoolZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private val STRICT_HHMM_RE = Regex("""^(\d{1,2}):(\d{2})$""")
    private val STRICT_DATE_DASH_RE = Regex("""(?<!\d)(\d{4})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val STRICT_DATE_ZH_RE = Regex("""(?<!\d)(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
    private val EXAM_TIME_TOKEN_RE = Regex("""\d+:\d+(?::\d+)*""")
    private val EXAM_RANGE_SEP_RE = Regex("""^\s*[-—~]\s*$""")
    private val EXAM_TRAILING_RANGE_SEP_RE = Regex("""^\s*[-—~]""")

    private val SLOT_COMPARATOR: Comparator<SectionSlot> = compareBy(
        { it.start },
        { it.end },
        { it.section },
        { it.classIndex },
    )

    /** 将 [Instant] 转为学校时区的 [LocalDateTime]。 */
    fun toSchoolDateTime(instant: Instant): LocalDateTime =
        instant.atZone(schoolZone).toLocalDateTime()

    /**
     * 计算 [date] 落在学期的第几周（1-based）。
     * 缺少学期边界、`weekCount <= 0`、开学前或结课后一律返回 null。
     */
    fun weekOn(dates: WeekDates?, date: LocalDate): Int? {
        if (dates == null || dates.weekCount <= 0) return null
        val diff = ChronoUnit.DAYS.between(dates.week1Monday, date)
        if (diff < 0L) return null
        val week = (diff / 7L) + 1L
        return if (week > dates.weekCount.toLong()) null else week.toInt()
    }

    /**
     * 解析自然日 [actualDate] 的有效授课来源日期、周次与星期。
     * - 学期外直接返回无课；
     * - 开启 [holidayAdjust] 时，按 [HolidayAdjustCalendar] 处理放假停课与调休补班重放
     *   （被重放日期若落在学期外，同样无课）。
     */
    fun resolveTeachingDay(
        dates: WeekDates?,
        actualDate: LocalDate,
        holidayAdjust: Boolean = false,
    ): EffectiveTeachingDay {
        val actualWeek = weekOn(dates, actualDate)
        val holidayName = if (holidayAdjust) HolidayAdjustCalendar.holidayName(actualDate) else null
        val makeup = if (holidayAdjust) HolidayAdjustCalendar.makeupOf(actualDate) else null

        if (actualWeek == null) {
            return EffectiveTeachingDay(
                actualDate = actualDate,
                actualWeek = null,
                sourceDate = null,
                sourceWeek = null,
                sourceDayOfWeek = null,
                holidayName = holidayName,
                makeup = makeup,
            )
        }

        if (holidayName != null) {
            return EffectiveTeachingDay(
                actualDate = actualDate,
                actualWeek = actualWeek,
                sourceDate = null,
                sourceWeek = null,
                sourceDayOfWeek = null,
                holidayName = holidayName,
                makeup = null,
            )
        }

        if (makeup != null) {
            val replayWeek = weekOn(dates, makeup.replaysDate)
            return if (replayWeek == null) {
                EffectiveTeachingDay(
                    actualDate = actualDate,
                    actualWeek = actualWeek,
                    sourceDate = null,
                    sourceWeek = null,
                    sourceDayOfWeek = null,
                    holidayName = null,
                    makeup = makeup,
                )
            } else {
                EffectiveTeachingDay(
                    actualDate = actualDate,
                    actualWeek = actualWeek,
                    sourceDate = makeup.replaysDate,
                    sourceWeek = replayWeek,
                    sourceDayOfWeek = makeup.replaysDate.dayOfWeek.value,
                    holidayName = null,
                    makeup = makeup,
                )
            }
        }

        return EffectiveTeachingDay(
            actualDate = actualDate,
            actualWeek = actualWeek,
            sourceDate = actualDate,
            sourceWeek = actualWeek,
            sourceDayOfWeek = actualDate.dayOfWeek.value,
            holidayName = null,
            makeup = null,
        )
    }

    /**
     * 解析 [date] 当天的有效课程列表。
     * - 支持合并官方课程与自定义课程（既可预先合并传入 [courses]，也可通过 [customCourses] 附加）；
     * - 按有效授课周次 `inWeek` 与星期过滤；
     * - 按自然日 [date] 计算 `Course.skipKey(date)` 过滤已跳过课程（调休补班日同样匹配自然日）；
     * - 保留重叠课程与同日独立场次，按起始节次稳定排序（同节次保持输入顺序）。
     */
    fun dayCourses(
        courses: List<Course>,
        dates: WeekDates?,
        date: LocalDate,
        skippedKeys: Set<String> = emptySet(),
        holidayAdjust: Boolean = false,
        customCourses: List<Course> = emptyList(),
    ): List<Course> {
        val teachingDay = resolveTeachingDay(dates, date, holidayAdjust)
        val sourceWeek = teachingDay.sourceWeek ?: return emptyList()
        val sourceDayOfWeek = teachingDay.sourceDayOfWeek ?: return emptyList()

        val merged = if (customCourses.isEmpty()) courses else courses + customCourses
        return merged
            .filter { course ->
                course.sections.isNotEmpty() &&
                    course.dayOfWeek == sourceDayOfWeek &&
                    course.inWeek(sourceWeek) &&
                    course.skipKey(date) !in skippedKeys
            }
            .sortedBy { it.sections.minOrNull() ?: Int.MAX_VALUE }
    }

    /**
     * 按提供的 [sectionTimes] 将当天课程展开为有序的逐节 [SectionSlot]。
     * 缺失节次定义、时间格式非法或起止倒挂（`end <= start`）的节次会被安全跳过。
     */
    fun sectionSlots(
        courses: List<Course>,
        date: LocalDate,
        sectionTimes: List<SectionTime> = kDefaultSectionTimes,
    ): List<SectionSlot> {
        if (courses.isEmpty() || sectionTimes.isEmpty()) return emptyList()

        val validTimes = HashMap<Int, Pair<LocalTime, LocalTime>>()
        for (st in sectionTimes) {
            val start = parseStrictLocalTime(st.start.trim())
            val end = parseStrictLocalTime(st.end.trim())
            if (start != null && end != null && end.isAfter(start)) {
                validTimes[st.section] = start to end
            } else {
                validTimes.remove(st.section)
            }
        }
        if (validTimes.isEmpty()) return emptyList()

        val slots = ArrayList<SectionSlot>()
        courses.forEachIndexed { classIndex, course ->
            for (section in course.sections.distinct().sorted()) {
                val range = validTimes[section] ?: continue
                slots.add(
                    SectionSlot(
                        course = course,
                        section = section,
                        start = date.atTime(range.first),
                        end = date.atTime(range.second),
                        classIndex = classIndex,
                    ),
                )
            }
        }
        slots.sortWith(SLOT_COMPARATOR)
        return slots
    }

    /**
     * 基于逐节时间槽计算指定时刻 [now] 的当前节次、下一节次与当日剩余课程。
     * - 当前节次采用半开区间 `[start, end)`；
     * - 下一节次取最早满足 `start > now` 的时间槽；
     * - 剩余课程取仍存在 `end > now` 时间槽的独立课程条目，多节连堂课只计一次。
     */
    fun dayStatus(slots: List<SectionSlot>, now: LocalDateTime): DayScheduleStatus {
        if (slots.isEmpty()) {
            return DayScheduleStatus(
                currentSlot = null,
                currentSlots = emptyList(),
                nextSlot = null,
                remainingClasses = emptyList(),
            )
        }
        val ordered = slots.sortedWith(SLOT_COMPARATOR)
        val currentSlots = ordered.filter { !now.isBefore(it.start) && now.isBefore(it.end) }
        val nextSlot = ordered.firstOrNull { it.start.isAfter(now) }
        val remainingClasses = ordered
            .filter { it.end.isAfter(now) }
            .distinctBy { it.classIndex to it.course }
            .map { it.course }
        return DayScheduleStatus(
            currentSlot = currentSlots.firstOrNull(),
            currentSlots = currentSlots,
            nextSlot = nextSlot,
            remainingClasses = remainingClasses,
        )
    }

    /** 一次性解析学校时区本地时刻 [now] 对应的完整当日日程快照。 */
    fun resolveDaySchedule(
        courses: List<Course>,
        dates: WeekDates?,
        now: LocalDateTime,
        skippedKeys: Set<String> = emptySet(),
        holidayAdjust: Boolean = false,
        sectionTimes: List<SectionTime> = kDefaultSectionTimes,
        customCourses: List<Course> = emptyList(),
    ): DayScheduleSnapshot {
        val actualDate = now.toLocalDate()
        val teachingDay = resolveTeachingDay(dates, actualDate, holidayAdjust)
        val resolvedCourses = dayCourses(
            courses = courses,
            dates = dates,
            date = actualDate,
            skippedKeys = skippedKeys,
            holidayAdjust = holidayAdjust,
            customCourses = customCourses,
        )
        val slots = sectionSlots(resolvedCourses, actualDate, sectionTimes)
        val status = dayStatus(slots, now)
        return DayScheduleSnapshot(
            teachingDay = teachingDay,
            courses = resolvedCourses,
            slots = slots,
            status = status,
        )
    }

    /** 一次性解析 [Instant]（按 [schoolZone] 转换）对应的完整当日日程快照。 */
    fun resolveDaySchedule(
        courses: List<Course>,
        dates: WeekDates?,
        now: Instant,
        skippedKeys: Set<String> = emptySet(),
        holidayAdjust: Boolean = false,
        sectionTimes: List<SectionTime> = kDefaultSectionTimes,
        customCourses: List<Course> = emptyList(),
    ): DayScheduleSnapshot = resolveDaySchedule(
        courses = courses,
        dates = dates,
        now = toSchoolDateTime(now),
        skippedKeys = skippedKeys,
        holidayAdjust = holidayAdjust,
        sectionTimes = sectionTimes,
        customCourses = customCourses,
    )

    /**
     * 严格解析考试开始时间。
     * - 仅接受既有日期格式（`yyyy-MM-dd` / `yyyy年MM月dd日`）与时间格式（`HH:mm-HH:mm` / `HH:mm`，范围分隔符 `-`、`—`、`~`）；
     * - 忽略纯日期记录（不回退到 23:59）；
     * - 拒绝非法日期与非法时间（如 `25:00`、`24:00`、`09:60`、负数小时、越界位数、起止倒挂或残缺区间）。
     */
    fun parseExamStartStrict(kssj: String): LocalDateTime? {
        if (kssj.isBlank()) return null

        val dateMatch = STRICT_DATE_DASH_RE.find(kssj)
            ?: STRICT_DATE_ZH_RE.find(kssj)
            ?: return null

        val date = runCatching {
            LocalDate.of(
                dateMatch.groupValues[1].toInt(),
                dateMatch.groupValues[2].toInt(),
                dateMatch.groupValues[3].toInt(),
            )
        }.getOrNull() ?: return null

        val remainder = kssj.substring(dateMatch.range.last + 1)
        val tokens = EXAM_TIME_TOKEN_RE.findAll(remainder).toList()
        if (tokens.isEmpty() || tokens.size > 2) return null

        val firstToken = tokens[0]
        if (firstToken.range.first > 0 && remainder[firstToken.range.first - 1] == '-') {
            return null
        }

        val startTime = parseStrictLocalTime(firstToken.value) ?: return null

        if (tokens.size == 1) {
            val tail = remainder.substring(firstToken.range.last + 1)
            if (EXAM_TRAILING_RANGE_SEP_RE.containsMatchIn(tail)) return null
            return date.atTime(startTime)
        }

        val secondToken = tokens[1]
        val between = remainder.substring(firstToken.range.last + 1, secondToken.range.first)
        if (!EXAM_RANGE_SEP_RE.matches(between)) return null

        val endTime = parseStrictLocalTime(secondToken.value) ?: return null
        if (!endTime.isAfter(startTime)) return null
        val tail = remainder.substring(secondToken.range.last + 1)
        if (EXAM_TRAILING_RANGE_SEP_RE.containsMatchIn(tail)) return null

        return date.atTime(startTime)
    }

    /** 严格解析 [ExamRecord.kssj] 的考试开始时间。 */
    fun parseExamStartStrict(exam: ExamRecord): LocalDateTime? =
        parseExamStartStrict(exam.kssj)

    private fun parseStrictLocalTime(raw: String): LocalTime? {
        val match = STRICT_HHMM_RE.matchEntire(raw) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime.of(hour, minute)
    }
}
