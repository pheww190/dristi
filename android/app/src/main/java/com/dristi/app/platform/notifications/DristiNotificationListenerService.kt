package com.dristi.app.platform.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

data class ActiveNotificationInfo(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val isClearable: Boolean,
)

class DristiNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
        _connected.value = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        _connected.value = false
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        _connected.value = false
        super.onDestroy()
    }

    private fun readActive(limit: Int): List<ActiveNotificationInfo> {
        val current: Array<StatusBarNotification> = activeNotifications ?: return emptyList()
        return current
            .sortedByDescending { it.postTime }
            .take(limit)
            .map { sbn ->
                val extras = sbn.notification?.extras
                ActiveNotificationInfo(
                    key = sbn.key,
                    packageName = sbn.packageName.orEmpty(),
                    title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                    text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
                    postedAt = sbn.postTime,
                    isClearable = sbn.isClearable,
                )
            }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<DristiNotificationListenerService>? = null

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun listNotifications(limit: Int): List<ActiveNotificationInfo>? {
            val service = instanceRef?.get() ?: return null
            return service.readActive(limit)
        }

        fun dismissNotification(key: String): Boolean {
            val service = instanceRef?.get() ?: return false
            service.cancelNotification(key)
            return true
        }
    }
}
