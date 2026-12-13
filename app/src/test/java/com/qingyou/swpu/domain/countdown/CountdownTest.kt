package com.qingyou.swpu.domain.countdown

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.ExamRecord
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.parseWeeks
import com.qingyou.swpu.data.model.skipKey
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownTest {

    private val fall2026 = WeekDates(
        week1Monday = LocalDate.of(2026, 8, 31),
        weekCount = 20,
        xnm = "2026",
        xqm = "3",
    )

    private fun exam(
        name: String,
        kssj: String,
        examName: String = "期末考试",
    ): ExamRecord = ExamRecord(
        kcmc = name,
        ksmc = examName,
        kssj = kssj,
        kkxy = "计科院",
        xqmc = "成都校区",
        jxlmc = "明理楼",
        cdlbmc = "教室",
        cdmc = "A101",
        zwh = "12",
    )

    private fun course(
        name: String,
        dayOfWeek: Int,
        sections: List<Int>,
        weeksText: String,
        customId: String? = null,
    ): Course = Course(
        name = name,
        teacher = "王老师",
        location = "明理楼B201",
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

    @Test
    fun dateBoundaries_todayFuturePastAndCrossYear() {
        val today = LocalDate.of(2026, 12, 13)
        assertEquals(0L, CountdownResolver.daysRemaining(today, today))
        assertEquals("就是今天", CountdownResolver.formatCountdownBadge(0L))

        assertEquals(1L, CountdownResolver.daysRemaining(LocalDate.of(2026, 12, 14), today))
        assertEquals("还有 1 天", CountdownResolver.formatCountdownBadge(1L))

        assertEquals(-1L, CountdownResolver.daysRemaining(LocalDate.of(2026, 12, 12), today))
        assertEquals("已过去 1 天", CountdownResolver.formatCountdownBadge(-1L))

        assertEquals(
            1L,
            CountdownResolver.daysRemaining(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31)),
        )
        assertEquals(
            2L,
            CountdownResolver.daysRemaining(LocalDate.of(2028, 3, 1), LocalDate.of(2028, 2, 28)),
        )
    }

    @Test
    fun millisUntilNextSchoolMidnight_usesAsiaShanghai() {
        val nearMidnight = ZonedDateTime.of(2026, 12, 13, 23, 59, 30, 0, ScheduleResolver.schoolZone)
        assertEquals(30_000L, CountdownResolver.millisUntilNextSchoolMidnight(nearMidnight))

        val utcEquivalent = ZonedDateTime.of(2026, 12, 13, 15, 59, 30, 0, ZoneId.of("UTC"))
        assertEquals(30_000L, CountdownResolver.millisUntilNextSchoolMidnight(utcEquivalent))
    }

    @Test
    fun sorting_todayFirstFutureAscendingPastDescendingAndNoDuplicates() {
        val today = LocalDate.of(2026, 12, 13)
        val events = listOf(
            CustomCountdownEvent("f20", "放寒假", LocalDate.of(2027, 1, 2)),
            CustomCountdownEvent("p1", "昨天交作业", LocalDate.of(2026, 12, 12)),
            CustomCountdownEvent("t0", "今天答辩", LocalDate.of(2026, 12, 13)),
            CustomCountdownEvent("p5", "上周体检", LocalDate.of(2026, 12, 8)),
            CustomCountdownEvent("f3", "三天后汇报", LocalDate.of(2026, 12, 16)),
        )

        val board = CountdownResolver.buildBoard(events, emptyList(), today)

        assertNotNull(board.featured)
        assertEquals("custom:t0", board.featured!!.id)
        assertTrue(board.featured!!.isToday)

        assertEquals(listOf("custom:f3", "custom:f20"), board.upcoming.map { it.id })
        assertEquals(listOf("custom:p1", "custom:p5"), board.past.map { it.id })

        val allIds = listOfNotNull(board.featured).map { it.id } +
            board.upcoming.map { it.id } +
            board.past.map { it.id }
        assertEquals(allIds.size, allIds.toSet().size)
    }

    @Test
    fun pin_singlePinToggleUpsertNormalizeAndFeaturedPriority() {
        val today = LocalDate.of(2026, 12, 13)
        val initial = listOf(
            CustomCountdownEvent("a", "近期事件", LocalDate.of(2026, 12, 15), pinned = false),
            CustomCountdownEvent("b", "远期目标", LocalDate.of(2027, 1, 10), pinned = false),
        )

        val pinnedB = CountdownResolver.togglePin(initial, "b")
        assertFalse(pinnedB.first { it.id == "a" }.pinned)
        assertTrue(pinnedB.first { it.id == "b" }.pinned)

        val board = CountdownResolver.buildBoard(pinnedB, emptyList(), today)
        assertEquals("custom:b", board.featured!!.id)
        assertEquals(listOf("custom:a"), board.upcoming.map { it.id })

        val pinnedA = CountdownResolver.togglePin(pinnedB, "a")
        assertTrue(pinnedA.first { it.id == "a" }.pinned)
        assertFalse(pinnedA.first { it.id == "b" }.pinned)

        val unpinnedAll = CountdownResolver.togglePin(pinnedA, "a")
        assertTrue(unpinnedAll.none { it.pinned })

        val normalized = CountdownResolver.normalizeCustomEvents(
            listOf(
                CustomCountdownEvent("x", "第一置顶", LocalDate.of(2026, 12, 20), pinned = true),
                CustomCountdownEvent("y", "重复置顶", LocalDate.of(2026, 12, 21), pinned = true),
                CustomCountdownEvent("x", "重复ID", LocalDate.of(2026, 12, 22), pinned = false),
                CustomCountdownEvent("z", "   ", LocalDate.of(2026, 12, 23), pinned = false),
            ),
        )
        assertEquals(listOf("x", "y"), normalized.map { it.id })
        assertTrue(normalized[0].pinned)
        assertFalse(normalized[1].pinned)
    }

    @Test
    fun pin_pastPinnedEventStaysInPastAndDoesNotStealFeatured() {
        val today = LocalDate.of(2026, 12, 13)
        val events = listOf(
            CustomCountdownEvent("old", "已结束置顶", LocalDate.of(2026, 12, 10), pinned = true),
            CustomCountdownEvent("next", "未来日程", LocalDate.of(2026, 12, 18), pinned = false),
        )

        val board = CountdownResolver.buildBoard(events, emptyList(), today)
        assertEquals("custom:next", board.featured!!.id)
        assertTrue(board.upcoming.isEmpty())
        assertEquals(listOf("custom:old"), board.past.map { it.id })
    }

    @Test
    fun autoExams_nextAndLastDistinctDatesAndExcludePastTimed() {
        val now = LocalDateTime.of(2026, 12, 13, 14, 0)
        val exams = listOf(
            exam("已过早场", "2026-12-13(09:00-11:00)"),
            exam("今天下午场", "2026-12-13(15:00-17:00)"),
            exam("中间场", "2026-12-20(09:00-11:00)"),
            exam("压轴纯日期", "2026年12月28日"),
            exam("非法时间", "待定"),
        )

        val items = CountdownResolver.resolveAutoExamEvents(exams, now)
        assertEquals(2, items.size)
        assertEquals(AutoCountdownKind.NEXT_EXAM, items[0].autoKind)
        assertEquals(LocalDate.of(2026, 12, 13), items[0].date)
        assertEquals(0L, items[0].daysRemaining)
        assertTrue(items[0].subtitle.contains("今天下午场"))

        assertEquals(AutoCountdownKind.LAST_EXAM, items[1].autoKind)
        assertEquals(LocalDate.of(2026, 12, 28), items[1].date)
        assertEquals(15L, items[1].daysRemaining)
        assertTrue(items[1].subtitle.contains("压轴纯日期"))
    }

    @Test
    fun autoExams_singleExamOrSameDayDeduplicatedAndDateOnlyAllowedLateToday() {
        val lateToday = LocalDateTime.of(2026, 12, 13, 23, 59, 30)
        val singleDateOnly = listOf(
            exam("昨天纯日期", "2026-12-12"),
            exam("今天纯日期", "2026-12-13"),
        )
        val singleResult = CountdownResolver.resolveAutoExamEvents(singleDateOnly, lateToday)
        assertEquals(1, singleResult.size)
        assertEquals(AutoCountdownKind.NEXT_EXAM, singleResult[0].autoKind)
        assertEquals(LocalDate.of(2026, 12, 13), singleResult[0].date)

        val sameDayExams = listOf(
            exam("英语", "2026-12-20(09:00-11:00)"),
            exam("线代", "2026-12-20(14:30-16:30)"),
        )
        val sameDayResult = CountdownResolver.resolveAutoExamEvents(
            sameDayExams,
            LocalDateTime.of(2026, 12, 13, 10, 0),
        )
        assertEquals(1, sameDayResult.size)
        assertEquals(LocalDate.of(2026, 12, 20), sameDayResult[0].date)
    }

    @Test
    fun autoLastCourse_respectsMergedCustomSkippedAndHolidayAdjust() {
        val today = LocalDate.of(2026, 9, 10)
        val officialWed = course("高等数学", dayOfWeek = 3, sections = listOf(1, 2), weeksText = "1-6周")
        val customThu = course(
            "实验课",
            dayOfWeek = 4,
            sections = listOf(7, 8),
            weeksText = "7周",
            customId = "custom-lab",
        )

        // 1. 合并自定义课后，最后一节课推进到第 7 周周四（2026-10-15）
        val mergedItem = CountdownResolver.resolveLastScheduledCourseEvent(
            courses = listOf(officialWed, customThu),
            weekDates = fall2026,
            today = today,
        )
        assertNotNull(mergedItem)
        assertEquals(AutoCountdownKind.LAST_COURSE, mergedItem!!.autoKind)
        assertEquals(LocalDate.of(2026, 10, 15), mergedItem.date)

        // 2. 跳过 2026-10-15 当天实验课后，回退到第 6 周周三（2026-10-07）
        val skippedKey = customThu.skipKey(LocalDate.of(2026, 10, 15))
        val afterSkip = CountdownResolver.resolveLastScheduledCourseEvent(
            courses = listOf(officialWed, customThu),
            weekDates = fall2026,
            today = today,
            skippedKeys = setOf(skippedKey),
            holidayAdjust = false,
        )
        assertEquals(LocalDate.of(2026, 10, 7), afterSkip!!.date)

        // 3. 开启节假日调休：2026-10-07 为国庆放假，2026-10-10（周六）补 10-07 课程
        val withHolidayMakeup = CountdownResolver.resolveLastScheduledCourseEvent(
            courses = listOf(officialWed),
            weekDates = fall2026,
            today = today,
            holidayAdjust = true,
        )
        assertEquals(LocalDate.of(2026, 10, 10), withHolidayMakeup!!.date)

        // 4. 开启节假日调休且无补班的放假日：2026-10-01（第 5 周周四）停课，回退到第 4 周周四（2026-09-24）
        val officialThu = course("大学物理", dayOfWeek = 4, sections = listOf(3, 4), weeksText = "1-5周")
        val withHolidayOff = CountdownResolver.resolveLastScheduledCourseEvent(
            courses = listOf(officialThu),
            weekDates = fall2026,
            today = today,
            holidayAdjust = true,
        )
        assertEquals(LocalDate.of(2026, 9, 24), withHolidayOff!!.date)
    }

    @Test
    fun autoLastCourse_invalidWeekDatesOrEmptyReturnsNullWithoutBlockingCustom() {
        val today = LocalDate.of(2026, 12, 13)
        val sampleCourse = course("高数", dayOfWeek = 1, sections = listOf(1, 2), weeksText = "1-16周")

        assertNull(CountdownResolver.resolveLastScheduledCourseEvent(listOf(sampleCourse), null, today))
        assertNull(
            CountdownResolver.resolveLastScheduledCourseEvent(
                listOf(sampleCourse),
                fall2026.copy(weekCount = 0),
                today,
            ),
        )
        assertNull(CountdownResolver.resolveLastScheduledCourseEvent(emptyList(), fall2026, today))

        val board = CountdownResolver.buildBoard(
            customEvents = listOf(CustomCountdownEvent("c1", "纪念日", LocalDate.of(2026, 12, 25))),
            autoEvents = emptyList(),
            today = today,
        )
        assertEquals("custom:c1", board.featured!!.id)
    }

    @Test
    fun selection_autoAndCustomSwitchingWithoutContradictoryPins() {
        val now = LocalDateTime.of(2026, 12, 13, 10, 0)
        val today = now.toLocalDate()
        val exams = listOf(
            exam("高等数学", "2026-12-18(09:00-11:00)"),
            exam("大学物理", "2026-12-28(14:30-16:30)"),
        )
        val autoExams = CountdownResolver.resolveAutoExamEvents(exams, now)
        val lastExam = autoExams.first { it.autoKind == AutoCountdownKind.LAST_EXAM }
        assertTrue(autoExams[0].title.contains("高等数学"))
        assertTrue(lastExam.title.contains("大学物理"))

        val customEvents = listOf(
            CustomCountdownEvent("c1", "四六级", LocalDate.of(2026, 12, 15), pinned = true),
            CustomCountdownEvent("c2", "放假回家", LocalDate.of(2027, 1, 5), pinned = false),
        )

        // 切换到自动考试后，自定义置顶标记被同步清除，避免两个互相矛盾的置顶状态
        val selectedAuto = CountdownResolver.selectForToolbox(customEvents, lastExam.id)
        assertEquals(lastExam.id, selectedAuto.selectedId)
        assertTrue(selectedAuto.events.none { it.pinned })

        val autoBoard = CountdownResolver.buildBoard(
            customEvents = selectedAuto.events,
            autoEvents = autoExams,
            today = today,
            selectedId = selectedAuto.selectedId,
        )
        assertTrue(autoBoard.isExplicitSelection)
        assertEquals(lastExam.id, autoBoard.featured!!.id)
        assertTrue(autoBoard.featured!!.selectedForToolbox)
        assertTrue(autoBoard.upcoming.none { it.pinned || it.selectedForToolbox })

        // 再切换回自定义事件
        val selectedCustom = CountdownResolver.selectForToolbox(selectedAuto.events, "custom:c2")
        assertEquals("custom:c2", selectedCustom.selectedId)
        assertTrue(selectedCustom.events.first { it.id == "c2" }.pinned)
        assertFalse(selectedCustom.events.first { it.id == "c1" }.pinned)

        val customBoard = CountdownResolver.buildBoard(
            customEvents = selectedCustom.events,
            autoEvents = autoExams,
            today = today,
            selectedId = selectedCustom.selectedId,
        )
        assertTrue(customBoard.isExplicitSelection)
        assertEquals("custom:c2", customBoard.featured!!.id)
        assertEquals(
            customBoard.upcoming.size + customBoard.past.size + 1,
            (listOf(customBoard.featured!!.id) + customBoard.upcoming.map { it.id } + customBoard.past.map { it.id }).toSet().size,
        )
    }

    @Test
    fun fallback_missingDeletedOrExpiredPrefersNextExamThenNearestThenEmpty() {
        val now = LocalDateTime.of(2026, 12, 13, 10, 0)
        val today = now.toLocalDate()
        val exams = listOf(
            exam("线性代数", "2026-12-20(09:00-11:00)"),
            exam("离散数学", "2026-12-29(09:00-11:00)"),
        )
        val autoExams = CountdownResolver.resolveAutoExamEvents(exams, now)
        val nextExam = autoExams.first { it.autoKind == AutoCountdownKind.NEXT_EXAM }
        val customSoon = CustomCountdownEvent("soon", "实验答辩", LocalDate.of(2026, 12, 15))
        val customPast = CustomCountdownEvent("past", "昨日提交", LocalDate.of(2026, 12, 12))

        // 选中项缺失 -> 回退到下一场考试（优先于更近的自定义项）
        val missingBoard = CountdownResolver.buildBoard(
            customEvents = listOf(customSoon, customPast),
            autoEvents = autoExams,
            today = today,
            selectedId = "custom:nonexistent",
        )
        assertFalse(missingBoard.isExplicitSelection)
        assertEquals(nextExam.id, missingBoard.featured!!.id)
        assertFalse(missingBoard.featured!!.selectedForToolbox)

        // 选中项已过期 -> 同样回退到下一场考试
        val expiredBoard = CountdownResolver.buildBoard(
            customEvents = listOf(customSoon, customPast),
            autoEvents = autoExams,
            today = today,
            selectedId = "custom:past",
        )
        assertFalse(expiredBoard.isExplicitSelection)
        assertEquals(nextExam.id, expiredBoard.featured!!.id)

        // 无考试缓存时回退到最近未过期自定义项
        val nearestBoard = CountdownResolver.buildBoard(
            customEvents = listOf(
                customPast,
                CustomCountdownEvent("far", "寒假", LocalDate.of(2027, 1, 10)),
                customSoon,
            ),
            autoEvents = emptyList(),
            today = today,
            selectedId = "custom:past",
        )
        assertFalse(nearestBoard.isExplicitSelection)
        assertEquals("custom:soon", nearestBoard.featured!!.id)

        // 全部已过期 -> featured 为 null（展示空态）
        val emptyActiveBoard = CountdownResolver.buildBoard(
            customEvents = listOf(customPast),
            autoEvents = emptyList(),
            today = today,
            selectedId = "custom:past",
        )
        assertNull(emptyActiveBoard.featured)
        assertEquals(listOf("custom:past"), emptyActiveBoard.past.map { it.id })
    }

    @Test
    fun autoExamIdentity_persistsAcrossRoleChangeAndExpiresWhenExamPasses() {
        val exams = listOf(
            exam("高等数学", "2026-12-15(09:00-11:00)"),
            exam("大学物理", "2026-12-28(14:30-16:30)"),
        )
        val day1 = LocalDateTime.of(2026, 12, 13, 10, 0)
        val day1Auto = CountdownResolver.resolveAutoExamEvents(exams, day1)
        val day1Next = day1Auto.first { it.autoKind == AutoCountdownKind.NEXT_EXAM }
        val day1Last = day1Auto.first { it.autoKind == AutoCountdownKind.LAST_EXAM }

        assertFalse(day1Next.id == "auto:next_exam")
        assertFalse(day1Last.id == "auto:last_exam")
        assertTrue(day1Last.id.contains("2026-12-28"))
        assertTrue(day1Last.id.contains("大学物理"))

        // 第一场考完后，原「最后一场考试（大学物理）」变为「下一场考试」，仍保持同一身份与显式选中
        val day2 = LocalDateTime.of(2026, 12, 16, 10, 0)
        val day2Auto = CountdownResolver.resolveAutoExamEvents(exams, day2)
        assertEquals(1, day2Auto.size)
        assertEquals(AutoCountdownKind.NEXT_EXAM, day2Auto[0].autoKind)
        assertEquals(day1Last.id, day2Auto[0].id)

        val customMid = CustomCountdownEvent("mid", "课程设计", LocalDate.of(2026, 12, 20))
        val persistedBoard = CountdownResolver.buildBoard(
            customEvents = listOf(customMid),
            autoEvents = day2Auto,
            today = day2.toLocalDate(),
            selectedId = day1Last.id,
        )
        assertTrue(persistedBoard.isExplicitSelection)
        assertEquals(day1Last.id, persistedBoard.featured!!.id)
        assertEquals(LocalDate.of(2026, 12, 28), persistedBoard.featured!!.date)

        // 若此前选中的是已考完的「高等数学」，不会误匹配成新「下一场考试」的显式选中，而是走回退逻辑
        val expiredExamBoard = CountdownResolver.buildBoard(
            customEvents = listOf(customMid),
            autoEvents = day2Auto,
            today = day2.toLocalDate(),
            selectedId = day1Next.id,
        )
        assertFalse(expiredExamBoard.isExplicitSelection)
        assertEquals(day2Auto[0].id, expiredExamBoard.featured!!.id)
    }

    @Test
    fun editingAndSavingCustomEvent_selectsByStableIdAndDeletesCleanly() {
        val today = LocalDate.of(2026, 12, 13)
        val first = CustomCountdownEvent("ev-1", "英语四级", LocalDate.of(2026, 12, 19))
        val savedFirst = CountdownResolver.saveAndSelectCustomEvent(emptyList(), first)
        assertEquals("custom:ev-1", savedFirst.selectedId)

        val second = CustomCountdownEvent("ev-2", "项目答辩", LocalDate.of(2026, 12, 25))
        val savedSecond = CountdownResolver.saveAndSelectCustomEvent(savedFirst.events, second)
        assertEquals("custom:ev-2", savedSecond.selectedId)
        assertFalse(savedSecond.events.first { it.id == "ev-1" }.pinned)
        assertTrue(savedSecond.events.first { it.id == "ev-2" }.pinned)

        // 编辑第一个事件，稳定 ID 保持不变且自动切换为选中项
        val editedFirst = first.copy(
            title = "英语四级（更新）",
            date = LocalDate.of(2026, 12, 22),
            color = CountdownColorPreset.ROSE,
            icon = CountdownIconPreset.STAR,
        )
        val afterEdit = CountdownResolver.saveAndSelectCustomEvent(savedSecond.events, editedFirst)
        assertEquals("custom:ev-1", afterEdit.selectedId)
        assertEquals(2, afterEdit.events.size)

        val editedBoard = CountdownResolver.buildBoard(
            customEvents = afterEdit.events,
            autoEvents = emptyList(),
            today = today,
            selectedId = afterEdit.selectedId,
        )
        assertEquals("custom:ev-1", editedBoard.featured!!.id)
        assertEquals("英语四级（更新）", editedBoard.featured!!.title)
        assertEquals(CountdownColorPreset.ROSE, editedBoard.featured!!.color)
        assertTrue(editedBoard.isExplicitSelection)

        // 删除未选中项保留当前选中
        val afterDeleteOther = CountdownResolver.deleteCustomEventWithSelection(
            events = afterEdit.events,
            id = "ev-2",
            currentSelectedId = afterEdit.selectedId,
        )
        assertEquals("custom:ev-1", afterDeleteOther.selectedId)

        // 删除当前选中项清空选中
        val afterDeleteSelected = CountdownResolver.deleteCustomEventWithSelection(
            events = afterDeleteOther.events,
            id = "ev-1",
            currentSelectedId = afterDeleteOther.selectedId,
        )
        assertNull(afterDeleteSelected.selectedId)
        assertTrue(afterDeleteSelected.events.isEmpty())

        // Alpha2 旧文件迁移兼容：无显式 selectedId 时继承旧 pinned
        val migrated = CountdownResolver.normalizeSelectionState(
            events = listOf(
                CustomCountdownEvent("legacy", "旧置顶", LocalDate.of(2026, 12, 30), pinned = true),
            ),
            selectedId = null,
            hasExplicitSelection = false,
        )
        assertEquals("custom:legacy", migrated.selectedId)
        assertTrue(migrated.events.first().pinned)
    }
}
