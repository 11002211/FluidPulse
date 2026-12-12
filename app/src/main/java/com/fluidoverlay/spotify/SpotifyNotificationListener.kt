package com.fluidoverlay.spotify

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class SpotifyNotificationListener : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateFromControllers(controllers)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, SpotifyNotificationListener::class.java)
            sessionManager?.addOnActiveSessionsChangedListener(sessionsListener, comp)
            updateFromControllers(sessionManager?.getActiveSessions(comp))
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn?.packageName == "com.spotify.music") {
            refreshNow(this)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.packageName == "com.spotify.music") {
            refreshNow(this)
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
                val comp = ComponentName(context, SpotifyNotificationListener::class.java)
                updateFromControllers(sm.getActiveSessions(comp))
            } catch (_: Exception) {
            }
        }

        private fun updateFromControllers(controllers: List<MediaController>?) {
            if (controllers.isNullOrEmpty()) {
                AudioStateBus.isSpotifyPlaying = false
                return
            }
            val spotifyCtrl = controllers.firstOrNull { it.packageName == "com.spotify.music" }
                ?: controllers.firstOrNull()

            if (spotifyCtrl == null) {
                AudioStateBus.isSpotifyPlaying = false
                return
            }

            val meta = spotifyCtrl.metadata
            val state = spotifyCtrl.playbackState
            val playing = state?.state == PlaybackState.STATE_PLAYING

            AudioStateBus.isSpotifyPlaying = playing
            if (meta != null) {
                AudioStateBus.trackTitle = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                AudioStateBus.trackArtist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                AudioStateBus.albumArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            }
        }
    }
}
