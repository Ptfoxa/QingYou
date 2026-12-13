package com.qingyou.swpu.domain.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ExamTimeParserTest {

    @Test
    fun parseExamStartStrict_validDashDateAndRanges() {
        assertEquals(
            LocalDateTime.of(2026, 6, 28, 9, 0),
            ScheduleResolver.parseExamStartStrict("2026-06-28(09:00-11:00)"),
        )
        assertEquals(
            LocalDateTime.of(2026, 6, 8, 8, 30),
            ScheduleResolver.parseExamStartStrict("2026-6-8 8:30-10:30"),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 14, 30),
            ScheduleResolver.parseExamStartStrict("2026-12-20 14:30~16:30"),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 14, 30),
            ScheduleResolver.parseExamStartStrict("2026-12-20 14:30—16:30"),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 9, 0),
            ScheduleResolver.parseExamStartStrict("2026-12-20 09:00"),
        )
    }

    @Test
    fun parseExamStartStrict_validChineseDateAndRanges() {
        assertEquals(
            LocalDateTime.of(2026, 6, 28, 9, 0),
            ScheduleResolver.parseExamStartStrict("2026年06月28日 09:00-11:00"),
        )
        assertEquals(
            LocalDateTime.of(2026, 6, 8, 14, 0),
            ScheduleResolver.parseExamStartStrict("2026年6月8日(14:00~16:00)"),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 19, 0),
            ScheduleResolver.parseExamStartStrict("2026年12月20日 19:00—21:00"),
        )
        assertEquals(
            LocalDateTime.of(2026, 1, 5, 8, 0),
            ScheduleResolver.parseExamStartStrict("2026年1月5日 8:00"),
        )
    }

    @Test
    fun parseExamStartStrict_dateOnlyAndBlank_returnsNull() {
        assertNull(ScheduleResolver.parseExamStartStrict(""))
        assertNull(ScheduleResolver.parseExamStartStrict("   "))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026年06月28日"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 第18周"))
    }

    @Test
    fun parseExamStartStrict_invalidTimesAndMalformedRanges_returnsNull() {
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 25:00-26:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 24:00-24:30"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:60-11:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:00-25:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 11:00-09:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:00-09:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 -09:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:00-"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:00:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-02-30 09:00-11:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026-06-28 09:00 11:00"))
        assertNull(ScheduleResolver.parseExamStartStrict("2026/06/28 09:00-11:00"))
    }
}
