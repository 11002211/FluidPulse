package com.pulsecapsule.oppo

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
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
        if (pkg == packageName) return

        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        // 1. Gelen Arama / Aktif Görüşme
        if (notif.category == Notification.CATEGORY_CALL || pkg.contains("incallui") || pkg.contains("dialer")) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Arama"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            CapsuleStateBus.callText = if (text.isNotEmpty()) "$title • $text" else title
            CapsuleStateBus.callExpiresAt = System.currentTimeMillis() + 8000L
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        // 2. İndirme İlerleme Çubuğu (Chrome, Play Store, Telegram vb.)
        val pMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val pCur = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        if (pMax > 0 && pCur in 0..pMax) {
            val pct = ((pCur * 100f) / pMax).toInt().coerceIn(0, 100)
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "İndiriliyor"
            CapsuleStateBus.downloadTitle = title
            CapsuleStateBus.downloadProgress = pct
            CapsuleStateBus.downloadExpiresAt = System.currentTimeMillis() + 4500L
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        if (sbn.isOngoing) return

        // 3. Normal / VIP Mesaj Bildirimi + Gerçek Uygulama İkonu
        if (CapsulePrefs.isShowNotifs(this)) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            if (title.isNotEmpty() || text.isNotEmpty()) {
                val vipKeys = CapsulePrefs.getVipKeywords(this)
                    .split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                val combinedLower = "$title $text".lowercase()
                val isVip = vipKeys.any { combinedLower.contains(it) }

                val baseHideMs = (CapsulePrefs.getAutoHideSec(this).coerceAtLeast(3)) * 1000L
                val hideMs = if (isVip) baseHideMs * 2 else baseHideMs

                CapsuleStateBus.notifTitle = title
                CapsuleStateBus.notifText = text
                CapsuleStateBus.notifPkg = pkg
                CapsuleStateBus.notifIcon = loadAppIconBitmap(pkg)
                CapsuleStateBus.notifAccentColor = if (isVip) 0xFFF59E0B.toInt() else appAccentColor(pkg)
                CapsuleStateBus.notifIsVip = isVip
                CapsuleStateBus.notifIntent = notif.contentIntent
                CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + hideMs
                CapsuleStateBus.notifyChanged(triggerReveal = true)

                if (CapsulePrefs.isCancelSysNotif(this) && CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
                    try {
                        cancelNotification(sbn.key)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun appAccentColor(pkg: String): Int = when {
        pkg.contains("whatsapp") -> 0xFF25D366.toInt()
        pkg.contains("instagram") -> 0xFFE1306C.toInt()
        pkg.contains("telegram") -> 0xFF229ED9.toInt()
        pkg.contains("gm") || pkg.contains("mail") -> 0xFFEA4335.toInt()
        pkg.contains("messaging") || pkg.contains("mms") -> 0xFF38BDF8.toInt()
        else -> 0xFF38BDF8.toInt()
    }

    private fun loadAppIconBitmap(pkg: String): Bitmap? {
        return try {
            val d: Drawable = packageManager.getApplicationIcon(pkg)
            if (d is BitmapDrawable && d.bitmap != null) {
                Bitmap.createScaledBitmap(d.bitmap, 64, 64, true)
            } else {
                val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                d.setBounds(0, 0, canvas.width, canvas.height)
                d.draw(canvas)
                bmp
            }
        } catch (_: Exception) {
            null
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
                val wasPlaying = CapsuleStateBus.isPlaying
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged(triggerReveal = wasPlaying, isTrackChange = false)
                return
            }
            val ctrl = controllers.firstOrNull { it.packageName == "com.spotify.music" }
                ?: controllers.firstOrNull()

            if (ctrl == null) {
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged(triggerReveal = false, isTrackChange = false)
                return
            }

            val prevTitle = CapsuleStateBus.trackTitle
            val prevPlaying = CapsuleStateBus.isPlaying
            val pb = ctrl.playbackState
            val nowPlaying = pb?.state == PlaybackState.STATE_PLAYING

            CapsuleStateBus.activeController = ctrl
            CapsuleStateBus.isPlaying = nowPlaying
            if (pb != null) {
                CapsuleStateBus.trackPositionMs = pb.position.coerceAtLeast(0L)
                CapsuleStateBus.trackPosUpdatedAt = if (pb.lastPositionUpdateTime > 0L) pb.lastPositionUpdateTime else SystemClock.elapsedRealtime()
                CapsuleStateBus.playbackSpeed = if (pb.playbackSpeed > 0f) pb.playbackSpeed else 1f
            }

            val meta = ctrl.metadata
            var newTitle = prevTitle
            if (meta != null) {
                newTitle = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                CapsuleStateBus.trackTitle = newTitle
                CapsuleStateBus.trackArtist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                CapsuleStateBus.trackDurationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
                CapsuleStateBus.albumArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            }
            val trackChanged = newTitle.isNotEmpty() && newTitle != prevTitle
            val startedPlaying = nowPlaying && !prevPlaying
            CapsuleStateBus.notifyChanged(triggerReveal = trackChanged || startedPlaying, isTrackChange = trackChanged)
        }
    }
}
