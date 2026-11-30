package com.uvwt.agentdock.runtime

/**
 * 截图限流只看可验证的调用节奏，不猜模型意图。
 *
 * 默认允许短时 3 连拍，随后每秒补 1 个额度；成功 UI 交互会额外保证下一张截图立即放行。
 * 这样动画/加载确认仍可工作，同时避免没有任何状态变化时把 screenshot 当视频流使用。
 */
internal class ScreenshotRequestPolicy(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var tokens = BURST_SIZE
    private var lastRefillMs = nowMs()
    private var interactionGeneration = 0L
    private var capturedInteractionGeneration = 0L

    @Synchronized
    fun markInteraction() {
        interactionGeneration += 1
    }

    /**
     * 返回 null 表示允许；否则返回建议等待毫秒数。
     */
    @Synchronized
    fun acquire(): Long? {
        val now = nowMs()
        refill(now)

        if (capturedInteractionGeneration != interactionGeneration) {
            capturedInteractionGeneration = interactionGeneration
            return null
        }
        if (tokens > 0) {
            tokens -= 1
            return null
        }
        return (REFILL_INTERVAL_MS - (now - lastRefillMs)).coerceIn(1L, REFILL_INTERVAL_MS)
    }

    private fun refill(now: Long) {
        if (now <= lastRefillMs) return
        val intervals = ((now - lastRefillMs) / REFILL_INTERVAL_MS).toInt()
        if (intervals <= 0) return
        tokens = minOf(BURST_SIZE, tokens + intervals)
        lastRefillMs += intervals * REFILL_INTERVAL_MS
    }

    private companion object {
        const val BURST_SIZE = 3
        const val REFILL_INTERVAL_MS = 1_000L
    }
}
