package com.qingyou.swpu.ui.schedule

import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.WeekDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class WeekNavigationTest {

    @Test
    fun currentWeekPageHidesButtonAndReturnsTarget() {
        val today = LocalDate.of(2026, 10, 14) // week 6 from 2026-09-07
        val currentSem = Semester.currentForDate(today)
        val dates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = currentSem.xnm,
            xqm = currentSem.xqm,
        )

        val state = computeBackToCurrentWeekState(
            selectedSemester = currentSem,
            weekDates = dates,
            currentPage = 6,
            today = today,
        )

        assertEquals(6, state.targetWeek)
        assertFalse(state.visible)
    }

    @Test
    fun otherWeekPageShowsButtonWithCurrentWeekTarget() {
        val today = LocalDate.of(2026, 10, 14)
        val currentSem = Semester.currentForDate(today)
        val dates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = currentSem.xnm,
            xqm = currentSem.xqm,
        )

        val earlier = computeBackToCurrentWeekState(currentSem, dates, currentPage = 1, today = today)
        val later = computeBackToCurrentWeekState(currentSem, dates, currentPage = 12, today = today)

        assertEquals(6, earlier.targetWeek)
        assertTrue(earlier.visible)
        assertEquals(6, later.targetWeek)
        assertTrue(later.visible)
    }

    @Test
    fun allCoursesPageZeroShowsButtonWhenTargetAvailable() {
        val today = LocalDate.of(2026, 10, 14)
        val currentSem = Semester.currentForDate(today)
        val dates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = currentSem.xnm,
            xqm = currentSem.xqm,
        )

        val state = computeBackToCurrentWeekState(
            selectedSemester = currentSem,
            weekDates = dates,
            currentPage = 0,
            today = today,
        )

        assertEquals(6, state.targetWeek)
        assertTrue(state.visible)
    }

    @Test
    fun historicalSemesterHidesButtonAndReturnsNullTarget() {
        val today = LocalDate.of(2026, 10, 14)
        val currentSem = Semester.currentForDate(today)
        val historicalSem = Semester(
            xnm = (currentSem.xnm.toInt() - 1).toString(),
            xqm = currentSem.xqm,
        )
        val historicalDates = WeekDates(
            week1Monday = LocalDate.of(2025, 9, 1),
            weekCount = 20,
            xnm = historicalSem.xnm,
            xqm = historicalSem.xqm,
        )
        val currentDates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = currentSem.xnm,
            xqm = currentSem.xqm,
        )

        val ownDatesState = computeBackToCurrentWeekState(historicalSem, historicalDates, currentPage = 2, today = today)
        val currentDatesState = computeBackToCurrentWeekState(historicalSem, currentDates, currentPage = 0, today = today)

        assertNull(ownDatesState.targetWeek)
        assertFalse(ownDatesState.visible)
        assertNull(currentDatesState.targetWeek)
        assertFalse(currentDatesState.visible)
    }

    @Test
    fun mismatchedWeekDatesSemesterHidesButtonAndReturnsNullTarget() {
        val today = LocalDate.of(2026, 10, 14)
        val currentSem = Semester.currentForDate(today)
        val otherSem = Semester(
            xnm = (currentSem.xnm.toInt() - 1).toString(),
            xqm = currentSem.xqm,
        )
        val mismatchedDates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = otherSem.xnm,
            xqm = otherSem.xqm,
        )

        val state = computeBackToCurrentWeekState(
            selectedSemester = currentSem,
            weekDates = mismatchedDates,
            currentPage = 0,
            today = today,
        )

        assertNull(state.targetWeek)
        assertFalse(state.visible)
    }

    @Test
    fun unknownDatesOrMissingSemesterReturnsNullTarget() {
        val today = LocalDate.of(2026, 10, 14)
        val currentSem = Semester.currentForDate(today)
        val dates = WeekDates(
            week1Monday = LocalDate.of(2026, 9, 7),
            weekCount = 20,
            xnm = currentSem.xnm,
            xqm = currentSem.xqm,
        )

        val noDates = computeBackToCurrentWeekState(currentSem, weekDates = null, currentPage = 2, today = today)
        val noSemester = computeBackToCurrentWeekState(selectedSemester = null, weekDates = dates, currentPage = 2, today = today)

        assertNull(noDates.targetWeek)
        assertFalse(noDates.visible)
        assertNull(noSemester.targetWeek)
        assertFalse(noSemester.visible)
    }

    @Test
    fun termBoundariesIncludeFirstAndLastDayAndNeverTreatOutOfTermAsWeekOne() {
        val week1Monday = LocalDate.of(2026, 9, 7)
        val weekCount = 18
        val firstDay = week1Monday
        val lastDay = week1Monday.plusDays(weekCount * 7L - 1L)
        val dayBeforeTerm = week1Monday.minusDays(1)
        val dayAfterTerm = week1Monday.plusWeeks(weekCount.toLong())

        fun datesFor(date: LocalDate): Pair<Semester, WeekDates> {
            val sem = Semester.currentForDate(date)
            return sem to WeekDates(
                week1Monday = week1Monday,
                weekCount = weekCount,
                xnm = sem.xnm,
                xqm = sem.xqm,
            )
        }

        val (firstSem, firstWd) = datesFor(firstDay)
        assertEquals(BackToCurrentWeekState(targetWeek = 1, visible = false), computeBackToCurrentWeekState(firstSem, firstWd, currentPage = 1, today = firstDay))
        assertEquals(BackToCurrentWeekState(targetWeek = 1, visible = true), computeBackToCurrentWeekState(firstSem, firstWd, currentPage = 0, today = firstDay))

        val (lastSem, lastWd) = datesFor(lastDay)
        assertEquals(BackToCurrentWeekState(targetWeek = 18, visible = false), computeBackToCurrentWeekState(lastSem, lastWd, currentPage = 18, today = lastDay))
        assertEquals(BackToCurrentWeekState(targetWeek = 18, visible = true), computeBackToCurrentWeekState(lastSem, lastWd, currentPage = 1, today = lastDay))

        val (beforeSem, beforeWd) = datesFor(dayBeforeTerm)
        assertEquals(BackToCurrentWeekState(targetWeek = null, visible = false), computeBackToCurrentWeekState(beforeSem, beforeWd, currentPage = 2, today = dayBeforeTerm))
        assertEquals(BackToCurrentWeekState(targetWeek = null, visible = false), computeBackToCurrentWeekState(beforeSem, beforeWd, currentPage = 0, today = dayBeforeTerm))

        val (afterSem, afterWd) = datesFor(dayAfterTerm)
        assertEquals(BackToCurrentWeekState(targetWeek = null, visible = false), computeBackToCurrentWeekState(afterSem, afterWd, currentPage = 1, today = dayAfterTerm))
    }

    @Test
    fun schoolDateAndMidnightDelayUseShanghaiZone() {
        val beforeMidnightUtc = Instant.parse("2026-10-14T15:59:59Z") // 2026-10-14 23:59:59+08:00
        val atMidnightUtc = Instant.parse("2026-10-14T16:00:00Z") // 2026-10-15 00:00:00+08:00

        assertEquals(LocalDate.of(2026, 10, 14), currentSchoolDate(beforeMidnightUtc))
        assertEquals(LocalDate.of(2026, 10, 15), currentSchoolDate(atMidnightUtc))
        assertEquals(1_000L, millisUntilNextSchoolMidnight(beforeMidnightUtc))
        assertEquals(86_400_000L, millisUntilNextSchoolMidnight(atMidnightUtc))
    }
}
