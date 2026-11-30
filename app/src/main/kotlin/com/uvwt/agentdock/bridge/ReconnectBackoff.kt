package com.uvwt.agentdock.bridge

import kotlin.math.min
import kotlin.random.Random

internal class ReconnectBackoff(
    private val baseDelayMs: Long = 1_000,
    private val maxDelayMs: Long = 30_000,
    private val randomBelow: (Long) -> Long = { upperExclusive -> Random.nextLong(upperExclusive) },
) {
    private var attempt = 0

    init {
        require(baseDelayMs > 0) { "base delay must be positive" }
        require(maxDelayMs >= baseDelayMs) { "max delay must be >= base delay" }
    }

    fun nextDelayMs(): Long {
        val multiplier = 1L shl attempt.coerceAtMost(20)
        val ceiling = min(maxDelayMs, baseDelayMs * multiplier)
        attempt = (attempt + 1).coerceAtMost(20)
        return randomBelow(ceiling + 1)
    }

    fun reset() {
        attempt = 0
    }
}
