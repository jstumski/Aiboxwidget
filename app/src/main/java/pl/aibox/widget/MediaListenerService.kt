package pl.aibox.widget

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Nadanie dostępu do powiadomień pozwala czytać sesje multimedialne wszystkich aplikacji audio.
 * Usługa służy też do odczytu powiadomienia odtwarzacza, gdy sesja nie podaje okładki.
 */
class MediaListenerService : NotificationListenerService() {

    companion object {
        @Volatile var instance: MediaListenerService? = null
        @Volatile var onChanged: (() -> Unit)? = null
    }

    override fun onListenerConnected() {
        instance = this
        onChanged?.invoke()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isMedia(sbn)) onChanged?.invoke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isMedia(sbn)) onChanged?.invoke()
    }

    private fun isMedia(sbn: StatusBarNotification): Boolean {
        val nt = sbn.notification
        return nt.category == "transport" ||
            nt.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            (nt.extras.getString(Notification.EXTRA_TEMPLATE) ?: "").endsWith("MediaStyle")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
