@file:Suppress("DEPRECATION")

package com.uvwt.agentdock.accessibility

import android.annotation.TargetApi
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import com.uvwt.agentdock.artifacts.CapturedScreenshot
import com.uvwt.agentdock.runtime.ActionResult
import com.uvwt.agentdock.runtime.AppLaunchCall
import com.uvwt.agentdock.runtime.ClipboardSetCall
import com.uvwt.agentdock.runtime.DeviceDismissKeyguardCall
import com.uvwt.agentdock.runtime.DeviceDismissKeyguardResult
import com.uvwt.agentdock.runtime.DeviceWakeResult
import com.uvwt.agentdock.runtime.InputDoubleTapCall
import com.uvwt.agentdock.runtime.InputKeyCall
import com.uvwt.agentdock.runtime.InputLongPressCall
import com.uvwt.agentdock.runtime.InputTextCall
import com.uvwt.agentdock.runtime.InputSwipeCall
import com.uvwt.agentdock.runtime.InputTapCall
import com.uvwt.agentdock.runtime.ScreenCaptureCall
import com.uvwt.agentdock.runtime.UiBounds
import com.uvwt.agentdock.runtime.UiClickCall
import com.uvwt.agentdock.runtime.UiInputCall
import com.uvwt.agentdock.runtime.UiLongClickCall
import com.uvwt.agentdock.runtime.UiNode
import com.uvwt.agentdock.runtime.UiScrollCall
import com.uvwt.agentdock.runtime.UiSnapshotResult
import com.uvwt.agentdock.runtime.UrlOpenCall
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class UiAutomationException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
) : Exception(message)

internal class UiAutomationController {
    private val operationMutex = Mutex()

    @Volatile
    private var latest: SnapshotState? = null

    fun invalidateSnapshot() {
        latest = null
    }

    suspend fun snapshot(): UiSnapshotResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val tree = readCurrentTree()
                val result = tree.result.copy(snapshotId = "s_${UUID.randomUUID()}")
                latest = SnapshotState(
                    snapshotId = result.snapshotId,
                    fingerprint = tree.fingerprint,
                    refs = tree.refs,
                )
                result
            }
        }

    suspend fun click(call: UiClickCall): ActionResult =
        serialized {
            withVerifiedNode(call.snapshotId, call.nodeId) { node ->
                if (!node.isEnabled || !node.isClickable) {
                    throw UiAutomationException(
                        "NODE_NOT_ACTIONABLE",
                        "target node is not enabled and clickable",
                    )
                }
                performNodeAction(node, AccessibilityNodeInfo.ACTION_CLICK, null)
            }
        }

    suspend fun longClick(call: UiLongClickCall): ActionResult =
        serialized {
            withVerifiedNode(call.snapshotId, call.nodeId) { node ->
                if (!node.isEnabled || !node.isLongClickable) {
                    throw UiAutomationException(
                        "NODE_NOT_ACTIONABLE",
                        "target node is not enabled and long-clickable",
                    )
                }
                performNodeAction(node, AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
            }
        }

    suspend fun input(call: UiInputCall): ActionResult =
        serialized {
            withVerifiedNode(call.snapshotId, call.nodeId) { node ->
                if (!node.isEnabled || !node.isEditable) {
                    throw UiAutomationException(
                        "NODE_NOT_EDITABLE",
                        "target node is not enabled and editable",
                    )
                }
                if (!node.isFocused) {
                    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                }
                val arguments = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        call.text,
                    )
                }
                performNodeAction(node, AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            }
        }

    suspend fun scroll(call: UiScrollCall): ActionResult =
        serialized {
            withVerifiedNode(call.snapshotId, call.nodeId) { node ->
                if (!node.isEnabled || !node.isScrollable) {
                    throw UiAutomationException(
                        "NODE_NOT_SCROLLABLE",
                        "target node is not enabled and scrollable",
                    )
                }
                val action = when (call.direction) {
                    "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    else -> throw UiAutomationException("INVALID_REQUEST", "invalid scroll direction")
                }
                performNodeAction(node, action, null)
            }
        }

    suspend fun tap(call: InputTapCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                dispatchGesture(singleStroke(pointPath(call.x, call.y), TAP_DURATION_MS), TAP_DURATION_MS)
            }
        }

    suspend fun longPress(call: InputLongPressCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                dispatchGesture(singleStroke(pointPath(call.x, call.y), call.durationMs), call.durationMs)
            }
        }

    suspend fun doubleTap(call: InputDoubleTapCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                // 两次按下必须落在系统 double-tap 窗口内（通常 40–300ms）：同一个 GestureDescription
                // 中不重叠的两笔按时间先后分发，系统识别为一次双击而不是两次独立点击。
                val secondStart = TAP_DURATION_MS + DOUBLE_TAP_GAP_MS
                val path = pointPath(call.x, call.y)
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS))
                    .addStroke(GestureDescription.StrokeDescription(path, secondStart, TAP_DURATION_MS))
                    .build()
                dispatchGesture(gesture, secondStart + TAP_DURATION_MS)
            }
        }

    suspend fun swipe(call: InputSwipeCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val path = Path().apply {
                    moveTo(call.startX.toFloat(), call.startY.toFloat())
                    lineTo(call.endX.toFloat(), call.endY.toFloat())
                }
                dispatchGesture(singleStroke(path, call.durationMs), call.durationMs)
            }
        }

    /**
     * 向当前拥有输入焦点的可编辑控件写入文本。与 ui.input 不同，它不需要 snapshot 节点，
     * 适用于先用坐标点击聚焦、或页面变化太快难以拿到稳定 snapshot 的输入框。
     */
    suspend fun text(call: InputTextCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                // submit 依赖 Android 11 的 IME enter；在写入前检查，避免“文本已改但无法提交”的半完成状态。
                if (call.submit && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    throw UiAutomationException("KEY_UNAVAILABLE", "submit requires Android 11 or newer")
                }
                withFocusedInput { node ->
                    if (call.mode == "append" && node.isPassword) {
                        // 密码框内容不可读，追加无法得到正确结果；也不能为此读取密码值。
                        throw UiAutomationException("INVALID_REQUEST", "append is not supported for password fields")
                    }
                    val value = composeInputText(
                        mode = call.mode,
                        existing = node.text?.toString(),
                        showingHint = node.isShowingHintText,
                        addition = call.text,
                    )
                    invalidateSnapshot()
                    performNodeAction(node, AccessibilityNodeInfo.ACTION_SET_TEXT, setTextArguments(value))
                    if (call.submit) {
                        performNodeAction(node, imeEnterActionId(), null)
                    }
                    ActionResult(success = true)
                }
            }
        }

    /**
     * 写入剪贴板，并可选粘贴到当前输入焦点。部分 WebView / Flutter / 自绘输入框拒绝
     * ACTION_SET_TEXT，但接受系统粘贴，这是不引入自定义输入法时最稳妥的兜底。
     * 只提供写入：Android 10 起后台应用读取剪贴板会被系统拒绝。
     */
    suspend fun setClipboard(call: ClipboardSetCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val service = requireService()
                val clipboard = service.getSystemService(ClipboardManager::class.java)
                    ?: throw UiAutomationException("ACTION_FAILED", "clipboard service is unavailable", retryable = true)
                val clip = ClipData.newPlainText("AgentDock", call.text)
                if (!call.paste) {
                    clipboard.setPrimaryClip(clip)
                    return@withContext ActionResult(success = true)
                }
                // 先确认存在输入焦点再改剪贴板，失败时不留下“剪贴板已被覆盖但没粘贴”的副作用。
                withFocusedInput { node ->
                    clipboard.setPrimaryClip(clip)
                    invalidateSnapshot()
                    performNodeAction(node, AccessibilityNodeInfo.ACTION_PASTE, null)
                }
            }
        }

    private fun setTextArguments(value: String): Bundle =
        Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }

    /** 确保屏幕处于亮屏状态；已经亮屏时是幂等成功，不模拟 power toggle。 */
    suspend fun wake(): DeviceWakeResult =
        serialized {
            val service = requireService()
            val power = service.getSystemService(PowerManager::class.java)
                ?: throw UiAutomationException("WAKE_FAILED", "power manager is unavailable", retryable = true)
            val keyguard = service.getSystemService(KeyguardManager::class.java)
            if (power.isInteractive) {
                return@serialized DeviceWakeResult(
                    screenOn = true,
                    locked = keyguard?.isKeyguardLocked ?: false,
                )
            }

            invalidateSnapshot()

            // 部分 OEM（真机已复现 Xiaomi/Android 13）会拦截熄屏时从 AccessibilityService
            // 启动透明 Activity，单靠 setTurnScreenOn() 无法唤醒。这里先使用 Android 原生
            // screen WakeLock 触发点亮；它是短时、非引用计数，并在 finally 主动释放。
            // SCREEN_BRIGHT_WAKE_LOCK / ACQUIRE_CAUSES_WAKEUP 已 deprecated，但仍是无 ADB/root
            // 场景下兼容旧系统和 OEM 的平台级唤醒能力；Activity 只保留为第二路径。
            @Suppress("DEPRECATION")
            val wakeLock = try {
                power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "${service.packageName}:device_wake",
                ).apply {
                    setReferenceCounted(false)
                    acquire(SCREEN_WAKE_LOCK_TIMEOUT_MS)
                }
            } catch (_: RuntimeException) {
                null
            }

            try {
                val wokeFromWakeLock = withTimeoutOrNull(WAKE_LOCK_SETTLE_MS) {
                    while (!power.isInteractive) delay(SCREEN_STATE_POLL_MS)
                    true
                } == true

                if (!wokeFromWakeLock) {
                    withContext(Dispatchers.Main.immediate) {
                        try {
                            service.startActivity(
                                Intent(service, ScreenWakeActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                            )
                        } catch (_: RuntimeException) {
                            // Activity 是兼容兜底；即使 OEM 拒绝后台启动，也继续等待 WakeLock 的最终结果。
                        }
                    }
                }

                val woke = withTimeoutOrNull(SCREEN_WAKE_TIMEOUT_MS) {
                    var stable = false
                    while (!stable) {
                        while (!power.isInteractive) delay(SCREEN_STATE_POLL_MS)
                        delay(SCREEN_WAKE_STABLE_MS)
                        stable = power.isInteractive
                    }
                    true
                } == true
                if (!woke) {
                    throw UiAutomationException("WAKE_FAILED", "screen did not become interactive", retryable = true)
                }
                DeviceWakeResult(
                    screenOn = true,
                    locked = keyguard?.isKeyguardLocked ?: false,
                )
            } finally {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            }
        }

    /**
     * 请求 Android 系统解除当前 Keyguard。安全凭据始终由系统认证 UI 和用户处理；
     * AgentDock 不读取、不保存、不注入任何 PIN/密码/图案，也不自动操作认证界面。
     */
    suspend fun dismissKeyguard(call: DeviceDismissKeyguardCall): DeviceDismissKeyguardResult =
        serialized {
            val service = requireService()
            val power = service.getSystemService(PowerManager::class.java)
                ?: throw UiAutomationException("KEYGUARD_DISMISS_FAILED", "power manager is unavailable")
            if (!power.isInteractive) {
                throw UiAutomationException("SCREEN_OFF", "screen is off; call device.wake first")
            }
            val keyguard = service.getSystemService(KeyguardManager::class.java)
                ?: throw UiAutomationException("KEYGUARD_DISMISS_FAILED", "keyguard manager is unavailable")
            if (!keyguard.isKeyguardLocked) {
                return@serialized keyguardResult("already_unlocked", power, keyguard)
            }

            val pending = try {
                KeyguardDismissCoordinator.begin()
            } catch (_: IllegalStateException) {
                throw UiAutomationException("KEYGUARD_DISMISS_FAILED", "another keyguard request is already active", retryable = true)
            }
            invalidateSnapshot()
            try {
                withContext(Dispatchers.Main.immediate) {
                    try {
                        service.startActivity(
                            Intent(service, KeyguardDismissActivity::class.java)
                                .putExtra(KeyguardDismissActivity.EXTRA_REQUEST_TOKEN, pending.token)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                        )
                    } catch (error: RuntimeException) {
                        throw UiAutomationException(
                            "KEYGUARD_DISMISS_FAILED",
                            "Android refused to start the keyguard activity: ${error.message.orEmpty()}",
                        )
                    }
                }

                val signal = withTimeoutOrNull(call.timeoutMs) {
                    // 部分 OEM（已在 MIUI 14 真机复现）会完成非安全 Keyguard dismissal，
                    // 但不回调 requestDismissKeyguard callback。同时观察真实 Keyguard 状态，
                    // 避免把“已经解锁但没 callback”误报为 timed_out。
                    while (keyguard.isKeyguardLocked && !pending.result.isCompleted) {
                        delay(SCREEN_STATE_POLL_MS)
                    }
                    if (!keyguard.isKeyguardLocked) {
                        KeyguardDismissSignal.Dismissed
                    } else {
                        pending.result.await()
                    }
                }
                when (signal) {
                    KeyguardDismissSignal.Error -> throw UiAutomationException(
                        "KEYGUARD_DISMISS_FAILED",
                        "Android could not start or complete the keyguard dismiss request",
                    )

                    KeyguardDismissSignal.Cancelled -> keyguardResult("cancelled", power, keyguard)
                    KeyguardDismissSignal.Dismissed -> {
                        // OEM callback 可能略早于 Keyguard 状态切换，给系统一个很短的收敛窗口。
                        withTimeoutOrNull(KEYGUARD_STATE_SETTLE_MS) {
                            while (keyguard.isKeyguardLocked) delay(SCREEN_STATE_POLL_MS)
                        }
                        keyguardResult("dismissed", power, keyguard)
                    }

                    null -> {
                        // Xiaomi/MIUI 把“锁屏显示”作为按包私有权限；新包默认拒绝时，
                        // KeyguardDismissActivity 会被系统静默拦截。非安全锁屏下给出可操作错误，
                        // 安全锁屏仍保持系统认证语义，不推断或绕过凭据。
                        if (keyguard.isKeyguardLocked && !keyguard.isDeviceLocked && isXiaomiDevice()) {
                            throw UiAutomationException(
                                "MIUI_LOCK_SCREEN_PERMISSION_REQUIRED",
                                "Xiaomi/MIUI requires AgentDock '锁屏显示' permission in 系统设置 > 其他权限",
                            )
                        }
                        val outcome = if (keyguard.isKeyguardLocked) "timed_out" else "dismissed"
                        keyguardResult(outcome, power, keyguard)
                    }
                }
            } finally {
                KeyguardDismissCoordinator.cancel(pending)
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    KeyguardDismissActivity.finishRequest(pending.token)
                }
            }
        }

    private fun keyguardResult(
        outcome: String,
        power: PowerManager,
        keyguard: KeyguardManager,
    ): DeviceDismissKeyguardResult =
        DeviceDismissKeyguardResult(
            outcome = outcome,
            screenOn = power.isInteractive,
            locked = keyguard.isKeyguardLocked,
            credentialRequired = keyguard.isDeviceLocked,
        )

    suspend fun key(call: InputKeyCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val service = requireService()
                when (val resolved = resolveKeyAction(call.key, Build.VERSION.SDK_INT)) {
                    is KeyAction.Global -> {
                        invalidateSnapshot()
                        if (!service.performGlobalAction(resolved.action)) {
                            throw UiAutomationException(
                                "ACTION_FAILED",
                                "Android rejected global action ${call.key}",
                                retryable = true,
                            )
                        }
                        ActionResult(success = true)
                    }

                    KeyAction.ImeEnter -> withFocusedInput { node ->
                        invalidateSnapshot()
                        performNodeAction(node, imeEnterActionId(), null)
                    }

                    is KeyAction.Volume -> {
                        val audio = service.getSystemService(AudioManager::class.java)
                            ?: throw UiAutomationException("ACTION_FAILED", "audio service is unavailable", retryable = true)
                        try {
                            // 与物理音量键相同：调整当前场景建议的音量流，并显示系统音量条让用户可见。
                            audio.adjustSuggestedStreamVolume(
                                resolved.direction,
                                AudioManager.USE_DEFAULT_STREAM_TYPE,
                                AudioManager.FLAG_SHOW_UI,
                            )
                        } catch (error: SecurityException) {
                            throw UiAutomationException(
                                "ACTION_FAILED",
                                "Android refused the volume change (Do Not Disturb may be active)",
                            )
                        }
                        ActionResult(success = true)
                    }

                    is KeyAction.Unavailable -> throw UiAutomationException("KEY_UNAVAILABLE", resolved.reason)
                }
            }
        }

    /**
     * 启动 App 与打开链接都以已绑定的 AccessibilityService 作为 Context 发起：
     * Android 10+ 禁止后台应用启动 Activity，而“被系统绑定的 AccessibilityService”
     * 是官方豁免之一；从前台服务 Context 启动会在多数系统上被静默拦截。
     */
    suspend fun launchApp(call: AppLaunchCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val service = requireService()
                val intent = service.packageManager.getLaunchIntentForPackage(call.packageName)
                    ?: throw UiAutomationException(
                        "APP_NOT_FOUND",
                        "no launchable activity for package ${call.packageName}",
                    )
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                startActivityFromService(service, intent, call.packageName)
            }
        }

    suspend fun openUrl(call: UrlOpenCall): ActionResult =
        serialized {
            withContext(Dispatchers.Main.immediate) {
                val service = requireService()
                // CATEGORY_BROWSABLE 把可接收组件限制在“允许被网页链接打开”的 Activity，
                // 与用户在浏览器里点链接的系统语义一致，不会命中未导出的内部入口。
                val intent = Intent(Intent.ACTION_VIEW, call.url.toUri())
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                // 部分 MIUI 版本会静默忽略 AccessibilityService 发出的隐式 VIEW Intent，
                // 即使 startActivity 本身没有抛错。先由系统解析实际处理 Activity，再显式启动；
                // 仍保留 ACTION_VIEW + CATEGORY_BROWSABLE 的安全边界，不借助 Shizuku 绕过系统。
                val component = intent.resolveActivity(service.packageManager)
                    ?: throw UiAutomationException("NO_ACTIVITY_FOUND", "no activity can handle this URL")
                intent.component = component
                startActivityFromService(service, intent, component.packageName)
            }
        }

    private suspend fun startActivityFromService(
        service: AgentDockAccessibilityService,
        intent: Intent,
        expectedPackage: String,
    ): ActionResult {
        invalidateSnapshot()

        val pending = try {
            ActivityLaunchCoordinator.begin(intent)
        } catch (_: IllegalStateException) {
            throw UiAutomationException(
                "ACTIVITY_START_NOT_CONFIRMED",
                "another activity launch request is already active",
                retryable = true,
            )
        }

        try {
            withContext(Dispatchers.Main.immediate) {
                try {
                    // MIUI can silently reject cross-app starts issued directly by a service even when the
                    // service is an enabled AccessibilityService. Start AgentDock's own non-exported transparent
                    // Activity first; that visible Activity then dispatches the already validated target Intent.
                    service.startActivity(
                        Intent(service, ActivityLaunchProxyActivity::class.java)
                            .putExtra(ActivityLaunchProxyActivity.EXTRA_REQUEST_TOKEN, pending.token)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                    )
                } catch (error: RuntimeException) {
                    throw UiAutomationException(
                        "ACTIVITY_START_NOT_CONFIRMED",
                        "Android refused to start the launch proxy: ${error.message.orEmpty()}",
                        retryable = true,
                    )
                }
            }

            when (val signal = withTimeoutOrNull(ACTIVITY_PROXY_START_TIMEOUT_MS) { pending.result.await() }) {
                ActivityLaunchSignal.Dispatched -> Unit
                is ActivityLaunchSignal.Error -> throw UiAutomationException(
                    "ACTIVITY_START_NOT_CONFIRMED",
                    "Android could not launch the requested activity: ${signal.message}",
                    retryable = true,
                )
                null -> {
                    if (isXiaomiDevice()) {
                        throw UiAutomationException(
                            "MIUI_BACKGROUND_POPUP_PERMISSION_REQUIRED",
                            "Xiaomi/MIUI requires AgentDock '后台弹出界面' permission in 系统设置 > 其他权限",
                        )
                    }
                    throw UiAutomationException(
                        "ACTIVITY_START_NOT_CONFIRMED",
                        "Android did not start the launch proxy",
                        retryable = true,
                    )
                }
            }

            // Preserve AgentDock's stronger contract: success means the target package actually reached the
            // active Accessibility root, not merely that startActivity() returned without throwing.
            val confirmed = withTimeoutOrNull(ACTIVITY_START_CONFIRM_TIMEOUT_MS) {
                while (activePackage(service) != expectedPackage) {
                    delay(ACTIVITY_START_POLL_MS)
                }
                true
            } == true
            if (!confirmed) {
                throw UiAutomationException(
                    "ACTIVITY_START_NOT_CONFIRMED",
                    "Android did not bring the requested activity to the foreground",
                    retryable = true,
                )
            }
            return ActionResult(success = true)
        } finally {
            ActivityLaunchCoordinator.cancel(pending)
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                ActivityLaunchProxyActivity.finishRequest(pending.token)
            }
        }
    }

    private fun isXiaomiDevice(): Boolean =
        Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    private fun activePackage(service: AgentDockAccessibilityService): String? {
        val root = service.rootInActiveWindow ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            root.recycle()
        }
    }

    private fun <T> withFocusedInput(block: (AccessibilityNodeInfo) -> T): T {
        val node = requireService().findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: throw UiAutomationException(
                "NO_FOCUSED_INPUT",
                "no editable field has input focus; tap or click the field first",
                retryable = true,
            )
        try {
            if (!node.isEditable || !node.isEnabled) {
                throw UiAutomationException(
                    "NO_FOCUSED_INPUT",
                    "the focused element is not an enabled editable field",
                    retryable = true,
                )
            }
            return block(node)
        } finally {
            node.recycle()
        }
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun imeEnterActionId(): Int =
        AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id

    suspend fun captureScreen(call: ScreenCaptureCall): CapturedScreenshot =
        serialized {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                throw UiAutomationException(
                    "SCREEN_CAPTURE_UNAVAILABLE",
                    "screen capture requires Android 11 or newer",
                )
            }
            val service = requireService()
            if (!AccessibilityServiceHolder.canTakeScreenshot()) {
                throw UiAutomationException(
                    "SCREEN_CAPTURE_UNAVAILABLE",
                    "accessibility service does not expose screenshot capability",
                )
            }
            withContext(Dispatchers.Main.immediate) {
                captureScreenApi30(service, call)
            }
        }

    @TargetApi(Build.VERSION_CODES.R)
    private suspend fun captureScreenApi30(
        service: AccessibilityService,
        call: ScreenCaptureCall,
    ): CapturedScreenshot {
        val completion = CompletableDeferred<ScreenshotOutcome>()
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            service.mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    // 超时或父协程取消后系统仍可能迟到回调；此时必须主动关闭 native buffer。
                    if (!completion.complete(ScreenshotOutcome.Success(screenshot))) {
                        screenshot.hardwareBuffer.close()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    completion.complete(ScreenshotOutcome.Failure(errorCode))
                }
            },
        )

        val outcome = try {
            withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { completion.await() }
        } finally {
            if (!completion.isCompleted) {
                completion.cancel()
            }
        }
        return when (outcome) {
            null -> throw UiAutomationException(
                "SCREEN_CAPTURE_TIMEOUT",
                "Android did not return a screenshot in time",
                retryable = true,
            )

            is ScreenshotOutcome.Failure -> throw UiAutomationException(
                "SCREEN_CAPTURE_FAILED",
                "Android rejected the screenshot request (error ${outcome.code})",
                retryable = true,
            )

            is ScreenshotOutcome.Success -> encodeScreenshot(outcome.screenshot, call)
        }
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun encodeScreenshot(
        screenshot: AccessibilityService.ScreenshotResult,
        call: ScreenCaptureCall,
    ): CapturedScreenshot {
        val hardwareBuffer = screenshot.hardwareBuffer
        val software = try {
            val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                ?: throw UiAutomationException(
                    "SCREEN_CAPTURE_FAILED",
                    "Android returned an unreadable screenshot buffer",
                    retryable = true,
                )
            try {
                wrapped.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw UiAutomationException(
                        "SCREEN_CAPTURE_FAILED",
                        "could not copy screenshot into a software bitmap",
                        retryable = true,
                    )
            } finally {
                wrapped.recycle()
            }
        } finally {
            hardwareBuffer.close()
        }

        val scaled = scaleBitmap(software, call.maxDimension)
        val output = ByteArrayOutputStream()
        try {
            val format = when (call.format) {
                "webp" -> Bitmap.CompressFormat.WEBP_LOSSY
                "jpeg" -> Bitmap.CompressFormat.JPEG
                else -> throw UiAutomationException("INVALID_REQUEST", "unsupported screenshot format")
            }
            if (!scaled.compress(format, call.quality, output)) {
                throw UiAutomationException(
                    "SCREEN_CAPTURE_FAILED",
                    "could not compress screenshot",
                    retryable = true,
                )
            }
            val encoded = output.toByteArray()
            if (encoded.isEmpty() || encoded.size > MAX_SCREENSHOT_BYTES) {
                throw UiAutomationException(
                    "SCREEN_CAPTURE_TOO_LARGE",
                    "compressed screenshot exceeds the 2 MiB artifact limit; lower max_dimension or quality",
                )
            }
            return CapturedScreenshot(
                mimeType = if (call.format == "webp") "image/webp" else "image/jpeg",
                width = scaled.width,
                height = scaled.height,
                bytes = encoded,
            )
        } finally {
            if (scaled !== software) {
                scaled.recycle()
            }
            software.recycle()
        }
    }

    private fun scaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxDimension) {
            return source
        }
        val scale = maxDimension.toDouble() / longest.toDouble()
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private suspend fun <T> serialized(block: suspend () -> T): T =
        operationMutex.withLock { block() }

    private suspend fun withVerifiedNode(
        snapshotId: String,
        nodeId: Int,
        action: (AccessibilityNodeInfo) -> ActionResult,
    ): ActionResult =
        withContext(Dispatchers.Main.immediate) {
            val expected = latest
                ?: throw staleSnapshot("no active UI snapshot")
            if (expected.snapshotId != snapshotId) {
                throw staleSnapshot("snapshot is no longer current")
            }

            if (expected.refs[nodeId] == null) {
                throw UiAutomationException("NODE_NOT_FOUND", "node_id does not exist in snapshot")
            }

            // 校验和执行使用同一个 root，避免“校验完成后重新取 root”留下状态切换窗口。
            withRoot { root ->
                val current = readTree(root)
                if (current.fingerprint != expected.fingerprint) {
                    invalidateSnapshot()
                    throw staleSnapshot("UI changed after the snapshot was created")
                }
                val ref = current.refs[nodeId]
                    ?: throw staleSnapshot("target node no longer exists")
                val node = resolveNode(root, ref.path)
                    ?: throw staleSnapshot("target node path no longer exists")
                try {
                    if (nodeSignature(node) != ref.signature) {
                        invalidateSnapshot()
                        throw staleSnapshot("target node changed after the snapshot was created")
                    }
                    // Android 动作一旦开始就可能改变界面，即使随后取消或系统返回失败也不再复用旧 snapshot。
                    invalidateSnapshot()
                    action(node)
                } finally {
                    if (node !== root) {
                        node.recycle()
                    }
                }
            }
        }

    private fun performNodeAction(
        node: AccessibilityNodeInfo,
        action: Int,
        arguments: Bundle?,
    ): ActionResult {
        val accepted = if (arguments == null) {
            node.performAction(action)
        } else {
            node.performAction(action, arguments)
        }
        if (!accepted) {
            throw UiAutomationException(
                "ACTION_FAILED",
                "Android rejected the requested accessibility action",
                retryable = true,
            )
        }
        return ActionResult(success = true)
    }

    private fun pointPath(x: Int, y: Int): Path =
        Path().apply {
            moveTo(x.toFloat(), y.toFloat())
            // 部分 Android 版本会拒绝严格退化为单点的 Path；极小偏移保持点击语义又能通过校验。
            lineTo(x + 0.5f, y + 0.5f)
        }

    private fun singleStroke(path: Path, durationMs: Long): GestureDescription =
        GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()

    // durationMs 是整个手势（含多笔之间的间隔）的总时长，用来计算系统回调的等待上限。
    private suspend fun dispatchGesture(gesture: GestureDescription, durationMs: Long): ActionResult {
        val service = requireService()

        // dispatchGesture 一旦被系统接收就无法可靠撤回。请求取消时也不能立即释放 operationMutex，
        // 否则下一条动作可能与仍在物理执行的手势重叠。这里忽略父协程取消直到系统回调，
        // 但用“声明手势时长 + grace”做硬上限，避免异常系统实现永远不回调时占住 UI lane。
        invalidateSnapshot()
        val completion = CompletableDeferred<Boolean>()
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                completion.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                completion.complete(false)
            }
        }
        val completed = withContext(NonCancellable) {
            // “提交手势 → 等待系统安全边界”必须是同一个 non-cancellable 区间。
            // 这样即使未来在此处增加挂起点，也不会出现手势已提交但 UI lane 提前释放的窗口。
            if (!service.dispatchGesture(gesture, callback, null)) {
                completion.complete(false)
            }
            withTimeoutOrNull(durationMs + GESTURE_CALLBACK_GRACE_MS) {
                completion.await()
            } ?: false
        }
        if (!completed) {
            throw UiAutomationException(
                "ACTION_FAILED",
                "Android cancelled or rejected the gesture",
                retryable = true,
            )
        }
        return ActionResult(success = true)
    }

    private fun readCurrentTree(): TreeState =
        withRoot(::readTree)

    private fun readTree(root: AccessibilityNodeInfo): TreeState {
        val nodes = ArrayList<UiNode>()
        val refs = LinkedHashMap<Int, NodeRef>()
        val queue = ArrayDeque<PendingNode>()
        queue.addLast(
            PendingNode(
                node = root,
                nodeId = 1,
                parentId = null,
                path = emptyList(),
                owned = false,
            ),
        )
        var nextNodeId = 2
        var truncated = false

        try {
            while (queue.isNotEmpty()) {
                val pending = queue.removeFirst()
                try {
                    val childIds = ArrayList<Int>(pending.node.childCount)
                    // 密码控件不只遮蔽自身文本，也不展开子树，避免厂商控件把敏感内容暴露在后代节点。
                    if (!pending.node.isPassword) {
                        for (childIndex in 0 until pending.node.childCount) {
                            val child = pending.node.getChild(childIndex) ?: continue
                            if (nextNodeId > MAX_NODES) {
                                truncated = true
                                child.recycle()
                                continue
                            }
                            val childId = nextNodeId++
                            childIds += childId
                            queue.addLast(
                                PendingNode(
                                    node = child,
                                    nodeId = childId,
                                    parentId = pending.nodeId,
                                    path = pending.path + childIndex,
                                    owned = true,
                                ),
                            )
                        }
                    }

                    nodes += projectNode(
                        node = pending.node,
                        nodeId = pending.nodeId,
                        parentId = pending.parentId,
                        children = childIds,
                    )
                    refs[pending.nodeId] = NodeRef(
                        path = pending.path,
                        signature = nodeSignature(pending.node),
                    )
                } finally {
                    if (pending.owned) {
                        pending.node.recycle()
                    }
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                val pending = queue.removeFirst()
                if (pending.owned) {
                    pending.node.recycle()
                }
            }
        }

        val result = UiSnapshotResult(
            snapshotId = "",
            packageName = root.packageName?.toString(),
            windowId = root.windowId,
            truncated = truncated,
            nodes = nodes,
        )
        return TreeState(
            result = result,
            refs = refs,
            fingerprint = treeFingerprint(result),
        )
    }

    private fun projectNode(
        node: AccessibilityNodeInfo,
        nodeId: Int,
        parentId: Int?,
        children: List<Int>,
    ): UiNode {
        val bounds = nodeBounds(node)
        val password = node.isPassword
        // 安全优先：密码值本身及其派生信息都不进入 snapshot/signature/fingerprint。
        // 因此“仅密码内容变化”不会单独触发 STALE_SNAPSHOT；边界/状态/结构变化仍会触发。
        return UiNode(
            nodeId = nodeId,
            parentId = parentId,
            children = children,
            text = if (password) null else node.text?.toString(),
            contentDescription = if (password) null else node.contentDescription?.toString(),
            className = node.className?.toString(),
            viewId = node.viewIdResourceName,
            packageName = node.packageName?.toString(),
            bounds = bounds,
            clickable = node.isClickable,
            editable = node.isEditable,
            scrollable = node.isScrollable,
            enabled = node.isEnabled,
            selected = node.isSelected,
            focused = node.isFocused,
            checked = node.isChecked,
            password = password,
        )
    }

    private fun nodeBounds(node: AccessibilityNodeInfo): UiBounds {
        val bounds = Rect().also(node::getBoundsInScreen)
        return normalizeUiBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun nodeSignature(node: AccessibilityNodeInfo): String {
        val bounds = nodeBounds(node)
        val password = node.isPassword
        return listOf(
            node.className?.toString().orEmpty(),
            node.viewIdResourceName.orEmpty(),
            node.packageName?.toString().orEmpty(),
            if (password) "" else node.text?.toString().orEmpty(),
            if (password) "" else node.contentDescription?.toString().orEmpty(),
            "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}",
            node.isClickable.toString(),
            node.isEditable.toString(),
            node.isScrollable.toString(),
            node.isEnabled.toString(),
            node.isSelected.toString(),
            node.isFocused.toString(),
            node.isChecked.toString(),
            password.toString(),
            node.childCount.toString(),
        ).joinToString(separator = "\u001f")
    }

    private fun treeFingerprint(result: UiSnapshotResult): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun update(value: String) {
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }

        update(result.packageName.orEmpty())
        update(result.windowId.toString())
        update(result.truncated.toString())
        result.nodes.forEach { node ->
            update(node.nodeId.toString())
            update(node.parentId?.toString().orEmpty())
            update(node.children.joinToString(","))
            update(node.text.orEmpty())
            update(node.contentDescription.orEmpty())
            update(node.className.orEmpty())
            update(node.viewId.orEmpty())
            update(node.packageName.orEmpty())
            update("${node.bounds.left},${node.bounds.top},${node.bounds.right},${node.bounds.bottom}")
            update(node.clickable.toString())
            update(node.editable.toString())
            update(node.scrollable.toString())
            update(node.enabled.toString())
            update(node.selected.toString())
            update(node.focused.toString())
            update(node.checked.toString())
            update(node.password.toString())
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun resolveNode(root: AccessibilityNodeInfo, path: List<Int>): AccessibilityNodeInfo? {
        var current = root
        var ownsCurrent = false
        for (childIndex in path) {
            val next = current.getChild(childIndex)
            if (next == null) {
                if (ownsCurrent) current.recycle()
                return null
            }
            if (ownsCurrent) current.recycle()
            current = next
            ownsCurrent = true
        }
        return current
    }

    private fun requireService(): AgentDockAccessibilityService =
        AccessibilityServiceHolder.service
            ?: throw UiAutomationException(
                "ACCESSIBILITY_NOT_ENABLED",
                "AgentDock accessibility service is not enabled",
            )

    private fun <T> withRoot(block: (AccessibilityNodeInfo) -> T): T {
        val root = requireService().rootInActiveWindow
            ?: throw UiAutomationException(
                "UI_UNAVAILABLE",
                "active window has no accessibility root",
                retryable = true,
            )
        return try {
            block(root)
        } finally {
            root.recycle()
        }
    }

    private fun staleSnapshot(message: String) =
        UiAutomationException("STALE_SNAPSHOT", message, retryable = true)

    private data class SnapshotState(
        val snapshotId: String,
        val fingerprint: String,
        val refs: Map<Int, NodeRef>,
    )

    private data class TreeState(
        val result: UiSnapshotResult,
        val refs: Map<Int, NodeRef>,
        val fingerprint: String,
    )

    private data class NodeRef(
        val path: List<Int>,
        val signature: String,
    )

    private data class PendingNode(
        val node: AccessibilityNodeInfo,
        val nodeId: Int,
        val parentId: Int?,
        val path: List<Int>,
        val owned: Boolean,
    )

    private sealed interface ScreenshotOutcome {
        data class Success(val screenshot: AccessibilityService.ScreenshotResult) : ScreenshotOutcome
        data class Failure(val code: Int) : ScreenshotOutcome
    }

    companion object {
        private const val TAP_DURATION_MS = 50L
        private const val DOUBLE_TAP_GAP_MS = 100L
        private const val MAX_NODES = 500
        private const val GESTURE_CALLBACK_GRACE_MS = 2_000L
        private const val ACTIVITY_PROXY_START_TIMEOUT_MS = 2_000L
        private const val ACTIVITY_START_CONFIRM_TIMEOUT_MS = 3_000L
        private const val ACTIVITY_START_POLL_MS = 50L
        private const val SCREENSHOT_TIMEOUT_MS = 5_000L
        private const val SCREEN_WAKE_TIMEOUT_MS = 3_000L
        private const val SCREEN_WAKE_LOCK_TIMEOUT_MS = 5_000L
        private const val WAKE_LOCK_SETTLE_MS = 750L
        private const val SCREEN_STATE_POLL_MS = 50L
        private const val SCREEN_WAKE_STABLE_MS = 250L
        private const val KEYGUARD_STATE_SETTLE_MS = 750L
        private const val MAX_SCREENSHOT_BYTES = 2 shl 20
    }
}

internal fun normalizeUiBounds(left: Int, top: Int, right: Int, bottom: Int): UiBounds {
    // 部分系统/厂商虚拟节点会用倒置坐标表示“当前没有可用屏幕区域”。
    // 保留节点结构，但把这类无效几何归一化为空矩形，避免一个节点拖垮整棵 UI Tree。
    if (right < left || bottom < top) {
        return UiBounds(0, 0, 0, 0)
    }
    return UiBounds(left, top, right, bottom)
}

internal sealed interface KeyAction {
    data class Global(val action: Int) : KeyAction
    data object ImeEnter : KeyAction
    data class Volume(val direction: Int) : KeyAction
    data class Unavailable(val reason: String) : KeyAction
}

/** 计算 input.text 最终写入的文本；hint 文本不是真实内容，追加时视为空。 */
internal fun composeInputText(mode: String, existing: String?, showingHint: Boolean, addition: String): String =
    when (mode) {
        "append" -> (if (showingHint) "" else existing.orEmpty()) + addition
        "replace" -> addition
        else -> throw UiAutomationException("INVALID_REQUEST", "mode must be replace or append")
    }

/**
 * 把固定按键名映射到 Android 能力。系统版本不支持时返回 Unavailable 而不是静默降级：
 * 调用方需要知道这台设备确实做不到，而不是以为按键已经生效。
 * 版本判断走 sdkInt 参数以便单元测试，lint 无法识别这种守卫，因此显式抑制 InlinedApi。
 */
@SuppressLint("InlinedApi")
internal fun resolveKeyAction(key: String, sdkInt: Int): KeyAction =
    when (key) {
        "back" -> KeyAction.Global(AccessibilityService.GLOBAL_ACTION_BACK)
        "home" -> KeyAction.Global(AccessibilityService.GLOBAL_ACTION_HOME)
        "recents" -> KeyAction.Global(AccessibilityService.GLOBAL_ACTION_RECENTS)
        "notifications" -> KeyAction.Global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> KeyAction.Global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
        "lock_screen" -> if (sdkInt >= Build.VERSION_CODES.P) {
            KeyAction.Global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            KeyAction.Unavailable("lock_screen requires Android 9 or newer")
        }
        // ACTION_IME_ENTER 是 Android 11 引入的标准 Accessibility 动作，等价于软键盘的回车/搜索/发送键。
        "enter" -> if (sdkInt >= Build.VERSION_CODES.R) {
            KeyAction.ImeEnter
        } else {
            KeyAction.Unavailable("enter requires Android 11 or newer")
        }
        "volume_up" -> KeyAction.Volume(AudioManager.ADJUST_RAISE)
        "volume_down" -> KeyAction.Volume(AudioManager.ADJUST_LOWER)
        "volume_mute" -> KeyAction.Volume(AudioManager.ADJUST_TOGGLE_MUTE)
        else -> throw UiAutomationException("INVALID_REQUEST", "unsupported key $key")
    }
