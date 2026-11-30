package com.uvwt.agentdock.bridge

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectBackoffTest {
    @Test
    fun exponentialBackoffUsesFullJitterAndCap() {
        val backoff = ReconnectBackoff(
            baseDelayMs = 10,
            maxDelayMs = 40,
            randomBelow = { upperExclusive -> upperExclusive - 1 },
        )

        assertEquals(10, backoff.nextDelayMs())
        assertEquals(20, backoff.nextDelayMs())
        assertEquals(40, backoff.nextDelayMs())
        assertEquals(40, backoff.nextDelayMs())
    }

    @Test
    fun resetReturnsToFirstWindow() {
        val backoff = ReconnectBackoff(
            baseDelayMs = 10,
            maxDelayMs = 40,
            randomBelow = { upperExclusive -> upperExclusive - 1 },
        )
        repeat(5) { backoff.nextDelayMs() }

        backoff.reset()

        assertEquals(10, backoff.nextDelayMs())
    }
}
