package com.uvwt.agentdock.accessibility

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred

/**
 * requestDismissKeyguard 必须由一个真正可见的 Activity 发起。
 *
 * 这个 Activity 只把请求交给 Android 系统：AgentDock 不读取、保存、注入 PIN/密码/图案，
 * 也不通过 Accessibility 操作系统认证 UI。安全 Keyguard 需要认证时，由 Android UI 和用户完成。
 */
class KeyguardDismissActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var requestToken: String = ""
    private var dismissRequested = false
    private var activeReference: WeakReference<KeyguardDismissActivity>? = null

    private val focusTimeout = Runnable {
        if (!dismissRequested) {
            KeyguardDismissCoordinator.complete(requestToken, KeyguardDismissSignal.Error)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestToken = intent.getStringExtra(EXTRA_REQUEST_TOKEN).orEmpty()
        if (!KeyguardDismissCoordinator.isCurrent(requestToken)) {
            finish()
            return
        }

        // 已通过 device.dismiss_keyguard 的 screen_on 前置检查；这里只防止用户认证过程中
        // 因系统屏幕超时再次熄屏，不承担唤醒职责。
        // Keep this aligned with the PhoneDock path that has already been exercised on MIUI.
        // Do not use deprecated DISMISS_KEYGUARD/TURN_SCREEN_ON flags here: requestDismissKeyguard is the
        // authoritative API, and device.wake owns screen-on semantics.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        activeReference = WeakReference(this).also(active::set)
        handler.postDelayed(focusTimeout, WINDOW_FOCUS_TIMEOUT_MS)
    }

    override fun onPostResume() {
        super.onPostResume()
        requestDismissIfNeeded()
    }

    private fun requestDismissIfNeeded() {
        if (dismissRequested || !KeyguardDismissCoordinator.isCurrent(requestToken)) return

        // Keyguard/系统认证窗口可能长期占有焦点；依赖 onWindowFocusChanged(true) 会让部分 OEM
        // 永远到不了 requestDismissKeyguard。onPostResume 表示 Activity 已进入前台可交互阶段，
        // 更贴合 requestDismissKeyguard 对“可见 Activity”的要求。
        dismissRequested = true
        handler.removeCallbacks(focusTimeout)
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null) {
            finishWith(KeyguardDismissSignal.Error)
            return
        }

        try {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = finishWith(KeyguardDismissSignal.Dismissed)

                    // cancelled 是 Android 对 dismiss request 的取消结果；不推断成“用户取消认证”。
                    override fun onDismissCancelled() = finishWith(KeyguardDismissSignal.Cancelled)

                    override fun onDismissError() = finishWith(KeyguardDismissSignal.Error)
                },
            )
        } catch (_: RuntimeException) {
            // OEM 可能在 Activity 生命周期边缘直接抛 IllegalStateException/SecurityException。
            finishWith(KeyguardDismissSignal.Error)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(focusTimeout)
        // 每个 Activity 实例持有自己的 WeakReference 包装对象；旧实例销毁时 CAS 不会清掉重建后的新实例。
        activeReference?.let { active.compareAndSet(it, null) }
        super.onDestroy()
    }

    private fun finishWith(signal: KeyguardDismissSignal) {
        KeyguardDismissCoordinator.complete(requestToken, signal)
        finish()
    }

    companion object {
        const val EXTRA_REQUEST_TOKEN = "request_token"
        private const val WINDOW_FOCUS_TIMEOUT_MS = 3_000L
        private val active = AtomicReference<WeakReference<KeyguardDismissActivity>?>(null)

        fun finishRequest(token: String) {
            active.get()?.get()?.takeIf { it.requestToken == token }?.finish()
        }
    }
}

internal sealed interface KeyguardDismissSignal {
    data object Dismissed : KeyguardDismissSignal
    data object Cancelled : KeyguardDismissSignal
    data object Error : KeyguardDismissSignal
}

internal data class PendingKeyguardDismiss(
    val token: String,
    val result: CompletableDeferred<KeyguardDismissSignal>,
)

/** 单进程、单 UI lane 下只允许一个系统 Keyguard 请求在途；token 防止迟到 Activity 回调命中新请求。 */
internal object KeyguardDismissCoordinator {
    private val pending = AtomicReference<PendingKeyguardDismiss?>(null)

    fun begin(): PendingKeyguardDismiss {
        val created = PendingKeyguardDismiss(UUID.randomUUID().toString(), CompletableDeferred())
        check(pending.compareAndSet(null, created)) { "a keyguard dismiss request is already active" }
        return created
    }

    fun isCurrent(token: String): Boolean = token.isNotEmpty() && pending.get()?.token == token

    fun complete(token: String, signal: KeyguardDismissSignal) {
        val current = pending.get() ?: return
        if (current.token != token || !pending.compareAndSet(current, null)) return
        current.result.complete(signal)
    }

    fun cancel(request: PendingKeyguardDismiss) {
        if (pending.compareAndSet(request, null)) {
            // RPC 取消/超时后先摘掉 pending；随后到达的 Android callback 会因 token 不再 current 被安全忽略。
            request.result.cancel()
        }
    }
}
