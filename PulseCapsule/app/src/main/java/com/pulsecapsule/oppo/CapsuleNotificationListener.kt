package com.pulsecapsule.oppo

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class CapsuleNotificationListener : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        updateFromControllers(list)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, CapsuleNotificationListener::class.java)
            sessionManager?.addOnActiveSessionsChangedListener(sessionsListener, comp)
            updateFromControllers(sessionManager?.getActiveSessions(comp))
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == "com.spotify.music") {
            refreshNow(this)
            return
        }
        if (pkg == packageName || sbn.isOngoing) return

        if (CapsulePrefs.isShowNotifs(this)) {
            val extras = sbn.notification?.extras ?: return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            if (title.isNotEmpty() || text.isNotEmpty()) {
                CapsuleStateBus.notifTitle = title
                CapsuleStateBus.notifText = text
                CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + 5500L
                CapsuleStateBus.notifyChanged()

                if (CapsulePrefs.isCancelSysNotif(this) && CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
                    try {
                        cancelNotification(sbn.key)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        fun refreshNow(context: Context) {
            try {
                val sm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(context, CapsuleNotificationListener::class.java)
                updateFromControllers(sm.getActiveSessions(comp))
            } catch (_: Exception) {
            }
        }

        private fun updateFromControllers(controllers: List<MediaController>?) {
            if (controllers.isNullOrEmpty()) {
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged()
                return
            }
            val ctrl = controllers.firstOrNull { it.packageName == "com.spotify.music" }
                ?: controllers.firstOrNull()

            if (ctrl == null) {
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged()
                return
            }

            CapsuleStateBus.activeController = ctrl
            CapsuleStateBus.isPlaying = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
            val meta = ctrl.metadata
            if (meta != null) {
                CapsuleStateBus.trackTitle = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                CapsuleStateBus.trackArtist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                CapsuleStateBus.albumArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            }
            CapsuleStateBus.notifyChanged()
        }
    }
}
