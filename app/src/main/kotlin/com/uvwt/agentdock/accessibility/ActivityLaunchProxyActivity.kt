package com.uvwt.agentdock.accessibility

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred

/**
 * OEM background-activity restrictions can silently reject cross-app launches from a service.
 *
 * This internal, transparent Activity first becomes visible in AgentDock's own task and then launches the
 * already-validated target Intent. It is not exported and accepts only an in-process one-shot token.
 */
class ActivityLaunchProxyActivity : Activity() {
    private var requestToken: String = ""
    private var launched = false
    private var activeReference: WeakReference<ActivityLaunchProxyActivity>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestToken = intent.getStringExtra(EXTRA_REQUEST_TOKEN).orEmpty()
        if (!ActivityLaunchCoordinator.isCurrent(requestToken)) {
            finish()
            return
        }
        activeReference = WeakReference(this).also(active::set)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (launched || !ActivityLaunchCoordinator.isCurrent(requestToken)) return
        launched = true

        val target = ActivityLaunchCoordinator.target(requestToken)
        if (target == null) {
            finishWith(ActivityLaunchSignal.Error("launch target is unavailable"))
            return
        }

        try {
            startActivity(target)
            finishWith(ActivityLaunchSignal.Dispatched)
        } catch (error: RuntimeException) {
            finishWith(ActivityLaunchSignal.Error(error.message.orEmpty()))
        }
    }

    override fun onDestroy() {
        activeReference?.let { active.compareAndSet(it, null) }
        super.onDestroy()
    }

    private fun finishWith(signal: ActivityLaunchSignal) {
        ActivityLaunchCoordinator.complete(requestToken, signal)
        finish()
    }

    companion object {
        const val EXTRA_REQUEST_TOKEN = "request_token"
        private val active = AtomicReference<WeakReference<ActivityLaunchProxyActivity>?>(null)

        fun finishRequest(token: String) {
            active.get()?.get()?.takeIf { it.requestToken == token }?.finish()
        }
    }
}

internal sealed interface ActivityLaunchSignal {
    data object Dispatched : ActivityLaunchSignal
    data class Error(val message: String) : ActivityLaunchSignal
}

internal data class PendingActivityLaunch(
    val token: String,
    val target: Intent,
    val result: CompletableDeferred<ActivityLaunchSignal>,
)

internal object ActivityLaunchCoordinator {
    private val pending = AtomicReference<PendingActivityLaunch?>(null)

    fun begin(target: Intent): PendingActivityLaunch {
        val created = PendingActivityLaunch(
            token = UUID.randomUUID().toString(),
            target = Intent(target),
            result = CompletableDeferred(),
        )
        check(pending.compareAndSet(null, created)) { "an activity launch request is already active" }
        return created
    }

    fun isCurrent(token: String): Boolean =
        token.isNotEmpty() && pending.get()?.token == token

    fun target(token: String): Intent? {
        val current = pending.get() ?: return null
        return if (current.token == token) Intent(current.target) else null
    }

    fun complete(token: String, signal: ActivityLaunchSignal) {
        val current = pending.get() ?: return
        if (current.token != token || !pending.compareAndSet(current, null)) return
        current.result.complete(signal)
    }

    fun cancel(request: PendingActivityLaunch) {
        if (pending.compareAndSet(request, null)) {
            request.result.cancel()
        }
    }
}
