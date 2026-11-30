package com.uvwt.agentdock.notifications

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * 只有用户在系统“通知使用权”里显式授权后系统才会绑定本服务；这是独立于 Accessibility 的授权，
 * 撤销后 notification.* 立即返回 NOTIFICATION_ACCESS_NOT_ENABLED。
 */
internal class AgentDockNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationHub.attach(this)
    }

    override fun onListenerDisconnected() {
        NotificationHub.detach(this)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(notification: StatusBarNotification?) {
        notification?.let { NotificationHub.onPosted(this, it) }
    }
}
