package dev.tenshell.hub

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** What the apps announce. */
class Notices : NotificationListenerService() {
    override fun onListenerConnected() { live = this; changed?.invoke() }
    override fun onListenerDisconnected() { live = null }
    override fun onNotificationPosted(n: StatusBarNotification) { changed?.invoke() }
    override fun onNotificationRemoved(n: StatusBarNotification) { changed?.invoke() }

    companion object {
        private var live: Notices? = null
        var changed: (() -> Unit)? = null

        fun active(): List<StatusBarNotification> = try { live?.activeNotifications?.filter { n ->
            val f = n.notification.flags
            !n.isOngoing && f and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE) == 0
        } } catch (e: RuntimeException) { null } ?: emptyList()

        fun remove(key: String) { live?.cancelNotification(key) }
    }
}
