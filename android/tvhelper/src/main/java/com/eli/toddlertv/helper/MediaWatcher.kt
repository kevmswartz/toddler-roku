package com.eli.toddlertv.helper

import android.service.notification.NotificationListenerService

/**
 * Android runs this while the helper has notification access. It never looks at notifications;
 * the access is what lets the helper see the TV's media sessions. It also answers the phone app.
 */
class MediaWatcher : NotificationListenerService() {
    private var server: HelperServer? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (server == null) {
            server = HelperServer(applicationContext, Media(applicationContext), History(applicationContext)).also { it.start() }
        }
    }

    override fun onListenerDisconnected() {
        stop()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun stop() {
        server?.close()
        server = null
    }
}
