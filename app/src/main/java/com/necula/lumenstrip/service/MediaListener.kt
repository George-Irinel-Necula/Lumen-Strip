package com.necula.lumenstrip.service

import android.service.notification.NotificationListenerService
import com.necula.lumenstrip.LumenApplication

/**
 * Exists so Android lets NeoLumen see which song is playing (media sessions need
 * notification access). Notifications themselves are ignored.
 */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() {
        (applicationContext as LumenApplication).controller.music.refresh()
    }
}
