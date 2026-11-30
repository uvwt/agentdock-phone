package com.uvwt.agentdock.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenshotRequestPolicyTest {
    @Test
    fun allowsShortBurstThenReturnsDeterministicRetry() {
        var now = 10_000L
        val policy = ScreenshotRequestPolicy { now }

        assertNull(policy.acquire())
        assertNull(policy.acquire())
        assertNull(policy.acquire())
        assertEquals(1_000L, policy.acquire())

        now += 250
        assertEquals(750L, policy.acquire())

        now += 750
        assertNull(policy.acquire())
    }

    @Test
    fun successfulInteractionGuaranteesNextScreenshot() {
        var now = 10_000L
        val policy = ScreenshotRequestPolicy { now }

        repeat(3) { assertNull(policy.acquire()) }
        assertEquals(1_000L, policy.acquire())

        policy.markInteraction()
        assertNull(policy.acquire())
        assertEquals(1_000L, policy.acquire())

        now += 1_000
        assertNull(policy.acquire())
    }
}
