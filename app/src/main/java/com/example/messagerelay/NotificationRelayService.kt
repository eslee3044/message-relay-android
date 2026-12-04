package com.example.messagerelay

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class NotificationRelayService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastNotificationContent = ConcurrentHashMap<String, String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val store = RelayStore(applicationContext)
        if (!store.isRunning()) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = bigText.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        }.ifBlank {
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.joinToString("\n") { it.toString() }
                .orEmpty()
        }
        if (title.isBlank() && text.isBlank()) return

        val sender = appLabel(sbn.packageName)
        val relayBody = listOf(title, text)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
        val fingerprint = "$title\u0000$text"
        if (lastNotificationContent.put(sbn.key, fingerprint) == fingerprint) return
        // Package names remain available only for internal rule matching.
        val searchableSender = "${sbn.packageName} $sender $title"

        serviceScope.launch {
            store.rules()
                .filter { it.matches(SourceType.NOTIFICATION, searchableSender, relayBody) }
                .forEach {
                    RelayDispatcher.forward(
                        applicationContext,
                        store,
                        it,
                        SourceType.NOTIFICATION,
                        sender,
                        relayBody
                    )
                }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        lastNotificationContent.remove(sbn.key)
    }

    @Suppress("DEPRECATION")
    private fun appLabel(packageName: String): String = runCatching {
        val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(applicationInfo).toString()
    }.getOrElse {
        getString(R.string.unknown_app)
    }

    override fun onDestroy() {
        lastNotificationContent.clear()
        serviceScope.cancel()
        super.onDestroy()
    }
}
