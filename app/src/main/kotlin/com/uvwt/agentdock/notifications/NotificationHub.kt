package com.uvwt.agentdock.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.uvwt.agentdock.accessibility.UiAutomationException
import com.uvwt.agentdock.runtime.MAX_NOTIFICATION_ITEMS
import com.uvwt.agentdock.runtime.NotificationEntry
import com.uvwt.agentdock.runtime.NotificationListResult
import com.uvwt.agentdock.runtime.NotificationWaitCall
import com.uvwt.agentdock.runtime.NotificationWaitResult
import com.uvwt.agentdock.runtime.isValidPackageName
import com.uvwt.agentdock.runtime.RuntimeCapabilityStatus
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 通知能力的设备侧入口。
 *
 * - notification.list：读取系统当前仍在通知栏中的通知（系统本身持有的状态，AgentDock 不另存）。
 * - notification.wait：等待“调用开始之后”到达的下一条通知。SharedFlow 不 replay，没有等待者时
 *   新通知直接丢弃，因此不会形成离线缓存或通知历史；这是在请求—响应协议内实现“推送”的方式。
 */
internal object NotificationHub {
    @Volatile
    private var listener: AgentDockNotificationListener? = null

    private val posted = MutableSharedFlow<NotificationEntry>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    fun isConnected(): Boolean = listener != null

    internal fun attach(service: AgentDockNotificationListener) {
        listener = service
        RuntimeCapabilityStatus.setNotificationAccessEnabled(true)
    }

    internal fun detach(service: AgentDockNotificationListener) {
        if (listener === service) {
            listener = null
            RuntimeCapabilityStatus.setNotificationAccessEnabled(false)
        }
    }

    internal fun onPosted(service: AgentDockNotificationListener, notification: StatusBarNotification) {
        if (!shouldReport(notification.toCandidate(service.packageName), forWait = true)) return
        posted.tryEmit(notification.toEntry())
    }

    fun list(): NotificationListResult {
        val service = requireListener()
        val active = service.activeNotifications.orEmpty()
            .filter { shouldReport(it.toCandidate(service.packageName), forWait = false) }
            .sortedByDescending { it.postTime }
            .map { it.toEntry() }
        return NotificationListResult(
            notifications = active.take(MAX_NOTIFICATION_ITEMS),
            truncated = active.size > MAX_NOTIFICATION_ITEMS,
        )
    }

    suspend fun waitNext(call: NotificationWaitCall): NotificationWaitResult {
        requireListener()
        val entry = withTimeoutOrNull(call.timeoutMs) {
            posted.first { call.packageName == null || it.packageName == call.packageName }
        } ?: throw UiAutomationException(
            "NOTIFICATION_WAIT_TIMEOUT",
            "no matching notification arrived within ${call.timeoutMs} ms",
            retryable = true,
        )
        return NotificationWaitResult(notification = entry)
    }

    private fun requireListener(): AgentDockNotificationListener =
        listener ?: throw UiAutomationException(
            "NOTIFICATION_ACCESS_NOT_ENABLED",
            "AgentDock notification access is not enabled",
        )
}

internal data class NotificationCandidate(
    val packageName: String,
    val ownPackage: String,
    val groupSummary: Boolean,
    val ongoing: Boolean,
)

/**
 * 不上报 AgentDock 自己的前台服务通知和分组摘要（内容与子通知重复）。
 * wait 还跳过常驻通知：媒体播放、下载进度会高频更新，会淹没真正的新消息（例如验证码）。
 */
internal fun shouldReport(candidate: NotificationCandidate, forWait: Boolean): Boolean =
    candidate.packageName != candidate.ownPackage &&
        isValidPackageName(candidate.packageName) &&
        !candidate.groupSummary &&
        !(forWait && candidate.ongoing)

private const val MAX_NOTIFICATION_TEXT = 2_000

internal fun limitNotificationText(value: CharSequence?): String? =
    value?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NOTIFICATION_TEXT)

private fun StatusBarNotification.toCandidate(ownPackage: String) =
    NotificationCandidate(
        packageName = packageName,
        ownPackage = ownPackage,
        groupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        ongoing = isOngoing,
    )

private fun StatusBarNotification.toEntry(): NotificationEntry {
    val extras = notification.extras
    return NotificationEntry(
        key = key,
        packageName = packageName,
        title = limitNotificationText(extras.getCharSequence(Notification.EXTRA_TITLE)),
        // 展开样式的长文本比折叠摘要更完整，例如验证码短信常只在 big text 中给出全文。
        text = limitNotificationText(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT),
        ),
        subText = limitNotificationText(extras.getCharSequence(Notification.EXTRA_SUB_TEXT)),
        postedAtMs = postTime,
        ongoing = isOngoing,
        category = notification.category,
    )
}
