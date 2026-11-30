package com.uvwt.agentdock.accessibility

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager

/**
 * 只负责让 Android 把屏幕点亮，不尝试解除 Keyguard。
 *
 * Android 8.1+ 使用 setTurnScreenOn/setShowWhenLocked；minSdk=26 的唯一兼容分支使用等价旧 Window flag。
 * Activity 保持极短生命周期，避免把 AgentDock 自身留在前台，也不持有 WakeLock。
 */
class ScreenWakeActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val finishTimeout = Runnable(::finish)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        handler.postDelayed(finishTimeout, MAX_ACTIVITY_LIFETIME_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: false
        if (interactive) {
            finish()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(finishTimeout)
        super.onDestroy()
    }

    private companion object {
        const val MAX_ACTIVITY_LIFETIME_MS = 3_500L
    }
}
