package com.qingyou.swpu.ui.schedule

import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.usableFor
import com.qingyou.swpu.domain.schedule.ScheduleResolver
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * 顶栏「回本周」导航状态。
 *
 * @property targetWeek 当前有效教学周（1..weekCount）；非当前学期、缺少匹配开学日或处于学期外时为 null。
 * @property visible 是否应展示「回本周」入口（存在有效 [targetWeek] 且当前页不等于目标周，含 0=全部课程）。
 */
data class BackToCurrentWeekState(
    val targetWeek: Int?,
    val visible: Boolean,
)

/**
 * 解析当前视图对应的「本周」目标周次（1..weekCount）：
 * 仅当已选学期与 [today] 所属学期一致、[weekDates] 通过 [usableFor] 校验且 [today] 落在
 * 教学周范围内时返回周次；任何缺失、跨学期或假期/学期外日期均返回 null，不兜底为第 1 周。
 */
fun resolveCurrentWeekTarget(
    selectedSemester: Semester?,
    weekDates: WeekDates?,
    today: LocalDate,
): Int? {
    val selected = selectedSemester ?: return null
    val currentSemester = Semester.currentForDate(today)
    if (selected.xnm != currentSemester.xnm || selected.xqm != currentSemester.xqm) return null
    val validDates = weekDates.usableFor(selected, currentSemester) ?: return null
    return ScheduleResolver.weekOn(validDates, today)?.takeIf { it in 1..validDates.weekCount }
}

/** 当前页（0=全部课程，1..N=第 N 周）是否应展示「回本周」入口。 */
fun shouldShowBackToCurrentWeek(
    currentPage: Int,
    targetWeek: Int?,
): Boolean = targetWeek != null && currentPage != targetWeek

/** 汇总计算「回本周」目标周与可见性。 */
fun computeBackToCurrentWeekState(
    selectedSemester: Semester?,
    weekDates: WeekDates?,
    currentPage: Int,
    today: LocalDate,
): BackToCurrentWeekState {
    val target = resolveCurrentWeekTarget(selectedSemester, weekDates, today)
    return BackToCurrentWeekState(
        targetWeek = target,
        visible = shouldShowBackToCurrentWeek(currentPage, target),
    )
}

/** 学校所在时区（Asia/Shanghai）的当前自然日。 */
fun currentSchoolDate(
    now: Instant = Instant.now(),
): LocalDate = now.atZone(ScheduleResolver.schoolZone).toLocalDate()

/** 距离学校所在时区（Asia/Shanghai）下一个 00:00 的毫秒数（至少 1ms）。 */
fun millisUntilNextSchoolMidnight(
    now: Instant = Instant.now(),
): Long {
    val zone = ScheduleResolver.schoolZone
    val zonedNow = now.atZone(zone)
    val nextMidnight = zonedNow.toLocalDate().plusDays(1).atStartOfDay(zone)
    return Duration.between(zonedNow, nextMidnight).toMillis().coerceAtLeast(1L)
}
