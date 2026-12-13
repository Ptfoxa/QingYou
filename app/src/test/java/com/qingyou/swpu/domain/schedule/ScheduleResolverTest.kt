package com.qingyou.swpu.domain.schedule

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.SectionTime
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.kDefaultSectionTimes
import com.qingyou.swpu.data.model.parseWeeks
import com.qingyou.swpu.data.model.skipKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ScheduleResolverTest {

    private val fall2026 = WeekDates(
        week1Monday = LocalDate.of(2026, 8, 31),
        weekCount = 20,
        xnm = "2026",
        xqm = "3",
    )

    private val spring2026 = WeekDates(
        week1Monday = LocalDate.of(2026, 3, 2),
        weekCount = 20,
        xnm = "2025",
        xqm = "12",
    )

    private fun course(
        name: String,
        dayOfWeek: Int,
        sections: List<Int>,
        weeksText: String = "1-16周",
        weeks: List<Int> = parseWeeks(weeksText).weeks,
        location: String = "明理楼A101",
        customId: String? = null,
    ): Course = Course(
        name = name,
        teacher = "张老师",
        location = location,
        campus = "成都校区",
        className = "计科2026-1",
        dayOfWeek = dayOfWeek,
        sections = sections,
        weeks = weeks,
        weeksText = weeksText,
        credit = 3.0,
        type = "必修",
        rawTime = if (sections.isEmpty()) "" else "${sections.first()}-${sections.last()}节",
        customId = customId,
    )

    @Test
    fun schoolZone_isAsiaShanghai() {
        assertEquals(ZoneId.of("Asia/Shanghai"), ScheduleResolver.schoolZone)
    }

    @Test
    fun weekOn_missingOrInvalidBounds_returnsNull() {
        val sampleDate = LocalDate.of(2026, 9, 7)
        assertNull(ScheduleResolver.weekOn(null, sampleDate))
        assertNull(ScheduleResolver.weekOn(fall2026.copy(weekCount = 0), sampleDate))
        assertNull(ScheduleResolver.weekOn(fall2026.copy(weekCount = -5), sampleDate))
    }

    @Test
    fun weekOn_firstLastAndOutsideTermEdges() {
        // 开学前 1 天与前 6 天（防止负天数向零截断被误判为第 1 周）
        assertNull(ScheduleResolver.weekOn(fall2026, LocalDate.of(2026, 8, 30)))
        assertNull(ScheduleResolver.weekOn(fall2026, LocalDate.of(2026, 8, 25)))

        // 第 1 周周一（首日）与周日（第 1 周末日）
        assertEquals(1, ScheduleResolver.weekOn(fall2026, LocalDate.of(2026, 8, 31)))
        assertEquals(1, ScheduleResolver.weekOn(fall2026, LocalDate.of(2026, 9, 6)))

        // 第 2 周周一
        assertEquals(2, ScheduleResolver.weekOn(fall2026, LocalDate.of(2026, 9, 7)))

        // 最后一周末日（第 20 周周日：2026-08-31 + 139 天 = 2027-01-17）
        val lastDay = fall2026.week1Monday.plusDays(fall2026.weekCount * 7L - 1L)
        assertEquals(20, ScheduleResolver.weekOn(fall2026, lastDay))

        // 结课次日
        assertNull(ScheduleResolver.weekOn(fall2026, lastDay.plusDays(1)))
    }

    @Test
    fun dayCourses_handlesWeekParityEmptyWeeksAndSorting() {
        val oddCourse = course("大学物理(单)", dayOfWeek = 1, sections = listOf(3, 4), weeksText = "1-16周(单)")
        val evenCourse = course("线性代数(双)", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-16周(双)")
        val weeklyCourse = course("高等数学", dayOfWeek = 1, sections = listOf(6, 7), weeksText = "1-16周")
        val fallbackEveryWeek = course(
            name = "未标注周次课",
            dayOfWeek = 1,
            sections = listOf(1, 2),
            weeksText = "",
            weeks = emptyList(),
        )
        val tuesdayCourse = course("英语", dayOfWeek = 2, sections = listOf(1, 2), weeksText = "1-16周")

        val all = listOf(weeklyCourse, oddCourse, evenCourse, fallbackEveryWeek, tuesdayCourse)

        // 第 1 周周一（单周）：应包含未标注周次课(1-2)、单周课(3-4)、每周课(6-7)，并按节次排序
        val week1Mon = ScheduleResolver.dayCourses(all, fall2026, LocalDate.of(2026, 8, 31))
        assertEquals(listOf("未标注周次课", "大学物理(单)", "高等数学"), week1Mon.map { it.name })

        // 第 2 周周一（双周）：应包含双周课(1-2)、未标注周次课(1-2)、每周课(6-7)
        val week2Mon = ScheduleResolver.dayCourses(all, fall2026, LocalDate.of(2026, 9, 7))
        assertEquals(listOf("线性代数(双)", "未标注周次课", "高等数学"), week2Mon.map { it.name })
    }

    @Test
    fun dayCourses_outsideTerm_returnsEmpty() {
        val c = course("高等数学", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-20周")
        assertTrue(ScheduleResolver.dayCourses(listOf(c), fall2026, LocalDate.of(2026, 8, 24)).isEmpty())
        assertTrue(ScheduleResolver.dayCourses(listOf(c), fall2026, LocalDate.of(2027, 1, 18)).isEmpty())
        assertTrue(ScheduleResolver.dayCourses(listOf(c), null, LocalDate.of(2026, 9, 7)).isEmpty())
        assertTrue(
            ScheduleResolver.dayCourses(listOf(c), fall2026.copy(weekCount = 0), LocalDate.of(2026, 9, 7)).isEmpty(),
        )
    }

    @Test
    fun dayCourses_mergesCustomPreservesOverlapsAndIndependentClasses() {
        val morningMath = course("高等数学", dayOfWeek = 3, sections = listOf(1, 2), weeksText = "1-16周")
        val afternoonMath = course("高等数学", dayOfWeek = 3, sections = listOf(6, 7), weeksText = "1-16周")
        val customLab = course(
            name = "电路实验",
            dayOfWeek = 3,
            sections = listOf(1, 2),
            weeksText = "1-16周",
            customId = "custom-lab-1",
        )
        val date = LocalDate.of(2026, 9, 2) // 第 1 周周三

        // 预先合并传入
        val mergedResult = ScheduleResolver.dayCourses(
            courses = listOf(afternoonMath, morningMath, customLab),
            dates = fall2026,
            date = date,
        )
        assertEquals(3, mergedResult.size)
        assertEquals(listOf(listOf(1, 2), listOf(1, 2), listOf(6, 7)), mergedResult.map { it.sections })
        assertTrue(mergedResult.any { it.isCustom && it.name == "电路实验" })

        // 通过 customCourses 参数合并
        val separateResult = ScheduleResolver.dayCourses(
            courses = listOf(afternoonMath, morningMath),
            customCourses = listOf(customLab),
            dates = fall2026,
            date = date,
        )
        assertEquals(3, separateResult.size)
        assertEquals(listOf("高等数学", "电路实验", "高等数学"), separateResult.map { it.name })
    }

    @Test
    fun dayCourses_skipKeyMatchesActualDateOnly() {
        val math = course("高等数学", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-16周")
        val physics = course("大学物理", dayOfWeek = 1, sections = listOf(3, 4), weeksText = "1-16周")
        val week1Mon = LocalDate.of(2026, 8, 31)
        val week2Mon = LocalDate.of(2026, 9, 7)

        // 仅跳过第 1 周周一的高等数学
        val skipped = setOf(math.skipKey(week1Mon))
        assertEquals(
            listOf("大学物理"),
            ScheduleResolver.dayCourses(listOf(math, physics), fall2026, week1Mon, skippedKeys = skipped).map { it.name },
        )
        // 第 2 周周一不受影响
        assertEquals(
            listOf("高等数学", "大学物理"),
            ScheduleResolver.dayCourses(listOf(math, physics), fall2026, week2Mon, skippedKeys = skipped).map { it.name },
        )
    }

    @Test
    fun holidayAdjust2026_holidayOffAndNationalDayMakeupReplay() {
        // 2026 秋季：week1Monday = 2026-08-31
        // - 2026-09-20 (周日, 第 3 周单周) 调休补 2026-10-06 (周二, 第 6 周双周)
        // - 2026-10-01 (周四, 第 5 周) 国庆放假
        // - 2026-10-10 (周六, 第 6 周) 调休补 2026-10-07 (周三, 第 6 周双周)
        val sunCourse = course("周日选修", dayOfWeek = 7, sections = listOf(1, 2), weeksText = "1-16周")
        val tueOdd = course("周二单周课", dayOfWeek = 2, sections = listOf(1, 2), weeksText = "1-16周(单)")
        val tueEven = course("周二双周课", dayOfWeek = 2, sections = listOf(3, 4), weeksText = "1-16周(双)")
        val wedEven = course("周三双周课", dayOfWeek = 3, sections = listOf(1, 2), weeksText = "1-16周(双)")
        val thuCourse = course("周四必修课", dayOfWeek = 4, sections = listOf(1, 2), weeksText = "1-16周")
        val all = listOf(sunCourse, tueOdd, tueEven, wedEven, thuCourse)

        // 1. 2026-10-01 国庆节：关闭调休仍有课，开启调休放假无课
        val oct1 = LocalDate.of(2026, 10, 1)
        assertEquals(listOf("周四必修课"), ScheduleResolver.dayCourses(all, fall2026, oct1, holidayAdjust = false).map { it.name })
        val oct1Day = ScheduleResolver.resolveTeachingDay(fall2026, oct1, holidayAdjust = true)
        assertEquals("国庆节", oct1Day.holidayName)
        assertTrue(oct1Day.isHolidayOff)
        assertFalse(oct1Day.hasTeaching)
        assertNull(oct1Day.sourceDate)
        assertTrue(ScheduleResolver.dayCourses(all, fall2026, oct1, holidayAdjust = true).isEmpty())

        // 2. 2026-09-20（第 3 周周日）补 2026-10-06（第 6 周周二）：应按第 6 周（双周）周二排课
        val sep20 = LocalDate.of(2026, 9, 20)
        assertEquals(listOf("周日选修"), ScheduleResolver.dayCourses(all, fall2026, sep20, holidayAdjust = false).map { it.name })
        val sep20Day = ScheduleResolver.resolveTeachingDay(fall2026, sep20, holidayAdjust = true)
        assertTrue(sep20Day.isMakeup)
        assertTrue(sep20Day.hasTeaching)
        assertEquals(3, sep20Day.actualWeek)
        assertEquals(LocalDate.of(2026, 10, 6), sep20Day.sourceDate)
        assertEquals(6, sep20Day.sourceWeek)
        assertEquals(2, sep20Day.sourceDayOfWeek)
        assertEquals(
            listOf("周二双周课"),
            ScheduleResolver.dayCourses(all, fall2026, sep20, holidayAdjust = true).map { it.name },
        )

        // 3. 补班日「不上了」标记必须按自然日 2026-09-20 匹配，而非源日期 2026-10-06
        val skippedBySourceDate = setOf(tueEven.skipKey(LocalDate.of(2026, 10, 6)))
        assertEquals(
            listOf("周二双周课"),
            ScheduleResolver.dayCourses(all, fall2026, sep20, skippedKeys = skippedBySourceDate, holidayAdjust = true)
                .map { it.name },
        )
        val skippedByActualDate = setOf(tueEven.skipKey(sep20))
        assertTrue(
            ScheduleResolver.dayCourses(all, fall2026, sep20, skippedKeys = skippedByActualDate, holidayAdjust = true)
                .isEmpty(),
        )

        // 4. 2026-10-10（第 6 周周六）补 2026-10-07（第 6 周周三）
        val oct10 = LocalDate.of(2026, 10, 10)
        val oct10Day = ScheduleResolver.resolveTeachingDay(fall2026, oct10, holidayAdjust = true)
        assertEquals(LocalDate.of(2026, 10, 7), oct10Day.sourceDate)
        assertEquals(6, oct10Day.sourceWeek)
        assertEquals(3, oct10Day.sourceDayOfWeek)
        assertEquals(
            listOf("周三双周课"),
            ScheduleResolver.dayCourses(all, fall2026, oct10, holidayAdjust = true).map { it.name },
        )
    }

    @Test
    fun holidayAdjust2026_laborDayAndOutsideTermMakeupReturnNoCourses() {
        val tueCourse = course("周二专业课", dayOfWeek = 2, sections = listOf(1, 2), weeksText = "1-16周")
        val satCourse = course("周六选修课", dayOfWeek = 6, sections = listOf(1, 2), weeksText = "1-16周")

        // 2026 劳动节：5/5(周二)放假，5/9(周六)补 5/5(周二)
        assertTrue(
            ScheduleResolver.dayCourses(listOf(tueCourse), spring2026, LocalDate.of(2026, 5, 5), holidayAdjust = true)
                .isEmpty(),
        )
        assertEquals(
            listOf("周二专业课"),
            ScheduleResolver.dayCourses(
                listOf(tueCourse, satCourse),
                spring2026,
                LocalDate.of(2026, 5, 9),
                holidayAdjust = true,
            ).map { it.name },
        )

        // 补班日重放的源日期落在学期外（短学期仅 5 周：2026-09-20 在第 3 周内，但 2026-10-06 在第 6 周外）=> 无课
        val shortTerm = fall2026.copy(weekCount = 5)
        val sep20Short = ScheduleResolver.resolveTeachingDay(shortTerm, LocalDate.of(2026, 9, 20), holidayAdjust = true)
        assertTrue(sep20Short.isMakeup)
        assertFalse(sep20Short.hasTeaching)
        assertNull(sep20Short.sourceWeek)
        assertTrue(
            ScheduleResolver.dayCourses(listOf(tueCourse, satCourse), shortTerm, LocalDate.of(2026, 9, 20), holidayAdjust = true)
                .isEmpty(),
        )

        // 自然日本身落在学期外（寒假 2026-02-14 春节补班日，春季学期 2026-03-02 才开学）=> 无课
        assertTrue(
            ScheduleResolver.dayCourses(
                listOf(tueCourse, satCourse),
                spring2026,
                LocalDate.of(2026, 2, 14),
                holidayAdjust = true,
            ).isEmpty(),
        )
    }

    @Test
    fun sectionSlots_ordersPerSectionAndSkipsMalformedTimes() {
        val date = LocalDate.of(2026, 9, 7)
        val c = course("离散数学", dayOfWeek = 1, sections = listOf(3, 1, 2, 1, 4, 5), weeksText = "1-16周")
        val customTimes = listOf(
            SectionTime(1, "08:00", "08:45"),
            SectionTime(2, "25:00", "26:00"),   // 非法小时
            SectionTime(3, "09:50", "10:35"),
            SectionTime(4, "10:40", "10:40"),   // 起止相等
            SectionTime(5, "12:00", "11:30"),   // 结束早于开始
        )

        val slots = ScheduleResolver.sectionSlots(listOf(c), date, customTimes)
        assertEquals(2, slots.size)
        assertEquals(1, slots[0].section)
        assertEquals(LocalDateTime.of(2026, 9, 7, 8, 0), slots[0].start)
        assertEquals(LocalDateTime.of(2026, 9, 7, 8, 45), slots[0].end)
        assertEquals(3, slots[1].section)
        assertEquals(LocalDateTime.of(2026, 9, 7, 9, 50), slots[1].start)
        assertEquals(LocalDateTime.of(2026, 9, 7, 10, 35), slots[1].end)
    }

    @Test
    fun dayStatus_handlesGapsOverlapsAndDoesNotDoubleCountMultiSectionClasses() {
        val date = LocalDate.of(2026, 9, 7) // 第 2 周周一
        val morningMath = course("高等数学", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-16周")
        val overlapLab = course(
            name = "创新实验",
            dayOfWeek = 1,
            sections = listOf(1),
            weeksText = "1-16周",
            customId = "custom-1",
        )
        val afternoonMath = course("高等数学", dayOfWeek = 1, sections = listOf(6, 7), weeksText = "1-16周")
        val all = listOf(morningMath, overlapLab, afternoonMath)

        // 07:30 开课前：5 个时间槽对应 3 门独立课程（不重复计数多节连堂课，且保留上下午两门同名独立课）
        val beforeFirst = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 7, 30),
            sectionTimes = kDefaultSectionTimes,
        )
        assertEquals(5, beforeFirst.slots.size)
        assertNull(beforeFirst.currentSlot)
        assertEquals("高等数学", beforeFirst.nextSlot?.course?.name)
        assertEquals(1, beforeFirst.nextSlot?.section)
        assertEquals(3, beforeFirst.remainingClassCount)

        // 08:00 第 1 节开始边界：两门重叠课均处于进行中，下一槽是 08:50 第 2 节
        val atStart = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 8, 0),
        )
        assertEquals(2, atStart.currentSlots.size)
        assertEquals(listOf("高等数学", "创新实验"), atStart.currentSlots.map { it.course.name })
        assertEquals("高等数学", atStart.currentSlot?.course?.name)
        assertEquals(2, atStart.nextSlot?.section)
        assertEquals(3, atStart.remainingClassCount)

        // 08:45 第 1 节结束边界 / 课间 5 分钟空隙：创新实验已结束，早高数还剩第 2 节，剩余 2 门课
        val atSec1End = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 8, 45),
        )
        assertNull(atSec1End.currentSlot)
        assertEquals(2, atSec1End.nextSlot?.section)
        assertEquals(2, atSec1End.remainingClassCount)

        // 08:47 课间空隙中
        val inBreak = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 8, 47),
        )
        assertNull(inBreak.currentSlot)
        assertEquals(2, inBreak.nextSlot?.section)
        assertEquals(2, inBreak.remainingClassCount)

        // 09:00 第 2 节进行中：下一槽是下午第 6 节（14:30）
        val inSec2 = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 9, 0),
        )
        assertEquals(2, inSec2.currentSlot?.section)
        assertEquals(6, inSec2.nextSlot?.section)
        assertEquals(2, inSec2.remainingClassCount)

        // 12:00 午间空隙：早课均结束，剩余 1 门下午课（2 个节次槽不重复计数）
        val atNoon = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 12, 0),
        )
        assertNull(atNoon.currentSlot)
        assertEquals(6, atNoon.nextSlot?.section)
        assertEquals(1, atNoon.remainingClassCount)

        // 16:05 最后一节结束边界：当日全部结束
        val atEnd = ScheduleResolver.resolveDaySchedule(
            courses = all,
            dates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 16, 5),
        )
        assertNull(atEnd.currentSlot)
        assertNull(atEnd.nextSlot)
        assertEquals(0, atEnd.remainingClassCount)
    }

    @Test
    fun resolveDaySchedule_instantUsesAsiaShanghaiZone() {
        val monCourse = course("操作系统", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-16周")
        // UTC 2026-09-06T16:30:00Z == Asia/Shanghai 2026-09-07T00:30:00 (周一，非 UTC 周日)
        val crossUtcMidnight = Instant.parse("2026-09-06T16:30:00Z")
        val snap = ScheduleResolver.resolveDaySchedule(listOf(monCourse), fall2026, crossUtcMidnight)
        assertEquals(LocalDate.of(2026, 9, 7), snap.teachingDay.actualDate)
        assertEquals(1, snap.remainingClassCount)
        assertEquals(LocalDateTime.of(2026, 9, 7, 8, 0), snap.nextSlot?.start)

        // UTC 2026-09-07T00:15:00Z == Asia/Shanghai 2026-09-07T08:15:00 (第 1 节上课中)
        val inClassInstant = Instant.parse("2026-09-07T00:15:00Z")
        val inClassSnap = ScheduleResolver.resolveDaySchedule(listOf(monCourse), fall2026, inClassInstant)
        assertEquals(1, inClassSnap.currentSlot?.section)
        assertEquals(2, inClassSnap.nextSlot?.section)
    }
}
