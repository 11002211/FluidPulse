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
    private val otpRegex = Regex("\\b(\\d{4,8})\\b")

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
        } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val pLow = pkg.lowercase()
        val isMediaPkg = pLow == "com.spotify.music" ||
            pLow.contains("youtube") ||
            pLow.contains("music") ||
            pLow.contains("mediacenter") ||
            pLow.contains("soundcloud") ||
            pLow.contains("deezer") ||
            pLow.contains("apple.android.music")

        if (isMediaPkg) {
            refreshNow(this)
            return
        }

        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        // Arama algılama
        if (notif.category == Notification.CATEGORY_CALL || pkg.contains("incallui") || pkg.contains("dialer")) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Arama"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            CapsuleStateBus.callText = if (text.isNotEmpty()) "$title • $text" else title
            CapsuleStateBus.callExpiresAt = System.currentTimeMillis() + 8000L
            CapsulePrefs.appendTimeline(this, "Arama", CapsuleStateBus.callText)
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        // Canlı Etkinlik (Live Activities): Navigasyon, Kurye, Ses Kaydı
        val liveType = detectLiveActivityType(pkg, extras)
        if (liveType > 0) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Canlı Etkinlik"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            CapsuleStateBus.liveActivityType = liveType
            CapsuleStateBus.liveActivityTitle = title
            CapsuleStateBus.liveActivitySub = text
            CapsuleStateBus.liveActivityExpiresAt = System.currentTimeMillis() + 9000L
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        // İndirme Çubuğu: Yalnızca gerçek indirme/tarayıcı/mağaza paketlerini al; medya oynatıcıları kesinlikle hariç tut!
        val isTransportOrMedia = notif.category == Notification.CATEGORY_TRANSPORT ||
            notif.category == Notification.CATEGORY_SERVICE ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            isMediaPkg
        val isDownloadPkg = pLow.contains("download") || pLow.contains("browser") || pLow.contains("chrome") ||
            pLow.contains("firefox") || pLow.contains("opera") || pLow.contains("vending") ||
            pLow.contains("appgallery") || pLow.contains("market") || pLow.contains("files") ||
            pLow.contains("drive")
        val pMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val pCur = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        if (!isTransportOrMedia && isDownloadPkg && pMax > 0 && pCur in 0..pMax) {
            val pct = ((pCur * 100f) / pMax).toInt().coerceIn(0, 100)
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "İndiriliyor"
            CapsuleStateBus.downloadTitle = title
            CapsuleStateBus.downloadProgress = pct
            CapsuleStateBus.downloadExpiresAt = System.currentTimeMillis() + 4500L
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        if (sbn.isOngoing) return
        if (CapsulePrefs.isFocusMode(this)) return
        if (CapsulePrefs.isPackageMuted(this, pkg)) return

        // Uygulama beyaz listesi kontrolü
        val wl = CapsulePrefs.getWhitelistPkgs(this)
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        if (wl.isNotEmpty() && wl.none { pkg.lowercase().contains(it) }) return

        if (CapsulePrefs.isShowNotifs(this)) {
            val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            if (rawTitle.isEmpty() && rawText.isEmpty()) return

            // Akıllı Kod (OTP) Yakalayıcı (Deneysel)
            var foundOtp = ""
            if (CapsulePrefs.isSmartOtpEnabled(this)) {
                val combined = "$rawTitle $rawText"
                val lower = combined.lowercase()
                if (lower.contains("kod") || lower.contains("şifre") || lower.contains("onay") || lower.contains("otp") || lower.contains("code")) {
                    foundOtp = otpRegex.find(combined)?.groupValues?.getOrNull(1) ?: ""
                }
            }
            if (foundOtp.isNotEmpty()) {
                CapsuleStateBus.otpCode = foundOtp
                CapsuleStateBus.otpExpiresAt = System.currentTimeMillis() + 10_000L
            }

            val vipKeys = CapsulePrefs.getVipKeywords(this)
                .split(",")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            val combinedLower = "$rawTitle $rawText".lowercase()
            val isVip = vipKeys.any { combinedLower.contains(it) }

            val masked = CapsulePrefs.isPrivacyMask(this) && !isVip
            val showTitle = if (foundOtp.isNotEmpty()) "Doğrulama Kodu: $foundOtp" else if (masked) appShortName(pkg) else rawTitle
            val showText = if (foundOtp.isNotEmpty()) "Kopyalamak için dokunun" else if (masked) "Yeni Bildirim" else rawText

            val baseHideMs = (CapsulePrefs.getAutoHideSec(this).coerceAtLeast(3)) * 1000L
            val hideMs = if (isVip || foundOtp.isNotEmpty()) baseHideMs * 2 else baseHideMs

            CapsuleStateBus.notifTitle = showTitle
            CapsuleStateBus.notifText = showText
            CapsuleStateBus.notifPkg = pkg
            CapsuleStateBus.notifIcon = loadAppIconBitmap(pkg)
            CapsuleStateBus.notifAccentColor = if (isVip) 0xFF9C7B4C.toInt() else appAccentColor(pkg)
            CapsuleStateBus.notifIsVip = isVip
            CapsuleStateBus.notifIntent = notif.contentIntent
            CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + hideMs

            CapsulePrefs.appendTimeline(this, if (isVip) "VIP" else appShortName(pkg), showTitle)
            CapsuleStateBus.notifyChanged(triggerReveal = true)

            if (CapsulePrefs.isCancelSysNotif(this) && CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
                try { cancelNotification(sbn.key) } catch (_: Exception) {}
            }
        }
    }

    private fun detectLiveActivityType(pkg: String, extras: android.os.Bundle): Int {
        val p = pkg.lowercase()
        val txt = "${extras.getCharSequence(Notification.EXTRA_TITLE) ?: ""} ${extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""}".lowercase()
        return when {
            p.contains("maps") || p.contains("yandex") || p.contains("waze") -> 1
            p.contains("yemeksepeti") || p.contains("getir") || p.contains("trendyol") || txt.contains("kurye") -> 2
            p.contains("recorder") || txt.contains("ses kaydı") || txt.contains("recording") -> 3
            else -> 0
        }
    }

    private fun appShortName(pkg: String): String = when {
        pkg.contains("whatsapp") -> "WhatsApp"
        pkg.contains("instagram") -> "Instagram"
        pkg.contains("telegram") -> "Telegram"
        pkg.contains("gm") || pkg.contains("mail") -> "E-Posta"
        else -> pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }
    }

    private fun appAccentColor(pkg: String): Int = when {
        pkg.contains("whatsapp") -> 0xFF4E7F65.toInt()
        pkg.contains("instagram") -> 0xFF8A566B.toInt()
        pkg.contains("telegram") -> 0xFF4F758F.toInt()
        pkg.contains("gm") || pkg.contains("mail") -> 0xFF8C534E.toInt()
        else -> 0xFF5E748C.toInt()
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
        try { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        fun refreshNow(context: Context) {
            try {
                val sm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(context, CapsuleNotificationListener::class.java)
                updateFromControllers(sm.getActiveSessions(comp), context)
            } catch (_: Exception) {}
        }

        private fun updateFromControllers(controllers: List<MediaController>?, ctx: Context? = null) {
            if (controllers.isNullOrEmpty()) {
                val wasPlaying = CapsuleStateBus.isPlaying
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged(triggerReveal = wasPlaying, isTrackChange = false)
                return
            }
            val ctrl = controllers.firstOrNull { it.packageName == "com.spotify.music" } ?: controllers.firstOrNull()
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

            if (CapsuleStateBus.activeController != ctrl) {
                try {
                    ctrl.registerCallback(object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(state: PlaybackState?) {
                            refreshNow(ctx ?: return)
                        }
                        override fun onMetadataChanged(metadata: MediaMetadata?) {
                            refreshNow(ctx ?: return)
                        }
                    })
                } catch (_: Exception) {}
            }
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
                val rawArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                CapsuleStateBus.albumArt = SafeSystemBridge.scaleArtSafe(rawArt, 256)
            }
            val trackChanged = newTitle.isNotEmpty() && newTitle != prevTitle
            val startedPlaying = nowPlaying && !prevPlaying
            val behavior = ctx?.let { CapsulePrefs.getTrackBehavior(it) } ?: 0
            val shouldReveal = when (behavior) {
                2 -> false // Sessiz mod: sadece büyük adada güncelle
                else -> trackChanged || startedPlaying
            }
            CapsuleStateBus.notifyChanged(triggerReveal = shouldReveal, isTrackChange = trackChanged)
        }
    }
}
