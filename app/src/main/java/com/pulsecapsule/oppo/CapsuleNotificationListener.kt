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
        updateFromControllers(list, applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, CapsuleNotificationListener::class.java)
            sessionManager?.addOnActiveSessionsChangedListener(sessionsListener, comp)
            updateFromControllers(sessionManager?.getActiveSessions(comp), applicationContext)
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

        if (sbn.notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true || (isMediaPkg && sbn.isOngoing)) {
            refreshNow(this)
            return
        }

        // Odak / Çizim Modu: Sadece Müzik + Pil (arama, canlı etkinlik ve bildirimler bastırılır)
        if (CapsulePrefs.isFocusMode(this)) return

        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        // Arama algılama
        if (notif.category == Notification.CATEGORY_CALL || (sbn.isOngoing && pkg.contains("incallui"))) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Arama"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            CapsuleStateBus.callText = if (text.isNotEmpty()) "$title • $text" else title
            CapsuleStateBus.callNotifKey = sbn.key
            CapsuleStateBus.callExpiresAt = System.currentTimeMillis() + if (sbn.isOngoing) 14_400_000L else 30_000L
            CapsulePrefs.appendTimeline(this, "Arama", "Arama bildirimi")
            CapsuleStateBus.notifyChanged(triggerReveal = true)
            return
        }

        // Canlı Etkinlik (Live Activities): Navigasyon, Kurye, Ses Kaydı
        val liveType = detectLiveActivityType(pkg, notif, extras, sbn.isOngoing)
        if (liveType > 0) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Canlı Etkinlik"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            val key = sbn.key ?: pkg
            val changed = CapsuleStateBus.liveActivityKey != key ||
                CapsuleStateBus.liveActivityTitle != title ||
                CapsuleStateBus.liveActivitySub != text
            val ttlMs = if (sbn.isOngoing || notif.category == Notification.CATEGORY_NAVIGATION) 120_000L else 15_000L
            CapsuleStateBus.liveActivityKey = key
            CapsuleStateBus.liveActivityType = liveType
            CapsuleStateBus.liveActivityTitle = title
            CapsuleStateBus.liveActivitySub = text
            CapsuleStateBus.liveActivityExpiresAt = System.currentTimeMillis() + ttlMs
            CapsuleStateBus.notifyChanged(triggerReveal = changed)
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
            CapsuleStateBus.downloadKey = sbn.key ?: pkg
            CapsuleStateBus.downloadTitle = title
            CapsuleStateBus.downloadProgress = pct
            CapsuleStateBus.downloadExpiresAt = System.currentTimeMillis() + 12_000L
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
            val foundOtp = if (CapsulePrefs.isSmartOtpEnabled(this)) extractOtpCode(rawTitle, rawText) else ""
            CapsuleStateBus.otpCode = ""
            CapsuleStateBus.otpExpiresAt = 0L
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

            val masked = CapsulePrefs.isPrivacyMask(this)
            val showTitle = when {
                foundOtp.isNotEmpty() && masked -> "${appShortName(pkg)} • Doğrulama Kodu"
                foundOtp.isNotEmpty() -> "Doğrulama kodu"
                masked -> appShortName(pkg)
                else -> rawTitle
            }
            val showText = when {
                foundOtp.isNotEmpty() && masked -> "Gizlilik aktif • Kopyalamak için genişletin"
                foundOtp.isNotEmpty() -> "Kopyalamak için genişletin"
                masked -> "Yeni Bildirim"
                else -> rawText
            }

            val baseHideMs = (CapsulePrefs.getAutoHideSec(this).coerceAtLeast(3)) * 1000L
            val hideMs = if (isVip || foundOtp.isNotEmpty()) baseHideMs * 2 else baseHideMs

            CapsuleStateBus.notifTitle = showTitle
            CapsuleStateBus.notifText = showText
            CapsuleStateBus.notifKey = sbn.key
            CapsuleStateBus.notifPkg = pkg
            CapsuleStateBus.notifIcon = loadAppIconBitmap(pkg)
            CapsuleStateBus.notifAccentColor = if (isVip) 0xFF9C7B4C.toInt() else appAccentColor(pkg)
            CapsuleStateBus.notifIsVip = isVip
            CapsuleStateBus.notifIntent = notif.contentIntent
            CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + hideMs

            if (foundOtp.isEmpty()) {
                CapsulePrefs.appendTimeline(this, if (isVip) "VIP" else appShortName(pkg), showTitle)
            }
            CapsuleStateBus.notifyChanged(triggerReveal = true)


        }
    }

    private fun extractOtpCode(title: String, text: String): String {
        val combined = "$title $text"
        val lower = combined.lowercase()
        val strongKeys = listOf(
            "doğrulama kodu", "onay kodu", "giriş kodu", "tek kullanımlık",
            "verification code", "security code", "passcode", "otp",
            "kodunuz", "kodu:", "code:", "şifreniz", "şifre:"
        )
        val weakKeys = listOf("kod", "şifre", "onay", "code", "pin")
        val hasStrong = strongKeys.any { lower.contains(it) }
        val hasWeak = weakKeys.any { lower.contains(it) }
        if (!hasStrong && !hasWeak) return ""

        val matches = otpRegex.findAll(combined)
        for (m in matches) {
            val code = m.groupValues.getOrNull(1) ?: continue
            val start = m.range.first
            val end = m.range.last + 1
            val prevChar = if (start > 0) combined[start - 1] else ' '
            val nextChar = if (end < combined.length) combined[end] else ' '
            if (prevChar in charArrayOf(':', '.', '/', '₺', '$', '€', '#') ||
                nextChar in charArrayOf(':', '.', '/', '₺', '$', '€', '%')) {
                continue
            }
            val afterSlice = combined.substring(end, (end + 6).coerceAtMost(combined.length)).lowercase().trimStart()
            if (afterSlice.startsWith("tl") || afterSlice.startsWith("try") ||
                afterSlice.startsWith("usd") || afterSlice.startsWith("eur") ||
                afterSlice.startsWith("adet")) {
                continue
            }
            val asInt = code.toIntOrNull()
            if (!hasStrong && code.length == 4 && asInt != null && asInt in 1990..2035) {
                continue
            }
            return code
        }
        return ""
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        var dirty = false
        var removedChanged = false
        if (key == CapsuleStateBus.callNotifKey && CapsuleStateBus.callNotifKey.isNotEmpty()) {
            CapsuleStateBus.callNotifKey = ""
            CapsuleStateBus.callText = ""
            CapsuleStateBus.callExpiresAt = 0L
            removedChanged = true
        }
        if (key == CapsuleStateBus.notifKey && CapsuleStateBus.notifKey.isNotEmpty()) {
            CapsuleStateBus.notifKey = ""
            CapsuleStateBus.otpCode = ""
            CapsuleStateBus.otpExpiresAt = 0L
            CapsuleStateBus.notifIntent = null
            CapsuleStateBus.notifExpiresAt = 0L
            removedChanged = true
        }
        if (key == CapsuleStateBus.liveActivityKey) {
            CapsuleStateBus.liveActivityKey = ""
            CapsuleStateBus.liveActivityType = 0
            CapsuleStateBus.liveActivityTitle = ""
            CapsuleStateBus.liveActivitySub = ""
            CapsuleStateBus.liveActivityExpiresAt = 0L
            dirty = true
        }
        if (key == CapsuleStateBus.downloadKey) {
            CapsuleStateBus.downloadKey = ""
            CapsuleStateBus.downloadTitle = ""
            CapsuleStateBus.downloadProgress = -1
            CapsuleStateBus.downloadExpiresAt = 0L
            dirty = true
        }
        if (dirty || removedChanged) {
            CapsuleStateBus.notifyChanged(triggerReveal = false)
        }
    }

    private fun detectLiveActivityType(pkg: String, notif: Notification, extras: android.os.Bundle, isOngoing: Boolean): Int {
        val p = pkg.lowercase()
        val txt = "${extras.getCharSequence(Notification.EXTRA_TITLE) ?: ""} ${extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""}".lowercase()
        val isNav = notif.category == Notification.CATEGORY_NAVIGATION ||
            p.contains("maps") || p.contains("yandex") || p.contains("waze") || p.contains("navi")
        if (isNav) return 1

        val isDeliveryPkg = p.contains("yemeksepeti") || p.contains("getir") || p.contains("trendyol") ||
            p.contains("migros") || p.contains("banabi")
        val hasDeliveryStatus = txt.contains("kurye yolda") || txt.contains("siparişiniz yolda") ||
            txt.contains("yola çıktı") || txt.contains("teslimat") || txt.contains("kapınızda")
        if (isDeliveryPkg || (isOngoing && hasDeliveryStatus)) return 2

        val isRecorder = isOngoing && (p.contains("recorder") || p.contains("soundrecorder") ||
            txt.contains("ses kaydı") || txt.contains("recording"))
        if (isRecorder) return 3

        return 0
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
        unregisterActiveCallback()
        super.onDestroy()
    }

    companion object {
        private var registeredController: MediaController? = null
        private var registeredCallback: MediaController.Callback? = null

        private fun unregisterActiveCallback() {
            val prevCtrl = registeredController
            val prevCb = registeredCallback
            if (prevCtrl != null && prevCb != null) {
                try { prevCtrl.unregisterCallback(prevCb) } catch (_: Exception) {}
            }
            registeredController = null
            registeredCallback = null
        }

        @Synchronized
        fun refreshNow(context: Context) {
            try {
                val appCtx = context.applicationContext
                val sm = appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(appCtx, CapsuleNotificationListener::class.java)
                updateFromControllers(sm.getActiveSessions(comp), appCtx)
            } catch (_: Exception) {}
        }

        @Synchronized
        private fun updateFromControllers(controllers: List<MediaController>?, ctx: Context) {
            val appCtx = ctx.applicationContext
            if (controllers.isNullOrEmpty()) {
                unregisterActiveCallback()
                CapsuleStateBus.trackTitle = ""
                CapsuleStateBus.trackArtist = ""
                CapsuleStateBus.trackDurationMs = 0
                CapsuleStateBus.albumArt = null
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged(triggerReveal = false, isTrackChange = false)
                return
            }
            // Önce gerçekten oynayan oturumu seç (duraklatılmış Spotify yerine aktif çalan uygulamaya öncelik ver)
            val ctrl = controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING && it.packageName == "com.spotify.music"
            } ?: controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.firstOrNull {
                it.packageName == "com.spotify.music"
            } ?: controllers.firstOrNull()

            if (ctrl == null) {
                unregisterActiveCallback()
                CapsuleStateBus.isPlaying = false
                CapsuleStateBus.activeController = null
                CapsuleStateBus.notifyChanged(triggerReveal = false, isTrackChange = false)
                return
            }

            val prevTitle = CapsuleStateBus.trackTitle
            val prevPlaying = CapsuleStateBus.isPlaying
            val pb = ctrl.playbackState
            val nowPlaying = pb?.state == PlaybackState.STATE_PLAYING

            if (registeredController?.sessionToken != ctrl.sessionToken || registeredCallback == null) {
                unregisterActiveCallback()
                val cb = object : MediaController.Callback() {
                    override fun onSessionDestroyed() { refreshNow(appCtx) }
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        refreshNow(appCtx)
                    }
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        refreshNow(appCtx)
                    }
                }
                try {
                    ctrl.registerCallback(cb)
                    registeredController = ctrl
                    registeredCallback = cb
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
            var newTitle = ""
            if (meta == null) {
                CapsuleStateBus.trackTitle = ""
                CapsuleStateBus.trackArtist = ""
                CapsuleStateBus.trackDurationMs = 0
                CapsuleStateBus.albumArt = null
            }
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
            val behavior = CapsulePrefs.getTrackBehavior(appCtx)
            val shouldReveal = when (behavior) {
                2 -> false // Sessiz mod: sadece büyük adada güncelle
                else -> trackChanged || startedPlaying
            }
            CapsuleStateBus.notifyChanged(triggerReveal = shouldReveal, isTrackChange = trackChanged)
        }
    }
}
