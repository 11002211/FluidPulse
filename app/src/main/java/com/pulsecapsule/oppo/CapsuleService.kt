package com.pulsecapsule.oppo

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class CapsuleService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        const val ACTION_START = "com.pulsecapsule.oppo.START"
        const val ACTION_STOP = "com.pulsecapsule.oppo.STOP"
        private const val CHANNEL_ID = "pulse_capsule_min"
        private const val NOTIF_ID = 5054
    }

    private enum class CapsuleMode { DOT, MINI, EXPANDED }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var capsuleRoot: ViewGroup
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var db: BatteryLogDb

    private lateinit var layoutDot: FrameLayout
    private lateinit var layoutMini: LinearLayout
    private lateinit var layoutExpanded: LinearLayout
    private lateinit var imgMiniIcon: ImageView
    private lateinit var tvMiniText: TextView
    private lateinit var tvMiniSub: TextView
    private lateinit var tvMiniRight: TextView

    private lateinit var imgExpArt: ImageView
    private lateinit var tvExpTitle: TextView
    private lateinit var tvExpSubtitle: TextView
    private lateinit var tvExpBatteryInfo: TextView
    private lateinit var btnMediaPlayPause: ImageButton

    private var currentMode = CapsuleMode.DOT
    private var lastTrackForPulse = ""
    private var lastArtForTint: Bitmap? = null
    private var currentAccentColor: Int = 0xFF2D3542.toInt()

    private var lastLoggedLevel = -1
    private var lastLoggedCharging = false
    private var lastVoltageMv = 0
    private var lastCurrentMa = 0

    private var sessionStartTs = 0L
    private var sessionStartLevel = 0
    private var sessionMaxTemp = 0
    private var sessionPlugType = "AC"

    private val handler = Handler(Looper.getMainLooper())

    private val autoCollapseRunnable = Runnable {
        collapseToTransparentDot()
    }

    private val timerTicker = object : Runnable {
        override fun run() {
            val end = CapsuleStateBus.timerEndAt
            if (end > System.currentTimeMillis()) {
                if (currentMode != CapsuleMode.DOT) {
                    bindCurrentContent()
                }
                handler.postDelayed(this, 1000L)
            } else if (end > 0L) {
                CapsuleStateBus.timerEndAt = 0L
                scheduleAutoCollapse()
            }
        }
    }

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryEvent(intent)
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val name = try { dev?.name ?: "Bluetooth" } catch (_: SecurityException) { "Bluetooth" }
                    val bat = readBtBatteryReflection(dev)
                    CapsuleStateBus.btDeviceName = name
                    CapsuleStateBus.btBattery = bat
                    CapsuleStateBus.btExpiresAt = System.currentTimeMillis() + getAutoHideMs()
                    showMiniAnimated()
                }
                "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                    val lvl = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
                    if (lvl in 0..100) {
                        CapsuleStateBus.btBattery = lvl
                        if (currentMode != CapsuleMode.DOT) {
                            bindCurrentContent()
                        }
                    }
                }
            }
        }
    }

    private fun readBtBatteryReflection(device: BluetoothDevice?): Int {
        if (device == null) return -1
        return try {
            val m = device.javaClass.getMethod("getBatteryLevel")
            val res = m.invoke(device) as? Int ?: -1
            if (res in 0..100) res else -1
        } catch (_: Exception) {
            -1
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        db = BatteryLogDb(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        setupCapsuleView()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
        }
        registerReceiver(eventReceiver, filter)

        CapsulePrefs.prefs(this).registerOnSharedPreferenceChangeListener(this)
        CapsulePrefs.prefs(this).edit().putBoolean(CapsulePrefs.KEY_RUNNING, true).apply()

        CapsuleStateBus.onStateChanged = { triggerReveal ->
            handler.post {
                if (triggerReveal) {
                    if (currentMode == CapsuleMode.EXPANDED) {
                        bindCurrentContent()
                        scheduleAutoCollapse(extraMs = 3000L)
                    } else if (currentMode == CapsuleMode.MINI) {
                        bindCurrentContent()
                        if (CapsuleStateBus.trackTitle.isNotEmpty() && CapsuleStateBus.trackTitle != lastTrackForPulse) {
                            lastTrackForPulse = CapsuleStateBus.trackTitle
                            pulseView(layoutMini)
                        }
                        scheduleAutoCollapse()
                    } else {
                        showMiniAnimated()
                    }
                } else {
                    if (currentMode != CapsuleMode.DOT) {
                        bindCurrentContent()
                    }
                }
            }
        }

        CapsuleNotificationListener.refreshNow(this)
        applyDotAppearance()
        showMiniAnimated()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCapsuleView() {
        rootView = LayoutInflater.from(this).inflate(R.layout.overlay_capsule, null)
        capsuleRoot = rootView.findViewById(R.id.capsuleRoot)
        layoutDot = rootView.findViewById(R.id.layoutDot)
        layoutMini = rootView.findViewById(R.id.layoutMini)
        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        imgMiniIcon = rootView.findViewById(R.id.imgMiniIcon)
        tvMiniText = rootView.findViewById(R.id.tvMiniText)
        tvMiniSub = rootView.findViewById(R.id.tvMiniSub)
        tvMiniRight = rootView.findViewById(R.id.tvMiniRight)

        imgExpArt = rootView.findViewById(R.id.imgExpArt)
        tvExpTitle = rootView.findViewById(R.id.tvExpTitle)
        tvExpSubtitle = rootView.findViewById(R.id.tvExpSubtitle)
        tvExpBatteryInfo = rootView.findViewById(R.id.tvExpBatteryInfo)
        btnMediaPlayPause = rootView.findViewById(R.id.btnMediaPlayPause)

        // Kameranın hemen altından açılması için durum çubuğunun üstüne zorlamıyoruz
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = CapsulePrefs.getPosX(this@CapsuleService)
            y = CapsulePrefs.getPosY(this@CapsuleService)
        }

        rootView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && currentMode != CapsuleMode.DOT) {
                collapseToTransparentDot()
                true
            } else {
                false
            }
        }

        layoutDot.setOnClickListener {
            showExpandedAnimated()
        }

        attachSwipeAndClick(layoutMini) {
            if (CapsuleStateBus.notifExpiresAt > System.currentTimeMillis()) {
                openNotificationApp()
                collapseToTransparentDot()
            } else {
                showExpandedAnimated()
            }
        }

        attachSwipeAndClick(layoutExpanded) {
            // Geniş kartta dokunma sadece timer'ı uzatır
            scheduleAutoCollapse(extraMs = 4000L)
        }

        rootView.findViewById<ImageButton>(R.id.btnExpCollapse).setOnClickListener {
            collapseToTransparentDot()
        }

        val btnPrev = rootView.findViewById<ImageButton>(R.id.btnMediaPrev)
        val btnNext = rootView.findViewById<ImageButton>(R.id.btnMediaNext)

        btnPrev.setOnClickListener {
            bounceView(it)
            CapsuleStateBus.activeController?.transportControls?.skipToPrevious()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        btnMediaPlayPause.setOnClickListener {
            bounceView(it)
            val ctrl = CapsuleStateBus.activeController
            if (CapsuleStateBus.isPlaying) {
                ctrl?.transportControls?.pause()
                CapsuleStateBus.isPlaying = false
            } else {
                ctrl?.transportControls?.play()
                CapsuleStateBus.isPlaying = true
            }
            bindCurrentContent()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        btnNext.setOnClickListener {
            bounceView(it)
            CapsuleStateBus.activeController?.transportControls?.skipToNext()
            scheduleAutoCollapse(extraMs = 4000L)
        }

        rootView.findViewById<Button>(R.id.btnToolFlash).setOnClickListener {
            bounceView(it)
            toggleFlashlight()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        rootView.findViewById<Button>(R.id.btnToolMute).setOnClickListener {
            bounceView(it)
            toggleMute()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        rootView.findViewById<Button>(R.id.btnToolTimer).setOnClickListener {
            bounceView(it)
            val base = maxOf(System.currentTimeMillis(), CapsuleStateBus.timerEndAt)
            CapsuleStateBus.timerEndAt = base + 5 * 60_000L
            handler.removeCallbacks(timerTicker)
            handler.post(timerTicker)
            bindCurrentContent()
            scheduleAutoCollapse(extraMs = 4000L)
        }

        windowManager.addView(rootView, params)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSwipeAndClick(target: View, onClick: () -> Unit) {
        var downX = 0f
        var downY = 0f
        var swiped = false
        target.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    swiped = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (!swiped && (dy < -42f || dx < -55f)) {
                        swiped = true
                        collapseToTransparentDot()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(ev.rawX - downX)
                    val dy = abs(ev.rawY - downY)
                    if (!swiped && dx < 18f && dy < 18f) {
                        onClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun openNotificationApp() {
        try {
            val pi = CapsuleStateBus.notifIntent
            if (pi != null) {
                pi.send()
                return
            }
            val pkg = CapsuleStateBus.notifPkg
            if (pkg.isNotEmpty()) {
                val launch = packageManager.getLaunchIntentForPackage(pkg)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun getAnimDurationMs(): Long {
        return when (CapsulePrefs.getAnimSpeed(this)) {
            0 -> 320L
            2 -> 700L
            else -> 520L
        }
    }

    private fun getAutoHideMs(): Long {
        val sec = CapsulePrefs.getAutoHideSec(this)
        return if (sec <= 0) 0L else sec * 1000L
    }

    private fun scheduleAutoCollapse(extraMs: Long = 0L) {
        handler.removeCallbacks(autoCollapseRunnable)
        val base = getAutoHideMs()
        if (base > 0L) {
            handler.postDelayed(autoCollapseRunnable, base + extraMs)
        }
    }

    private fun showMiniAnimated() {
        handler.removeCallbacks(autoCollapseRunnable)
        val prevMode = currentMode
        currentMode = CapsuleMode.MINI

        bindCurrentContent()

        layoutDot.visibility = View.GONE
        layoutExpanded.visibility = View.GONE
        layoutMini.visibility = View.VISIBLE

        if (prevMode != CapsuleMode.MINI) {
            animateReveal(layoutMini)
        }
        scheduleAutoCollapse()
    }

    private fun showExpandedAnimated() {
        handler.removeCallbacks(autoCollapseRunnable)
        currentMode = CapsuleMode.EXPANDED

        bindCurrentContent()

        layoutDot.visibility = View.GONE
        layoutMini.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE

        animateReveal(layoutExpanded)
        scheduleAutoCollapse(extraMs = 4000L)
    }

    private fun collapseToTransparentDot() {
        handler.removeCallbacks(autoCollapseRunnable)
        if (currentMode == CapsuleMode.DOT) return

        val activeView: View = if (currentMode == CapsuleMode.EXPANDED) layoutExpanded else layoutMini
        currentMode = CapsuleMode.DOT

        val dur = (getAnimDurationMs() * 0.85f).toLong()
        activeView.animate().cancel()
        activeView.pivotX = 0f
        activeView.pivotY = 0f
        activeView.animate()
            .scaleX(0.22f)
            .scaleY(0.22f)
            .alpha(0f)
            .translationY(-10f)
            .setDuration(dur)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                activeView.visibility = View.GONE
                activeView.scaleX = 1f
                activeView.scaleY = 1f
                activeView.alpha = 1f
                activeView.translationY = 0f
                applyDotAppearance()
                layoutDot.visibility = View.VISIBLE
            }
            .start()
    }

    private fun animateReveal(view: View) {
        val dur = getAnimDurationMs()
        view.animate().cancel()
        view.pivotX = 0f
        view.pivotY = 0f
        view.scaleX = 0.25f
        view.scaleY = 0.25f
        view.alpha = 0f
        view.translationY = -12f

        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(dur)
            .setInterpolator(OvershootInterpolator(1.05f))
            .start()

        view.animate()
            .alpha(1f)
            .setDuration((dur * 0.72f).toLong())
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    private fun pulseView(view: View) {
        view.animate().cancel()
        view.pivotX = 0f
        view.pivotY = 0f
        view.animate()
            .scaleX(1.06f)
            .scaleY(1.08f)
            .setDuration(150L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(OvershootInterpolator(1.4f))
                    .start()
            }
            .start()
    }

    private fun bounceView(v: View) {
        v.animate().scaleX(0.84f).scaleY(0.84f).setDuration(80).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(1.3f)).start()
        }.start()
    }

    private fun applyDotAppearance() {
        layoutDot.setBackgroundResource(
            if (CapsulePrefs.isPreviewTouch(this)) R.drawable.bg_capsule_dot_preview
            else R.drawable.bg_capsule_dot_invisible
        )
    }

    private fun updateAlbumAccentTint() {
        val art = CapsuleStateBus.albumArt
        if (art != null && art != lastArtForTint) {
            lastArtForTint = art
            currentAccentColor = extractAccentColor(art)
        } else if (art == null) {
            lastArtForTint = null
            currentAccentColor = 0xFF2D3542.toInt()
        }

        val borderColor = if (CapsuleStateBus.isPlaying || CapsuleStateBus.trackTitle.isNotEmpty()) {
            (currentAccentColor and 0x00FFFFFF) or 0x88000000.toInt()
        } else {
            0xFF2D3542.toInt()
        }

        (layoutMini.background as? GradientDrawable)?.setStroke(
            (1.3f * resources.displayMetrics.density).toInt(),
            borderColor
        )
        (layoutExpanded.background as? GradientDrawable)?.setStroke(
            (1.3f * resources.displayMetrics.density).toInt(),
            borderColor
        )
    }

    private fun extractAccentColor(bitmap: Bitmap): Int {
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0
            for (x in 0 until 8) {
                for (y in 0 until 8) {
                    val p = scaled.getPixel(x, y)
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    if (r + g + b > 90) {
                        rSum += r
                        gSum += g
                        bSum += b
                        count++
                    }
                }
            }
            if (scaled != bitmap) scaled.recycle()
            if (count == 0) 0xFF22C55E.toInt()
            else Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        } catch (_: Exception) {
            0xFF22C55E.toInt()
        }
    }

    private fun bindCurrentContent() {
        val now = System.currentTimeMillis()
        val hasBt = CapsuleStateBus.btExpiresAt > now
        val hasNotif = CapsuleStateBus.notifExpiresAt > now
        val hasTimer = CapsuleStateBus.timerEndAt > now
        val hasMusic = CapsuleStateBus.isPlaying && CapsuleStateBus.trackTitle.isNotEmpty()

        updateAlbumAccentTint()

        val miniLp = layoutMini.layoutParams
        if (hasNotif) {
            miniLp.width = (290 * resources.displayMetrics.density).toInt()
            tvMiniSub.visibility = View.VISIBLE
        } else {
            miniLp.width = (CapsulePrefs.getCapWidthDp(this) * resources.displayMetrics.density).toInt()
            tvMiniSub.visibility = View.GONE
        }
        layoutMini.layoutParams = miniLp

        when {
            hasBt -> {
                imgMiniIcon.setImageResource(android.R.drawable.stat_sys_data_bluetooth)
                tvMiniText.text = CapsuleStateBus.btDeviceName
                tvMiniRight.text = if (CapsuleStateBus.btBattery >= 0) "%${CapsuleStateBus.btBattery}" else "Bağlı"
            }
            hasNotif -> {
                imgMiniIcon.setImageResource(android.R.drawable.ic_dialog_email)
                tvMiniText.text = CapsuleStateBus.notifTitle.ifEmpty { "Bildirim" }
                tvMiniSub.text = CapsuleStateBus.notifText
                tvMiniRight.text = ""
            }
            hasMusic -> {
                val art = CapsuleStateBus.albumArt
                if (art != null) imgMiniIcon.setImageBitmap(art) else imgMiniIcon.setImageResource(android.R.drawable.ic_media_play)
                tvMiniText.text = CapsuleStateBus.trackTitle
                tvMiniRight.text = if (hasTimer) formatTimer(CapsuleStateBus.timerEndAt - now) else "❚❚"
            }
            hasTimer -> {
                imgMiniIcon.setImageResource(android.R.drawable.ic_lock_idle_alarm)
                tvMiniText.text = "Sayaç"
                tvMiniRight.text = formatTimer(CapsuleStateBus.timerEndAt - now)
            }
            lastLoggedCharging -> {
                imgMiniIcon.setImageResource(android.R.drawable.ic_lock_idle_charging)
                val voltV = lastVoltageMv / 1000f
                val watt = voltV * (abs(lastCurrentMa) / 1000f)
                tvMiniText.text = if (abs(lastCurrentMa) > 50) {
                    String.format("Şarj • %.1fW", watt)
                } else {
                    String.format("Şarj • %.1fV", voltV)
                }
                tvMiniRight.text = "%$lastLoggedLevel"
            }
            else -> {
                imgMiniIcon.setImageResource(android.R.drawable.ic_media_play)
                tvMiniText.text = CapsuleStateBus.trackTitle.ifEmpty { "PulseCapsule" }
                tvMiniRight.text = if (lastLoggedLevel >= 0) "%$lastLoggedLevel" else ""
            }
        }

        if (currentMode == CapsuleMode.EXPANDED) {
            btnMediaPlayPause.setImageResource(
                if (CapsuleStateBus.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            if (CapsuleStateBus.trackTitle.isNotEmpty()) {
                tvExpTitle.text = CapsuleStateBus.trackTitle
                tvExpSubtitle.text = CapsuleStateBus.trackArtist.ifEmpty { "Spotify" }
                val art = CapsuleStateBus.albumArt
                if (art != null) imgExpArt.setImageBitmap(art)
            } else {
                tvExpTitle.text = "Müzik Çalmıyor"
                tvExpSubtitle.text = "Spotify açıldığında burada görünür"
            }
            val latest = db.getRecentEvents(1).firstOrNull()
            if (latest != null) {
                val tempC = String.format("%.1f", latest.tempTenths / 10f)
                val voltV = String.format("%.2f", latest.voltageMv / 1000f)
                tvExpBatteryInfo.text = "Pil: %${latest.level} • ${tempC}°C • ${voltV}V • ${latest.currentMa} mA"
            }
        }
    }

    private fun handleBatteryEvent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else return

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)

        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (currentUa != Int.MIN_VALUE) currentUa / 1000 else 0

        lastVoltageMv = voltageMv
        lastCurrentMa = currentMa

        val plugChanged = (isCharging && !lastLoggedCharging)
        if (pct != lastLoggedLevel || isCharging != lastLoggedCharging) {
            db.insertEvent(pct, isCharging, tempTenths, voltageMv, currentMa)

            if (plugChanged) {
                sessionStartTs = System.currentTimeMillis()
                sessionStartLevel = pct
                sessionMaxTemp = tempTenths
                sessionPlugType = when (plugged) {
                    BatteryManager.BATTERY_PLUGGED_AC -> "Priz"
                    BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                    else -> "Diğer"
                }
            } else if (isCharging && sessionStartTs > 0L) {
                if (tempTenths > sessionMaxTemp) sessionMaxTemp = tempTenths
            } else if (!isCharging && lastLoggedCharging && sessionStartTs > 0L) {
                db.insertSession(sessionStartTs, System.currentTimeMillis(), sessionStartLevel, pct, sessionMaxTemp, sessionPlugType)
                sessionStartTs = 0L
            }

            lastLoggedLevel = pct
            lastLoggedCharging = isCharging
            if (plugChanged) {
                showMiniAnimated()
            } else if (currentMode != CapsuleMode.DOT) {
                bindCurrentContent()
            }
        }
    }

    private fun formatTimer(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val m = sec / 60
        val s = sec % 60
        return String.format("%02d:%02d", m, s)
    }

    private fun toggleFlashlight() {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull() ?: return
            CapsuleStateBus.isTorchOn = !CapsuleStateBus.isTorchOn
            cm.setTorchMode(camId, CapsuleStateBus.isTorchOn)
        } catch (_: Exception) {
        }
    }

    private fun toggleMute() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                AudioManager.RINGER_MODE_VIBRATE
            } else {
                AudioManager.RINGER_MODE_NORMAL
            }
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (CapsuleStateBus.timerEndAt > System.currentTimeMillis()) {
            handler.removeCallbacks(timerTicker)
            handler.post(timerTicker)
        }
        return START_STICKY
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            CapsulePrefs.KEY_POS_X, CapsulePrefs.KEY_POS_Y -> {
                params.x = CapsulePrefs.getPosX(this)
                params.y = CapsulePrefs.getPosY(this)
                windowManager.updateViewLayout(rootView, params)
            }
            CapsulePrefs.KEY_CAP_WIDTH -> {
                if (currentMode != CapsuleMode.DOT) bindCurrentContent()
            }
            CapsulePrefs.KEY_PREVIEW_TOUCH -> {
                applyDotAppearance()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = PendingIntent.getService(this, 1, Intent(this, CapsuleService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("PulseCapsule")
            .setContentText("Arka planda beklemede")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Kapat", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        CapsulePrefs.prefs(this).edit().putBoolean(CapsulePrefs.KEY_RUNNING, false).apply()
        CapsulePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        CapsuleStateBus.onStateChanged = null
        try { unregisterReceiver(eventReceiver) } catch (_: Exception) {}
        try { windowManager.removeView(rootView) } catch (_: Exception) {}
        super.onDestroy()
    }
}
