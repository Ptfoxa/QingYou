package com.qingyou.swpu.ui.update

internal data class UpdateCadenceState(
    val nextDueAtMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastPromptTag: String = "",
    val lastPromptAtMs: Long = 0L,
)

/**
 * Pure foreground update-check cadence and 24-hour prompt suppression rules.
 * Kept free of Android framework types for deterministic JVM unit testing.
 */
internal object UpdateCadence {

    const val SUCCESS_INTERVAL_MS: Long = 12L * 60 * 60 * 1000
    const val FIRST_FAILURE_RETRY_MS: Long = 30L * 60 * 1000
    const val SECOND_FAILURE_RETRY_MS: Long = 2L * 60 * 60 * 1000
    const val PROMPT_SUPPRESS_MS: Long = 24L * 60 * 60 * 1000

    fun retryDelayMs(consecutiveFailures: Int): Long = when {
        consecutiveFailures <= 0 -> SUCCESS_INTERVAL_MS
        consecutiveFailures == 1 -> FIRST_FAILURE_RETRY_MS
        consecutiveFailures == 2 -> SECOND_FAILURE_RETRY_MS
        else -> SUCCESS_INTERVAL_MS
    }

    /**
     * Clamps persisted wall-clock timestamps if the device clock moved backward,
     * avoiding both indefinite stalls and immediate check storms.
     */
    fun normalizeClock(state: UpdateCadenceState, nowMs: Long): UpdateCadenceState {
        val failures = state.consecutiveFailures.coerceAtLeast(0)
        val maxWait = retryDelayMs(failures)
        val normalizedDue = when {
            state.nextDueAtMs <= 0L -> 0L
            state.nextDueAtMs - nowMs > maxWait -> nowMs + maxWait
            else -> state.nextDueAtMs
        }
        val normalizedPromptAt = when {
            state.lastPromptAtMs <= 0L -> 0L
            state.lastPromptAtMs > nowMs -> nowMs
            else -> state.lastPromptAtMs
        }
        return state.copy(
            nextDueAtMs = normalizedDue,
            consecutiveFailures = failures,
            lastPromptAtMs = normalizedPromptAt,
        )
    }

    /** Delay until the next auto check is due; 0 means due now (first entry or overdue). */
    fun delayUntilDueMs(state: UpdateCadenceState, nowMs: Long): Long {
        val normalized = normalizeClock(state, nowMs)
        if (normalized.nextDueAtMs <= 0L) return 0L
        return (normalized.nextDueAtMs - nowMs).coerceAtLeast(0L)
    }

    fun isDue(state: UpdateCadenceState, nowMs: Long): Boolean =
        delayUntilDueMs(state, nowMs) == 0L

    /** Any successful check (auto or manual) resets failure backoff and waits 12 hours. */
    fun recordSuccess(state: UpdateCadenceState, nowMs: Long): UpdateCadenceState {
        val normalized = normalizeClock(state, nowMs)
        return normalized.copy(
            nextDueAtMs = nowMs + SUCCESS_INTERVAL_MS,
            consecutiveFailures = 0,
        )
    }

    /** Failed or null checks retry after 30 min, then 2 hours, then normal 12 hours. */
    fun recordFailure(state: UpdateCadenceState, nowMs: Long): UpdateCadenceState {
        val normalized = normalizeClock(state, nowMs)
        val failures = (normalized.consecutiveFailures + 1).coerceAtMost(3)
        return normalized.copy(
            nextDueAtMs = nowMs + retryDelayMs(failures),
            consecutiveFailures = failures,
        )
    }

    fun recordPromptShown(state: UpdateCadenceState, tagName: String, nowMs: Long): UpdateCadenceState {
        val cleanTag = tagName.trim()
        if (cleanTag.isEmpty()) return state
        val normalized = normalizeClock(state, nowMs)
        return normalized.copy(
            lastPromptTag = cleanTag,
            lastPromptAtMs = nowMs,
        )
    }

    /** Suppresses repeat auto prompts for the same tag within 24 hours; manual checks bypass this. */
    fun shouldSuppressAutoPrompt(state: UpdateCadenceState, tagName: String, nowMs: Long): Boolean {
        val cleanTag = tagName.trim()
        if (cleanTag.isEmpty() || state.lastPromptTag != cleanTag || state.lastPromptAtMs <= 0L) {
            return false
        }
        val elapsed = nowMs - state.lastPromptAtMs
        return elapsed in 0L until PROMPT_SUPPRESS_MS
    }
}
