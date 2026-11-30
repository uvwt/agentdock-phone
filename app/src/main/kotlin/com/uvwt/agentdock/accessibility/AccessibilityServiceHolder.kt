package com.uvwt.agentdock.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build

object AccessibilityServiceHolder {
    @Volatile
    private var current: AgentDockAccessibilityService? = null

    @Volatile
    private var latestActivity: ForegroundActivity? = null

    val service: AgentDockAccessibilityService?
        get() = current

    fun isConnected(): Boolean = current != null

    fun canTakeScreenshot(): Boolean {
        val service = current ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return service.serviceInfo.capabilities and
            AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT != 0
    }

    /**
     * Accessibility 树不暴露 Activity 类名，只能从 TYPE_WINDOW_STATE_CHANGED 事件得到。
     * 这里只保留“最近一个确认为 Activity 的窗口”这一个值，不累积事件历史。
     */
    internal fun recordActivity(packageName: String, className: String) {
        latestActivity = ForegroundActivity(packageName, className)
    }

    /** 只有记录的 Activity 与当前前台包一致时才返回，避免把上一个应用的页面误报为当前页面。 */
    internal fun foregroundActivity(foregroundPackage: String?): String? =
        latestActivity?.takeIf { foregroundPackage != null && it.packageName == foregroundPackage }?.className

    internal fun set(service: AgentDockAccessibilityService) {
        synchronized(this) {
            current = service
        }
    }

    internal fun clear(service: AgentDockAccessibilityService): Boolean =
        synchronized(this) {
            if (current !== service) {
                false
            } else {
                current = null
                latestActivity = null
                true
            }
        }

    private data class ForegroundActivity(val packageName: String, val className: String)
}
