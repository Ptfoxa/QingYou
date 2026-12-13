package com.qingyou.swpu.domain.reminder

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.parseWeeks
import com.qingyou.swpu.data.model.skipKey
import com.qingyou.swpu.domain.schedule.SectionSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CourseReminderPlannerTest {

    private val day = LocalDate.of(2026, 9, 7) // Monday, week 2
    private val fall2026 = WeekDates(
        week1Monday = LocalDate.of(2026, 8, 31),
        weekCount = 20,
        xnm = "2026",
        xqm = "3",
    )

    private val defaultEnabledPrefs = CourseReminderPrefs(enabled = true)

    private fun course(
        name: String,
        dayOfWeek: Int = 1,
        sections: List<Int> = listOf(1, 2),
        location: String = "明理楼A101",
        weeksText: String = "1-16周",
        customId: String? = null,
    ): Course = Course(
        name = name,
        teacher = "张老师",
        location = location,
        campus = "成都校区",
        className = "计科2026-1",
        dayOfWeek = dayOfWeek,
        sections = sections,
        weeks = parseWeeks(weeksText).weeks,
        weeksText = weeksText,
        credit = 3.0,
        type = "必修",
        rawTime = "${sections.first()}-${sections.last()}节",
        customId = customId,
    )

    private fun slot(
        course: Course,
        section: Int,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        classIndex: Int = 0,
        date: LocalDate = day,
    ): SectionSlot = SectionSlot(
        course = course,
        section = section,
        start = date.atTime(startHour, startMin),
        end = date.atTime(endHour, endMin),
        classIndex = classIndex,
    )

    @Test
    fun fullDayFlow_preClassInClassShortBreakLongGapAndEnd() {
        val math = course("高等数学", sections = listOf(1, 2), location = "明理楼A101")
        val physics = course("大学物理", sections = listOf(3), location = "明理楼B202")
        val english = course("大学英语", sections = listOf(6), location = "思学楼C303")
        val slots = listOf(
            slot(math, 1, 8, 0, 8, 45, classIndex = 0),
            slot(math, 2, 8, 50, 9, 35, classIndex = 0),
            slot(physics, 3, 9, 50, 10, 35, classIndex = 1),
            slot(english, 6, 14, 30, 15, 15, classIndex = 2),
        )

        // Before lead window -> silent, schedules at 07:45 (default 15m lead)
        val beforeLead = CourseReminderPlanner.plan(day.atTime(7, 44, 59), slots, defaultEnabledPrefs)
        assertNull(beforeLead.active)
        assertEquals(day.atTime(7, 45), beforeLead.nextTriggerAt)

        // Exact lead boundary -> PRE_CLASS counting to 08:00
        val preClass = CourseReminderPlanner.plan(day.atTime(7, 45), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, preClass.active?.phase)
        assertEquals("高等数学", preClass.active?.primarySlot?.course?.name)
        assertEquals(day.atTime(8, 0), preClass.active?.deadline)
        assertEquals(day.atTime(8, 0), preClass.nextTriggerAt)

        // Section 1 start -> IN_CLASS counting to 08:45, next is section 2
        val inSec1 = CourseReminderPlanner.plan(day.atTime(8, 0), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.IN_CLASS, inSec1.active?.phase)
        assertEquals(1, inSec1.active?.primarySlot?.section)
        assertEquals(day.atTime(8, 45), inSec1.active?.deadline)
        assertEquals(2, inSec1.active?.nextSlot?.section)
        assertEquals(day.atTime(8, 45), inSec1.nextTriggerAt)

        // Short break (5 min <= 20 min) -> SHORT_BREAK, no duplicate PRE_CLASS
        val shortBreak1 = CourseReminderPlanner.plan(day.atTime(8, 45), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.SHORT_BREAK, shortBreak1.active?.phase)
        assertEquals(2, shortBreak1.active?.nextSlot?.section)
        assertEquals("明理楼A101", shortBreak1.active?.nextSlot?.course?.location)
        assertEquals(day.atTime(8, 50), shortBreak1.active?.deadline)
        assertEquals(day.atTime(8, 50), shortBreak1.nextTriggerAt)

        // Short break between different courses (15 min <= 20 min) -> shows next room B202
        val shortBreak2 = CourseReminderPlanner.plan(day.atTime(9, 35), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.SHORT_BREAK, shortBreak2.active?.phase)
        assertEquals("大学物理", shortBreak2.active?.nextSlot?.course?.name)
        assertEquals("明理楼B202", shortBreak2.active?.nextSlot?.course?.location)
        assertEquals(day.atTime(9, 50), shortBreak2.active?.deadline)

        // Long gap (10:35 -> 14:30) -> silent until 14:15
        val longGap = CourseReminderPlanner.plan(day.atTime(10, 35), slots, defaultEnabledPrefs)
        assertNull(longGap.active)
        assertEquals(day.atTime(14, 15), longGap.nextTriggerAt)

        // Afternoon pre-class -> PRE_CLASS for English
        val afternoonPre = CourseReminderPlanner.plan(day.atTime(14, 15), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, afternoonPre.active?.phase)
        assertEquals("大学英语", afternoonPre.active?.primarySlot?.course?.name)
        assertEquals("思学楼C303", afternoonPre.active?.primarySlot?.course?.location)
        assertEquals(day.atTime(14, 30), afternoonPre.active?.deadline)

        // End of day -> silent and no further trigger today
        val done = CourseReminderPlanner.plan(day.atTime(15, 15), slots, defaultEnabledPrefs)
        assertNull(done.active)
        assertNull(done.nextTriggerAt)
    }

    @Test
    fun shortBreakBoundary_20MinIsBreakAnd21MinIsLongGap() {
        val c1 = course("第一节课", sections = listOf(1), location = "A101")
        val c2 = course("第二节课", sections = listOf(2), location = "B202")

        // Exactly 20 min gap -> SHORT_BREAK (same session, no duplicate pre-alert)
        val slots20 = listOf(
            slot(c1, 1, 8, 0, 8, 45, classIndex = 0),
            slot(c2, 2, 9, 5, 9, 50, classIndex = 1),
        )
        val atBreak20 = CourseReminderPlanner.plan(day.atTime(8, 45), slots20, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.SHORT_BREAK, atBreak20.active?.phase)
        assertEquals(day.atTime(9, 5), atBreak20.active?.deadline)
        assertEquals("B202", atBreak20.active?.nextSlot?.course?.location)

        // 21 min gap -> long gap, silent from 08:45 to 08:51, then PRE_CLASS from 08:51 to 09:06
        val slots21 = listOf(
            slot(c1, 1, 8, 0, 8, 45, classIndex = 0),
            slot(c2, 2, 9, 6, 9, 51, classIndex = 1),
        )
        val atGapStart = CourseReminderPlanner.plan(day.atTime(8, 45), slots21, defaultEnabledPrefs)
        assertNull(atGapStart.active)
        assertEquals(day.atTime(8, 51), atGapStart.nextTriggerAt)

        val atNextLead = CourseReminderPlanner.plan(day.atTime(8, 51), slots21, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, atNextLead.active?.phase)
        assertEquals(day.atTime(9, 6), atNextLead.active?.deadline)

        // With 30 min lead on a 21 min gap, pre-class is clamped to prevClusterEnd (08:45)
        val lead30Prefs = defaultEnabledPrefs.copy(leadMinutes = 30)
        val atClampedLead = CourseReminderPlanner.plan(day.atTime(8, 45), slots21, lead30Prefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, atClampedLead.active?.phase)
        assertEquals(day.atTime(8, 45), atClampedLead.active?.startAt)
        assertEquals(day.atTime(9, 6), atClampedLead.active?.deadline)

        // With 60 min lead on a 21 min gap, previous class stays IN_CLASS without overlap and pre-class clamps to 08:45
        val lead60Prefs = defaultEnabledPrefs.copy(leadMinutes = 60)
        val duringFirstWithLead60 = CourseReminderPlanner.plan(day.atTime(8, 30), slots21, lead60Prefs)
        assertEquals(CourseReminderPhase.IN_CLASS, duringFirstWithLead60.active?.phase)
        assertEquals("第一节课", duringFirstWithLead60.active?.primarySlot?.course?.name)
        assertEquals(day.atTime(8, 45), duringFirstWithLead60.active?.deadline)
        assertEquals(day.atTime(8, 45), duringFirstWithLead60.nextTriggerAt)

        val atClampedLead60 = CourseReminderPlanner.plan(day.atTime(8, 45), slots21, lead60Prefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, atClampedLead60.active?.phase)
        assertEquals("第二节课", atClampedLead60.active?.primarySlot?.course?.name)
        assertEquals(day.atTime(8, 45), atClampedLead60.active?.startAt)
        assertEquals(day.atTime(9, 6), atClampedLead60.active?.deadline)

        // Short break with 60 min lead still stays SHORT_BREAK without duplicate PRE_CLASS
        val atBreak20WithLead60 = CourseReminderPlanner.plan(day.atTime(8, 45), slots20, lead60Prefs)
        assertEquals(CourseReminderPhase.SHORT_BREAK, atBreak20WithLead60.active?.phase)
        assertEquals(day.atTime(9, 5), atBreak20WithLead60.active?.deadline)
    }

    @Test
    fun leadTimeBoundaries_legacy5MigrationAndInvalidFallbackTo15() {
        val math = course("高等数学", sections = listOf(1))
        val slots = listOf(slot(math, 1, 8, 0, 8, 45))

        // Shared normalization covers all integer minutes 10..60
        for (lead in CourseReminderPrefs.MIN_LEAD_MINUTES..CourseReminderPrefs.MAX_LEAD_MINUTES) {
            assertEquals(lead, CourseReminderPrefs.normalizeLeadMinutes(lead))
            assertEquals(lead, defaultEnabledPrefs.copy(leadMinutes = lead).normalizedLeadMinutes)
        }

        // Planner exact boundaries for 10, 15 (default), 42, and 60 minutes
        for (lead in listOf(10, 15, 42, 60)) {
            val prefs = defaultEnabledPrefs.copy(leadMinutes = lead)
            val expectedStart = day.atTime(8, 0).minusMinutes(lead.toLong())

            val beforeBoundary = CourseReminderPlanner.plan(expectedStart.minusSeconds(1), slots, prefs)
            assertNull(beforeBoundary.active)
            assertEquals(expectedStart, beforeBoundary.nextTriggerAt)

            val atBoundary = CourseReminderPlanner.plan(expectedStart, slots, prefs)
            assertEquals(CourseReminderPhase.PRE_CLASS, atBoundary.active?.phase)
            assertEquals(expectedStart, atBoundary.active?.startAt)
            assertEquals(day.atTime(8, 0), atBoundary.active?.deadline)
            assertEquals(day.atTime(8, 0), atBoundary.nextTriggerAt)
        }

        // Legacy 5-minute setting migrates to 10 minutes
        assertEquals(10, CourseReminderPrefs.normalizeLeadMinutes(5))
        val legacy5Prefs = defaultEnabledPrefs.copy(leadMinutes = 5)
        assertEquals(10, legacy5Prefs.normalizedLeadMinutes)
        val legacy5Before = CourseReminderPlanner.plan(day.atTime(7, 49, 59), slots, legacy5Prefs)
        assertNull(legacy5Before.active)
        assertEquals(day.atTime(7, 50), legacy5Before.nextTriggerAt)
        val legacy5At = CourseReminderPlanner.plan(day.atTime(7, 50), slots, legacy5Prefs)
        assertEquals(CourseReminderPhase.PRE_CLASS, legacy5At.active?.phase)
        assertEquals(day.atTime(7, 50), legacy5At.active?.startAt)
        assertEquals(day.atTime(8, 0), legacy5At.active?.deadline)

        // Other invalid values fall back to default 15 minutes
        for (invalid in listOf(-5, 0, 4, 6, 9, 61, 120)) {
            assertEquals(15, CourseReminderPrefs.normalizeLeadMinutes(invalid))
            val invalidPrefs = defaultEnabledPrefs.copy(leadMinutes = invalid)
            assertEquals(15, invalidPrefs.normalizedLeadMinutes)
            val fallbackPlan = CourseReminderPlanner.plan(day.atTime(6, 30), slots, invalidPrefs)
            assertNull(fallbackPlan.active)
            assertEquals(day.atTime(7, 45), fallbackPlan.nextTriggerAt)
        }
    }

    @Test
    fun alarmDelay_recomputesCurrentPhaseWithoutCatchUp() {
        val math = course("高等数学", sections = listOf(1, 2))
        val english = course("大学英语", sections = listOf(6))
        val slots = listOf(
            slot(math, 1, 8, 0, 8, 45, classIndex = 0),
            slot(math, 2, 8, 50, 9, 35, classIndex = 0),
            slot(english, 6, 14, 30, 15, 15, classIndex = 1),
        )

        // Alarm expected at 07:45 but delayed to 08:12 -> directly IN_CLASS, no PRE_CLASS catch-up
        val delayedIntoClass = CourseReminderPlanner.plan(day.atTime(8, 12), slots, defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.IN_CLASS, delayedIntoClass.active?.phase)
        assertEquals(1, delayedIntoClass.active?.primarySlot?.section)
        assertEquals(day.atTime(8, 45), delayedIntoClass.nextTriggerAt)

        // Alarm delayed past entire morning block to 10:00 -> silent, schedules afternoon lead 14:15
        val delayedPastMorning = CourseReminderPlanner.plan(day.atTime(10, 0), slots, defaultEnabledPrefs)
        assertNull(delayedPastMorning.active)
        assertEquals(day.atTime(14, 15), delayedPastMorning.nextTriggerAt)
    }

    @Test
    fun disabledPhases_areSkippedCleanly() {
        val math = course("高等数学", sections = listOf(1, 2))
        val slots = listOf(
            slot(math, 1, 8, 0, 8, 45, classIndex = 0),
            slot(math, 2, 8, 50, 9, 35, classIndex = 0),
        )

        // Pre-class disabled -> skips 07:45, wakes at 08:00
        val noPre = defaultEnabledPrefs.copy(notifyPreClass = false)
        assertEquals(day.atTime(8, 0), CourseReminderPlanner.plan(day.atTime(7, 50), slots, noPre).nextTriggerAt)
        assertNull(CourseReminderPlanner.plan(day.atTime(7, 50), slots, noPre).active)

        // Break disabled -> silent at 08:45, wakes at 08:50 without duplicate pre-alert
        val noBreak = defaultEnabledPrefs.copy(notifyBreak = false)
        val atBreak = CourseReminderPlanner.plan(day.atTime(8, 45), slots, noBreak)
        assertNull(atBreak.active)
        assertEquals(day.atTime(8, 50), atBreak.nextTriggerAt)

        // Only pre-class enabled -> silent at 08:00, no further triggers today
        val onlyPre = defaultEnabledPrefs.copy(notifyPreClass = true, notifyInClass = false, notifyBreak = false)
        val atClass = CourseReminderPlanner.plan(day.atTime(8, 0), slots, onlyPre)
        assertNull(atClass.active)
        assertNull(atClass.nextTriggerAt)

        // All phases disabled or master switch off -> always empty
        val allOff = defaultEnabledPrefs.copy(notifyPreClass = false, notifyInClass = false, notifyBreak = false)
        assertNull(CourseReminderPlanner.plan(day.atTime(7, 50), slots, allOff).nextTriggerAt)
        val disabled = CourseReminderPrefs(enabled = false)
        assertNull(CourseReminderPlanner.plan(day.atTime(7, 50), slots, disabled).nextTriggerAt)
    }

    @Test
    fun overlappingSlots_selectsDeterministicallyAndTransitionsCleanly() {
        val math = course("高等数学", sections = listOf(1), location = "A101")
        val lab = course("创新实验", sections = listOf(1), location = "实验楼B301", customId = "c-1")

        val slotA = slot(math, 1, 8, 0, 8, 45, classIndex = 0)
        val slotB = slot(lab, 1, 8, 0, 8, 45, classIndex = 1)

        // Exact overlap: input order must not affect primary selection
        val planAB = CourseReminderPlanner.plan(day.atTime(8, 10), listOf(slotA, slotB), defaultEnabledPrefs)
        val planBA = CourseReminderPlanner.plan(day.atTime(8, 10), listOf(slotB, slotA), defaultEnabledPrefs)
        assertEquals("高等数学", planAB.active?.primarySlot?.course?.name)
        assertEquals(planAB.active?.primarySlot, planBA.active?.primarySlot)
        assertEquals(1, planAB.active?.extraOverlapCount)
        assertEquals(1, planBA.active?.extraOverlapCount)

        // Same start, longer second course -> A ends at 08:45, then B takes over until 09:30
        val longLab = slot(lab, 1, 8, 0, 9, 30, classIndex = 1)
        val duringBoth = CourseReminderPlanner.plan(day.atTime(8, 20), listOf(longLab, slotA), defaultEnabledPrefs)
        assertEquals("高等数学", duringBoth.active?.primarySlot?.course?.name)
        assertEquals(day.atTime(8, 45), duringBoth.active?.deadline)
        assertEquals(day.atTime(8, 45), duringBoth.nextTriggerAt)

        val afterFirstEnds = CourseReminderPlanner.plan(day.atTime(8, 45), listOf(longLab, slotA), defaultEnabledPrefs)
        assertEquals(CourseReminderPhase.IN_CLASS, afterFirstEnds.active?.phase)
        assertEquals("创新实验", afterFirstEnds.active?.primarySlot?.course?.name)
        assertEquals(day.atTime(9, 30), afterFirstEnds.active?.deadline)
        assertEquals(0, afterFirstEnds.active?.extraOverlapCount)
    }

    @Test
    fun muteCurrentSession_suppressesContiguousBlockAndResumesNextSession() {
        val math = course("高等数学", sections = listOf(1, 2), location = "A101")
        val english = course("大学英语", sections = listOf(6), location = "C303")
        val slots = listOf(
            slot(math, 1, 8, 0, 8, 45, classIndex = 0),
            slot(math, 2, 8, 50, 9, 35, classIndex = 0),
            slot(english, 6, 14, 30, 15, 15, classIndex = 1),
        )

        val morningPlan = CourseReminderPlanner.plan(day.atTime(8, 5), slots, defaultEnabledPrefs)
        val morningKey = morningPlan.active!!.sessionKey

        // While morning session is muted, sec 1 / break / sec 2 are silent and jump straight to 14:15
        val mutedInSec1 = CourseReminderPlanner.plan(day.atTime(8, 10), slots, defaultEnabledPrefs, mutedSessionKey = morningKey)
        assertNull(mutedInSec1.active)
        assertEquals(day.atTime(14, 15), mutedInSec1.nextTriggerAt)

        val mutedInBreak = CourseReminderPlanner.plan(day.atTime(8, 47), slots, defaultEnabledPrefs, mutedSessionKey = morningKey)
        assertNull(mutedInBreak.active)
        assertEquals(day.atTime(14, 15), mutedInBreak.nextTriggerAt)

        // Afternoon session has a different sessionKey and activates normally
        val afternoon = CourseReminderPlanner.plan(day.atTime(14, 15), slots, defaultEnabledPrefs, mutedSessionKey = morningKey)
        assertEquals(CourseReminderPhase.PRE_CLASS, afternoon.active?.phase)
        assertEquals("大学英语", afternoon.active?.primarySlot?.course?.name)
    }

    @Test
    fun noClassesAndTermLookahead_respectsHolidaysSkipsAndNoInferredDates() {
        // Empty slots -> no active, no trigger
        val empty = CourseReminderPlanner.plan(day.atTime(8, 0), emptyList(), defaultEnabledPrefs)
        assertNull(empty.active)
        assertNull(empty.nextTriggerAt)

        val tueCourse = course("周二专业课", dayOfWeek = 2, sections = listOf(1, 2), location = "明理楼A201")
        val wedCourse = course("周三专业课", dayOfWeek = 3, sections = listOf(1, 2), location = "明理楼A202")
        val all = listOf(tueCourse, wedCourse)

        // Missing weekDates -> must NOT infer dates
        val missingDates = CourseReminderPlanner.planAcrossTerm(
            courses = all,
            weekDates = null,
            now = LocalDateTime.of(2026, 9, 7, 8, 0),
            prefs = defaultEnabledPrefs,
        )
        assertNull(missingDates.active)
        assertNull(missingDates.nextTriggerAt)

        // Monday has no courses -> looks ahead to Tuesday 07:45
        val mondayLookahead = CourseReminderPlanner.planAcrossTerm(
            courses = all,
            weekDates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 9, 0),
            prefs = defaultEnabledPrefs,
        )
        assertNull(mondayLookahead.active)
        assertEquals(LocalDateTime.of(2026, 9, 8, 7, 45), mondayLookahead.nextTriggerAt)

        // If Tuesday's course is skipped on 2026-09-08 -> looks ahead to Wednesday 07:45
        val skippedTue = setOf(tueCourse.skipKey(LocalDate.of(2026, 9, 8)))
        val skipLookahead = CourseReminderPlanner.planAcrossTerm(
            courses = all,
            weekDates = fall2026,
            now = LocalDateTime.of(2026, 9, 7, 9, 0),
            prefs = defaultEnabledPrefs,
            skippedKeys = skippedTue,
        )
        assertEquals(LocalDateTime.of(2026, 9, 9, 7, 45), skipLookahead.nextTriggerAt)

        // After term ends -> no trigger
        val afterTerm = CourseReminderPlanner.planAcrossTerm(
            courses = all,
            weekDates = fall2026,
            now = LocalDateTime.of(2027, 1, 20, 8, 0),
            prefs = defaultEnabledPrefs,
        )
        assertNull(afterTerm.active)
        assertNull(afterTerm.nextTriggerAt)

        // Invalid oversized weekCount is capped to 53 weeks and terminates safely without overflow
        val oversizedDates = fall2026.copy(weekCount = Int.MAX_VALUE)
        val afterCap = CourseReminderPlanner.planAcrossTerm(
            courses = all,
            weekDates = oversizedDates,
            now = LocalDateTime.of(2027, 1, 20, 8, 0),
            prefs = defaultEnabledPrefs,
        )
        assertNull(afterCap.active)
        assertNull(afterCap.nextTriggerAt)
    }
}
