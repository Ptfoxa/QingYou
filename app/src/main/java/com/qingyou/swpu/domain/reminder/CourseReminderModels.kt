package com.qingyou.swpu.domain.reminder

import com.qingyou.swpu.domain.schedule.SectionSlot
import java.time.LocalDateTime

/** 实时课况所处的提醒阶段。 */
enum class CourseReminderPhase {
    PRE_CLASS,
    IN_CLASS,
    SHORT_BREAK,
}

/** 实时课况本地偏好（纯值对象，无 Android 依赖）。 */
data class CourseReminderPrefs(
    val enabled: Boolean = false,
    val leadMinutes: Int = DEFAULT_LEAD_MINUTES,
    val notifyPreClass: Boolean = true,
    val notifyInClass: Boolean = true,
    val notifyBreak: Boolean = true,
    val redactOnLockScreen: Boolean = true,
    val preferPromotedLiveUpdate: Boolean = false,
    val useExactAlarm: Boolean = false,
) {
    /** 将课前提前量规整到允许范围 10..60 分钟（旧版 5 分钟迁移为 10 分钟，其余非法值回落默认 15 分钟）。 */
    val normalizedLeadMinutes: Int
        get() = normalizeLeadMinutes(leadMinutes)

    /** 是否至少开启了一个提醒阶段。 */
    val hasAnyPhaseEnabled: Boolean
        get() = notifyPreClass || notifyInClass || notifyBreak

    companion object {
        const val MIN_LEAD_MINUTES = 10
        const val MAX_LEAD_MINUTES = 60
        const val DEFAULT_LEAD_MINUTES = 15
        const val LEGACY_MIN_LEAD_MINUTES = 5
        const val SHORT_BREAK_MAX_MINUTES = 20L

        /** 规整课前提前量：允许 10..60 整数分钟，旧版 5 分钟迁移为 10，其余非法值回落 15。 */
        fun normalizeLeadMinutes(minutes: Int): Int = when {
            minutes == LEGACY_MIN_LEAD_MINUTES -> MIN_LEAD_MINUTES
            minutes in MIN_LEAD_MINUTES..MAX_LEAD_MINUTES -> minutes
            else -> DEFAULT_LEAD_MINUTES
        }
    }
}

/** 当前时刻应展示的实时课况状态。 */
data class CourseReminderState(
    val phase: CourseReminderPhase,
    val sessionKey: String,
    val primarySlot: SectionSlot,
    val nextSlot: SectionSlot?,
    val startAt: LocalDateTime,
    val deadline: LocalDateTime,
    val overlappingSlots: List<SectionSlot> = listOf(primarySlot),
) {
    /** 除主课程外的重叠课程数量。 */
    val extraOverlapCount: Int
        get() = (overlappingSlots.size - 1).coerceAtLeast(0)
}

/** 指定时刻的规划结果：当前展示状态与下一次唤醒边界。 */
data class CourseReminderPlan(
    val active: CourseReminderState?,
    val nextTriggerAt: LocalDateTime?,
)
