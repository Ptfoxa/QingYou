package com.qingyou.swpu.domain.reminder

import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.SectionTime
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.kDefaultSectionTimes
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import com.qingyou.swpu.domain.schedule.SectionSlot
import java.time.Duration
import java.time.LocalDateTime

/**
 * 实时课况纯 Kotlin 规划器（无 Android 依赖、无 I/O）。
 *
 * 规则：
 * - 将时间间隔 <= 20 分钟的相邻/重叠节次归入同一连续课段（session）；
 * - 每个连续课段仅在首节前触发一次课前倒计时（5/10/15/20/30 分钟，默认 15 分钟），
 *   相邻节次之间不重复课前提醒；
 * - 上课中逐节倒计时至本节结束，短课间（<= 20 分钟）倒计时至下节开始并展示下节教室；
 * - 超过 20 分钟的长间隔保持静默，直到下一课段课前提醒开始；
 * - 关闭的阶段自动跳过，静音当前课段后直到下一未静音课段再恢复；
 * - 重叠课程按稳定排序规则确定主展示项，且完全按当前时刻即时重算、不补发过去阶段。
 */
object CourseReminderPlanner {

    private const val MAX_TERM_WEEKS = 53

    private val SHORT_BREAK_MAX_DURATION: Duration =
        Duration.ofMinutes(CourseReminderPrefs.SHORT_BREAK_MAX_MINUTES)

    private val SLOT_COMPARATOR: Comparator<SectionSlot> = compareBy(
        { it.start },
        { it.end },
        { it.section },
        { it.classIndex },
        { it.course.name },
        { it.course.location },
        { it.course.customId ?: "" },
    )

    private data class SessionCluster(
        val start: LocalDateTime,
        val end: LocalDateTime,
        val slots: List<SectionSlot>,
    ) {
        val sessionKey: String get() = start.toString()
    }

    private data class TimelineSegment(
        val state: CourseReminderState,
        val endAt: LocalDateTime,
    )

    /** 基于单日（或有序）节次槽计算 [now]（Asia/Shanghai 本地时间）的实时课况规划。 */
    fun plan(
        now: LocalDateTime,
        slots: List<SectionSlot>,
        prefs: CourseReminderPrefs,
        mutedSessionKey: String? = null,
    ): CourseReminderPlan {
        if (!prefs.enabled || !prefs.hasAnyPhaseEnabled) {
            return CourseReminderPlan(active = null, nextTriggerAt = null)
        }
        val ordered = slots
            .filter { it.end.isAfter(it.start) }
            .sortedWith(SLOT_COMPARATOR)
        if (ordered.isEmpty()) {
            return CourseReminderPlan(active = null, nextTriggerAt = null)
        }

        val clusters = buildClusters(ordered)
        val segments = buildSegments(ordered, clusters, prefs, mutedSessionKey)

        val active = segments.firstOrNull { !now.isBefore(it.state.startAt) && now.isBefore(it.endAt) }
        if (active != null) {
            return CourseReminderPlan(
                active = active.state,
                nextTriggerAt = active.endAt,
            )
        }
        val upcoming = segments.firstOrNull { it.state.startAt.isAfter(now) }
        return CourseReminderPlan(
            active = null,
            nextTriggerAt = upcoming?.state?.startAt,
        )
    }

    /**
     * 基于当前学期课表与有效教学日历规划今日状态，并在今日无后续提醒时向学期末前瞻至下一个有课日。
     * 缺失或无效 [weekDates] 时不推断开学日期，直接返回空规划。
     */
    fun planAcrossTerm(
        courses: List<Course>,
        weekDates: WeekDates?,
        now: LocalDateTime,
        prefs: CourseReminderPrefs,
        skippedKeys: Set<String> = emptySet(),
        holidayAdjust: Boolean = false,
        mutedSessionKey: String? = null,
        sectionTimes: List<SectionTime> = kDefaultSectionTimes,
    ): CourseReminderPlan {
        if (!prefs.enabled || !prefs.hasAnyPhaseEnabled || weekDates == null || weekDates.weekCount <= 0 || courses.isEmpty()) {
            return CourseReminderPlan(active = null, nextTriggerAt = null)
        }
        val cappedWeekCount = weekDates.weekCount.coerceIn(1, MAX_TERM_WEEKS)
        val boundedDates = if (cappedWeekCount == weekDates.weekCount) {
            weekDates
        } else {
            weekDates.copy(weekCount = cappedWeekCount)
        }

        val today = now.toLocalDate()
        val todaySnapshot = ScheduleResolver.resolveDaySchedule(
            courses = courses,
            dates = boundedDates,
            now = now,
            skippedKeys = skippedKeys,
            holidayAdjust = holidayAdjust,
            sectionTimes = sectionTimes,
        )
        val todayPlan = plan(
            now = now,
            slots = todaySnapshot.slots,
            prefs = prefs,
            mutedSessionKey = mutedSessionKey,
        )
        if (todayPlan.active != null || todayPlan.nextTriggerAt != null) {
            return todayPlan
        }

        val termEnd = boundedDates.week1Monday.plusDays(cappedWeekCount * 7L - 1L)
        val tomorrow = today.plusDays(1)
        var candidate = if (tomorrow.isBefore(boundedDates.week1Monday)) boundedDates.week1Monday else tomorrow
        while (!candidate.isAfter(termEnd)) {
            val daySnapshot = ScheduleResolver.resolveDaySchedule(
                courses = courses,
                dates = boundedDates,
                now = candidate.atStartOfDay(),
                skippedKeys = skippedKeys,
                holidayAdjust = holidayAdjust,
                sectionTimes = sectionTimes,
            )
            if (daySnapshot.slots.isNotEmpty()) {
                val dayPlan = plan(
                    now = now,
                    slots = daySnapshot.slots,
                    prefs = prefs,
                    mutedSessionKey = mutedSessionKey,
                )
                if (dayPlan.active != null || dayPlan.nextTriggerAt != null) {
                    return dayPlan
                }
            }
            candidate = candidate.plusDays(1)
        }

        return CourseReminderPlan(active = null, nextTriggerAt = null)
    }

    private fun buildClusters(ordered: List<SectionSlot>): List<SessionCluster> {
        val result = ArrayList<SessionCluster>()
        var clusterStart = ordered.first().start
        var clusterEnd = ordered.first().end
        var clusterSlots = mutableListOf(ordered.first())

        for (i in 1 until ordered.size) {
            val slot = ordered[i]
            val gap = Duration.between(clusterEnd, slot.start)
            val contiguous = !slot.start.isAfter(clusterEnd) || gap <= SHORT_BREAK_MAX_DURATION
            if (contiguous) {
                clusterSlots.add(slot)
                if (slot.end.isAfter(clusterEnd)) {
                    clusterEnd = slot.end
                }
            } else {
                result.add(SessionCluster(clusterStart, clusterEnd, clusterSlots))
                clusterStart = slot.start
                clusterEnd = slot.end
                clusterSlots = mutableListOf(slot)
            }
        }
        result.add(SessionCluster(clusterStart, clusterEnd, clusterSlots))
        return result
    }

    private fun buildSegments(
        ordered: List<SectionSlot>,
        clusters: List<SessionCluster>,
        prefs: CourseReminderPrefs,
        mutedSessionKey: String?,
    ): List<TimelineSegment> {
        val segments = ArrayList<TimelineSegment>()
        val leadMinutes = prefs.normalizedLeadMinutes.toLong()
        var prevClusterEnd: LocalDateTime? = null

        for (cluster in clusters) {
            val sessionKey = cluster.sessionKey
            if (mutedSessionKey != null && sessionKey == mutedSessionKey) {
                prevClusterEnd = cluster.end
                continue
            }

            if (prefs.notifyPreClass) {
                val rawPreStart = cluster.start.minusMinutes(leadMinutes)
                val preStart = if (prevClusterEnd != null && rawPreStart.isBefore(prevClusterEnd)) {
                    prevClusterEnd
                } else {
                    rawPreStart
                }
                if (cluster.start.isAfter(preStart)) {
                    val startOverlaps = cluster.slots.filter { it.start == cluster.start }
                    val firstSlot = startOverlaps.first()
                    segments.add(
                        TimelineSegment(
                            state = CourseReminderState(
                                phase = CourseReminderPhase.PRE_CLASS,
                                sessionKey = sessionKey,
                                primarySlot = firstSlot,
                                nextSlot = firstSlot,
                                startAt = preStart,
                                deadline = cluster.start,
                                overlappingSlots = startOverlaps,
                            ),
                            endAt = cluster.start,
                        ),
                    )
                }
            }

            val boundaries = sortedSetOf<LocalDateTime>()
            for (slot in cluster.slots) {
                boundaries.add(slot.start)
                boundaries.add(slot.end)
            }
            val points = boundaries.toList()
            for (i in 0 until points.size - 1) {
                val segStart = points[i]
                val segEnd = points[i + 1]
                if (!segEnd.isAfter(segStart)) continue

                val activeSlots = cluster.slots.filter { !segStart.isBefore(it.start) && segStart.isBefore(it.end) }
                if (activeSlots.isNotEmpty()) {
                    if (prefs.notifyInClass) {
                        val primary = activeSlots.first()
                        val nextSlot = findNextSlotAfter(primary, ordered)
                        val state = CourseReminderState(
                            phase = CourseReminderPhase.IN_CLASS,
                            sessionKey = sessionKey,
                            primarySlot = primary,
                            nextSlot = nextSlot,
                            startAt = segStart,
                            deadline = primary.end,
                            overlappingSlots = activeSlots,
                        )
                        val prev = segments.lastOrNull()
                        if (prev != null &&
                            prev.endAt == segStart &&
                            prev.state.phase == CourseReminderPhase.IN_CLASS &&
                            prev.state.sessionKey == sessionKey &&
                            prev.state.primarySlot == primary &&
                            prev.state.deadline == primary.end &&
                            prev.state.nextSlot == nextSlot &&
                            prev.state.overlappingSlots == activeSlots
                        ) {
                            segments[segments.lastIndex] = prev.copy(endAt = segEnd)
                        } else {
                            segments.add(TimelineSegment(state = state, endAt = segEnd))
                        }
                    }
                } else if (prefs.notifyBreak) {
                    val nextOverlaps = cluster.slots.filter { it.start == segEnd }
                    if (nextOverlaps.isNotEmpty()) {
                        val nextPrimary = nextOverlaps.first()
                        segments.add(
                            TimelineSegment(
                                state = CourseReminderState(
                                    phase = CourseReminderPhase.SHORT_BREAK,
                                    sessionKey = sessionKey,
                                    primarySlot = nextPrimary,
                                    nextSlot = nextPrimary,
                                    startAt = segStart,
                                    deadline = segEnd,
                                    overlappingSlots = nextOverlaps,
                                ),
                                endAt = segEnd,
                            ),
                        )
                    }
                }
            }

            prevClusterEnd = cluster.end
        }
        return segments
    }

    private fun findNextSlotAfter(primary: SectionSlot, ordered: List<SectionSlot>): SectionSlot? =
        ordered.firstOrNull { it != primary && !it.start.isBefore(primary.end) }
            ?: ordered.firstOrNull { it != primary && it.end.isAfter(primary.end) }
}
