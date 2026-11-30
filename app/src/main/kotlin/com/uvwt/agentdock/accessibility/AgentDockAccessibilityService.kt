package com.uvwt.agentdock.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityEvent
import com.uvwt.agentdock.runtime.RuntimeCapabilityStatus

class AgentDockAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityServiceHolder.set(this)
        RuntimeCapabilityStatus.setAccessibilityEnabled(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // AgentDock 按请求读取当前 UI，不把系统事件流缓存成另一套状态源。
        // 唯一例外是前台 Activity 名：树里没有这个信息，只记录最近一个值供 ui.state 使用。
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        val className = event.className?.toString() ?: return
        // 对话框、弹窗等窗口也会触发该事件；只有能解析为 Activity 的类名才记录。
        val isActivity = try {
            packageManager.getActivityInfo(ComponentName(packageName, className), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (isActivity) {
            AccessibilityServiceHolder.recordActivity(packageName, className)
        }
    }

    override fun onInterrupt() {
        // 系统中断不会改变已声明能力；真实可用性由 holder 的绑定状态决定。
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (AccessibilityServiceHolder.clear(this)) {
            RuntimeCapabilityStatus.setAccessibilityEnabled(false)
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (AccessibilityServiceHolder.clear(this)) {
            RuntimeCapabilityStatus.setAccessibilityEnabled(false)
        }
        super.onDestroy()
    }
}
