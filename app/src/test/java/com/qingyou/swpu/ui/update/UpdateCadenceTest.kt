package com.qingyou.swpu.ui.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCadenceTest {

    private val t0 = 1_760_000_000_000L

    @Test
    fun firstEntryIsImmediatelyDue() {
        val state = UpdateCadenceState()

        assertEquals(0L, UpdateCadence.delayUntilDueMs(state, t0))
        assertTrue(UpdateCadence.isDue(state, t0))
    }

    @Test
    fun successWaitsTwelveHoursWithExactBoundaries() {
        val afterSuccess = UpdateCadence.recordSuccess(UpdateCadenceState(), t0)
        val expectedDue = t0 + UpdateCadence.SUCCESS_INTERVAL_MS

        assertEquals(0, afterSuccess.consecutiveFailures)
        assertEquals(expectedDue, afterSuccess.nextDueAtMs)
        assertEquals(UpdateCadence.SUCCESS_INTERVAL_MS, UpdateCadence.delayUntilDueMs(afterSuccess, t0))
        assertEquals(1L, UpdateCadence.delayUntilDueMs(afterSuccess, expectedDue - 1L))
        assertFalse(UpdateCadence.isDue(afterSuccess, expectedDue - 1L))
        assertEquals(0L, UpdateCadence.delayUntilDueMs(afterSuccess, expectedDue))
        assertTrue(UpdateCadence.isDue(afterSuccess, expectedDue))
        assertEquals(0L, UpdateCadence.delayUntilDueMs(afterSuccess, expectedDue + 60_000L))
    }

    @Test
    fun failuresBackOffThirtyMinTwoHoursTwelveHoursAndResetOnSuccess() {
        val f1 = UpdateCadence.recordFailure(UpdateCadenceState(), t0)
        val f1Due = t0 + UpdateCadence.FIRST_FAILURE_RETRY_MS
        assertEquals(1, f1.consecutiveFailures)
        assertEquals(f1Due, f1.nextDueAtMs)
        assertFalse(UpdateCadence.isDue(f1, f1Due - 1L))
        assertTrue(UpdateCadence.isDue(f1, f1Due))

        val f2 = UpdateCadence.recordFailure(f1, f1Due)
        val f2Due = f1Due + UpdateCadence.SECOND_FAILURE_RETRY_MS
        assertEquals(2, f2.consecutiveFailures)
        assertEquals(f2Due, f2.nextDueAtMs)
        assertFalse(UpdateCadence.isDue(f2, f2Due - 1L))
        assertTrue(UpdateCadence.isDue(f2, f2Due))

        val f3 = UpdateCadence.recordFailure(f2, f2Due)
        val f3Due = f2Due + UpdateCadence.SUCCESS_INTERVAL_MS
        assertEquals(3, f3.consecutiveFailures)
        assertEquals(f3Due, f3.nextDueAtMs)

        val f4 = UpdateCadence.recordFailure(f3, f3Due)
        assertEquals(3, f4.consecutiveFailures)
        assertEquals(f3Due + UpdateCadence.SUCCESS_INTERVAL_MS, f4.nextDueAtMs)

        val recovered = UpdateCadence.recordSuccess(f4, f3Due + 1_000L)
        assertEquals(0, recovered.consecutiveFailures)
        assertEquals(f3Due + 1_000L + UpdateCadence.SUCCESS_INTERVAL_MS, recovered.nextDueAtMs)

        val nextFailure = UpdateCadence.recordFailure(recovered, recovered.nextDueAtMs)
        assertEquals(1, nextFailure.consecutiveFailures)
        assertEquals(recovered.nextDueAtMs + UpdateCadence.FIRST_FAILURE_RETRY_MS, nextFailure.nextDueAtMs)
    }

    @Test
    fun promptSuppressionBlocksSameTagWithin24HoursAndAllowsAfterOrDifferentTag() {
        val prompted = UpdateCadence.recordPromptShown(UpdateCadenceState(), " v0.5.0 ", t0)
        assertEquals("v0.5.0", prompted.lastPromptTag)
        assertEquals(t0, prompted.lastPromptAtMs)

        assertTrue(UpdateCadence.shouldSuppressAutoPrompt(prompted, "v0.5.0", t0))
        assertTrue(UpdateCadence.shouldSuppressAutoPrompt(prompted, "v0.5.0", t0 + UpdateCadence.PROMPT_SUPPRESS_MS - 1L))
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(prompted, "v0.5.0", t0 + UpdateCadence.PROMPT_SUPPRESS_MS))
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(prompted, "v0.5.1", t0 + 1_000L))
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(prompted, " ", t0))
    }

    @Test
    fun clockRollbackClampsDueTimeAndSuppressionWithoutStorm() {
        val afterSuccess = UpdateCadence.recordSuccess(UpdateCadenceState(), t0)
        val afterPrompt = UpdateCadence.recordPromptShown(afterSuccess, "v0.5.0", t0)
        val rolledBack = t0 - 48L * 60 * 60 * 1000

        // Unnormalized suppression must not stay stuck when clock moves before lastPromptAtMs.
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(afterPrompt, "v0.5.0", rolledBack))

        val normalized = UpdateCadence.normalizeClock(afterPrompt, rolledBack)
        assertEquals(rolledBack + UpdateCadence.SUCCESS_INTERVAL_MS, normalized.nextDueAtMs)
        assertEquals(rolledBack, normalized.lastPromptAtMs)
        assertEquals(UpdateCadence.SUCCESS_INTERVAL_MS, UpdateCadence.delayUntilDueMs(normalized, rolledBack))
        assertFalse(UpdateCadence.isDue(normalized, rolledBack))
        assertTrue(UpdateCadence.shouldSuppressAutoPrompt(normalized, "v0.5.0", rolledBack + 1_000L))
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(normalized, "v0.5.0", rolledBack + UpdateCadence.PROMPT_SUPPRESS_MS))

        val afterFirstFailure = UpdateCadence.recordFailure(UpdateCadenceState(), t0)
        val failureNormalized = UpdateCadence.normalizeClock(afterFirstFailure, rolledBack)
        assertEquals(rolledBack + UpdateCadence.FIRST_FAILURE_RETRY_MS, failureNormalized.nextDueAtMs)
        assertEquals(UpdateCadence.FIRST_FAILURE_RETRY_MS, UpdateCadence.delayUntilDueMs(failureNormalized, rolledBack))
    }

    @Test
    fun clockForwardJumpMarksOverdueAndExpiresSuppression() {
        val state = UpdateCadence.recordPromptShown(
            UpdateCadence.recordSuccess(UpdateCadenceState(), t0),
            "v0.5.0",
            t0,
        )
        val jumped = t0 + 30L * 60 * 60 * 1000

        assertTrue(UpdateCadence.isDue(state, jumped))
        assertEquals(0L, UpdateCadence.delayUntilDueMs(state, jumped))
        assertFalse(UpdateCadence.shouldSuppressAutoPrompt(state, "v0.5.0", jumped))
    }
}
