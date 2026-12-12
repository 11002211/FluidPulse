package com.pulsecapsule.oppo

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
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
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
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
    private lateinit var layoutMiniTexts: LinearLayout
    private lateinit var layoutMiniEq: LinearLayout
    private lateinit var eqBar1: View
    private lateinit var eqBar2: View
    private lateinit var eqBar3: View
    private lateinit var progressCapsuleBottom: ProgressBar

    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutExpHeader: LinearLayout
    private lateinit var layoutExpMusicProgress: LinearLayout
    private lateinit var progressExpMusic: ProgressBar
    private lateinit var tvExpPosTime: TextView
    private lateinit var tvExpDurTime: TextView

    private lateinit var imgMiniIcon: ShapeableImageView
    private lateinit var tvMiniText: TextView
    private lateinit var tvMiniSub: TextView
    private lateinit var tvMiniRight: TextView

    private lateinit var imgExpArt: ShapeableImageView
    private lateinit var tvExpTitle: TextView
    private lateinit var tvExpSubtitle: TextView
    private lateinit var tvExpBatteryInfo: TextView
    private lateinit var btnMediaPlayPause: ImageButton
    private lateinit var btnToolFlash: MaterialButton
    private lateinit var btnToolMute: MaterialButton
    private lateinit var btnToolTimer: MaterialButton

    private var currentMode = CapsuleMode.DOT
    private var preferTimerOverMusic = false
    private var eqRunning = false

    private var lastArtForPalette: Bitmap? = null
    private var borderColors = intArrayOf(0xFF2D3542.toInt(), 0xFF2D3542.toInt(), 0xFF2D3542.toInt())

    private var lastLoggedLevel = -1
    private var lastLoggedCharging = false
    private var lastVoltageMv = 0
    private var lastCurrentMa = 0
    private var targetAlertSentThisSession = false

    private var sessionStartTs = 0L
    private var sessionStartLevel = 0
    private var sessionMaxTemp = 0
    private var sessionPlugType = "AC"
    private var sessionWattSum = 0.0
    private var sessionWattSamples = 0

    private var lastRxBytes = 0L
    private var lastRxTs = 0L
    private var lastSpeedStr = ""

    private val handler = Handler(Looper.getMainLooper())

    private val autoCollapseRunnable = Runnable {
        collapseToTransparentDot()
    }

    private val liveTicker = object : Runnable {
        override fun run() {
            if (currentMode == CapsuleMode.DOT) return
            updateLiveMetrics()
            bindCurrentContent()
            handler.postDelayed(this, 1000L)
        }
    }

    private val eqRunnable = object : Runnable {
        override fun run() {
            if (!eqRunning || currentMode != CapsuleMode.MINI) return
            val h1 = (0.35f + Math.random().toFloat() * 0.65f)
            val h2 = (0.30f + Math.random().toFloat() * 0.70f)
            val h3 = (0.40f + Math.random().toFloat() * 0.60f)
            eqBar1.animate().scaleY(h1).setDuration(180L).start()
            eqBar2.animate().scaleY(h2).setDuration(180L).start()
            eqBar3.animate().scaleY(h3).setDuration(180L).start()
            handler.postDelayed(this, 210L)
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
                    val name = try { dev?.name ?: "Bluetooth" } catch (_: Exception) { "Bluetooth" }
                    val bat = readBtBatteryReflection(dev)
                    CapsuleStateBus.btDeviceName = name
                    CapsuleStateBus.btBattery = bat
                    CapsuleStateBus.btExpiresAt = System.currentTimeMillis() + getAutoHideMs().coerceAtLeast(4000L)
                    showMiniAnimated()
                }
                "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                    val lvl = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
                    if (lvl in 0..100) {
                        CapsuleStateBus.btBattery = lvl
                        if (currentMode != CapsuleMode.DOT) bindCurrentContent()
                    }
                }
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    if (!CapsulePrefs.isVolumeCapsule(this@CapsuleService)) return
                    val streamType = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                    if (streamType == AudioManager.STREAM_MUSIC) {
                        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val pct = (cur * 100) / max
                        val outName = if (isBluetoothAudioConnected(am)) "Kulaklık" else "Hoparlör"
                        CapsuleStateBus.volumeText = "$outName • Ses %$pct"
                        CapsuleStateBus.volumeExpiresAt = System.currentTimeMillis() + 2600L
                        showMiniAnimated()
                    }
                }
            }
        }
    }

    private fun isBluetoothAudioConnected(am: AudioManager): Boolean {
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }
        } catch (_: Exception) {
            false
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
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        registerReceiver(eventReceiver, filter)

        CapsulePrefs.prefs(this).registerOnSharedPreferenceChangeListener(this)
        CapsulePrefs.prefs(this).edit().putBoolean(CapsulePrefs.KEY_RUNNING, true).apply()

        CapsuleStateBus.onStateChanged = { triggerReveal, isTrackChange ->
            handler.post {
                if (isTrackChange && currentMode == CapsuleMode.MINI) {
                    animateTrackMorphTransition()
                } else if (triggerReveal) {
                    if (currentMode == CapsuleMode.EXPANDED) {
                        bindCurrentContent()
                        scheduleAutoCollapse(extraMs = 3000L)
                    } else if (currentMode == CapsuleMode.MINI) {
                        bindCurrentContent()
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

        CapsuleStateBus.onForceExpand = {
            handler.post { showExpandedAnimated() }
        }
        CapsuleStateBus.onForceCollapse = {
            handler.post { collapseToTransparentDot() }
        }

        CapsuleNotificationListener.refreshNow(this)
        applyDotAppearance()
        showMiniAnimated()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCapsuleView() {
        val themedCtx = ContextThemeWrapper(this, R.style.Theme_PulseCapsule)
        rootView = LayoutInflater.from(themedCtx).inflate(R.layout.overlay_capsule, null)
        capsuleRoot = rootView.findViewById(R.id.capsuleRoot)
        layoutDot = rootView.findViewById(R.id.layoutDot)
        layoutMini = rootView.findViewById(R.id.layoutMini)
        layoutMiniTexts = rootView.findViewById(R.id.layoutMiniTexts)
        layoutMiniEq = rootView.findViewById(R.id.layoutMiniEq)
        eqBar1 = rootView.findViewById(R.id.eqBar1)
        eqBar2 = rootView.findViewById(R.id.eqBar2)
        eqBar3 = rootView.findViewById(R.id.eqBar3)
        progressCapsuleBottom = rootView.findViewById(R.id.progressCapsuleBottom)

        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutExpHeader = rootView.findViewById(R.id.layoutExpHeader)
        layoutExpMusicProgress = rootView.findViewById(R.id.layoutExpMusicProgress)
        progressExpMusic = rootView.findViewById(R.id.progressExpMusic)
        tvExpPosTime = rootView.findViewById(R.id.tvExpPosTime)
        tvExpDurTime = rootView.findViewById(R.id.tvExpDurTime)

        imgMiniIcon = rootView.findViewById(R.id.imgMiniIcon)
        tvMiniText = rootView.findViewById(R.id.tvMiniText)
        tvMiniSub = rootView.findViewById(R.id.tvMiniSub)
        tvMiniRight = rootView.findViewById(R.id.tvMiniRight)

        imgExpArt = rootView.findViewById(R.id.imgExpArt)
        tvExpTitle = rootView.findViewById(R.id.tvExpTitle)
        tvExpSubtitle = rootView.findViewById(R.id.tvExpSubtitle)
        tvExpBatteryInfo = rootView.findViewById(R.id.tvExpBatteryInfo)
        btnMediaPlayPause = rootView.findViewById(R.id.btnMediaPlayPause)
        btnToolFlash = rootView.findViewById(R.id.btnToolFlash)
        btnToolMute = rootView.findViewById(R.id.btnToolMute)
        btnToolTimer = rootView.findViewById(R.id.btnToolTimer)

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

        layoutDot.setOnLongClickListener {
            when (CapsulePrefs.getDotLongAction(this)) {
                0 -> { openSpotify(); true }
                1 -> { toggleFlashlight(); showExpandedAnimated(); true }
                else -> false
            }
        }

        attachSwipeAndClick(
            target = layoutMini,
            onClick = {
                if (CapsuleStateBus.notifExpiresAt > System.currentTimeMillis()) {
                    openNotificationApp()
                    collapseToTransparentDot()
                } else {
                    showExpandedAnimated()
                }
            },
            onSwipeHorizontal = {
                if (CapsuleStateBus.isPlaying && CapsuleStateBus.timerEndAt > System.currentTimeMillis()) {
                    preferTimerOverMusic = !preferTimerOverMusic
                    animateTrackMorphTransition()
                }
            }
        )

        attachSwipeAndClick(
            target = layoutExpanded,
            onClick = { scheduleAutoCollapse(extraMs = 4000L) },
            onSwipeHorizontal = null
        )

        layoutExpHeader.setOnClickListener {
            openSpotify()
            collapseToTransparentDot()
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

        btnToolFlash.setOnClickListener {
            bounceView(it)
            toggleFlashlight()
            bindToolButtonStates()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        btnToolMute.setOnClickListener {
            bounceView(it)
            toggleMute()
            bindToolButtonStates()
            scheduleAutoCollapse(extraMs = 4000L)
        }
        btnToolTimer.setOnClickListener {
            bounceView(it)
            val base = maxOf(System.currentTimeMillis(), CapsuleStateBus.timerEndAt)
            CapsuleStateBus.timerEndAt = base + 5 * 60_000L
            bindToolButtonStates()
            bindCurrentContent()
            scheduleAutoCollapse(extraMs = 4000L)
        }

        windowManager.addView(rootView, params)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSwipeAndClick(
        target: View,
        onClick: () -> Unit,
        onSwipeHorizontal: (() -> Unit)?
    ) {
        var downX = 0f
        var downY = 0f
        var handledGesture = false
        target.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    handledGesture = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (!handledGesture) {
                        if (dy < -42f || dx < -60f) {
                            handledGesture = true
                            collapseToTransparentDot()
                        } else if (onSwipeHorizontal != null && dx > 55f) {
                            handledGesture = true
                            onSwipeHorizontal()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(ev.rawX - downX)
                    val dy = abs(ev.rawY - downY)
                    if (!handledGesture && dx < 18f && dy < 18f) {
                        onClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun openSpotify() {
        try {
            val pi = CapsuleStateBus.activeController?.sessionActivity
            if (pi != null) {
                pi.send()
                return
            }
            val launch = packageManager.getLaunchIntentForPackage("com.spotify.music")
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            }
        } catch (_: Exception) {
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

    private fun startLiveTicker() {
        handler.removeCallbacks(liveTicker)
        handler.postDelayed(liveTicker, 1000L)
    }

    private fun stopLiveTicker() {
        handler.removeCallbacks(liveTicker)
        stopEqAnimation()
    }

    private fun startEqAnimation() {
        if (eqRunning) return
        eqRunning = true
        handler.removeCallbacks(eqRunnable)
        handler.post(eqRunnable)
    }

    private fun stopEqAnimation() {
        eqRunning = false
        handler.removeCallbacks(eqRunnable)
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
        startLiveTicker()
        scheduleAutoCollapse()
    }

    private fun showExpandedAnimated() {
        handler.removeCallbacks(autoCollapseRunnable)
        stopEqAnimation()
        currentMode = CapsuleMode.EXPANDED

        bindCurrentContent()
        bindToolButtonStates()

        layoutDot.visibility = View.GONE
        layoutMini.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE

        animateReveal(layoutExpanded)
        startLiveTicker()
        scheduleAutoCollapse(extraMs = 4500L)
    }

    private fun collapseToTransparentDot() {
        handler.removeCallbacks(autoCollapseRunnable)
        stopLiveTicker()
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

    // Belirgin 2 Aşamalı Şarkı / Aktivite Geçiş Animasyonu
    private fun animateTrackMorphTransition() {
        scheduleAutoCollapse()
        layoutMini.animate().cancel()
        layoutMini.pivotX = 0f
        layoutMini.pivotY = layoutMini.height / 2f

        layoutMiniTexts.animate().alpha(0f).translationX(-12f).setDuration(140L).start()
        imgMiniIcon.animate().scaleX(0.75f).scaleY(0.75f).alpha(0.5f).setDuration(140L).start()

        layoutMini.animate()
            .scaleX(1.16f)
            .scaleY(1.18f)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                bindCurrentContent()
                layoutMiniTexts.translationX = 18f
                layoutMiniTexts.animate().alpha(1f).translationX(0f).setDuration(260L).setInterpolator(DecelerateInterpolator()).start()
                imgMiniIcon.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260L).setInterpolator(OvershootInterpolator(1.2f)).start()

                layoutMini.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(340L)
                    .setInterpolator(OvershootInterpolator(1.35f))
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

    private fun updateMultiColorGlowBackground(overrideSingleColor: Int? = null) {
        val glowLevel = CapsulePrefs.getGlowLevel(this)
        val strokeDp = when (glowLevel) {
            0 -> 0.8f
            1 -> 1.6f
            3 -> 3.4f
            else -> 2.5f
        }
        val strokePx = (strokeDp * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val isGlass = CapsulePrefs.isGlassStyle(this)
        val fillColor = if (isGlass) 0xD4080C12.toInt() else 0xFF040508.toInt()

        val targetColors: IntArray = when {
            overrideSingleColor != null -> intArrayOf(overrideSingleColor, blendDark(overrideSingleColor, 0.55f), overrideSingleColor)
            CapsuleStateBus.albumArt != null -> {
                val art = CapsuleStateBus.albumArt
                if (art != null && art != lastArtForPalette) {
                    lastArtForPalette = art
                    borderColors = extractPalette3(art)
                }
                borderColors
            }
            else -> intArrayOf(0xFF2D3542.toInt(), 0xFF232934.toInt(), 0xFF2D3542.toInt())
        }

        val finalColors = if (glowLevel == 0) {
            intArrayOf(0xFF2D3542.toInt(), 0xFF2D3542.toInt(), 0xFF2D3542.toInt())
        } else {
            targetColors
        }

        layoutMini.background = buildGradientBorderDrawable(fillColor, finalColors, 22f, strokePx)
        layoutExpanded.background = buildGradientBorderDrawable(fillColor, finalColors, 26f, strokePx)
    }

    private fun buildGradientBorderDrawable(fillColor: Int, strokeColors: IntArray, radiusDp: Float, strokePx: Int): LayerDrawable {
        val rPx = radiusDp * resources.displayMetrics.density
        val outer = GradientDrawable(GradientDrawable.Orientation.TL_BR, strokeColors).apply {
            cornerRadius = rPx
        }
        val inner = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = (rPx - strokePx).coerceAtLeast(4f)
        }
        return LayerDrawable(arrayOf(outer, inner)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }

    private fun blendDark(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun extractPalette3(bitmap: Bitmap): IntArray {
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 12, 12, true)
            fun avgRegion(xRange: IntRange, yRange: IntRange): Int {
                var r = 0L; var g = 0L; var b = 0L; var c = 0
                for (x in xRange) {
                    for (y in yRange) {
                        val p = scaled.getPixel(x, y)
                        val pr = Color.red(p); val pg = Color.green(p); val pb = Color.blue(p)
                        if (pr + pg + pb > 75) {
                            r += pr; g += pg; b += pb; c++
                        }
                    }
                }
                return if (c == 0) 0xFF22C55E.toInt() else Color.rgb((r / c).toInt(), (g / c).toInt(), (b / c).toInt())
            }
            val c1 = avgRegion(0..5, 0..5)
            val c2 = avgRegion(3..8, 3..8)
            val c3 = avgRegion(6..11, 6..11)
            if (scaled != bitmap) scaled.recycle()
            intArrayOf(c1, c2, c3)
        } catch (_: Exception) {
            intArrayOf(0xFF22C55E.toInt(), 0xFF38BDF8.toInt(), 0xFF22C55E.toInt())
        }
    }

    private fun updateLiveMetrics() {
        try {
            val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val curUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (curUa != Int.MIN_VALUE) lastCurrentMa = curUa / 1000
        } catch (_: Exception) {
        }

        if (CapsulePrefs.isNetSpeed(this) && CapsuleStateBus.downloadExpiresAt > System.currentTimeMillis()) {
            val nowRx = TrafficStats.getTotalRxBytes()
            val nowTs = System.currentTimeMillis()
            if (lastRxBytes > 0L && nowTs > lastRxTs && nowRx >= lastRxBytes) {
                val bps = ((nowRx - lastRxBytes) * 1000.0) / (nowTs - lastRxTs)
                lastSpeedStr = when {
                    bps >= 1_048_576.0 -> String.format("%.1f MB/s", bps / 1_048_576.0)
                    bps >= 1024.0 -> String.format("%.0f KB/s", bps / 1024.0)
                    else -> ""
                }
            }
            lastRxBytes = nowRx
            lastRxTs = nowTs
        } else {
            lastSpeedStr = ""
            lastRxBytes = 0L
        }
    }

    private fun bindCurrentContent() {
        val now = System.currentTimeMillis()
        val hasCall = CapsuleStateBus.callExpiresAt > now
        val hasBt = CapsuleStateBus.btExpiresAt > now
        val hasVol = CapsuleStateBus.volumeExpiresAt > now
        val hasNotif = CapsuleStateBus.notifExpiresAt > now
        val hasDownload = CapsuleStateBus.downloadExpiresAt > now && CapsuleStateBus.downloadProgress >= 0
        val hasTargetAlert = CapsuleStateBus.chargeTargetExpiresAt > now
        val hasTimer = CapsuleStateBus.timerEndAt > now
        val hasMusic = CapsuleStateBus.isPlaying && CapsuleStateBus.trackTitle.isNotEmpty()

        val overrideColor: Int? = when {
            hasCall -> 0xFF22C55E.toInt()
            hasTargetAlert -> 0xFF22C55E.toInt()
            hasNotif && CapsuleStateBus.notifAccentColor != 0 -> CapsuleStateBus.notifAccentColor
            hasDownload -> 0xFF38BDF8.toInt()
            hasVol -> 0xFFA78BFA.toInt()
            hasBt -> 0xFF38BDF8.toInt()
            else -> null
        }
        updateMultiColorGlowBackground(overrideColor)

        val miniLp = layoutMini.layoutParams
        if (hasNotif) {
            miniLp.width = (292 * resources.displayMetrics.density).toInt()
            tvMiniSub.visibility = View.VISIBLE
        } else {
            miniLp.width = (CapsulePrefs.getCapWidthDp(this) * resources.displayMetrics.density).toInt()
            tvMiniSub.visibility = View.GONE
        }
        layoutMini.layoutParams = miniLp

        progressCapsuleBottom.visibility = if (hasDownload && !hasNotif && !hasCall) View.VISIBLE else View.GONE
        if (hasDownload) {
            progressCapsuleBottom.progress = CapsuleStateBus.downloadProgress.coerceIn(0, 100)
        }

        var showEq = false

        when {
            hasCall -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_call)
                tvMiniText.text = CapsuleStateBus.callText
                tvMiniRight.text = "Arama"
            }
            hasBt -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_bt)
                tvMiniText.text = CapsuleStateBus.btDeviceName
                tvMiniRight.text = if (CapsuleStateBus.btBattery >= 0) "%${CapsuleStateBus.btBattery}" else "Bağlı"
            }
            hasVol -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_volume)
                tvMiniText.text = CapsuleStateBus.volumeText
                tvMiniRight.text = ""
            }
            hasTargetAlert -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_charge)
                tvMiniText.text = CapsuleStateBus.chargeTargetAlertText
                tvMiniRight.text = "✅"
            }
            hasNotif -> {
                val appBmp = CapsuleStateBus.notifIcon
                if (appBmp != null) imgMiniIcon.setImageBitmap(appBmp) else imgMiniIcon.setImageResource(R.drawable.ic_vec_capsule)
                tvMiniText.text = if (CapsuleStateBus.notifIsVip) "★ ${CapsuleStateBus.notifTitle}" else CapsuleStateBus.notifTitle.ifEmpty { "Bildirim" }
                tvMiniSub.text = CapsuleStateBus.notifText
                tvMiniRight.text = ""
            }
            hasDownload -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_download)
                tvMiniText.text = CapsuleStateBus.downloadTitle
                tvMiniRight.text = if (lastSpeedStr.isNotEmpty()) "${CapsuleStateBus.downloadProgress}% • $lastSpeedStr" else "%${CapsuleStateBus.downloadProgress}"
            }
            hasTimer && (!hasMusic || preferTimerOverMusic) -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_timer)
                tvMiniText.text = if (hasMusic) "Sayaç ↔" else "Sayaç"
                tvMiniRight.text = formatTimer(CapsuleStateBus.timerEndAt - now)
            }
            hasMusic -> {
                val art = CapsuleStateBus.albumArt
                if (art != null) imgMiniIcon.setImageBitmap(art) else imgMiniIcon.setImageResource(R.drawable.ic_vec_play)
                tvMiniText.text = CapsuleStateBus.trackTitle
                if (hasTimer) {
                    tvMiniRight.text = "${formatTimer(CapsuleStateBus.timerEndAt - now)} ↔"
                } else {
                    tvMiniRight.text = ""
                    showEq = true
                }
            }
            lastLoggedCharging -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_charge)
                val voltV = lastVoltageMv / 1000f
                val watt = voltV * (abs(lastCurrentMa) / 1000f)
                tvMiniText.text = if (abs(lastCurrentMa) > 50) String.format("Şarj • %.1fW", watt) else String.format("Şarj • %.1fV", voltV)
                tvMiniRight.text = "%$lastLoggedLevel"
            }
            else -> {
                imgMiniIcon.setImageResource(R.drawable.ic_vec_capsule)
                tvMiniText.text = CapsuleStateBus.trackTitle.ifEmpty { "PulseCapsule" }
                tvMiniRight.text = if (lastLoggedLevel >= 0) "%$lastLoggedLevel" else ""
            }
        }

        if (showEq && currentMode == CapsuleMode.MINI) {
            layoutMiniEq.visibility = View.VISIBLE
            val eqColor = borderColors.firstOrNull() ?: 0xFF22C55E.toInt()
            eqBar1.backgroundTintList = ColorStateList.valueOf(eqColor)
            eqBar2.backgroundTintList = ColorStateList.valueOf(eqColor)
            eqBar3.backgroundTintList = ColorStateList.valueOf(eqColor)
            startEqAnimation()
        } else {
            layoutMiniEq.visibility = View.GONE
            stopEqAnimation()
        }

        if (currentMode == CapsuleMode.EXPANDED) {
            btnMediaPlayPause.setImageResource(
                if (CapsuleStateBus.isPlaying) R.drawable.ic_vec_pause else R.drawable.ic_vec_play
            )
            if (CapsuleStateBus.trackTitle.isNotEmpty()) {
                tvExpTitle.text = CapsuleStateBus.trackTitle
                tvExpSubtitle.text = CapsuleStateBus.trackArtist.ifEmpty { "Spotify" }
                val art = CapsuleStateBus.albumArt
                if (art != null) imgExpArt.setImageBitmap(art)
            } else {
                tvExpTitle.text = "Müzik Çalmıyor"
                tvExpSubtitle.text = "Spotify açıldığında burada görünür"
                imgExpArt.setImageResource(R.drawable.ic_vec_play)
            }

            // Şarkı İlerleme Çubuğu
            val dur = CapsuleStateBus.trackDurationMs
            if (dur > 0L && CapsuleStateBus.trackTitle.isNotEmpty()) {
                layoutExpMusicProgress.visibility = View.VISIBLE
                val elapsed = if (CapsuleStateBus.isPlaying) {
                    ((SystemClock.elapsedRealtime() - CapsuleStateBus.trackPosUpdatedAt) * CapsuleStateBus.playbackSpeed).toLong().coerceAtLeast(0L)
                } else 0L
                val curPos = (CapsuleStateBus.trackPositionMs + elapsed).coerceIn(0L, dur)
                progressExpMusic.progress = ((curPos * 1000L) / dur).toInt().coerceIn(0, 1000)
                tvExpPosTime.text = formatTimer(curPos)
                tvExpDurTime.text = formatTimer(dur)
            } else {
                layoutExpMusicProgress.visibility = View.GONE
            }

            // Canlı Pil & Watt Bilgisi
            val latest = db.getRecentEvents(1).firstOrNull()
            val pct = if (lastLoggedLevel >= 0) lastLoggedLevel else (latest?.level ?: 0)
            val tempC = String.format("%.1f", (latest?.tempTenths ?: 0) / 10f)
            val voltV = (if (lastVoltageMv > 0) lastVoltageMv else (latest?.voltageMv ?: 0)) / 1000f
            val curMa = lastCurrentMa
            val watt = voltV * (abs(curMa) / 1000f)
            val sign = if (lastLoggedCharging) "+" else "-"
            tvExpBatteryInfo.text = String.format(
                "Pil: %%%d • %s°C • %.2fV • %s%d mA (%.1fW)",
                pct, tempC, voltV, sign, abs(curMa), watt
            )
        }
    }

    private fun bindToolButtonStates() {
        val activeGreen = 0xFF22C55E.toInt()
        val normalColor = 0xFFE2E8F0.toInt()

        val fOn = CapsuleStateBus.isTorchOn
        btnToolFlash.setTextColor(if (fOn) activeGreen else normalColor)
        btnToolFlash.iconTint = ColorStateList.valueOf(if (fOn) activeGreen else normalColor)
        btnToolFlash.strokeColor = ColorStateList.valueOf(if (fOn) activeGreen else 0xFF2D3542.toInt())

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val mOn = am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        btnToolMute.setTextColor(if (mOn) 0xFFF59E0B.toInt() else normalColor)
        btnToolMute.iconTint = ColorStateList.valueOf(if (mOn) 0xFFF59E0B.toInt() else normalColor)
        btnToolMute.strokeColor = ColorStateList.valueOf(if (mOn) 0xFFF59E0B.toInt() else 0xFF2D3542.toInt())

        val tOn = CapsuleStateBus.timerEndAt > System.currentTimeMillis()
        btnToolTimer.strokeColor = ColorStateList.valueOf(if (tOn) activeGreen else 0xFF2D3542.toInt())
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
        if (!isCharging) targetAlertSentThisSession = false

        val targetPct = CapsulePrefs.getChargeTargetPct(this)
        if (isCharging && targetPct > 0 && pct >= targetPct && !targetAlertSentThisSession) {
            targetAlertSentThisSession = true
            CapsuleStateBus.chargeTargetAlertText = "Şarj Hedefine Ulaştı (%$pct)"
            CapsuleStateBus.chargeTargetExpiresAt = System.currentTimeMillis() + 6500L
            showMiniAnimated()
        }

        if (pct != lastLoggedLevel || isCharging != lastLoggedCharging) {
            db.insertEvent(pct, isCharging, tempTenths, voltageMv, currentMa)

            if (plugChanged) {
                sessionStartTs = System.currentTimeMillis()
                sessionStartLevel = pct
                sessionMaxTemp = tempTenths
                sessionWattSum = 0.0
                sessionWattSamples = 0
                sessionPlugType = when (plugged) {
                    BatteryManager.BATTERY_PLUGGED_AC -> "Priz"
                    BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                    else -> "Diğer"
                }
            } else if (isCharging && sessionStartTs > 0L) {
                if (tempTenths > sessionMaxTemp) sessionMaxTemp = tempTenths
                val w = (voltageMv / 1000.0) * (abs(currentMa) / 1000.0)
                if (w > 0.2) {
                    sessionWattSum += w
                    sessionWattSamples++
                }
            } else if (!isCharging && lastLoggedCharging && sessionStartTs > 0L) {
                val avgWattTenths = if (sessionWattSamples > 0) ((sessionWattSum / sessionWattSamples) * 10.0).toInt() else 0
                db.insertSession(sessionStartTs, System.currentTimeMillis(), sessionStartLevel, pct, sessionMaxTemp, sessionPlugType, avgWattTenths)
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
        return START_STICKY
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            CapsulePrefs.KEY_POS_X, CapsulePrefs.KEY_POS_Y -> {
                params.x = CapsulePrefs.getPosX(this)
                params.y = CapsulePrefs.getPosY(this)
                windowManager.updateViewLayout(rootView, params)
            }
            CapsulePrefs.KEY_CAP_WIDTH, CapsulePrefs.KEY_GLOW_LEVEL, CapsulePrefs.KEY_GLASS_STYLE -> {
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
            .setSmallIcon(R.drawable.ic_vec_capsule)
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
        CapsuleStateBus.onForceExpand = null
        CapsuleStateBus.onForceCollapse = null
        try { unregisterReceiver(eventReceiver) } catch (_: Exception) {}
        try { windowManager.removeView(rootView) } catch (_: Exception) {}
        super.onDestroy()
    }
}
