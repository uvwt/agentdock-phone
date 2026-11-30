@file:Suppress("DEPRECATION")

package com.uvwt.agentdock.accessibility

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.uvwt.agentdock.runtime.FocusedElement
import com.uvwt.agentdock.runtime.UiStateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ui.state：轻量读取“现在屏幕处于什么状态”。不占 UI lane、不生成 snapshot，
 * Accessibility 未启用时仍返回屏幕亮灭与锁屏状态，便于 AI 判断为什么后续动作会失败。
 */
internal class UiStateReader(private val context: Context) {
    suspend fun read(): UiStateResult =
        withContext(Dispatchers.Main.immediate) {
            val service = AccessibilityServiceHolder.service
            val resources = (service ?: context).resources
            val base = UiStateResult(
                accessibilityEnabled = service != null,
                screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true,
                locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false,
                keyboardVisible = false,
                orientation = orientationName(resources.configuration.orientation),
            )
            if (service == null) {
                return@withContext base
            }

            val root = service.rootInActiveWindow
            val packageName = try {
                root?.packageName?.toString()
            } finally {
                root?.recycle()
            }
            base.copy(
                packageName = packageName,
                activityName = AccessibilityServiceHolder.foregroundActivity(packageName),
                keyboardVisible = keyboardVisible(service),
                focused = focusedElement(service),
            )
        }

    private fun keyboardVisible(service: AgentDockAccessibilityService): Boolean {
        val windows = service.windows
        return try {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } finally {
            windows.forEach(AccessibilityWindowInfo::recycle)
        }
    }

    private fun focusedElement(service: AgentDockAccessibilityService): FocusedElement? {
        val node = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
        return try {
            val bounds = android.graphics.Rect().also(node::getBoundsInScreen)
            val password = node.isPassword
            FocusedElement(
                className = node.className?.toString(),
                viewId = node.viewIdResourceName,
                // 与 ui.snapshot 一致：密码框内容不离开设备；hint 不是用户输入，不当作文本返回。
                text = if (password || node.isShowingHintText) null else node.text?.toString(),
                editable = node.isEditable,
                password = password,
                bounds = normalizeUiBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
            )
        } finally {
            node.recycle()
        }
    }
}

internal fun orientationName(orientation: Int): String =
    if (orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"
