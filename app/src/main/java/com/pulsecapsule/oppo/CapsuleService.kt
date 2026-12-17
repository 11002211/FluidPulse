package com.pulsecapsule.oppo

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.input.InputManager
import android.media.AudioManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieDrawable
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import com.pulsecapsule.oppo.domain.PulseAction
import android.app.KeyguardManager
import com.pulsecapsule.oppo.domain.PulseDisplayMode
import com.pulsecapsule.oppo.engine.PulseCoordinator
import com.pulsecapsule.oppo.overlay.OverlayWindowController
import java.text.SimpleDateFormat
import java.util.concurrent.Executors
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class CapsuleService : Service(), SharedPreferences.OnSharedPreferenceChangeListener, InputManager.InputDeviceListener {

    companion object {
        const val ACTION_START = "com.pulsecapsule.oppo.START"
        const val ACTION_STOP = "com.pulsecapsule.oppo.STOP"
        private const val CHANNEL_ID = "pulse_capsule_min"
        private const val NOTIF_ID = 5054
    }

    private enum class CapsuleMode { DOT, MINI, EXPANDED }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var db: BatteryLogDb
    private val motion = CapsuleMotionEngine()

    private lateinit var viewPulseHalo: View
    private lateinit var layoutDot: LinearLayout
    private lateinit var tvDotIdleText: TextView
    private lateinit var layoutMiniRow: LinearLayout
    private lateinit var layoutMini: LinearLayout
    private lateinit var layoutSplitBubble: LinearLayout
    private lateinit var tvSplitText: TextView
    private lateinit var layoutMiniEq: LinearLayout
    private lateinit var eqBar1: View
    private lateinit var eqBar2: View
    private lateinit var eqBar3: View
    private lateinit var eqBar4: View
    private lateinit var progressMiniRing: ProgressBar
    private lateinit var progressCapsuleBottom: ProgressBar

    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutExpHeader: LinearLayout
    private lateinit var layoutExpTimerControls: LinearLayout
    private lateinit var btnExpTimerPlus1: MaterialButton
    private lateinit var btnExpTimerPlus5: MaterialButton
    private lateinit var btnExpTimerReset: MaterialButton
    private lateinit var layoutExpMusicProgress: LinearLayout
    private lateinit var seekExpMusic: SeekBar
    private lateinit var tvExpPosTime: TextView
    private lateinit var tvExpDurTime: TextView
    private lateinit var tvExpAudioOut: TextView
    private lateinit var btnExpCopyOtp: Button
    private lateinit var seekExpVolume: SeekBar

    private lateinit var imgMiniIcon: ShapeableImageView
    private lateinit var lottieMiniIcon: LottieAnimationView
    private lateinit var lottieMiniEq: LottieAnimationView
    private var currentLottieIconRes = 0
    private lateinit var tvMiniText: TextView
    private lateinit var tvMiniSub: TextView
    private lateinit var tvMiniRight: TextView
    private lateinit var btnMiniMute30: TextView

    private lateinit var imgExpArt: ShapeableImageView
    private lateinit var tvExpTitle: TextView
    private lateinit var tvExpSubtitle: TextView
    private lateinit var tvExpBatteryInfo: TextView
    private lateinit var btnMediaPlayPause: ImageButton
    private lateinit var btnToolSlot1: MaterialButton
    private lateinit var btnToolSlot2: MaterialButton
    private lateinit var btnToolSlot3: MaterialButton

    @Volatile private var isServiceDestroyed = false
    private var pendingSingleTapRunnable: Runnable? = null

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun cancelPendingSingleTap() {
        pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSingleTapRunnable = null
    }
    private var currentMode = CapsuleMode.DOT
    private var transitionToken = 0L
    private lateinit var overlayController: OverlayWindowController
    private val coordinator = PulseCoordinator()
    private var eqRunning = false
    private var lastArtForPalette: Bitmap? = null
    private var borderColors = intArrayOf(0xFF475569.toInt(), 0xFF64748B.toInt(), 0xFF475569.toInt())

    private var lastLoggedLevel = -1
    private var lastPeriodicLogTs = 0L
    private var lastLoggedCharging = false
    private var lastVoltageMv = 0
    private var lastCurrentMa = 0
    private var targetAlertSentThisSession = false
    private var lowAlertSentThisSession = false

    private var sessionStartTs = 0L
    private var sessionStartLevel = 0
    private var sessionMaxTemp = 0
    private var sessionPlugType = "Priz"
    private var sessionWattSum = 0.0
    private var sessionWattSamples = 0

    private var lastRxBytes = 0L
    private var lastRxTs = 0L
    private var lastSpeedStr = ""
    private lateinit var quickTools: CapsuleQuickTools
    private var lastTapMs = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val dbExecutor = Executors.newSingleThreadExecutor()
    private var collapseRunnable: Runnable? = null

    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (isServiceDestroyed) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@CapsuleService)) {
                AppLog.w("Service", "Overlay izni sonradan kaldırıldı, servis güvenli kapatılıyor")
                stopSelf()
                return
            }
            if (currentMode != CapsuleMode.DOT) {
                updateLiveMetrics()
                bindCurrentContent()
                val interval = if (currentMode == CapsuleMode.EXPANDED && CapsuleStateBus.isPlaying) 1000L else 1200L
                mainHandler.postDelayed(this, interval)
            } else if (CapsulePrefs.getIdleMode(this@CapsuleService) > 0) {
                bindDotIdleVisual()
                mainHandler.postDelayed(this, 15_000L)
            }
        }
    }

    private val eqRunnable = object : Runnable {
        override fun run() {
            if (isServiceDestroyed || !eqRunning || currentMode == CapsuleMode.DOT || !CapsuleStateBus.isPlaying) {
                eqRunning = false
                return
            }
            val style = CapsulePrefs.getEqStyle(this@CapsuleService)
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val volRatio = (am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)).coerceIn(0.25f, 1f)

            val animDur = if (style == 1) 260L else 320L
            when (style) {
                2 -> { // Minimal Nokta
                    eqBar1.visibility = View.GONE
                    eqBar3.visibility = View.GONE
                    eqBar4.visibility = View.GONE
                    eqBar2.visibility = View.VISIBLE
                    eqBar2.animate().scaleY(0.55f + (Math.random().toFloat() * 0.65f * volRatio)).setDuration(animDur).start()
                }
                else -> { // 4 Çubuklu Akıcı Dalga
                    eqBar1.visibility = View.VISIBLE
                    eqBar2.visibility = View.VISIBLE
                    eqBar3.visibility = View.VISIBLE
                    eqBar4.visibility = View.VISIBLE
                    eqBar1.animate().scaleY(0.32f + (Math.random().toFloat() * 0.78f * volRatio)).setDuration(animDur).start()
                    eqBar2.animate().scaleY(0.45f + (Math.random().toFloat() * 0.85f * volRatio)).setDuration(animDur).start()
                    eqBar3.animate().scaleY(0.38f + (Math.random().toFloat() * 0.80f * volRatio)).setDuration(animDur).start()
                    eqBar4.animate().scaleY(0.30f + (Math.random().toFloat() * 0.75f * volRatio)).setDuration(animDur).start()
                }
            }
            mainHandler.postDelayed(this, animDur + 40L)
        }
    }

    private val stateListener = object : CapsuleStateBus.Listener {
        override fun onCapsuleStateChanged(triggerReveal: Boolean, isTrackChange: Boolean) {
            mainHandler.post {
                if (isServiceDestroyed) return@post
                if (CapsuleStateBus.isMainActivityForeground && !CapsulePrefs.isPreviewTouch(this@CapsuleService) && !CapsuleStateBus.tourActive) {
                    if (currentMode != CapsuleMode.DOT) {
                        collapseAnimatedToDot()
                    }
                    bindCurrentContent()
                    return@post
                }
                if (triggerReveal) {
                    if (isTrackChange && currentMode == CapsuleMode.MINI) {
                        motion.animateTrackPulse(this@CapsuleService, layoutMini, imgMiniIcon)
                    }
                    if (currentMode != CapsuleMode.EXPANDED && (CapsuleStateBus.notifIsVip || CapsuleStateBus.chargeTargetExpiresAt > System.currentTimeMillis())) {
                        motion.triggerPulseHalo(this@CapsuleService, viewPulseHalo, 0x77CBD5E1.toInt())
                    }
                    if (currentMode == CapsuleMode.DOT) {
                        val behavior = CapsulePrefs.getTrackBehavior(this@CapsuleService)
                        if (isTrackChange && behavior == 1) {
                            showMiniAnimated(customHideMs = 3000L)
                        } else {
                            showMiniAnimated()
                        }
                    } else {
                        bindCurrentContent()
                        scheduleAutoCollapse()
                    }
                } else {
                    bindCurrentContent()
                }
            }
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryEvent(intent)
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    if (!CapsulePrefs.isVolumeCapsule(context)) return
                    val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                    if (stream == AudioManager.STREAM_MUSIC || stream == AudioManager.STREAM_RING) {
                        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
                        val cur = am.getStreamVolume(stream)
                        CapsuleStateBus.volumePercent = ((cur * 100f) / max).toInt().coerceIn(0, 100)
                        CapsuleStateBus.volumeExpiresAt = System.currentTimeMillis() + 2400L
                        showMiniAnimated()
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val name = try { dev?.name } catch (_: SecurityException) { null } ?: "Bluetooth Cihazı"
                    CapsuleStateBus.btDeviceName = name
                    CapsuleStateBus.btBattery = -1
                    CapsuleStateBus.btExpiresAt = System.currentTimeMillis() + 4500L
                    CapsulePrefs.appendTimeline(context, "Bluetooth", "$name bağlandı")

                    if (CapsulePrefs.isBtAutoVol(context)) {
                        try {
                            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val target = ((max * CapsulePrefs.getBtVolPct(context)) / 100f).toInt().coerceIn(0, max)
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                        } catch (_: Exception) {}
                    }
                    showMiniAnimated()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    eqRunning = false
                    cancelPendingSingleTap()
                    mainHandler.removeCallbacks(tickerRunnable)
                    collapseRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (::lottieMiniEq.isInitialized) try { lottieMiniEq.cancelAnimation() } catch (_: Exception) {}
                    hideLottieIcon()
                    coordinator.dispatch(PulseAction.ScreenOff)
                    collapseToTransparentDot()
                }
                Intent.ACTION_SCREEN_ON -> {
                    val next = coordinator.dispatch(PulseAction.ScreenOn)
                    if (next.mode == PulseDisplayMode.MINI && (next.activeEvent?.persistent == true || hasPersistentActivity())) {
                        showMiniAnimated()
                    } else {
                        bindDotIdleVisual()
                        if (CapsulePrefs.getIdleMode(this@CapsuleService) > 0) {
                            mainHandler.removeCallbacks(tickerRunnable)
                            mainHandler.post(tickerRunnable)
                        }
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.w("CapsuleService", "Android FGS timeout tetiklendi (fgsType=$fgsType); servis güvenli kapatılıyor.")
        cleanupResources()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf(startId)
    }

    override fun onCreate() {
        super.onCreate()
        db = BatteryLogDb(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayController = OverlayWindowController(windowManager)
        coordinator.dispatch(PulseAction.ServiceActiveChanged(true))
        coordinator.dispatch(PulseAction.OverlayPermissionChanged(true))
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, buildForegroundNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildForegroundNotification())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            coordinator.dispatch(PulseAction.OverlayPermissionChanged(false))
            stopSelf()
            return
        }
        try {
            inflateOverlay()
        } catch (t: Throwable) {
            AppLog.e("Service", "Overlay başlatılamadı", t)
            stopSelf()
            return
        }
        CapsulePrefs.prefs(this).registerOnSharedPreferenceChangeListener(this)
        CapsuleStateBus.addListener(stateListener)
        quickTools = CapsuleQuickTools(this, mainHandler) { if (!isServiceDestroyed) bindCurrentContent() }
        quickTools.registerTorchCallback()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(systemReceiver, f)
        }

        try {
            val im = getSystemService(Context.INPUT_SERVICE) as InputManager
            im.registerInputDeviceListener(this, mainHandler)
        } catch (_: Exception) {}

        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { handleBatteryEvent(it) }
        if (CapsulePrefs.isLanSyncEnabled(this)) {
            LocalLanSync.startServer(this, db)
        }
        CapsuleNotificationListener.refreshNow(this)
        CapsulePrefs.prefs(this).edit().putBoolean(CapsulePrefs.KEY_RUNNING, true).apply()
        bindDotIdleVisual()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this))) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateWindowPositionForMode(currentMode)
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        handleInputDeviceEvent(deviceId, true)
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        handleInputDeviceEvent(deviceId, false)
    }

    override fun onInputDeviceChanged(deviceId: Int) {}

    private fun handleInputDeviceEvent(deviceId: Int, added: Boolean) {
        try {
            val dev = InputDevice.getDevice(deviceId)
            val isStylus = dev != null && (dev.sources and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
            val isExtKb = dev != null && !dev.isVirtual && (dev.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD && dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            if (isStylus) {
                CapsuleStateBus.hwBadgeType = 2
                CapsuleStateBus.hwBadgeTitle = if (added) "M-Pencil Bağlandı" else "M-Pencil Çıkarıldı"
                CapsuleStateBus.hwBadgeExpiresAt = System.currentTimeMillis() + 3500L
                showMiniAnimated()
            } else if (isExtKb) {
                CapsuleStateBus.hwBadgeType = 1
                CapsuleStateBus.hwBadgeTitle = if (added) "Manyetik Klavye Hazır" else "Klavye Ayrıldı"
                CapsuleStateBus.hwBadgeExpiresAt = System.currentTimeMillis() + 3500L
                showMiniAnimated()
            }
        } catch (_: Exception) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun inflateOverlay() {
        val themedCtx = ContextThemeWrapper(this, R.style.Theme_PulseCapsule)
        rootView = LayoutInflater.from(themedCtx).inflate(R.layout.overlay_capsule, null)

        viewPulseHalo = rootView.findViewById(R.id.viewPulseHalo)
        layoutDot = rootView.findViewById(R.id.layoutDot)
        tvDotIdleText = rootView.findViewById(R.id.tvDotIdleText)
        layoutMiniRow = rootView.findViewById(R.id.layoutMiniRow)
        layoutMini = rootView.findViewById(R.id.layoutMini)
        layoutMini.clipToOutline = true
        layoutSplitBubble = rootView.findViewById(R.id.layoutSplitBubble)
        tvSplitText = rootView.findViewById(R.id.tvSplitText)
        layoutMiniEq = rootView.findViewById(R.id.layoutMiniEq)
        eqBar1 = rootView.findViewById(R.id.eqBar1)
        eqBar2 = rootView.findViewById(R.id.eqBar2)
        eqBar3 = rootView.findViewById(R.id.eqBar3)
        eqBar4 = rootView.findViewById(R.id.eqBar4)
        progressMiniRing = rootView.findViewById(R.id.progressMiniRing)
        progressCapsuleBottom = rootView.findViewById(R.id.progressCapsuleBottom)

        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutExpanded.clipToOutline = true
        layoutExpHeader = rootView.findViewById(R.id.layoutExpHeader)
        layoutExpTimerControls = rootView.findViewById(R.id.layoutExpTimerControls)
        btnExpTimerPlus1 = rootView.findViewById(R.id.btnExpTimerPlus1)
        btnExpTimerPlus5 = rootView.findViewById(R.id.btnExpTimerPlus5)
        btnExpTimerReset = rootView.findViewById(R.id.btnExpTimerReset)
        layoutExpMusicProgress = rootView.findViewById(R.id.layoutExpMusicProgress)
        seekExpMusic = rootView.findViewById(R.id.seekExpMusic)
        tvExpPosTime = rootView.findViewById(R.id.tvExpPosTime)
        tvExpDurTime = rootView.findViewById(R.id.tvExpDurTime)
        tvExpAudioOut = rootView.findViewById(R.id.tvExpAudioOut)
        btnExpCopyOtp = rootView.findViewById(R.id.btnExpCopyOtp)
        seekExpVolume = rootView.findViewById(R.id.seekExpVolume)

        imgMiniIcon = rootView.findViewById(R.id.imgMiniIcon)
        lottieMiniIcon = rootView.findViewById(R.id.lottieMiniIcon)
        lottieMiniEq = rootView.findViewById(R.id.lottieMiniEq)
        tvMiniText = rootView.findViewById(R.id.tvMiniText)
        tvMiniSub = rootView.findViewById(R.id.tvMiniSub)
        tvMiniRight = rootView.findViewById(R.id.tvMiniRight)
        btnMiniMute30 = rootView.findViewById(R.id.btnMiniMute30)

        imgExpArt = rootView.findViewById(R.id.imgExpArt)
        tvExpTitle = rootView.findViewById(R.id.tvExpTitle)
        tvExpSubtitle = rootView.findViewById(R.id.tvExpSubtitle)
        tvExpBatteryInfo = rootView.findViewById(R.id.tvExpBatteryInfo)
        btnMediaPlayPause = rootView.findViewById(R.id.btnMediaPlayPause)
        btnToolSlot1 = rootView.findViewById(R.id.btnToolSlot1)
        btnToolSlot2 = rootView.findViewById(R.id.btnToolSlot2)
        btnToolSlot3 = rootView.findViewById(R.id.btnToolSlot3)

        tvMiniText.isSelected = true

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = CapsulePrefs.getPosX(this@CapsuleService, isLand)
            y = CapsulePrefs.getPosY(this@CapsuleService, isLand)
        }

        rootView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && currentMode != CapsuleMode.DOT) {
                collapseAnimatedToDot()
                true
            } else false
        }

        attachDotTouchAndDrag()
        attachMiniTouchAndSwipe()

        layoutSplitBubble.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            showExpandedAnimated()
        }

        tvExpAudioOut.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            SafeSystemBridge.openMediaOutputSwitcher(this)
            collapseAnimatedToDot()
        }

        btnExpTimerPlus1.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            val base = maxOf(System.currentTimeMillis(), CapsuleStateBus.timerEndAt)
            CapsuleStateBus.timerEndAt = base + 60_000L
            bindCurrentContent()
            scheduleAutoCollapse(5500L)
        }
        btnExpTimerPlus5.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            val base = maxOf(System.currentTimeMillis(), CapsuleStateBus.timerEndAt)
            CapsuleStateBus.timerEndAt = base + 5 * 60_000L
            bindCurrentContent()
            scheduleAutoCollapse(5500L)
        }
        btnExpTimerReset.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            CapsuleStateBus.timerEndAt = 0L
            bindCurrentContent()
            scheduleAutoCollapse(4000L)
        }

        rootView.findViewById<ImageButton>(R.id.btnExpCollapse).setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            collapseAnimatedToDot()
        }

        layoutExpHeader.setOnClickListener {
            openSpotify()
            collapseAnimatedToDot()
        }

        btnExpCopyOtp.setOnClickListener {
            val code = CapsuleStateBus.otpCode
            if (code.isNotEmpty()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("OTP", code))
                Toast.makeText(this, "Kod kopyalandı: $code", Toast.LENGTH_SHORT).show()
                SafeSystemBridge.tickHaptic(this, it)
                CapsuleStateBus.otpExpiresAt = 0L
                collapseToTransparentDot()
            }
        }

        btnMiniMute30.setOnClickListener {
            val pkg = CapsuleStateBus.notifPkg
            if (pkg.isNotEmpty()) {
                CapsulePrefs.mutePackage30Min(this, pkg)
                CapsuleStateBus.notifExpiresAt = 0L
                Toast.makeText(this, "Bildirimler 30 dk susturuldu", Toast.LENGTH_SHORT).show()
                collapseToTransparentDot()
            }
        }

        rootView.findViewById<ImageButton>(R.id.btnMediaPrev).setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            scheduleAutoCollapse(4000L)
        }
        btnMediaPlayPause.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            mainHandler.postDelayed({ CapsuleNotificationListener.refreshNow(this) }, 280L)
            scheduleAutoCollapse(5500L)
        }
        rootView.findViewById<ImageButton>(R.id.btnMediaNext).setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_NEXT)
            scheduleAutoCollapse(4000L)
        }

        seekExpVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    try {
                        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, ((p * max) / 100f).toInt().coerceIn(0, max), 0)
                    } catch (_: Exception) {}
                    scheduleAutoCollapse(4000L)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekExpMusic.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && CapsuleStateBus.trackDurationMs > 0L) {
                    val targetMs = (p * CapsuleStateBus.trackDurationMs) / 1000L
                    tvExpPosTime.text = formatTimer(targetMs)
                    scheduleAutoCollapse(5000L)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {
                collapseRunnable?.let { mainHandler.removeCallbacks(it) }
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val dur = CapsuleStateBus.trackDurationMs
                if (dur > 0L && sb != null) {
                    val targetMs = (sb.progress * dur) / 1000L
                    try {
                        CapsuleStateBus.activeController?.transportControls?.seekTo(targetMs)
                    } catch (_: Exception) {}
                    CapsuleStateBus.trackPositionMs = targetMs
                    CapsuleStateBus.trackPosUpdatedAt = SystemClock.elapsedRealtime()
                    scheduleAutoCollapse(5000L)
                }
            }
        })

        bindToolSlotClick(btnToolSlot1, 1)
        bindToolSlotClick(btnToolSlot2, 2)
        bindToolSlotClick(btnToolSlot3, 3)

        if (overlayController.attach(rootView, params)) {
            updateWindowPositionForMode(CapsuleMode.DOT)
        } else {
            coordinator.dispatch(PulseAction.OverlayPermissionChanged(false))
            stopSelf()
        }
    }

    private fun bindToolSlotClick(btn: MaterialButton, slot: Int) {
        btn.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            when (CapsulePrefs.getToolSlot(this, slot)) {
                0 -> quickTools.toggleFlashlight()
                1 -> quickTools.toggleMute()
                2 -> {
                    val base = maxOf(System.currentTimeMillis(), CapsuleStateBus.timerEndAt)
                    CapsuleStateBus.timerEndAt = base + 5 * 60_000L
                }
                3 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val txt = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                    if (txt.isNotEmpty()) {
                        LanTransfer.sendClipboard(this, txt) { _, msg ->
                            mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                        }
                    } else {
                        Toast.makeText(this, "Pano boş", Toast.LENGTH_SHORT).show()
                    }
                }
                4 -> LocalLanSync.discoverAndSync(this, db) { _, msg ->
                    mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                }
                5 -> LanTransfer.sendRing(this) { _, msg ->
                    mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                }
                6 -> {
                    val next = !CapsulePrefs.isFocusMode(this)
                    CapsulePrefs.setFocusMode(this, next)
                    Toast.makeText(this, if (next) "Odak Modu Açık" else "Odak Modu Kapalı", Toast.LENGTH_SHORT).show()
                }
            }
            bindToolButtonStates()
            bindCurrentContent()
            scheduleAutoCollapse(4000L)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDotTouchAndDrag() {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong().coerceIn(220L, 350L)

        layoutDot.setOnClickListener {
            SafeSystemBridge.tickHaptic(this, it)
            showExpandedAnimated()
        }

        layoutDot.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    motion.applySquish(this, v, true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (CapsulePrefs.isDragMode(this)) {
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                        if (moved) {
                            params.x = (startX + dx.toInt()).coerceAtLeast(0)
                            params.y = (startY + dy.toInt()).coerceAtLeast(0)
                            overlayController.updateLayout(rootView, params)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    motion.applySquish(this, v, false)
                    if (moved && CapsulePrefs.isDragMode(this)) {
                        cancelPendingSingleTap()
                        snapDragPositionWithSpring()
                    } else {
                        val existing = pendingSingleTapRunnable
                        if (existing != null) {
                            cancelPendingSingleTap()
                            handleDoubleTapShortcut()
                        } else {
                            val r = Runnable {
                                pendingSingleTapRunnable = null
                                if (!isServiceDestroyed) {
                                    v.performClick()
                                }
                            }
                            pendingSingleTapRunnable = r
                            mainHandler.postDelayed(r, doubleTapTimeout)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelPendingSingleTap()
                    motion.applySquish(this, v, false)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    if (moved && CapsulePrefs.isDragMode(this)) {
                        params.x = startX
                        params.y = startY
                        overlayController.updateLayout(rootView, params)
                    }
                    moved = false
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachMiniTouchAndSwipe() {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val vertSwipeThresh = dp(28f)
        val horizSwipeThresh = dp(40f)
        val fadeSpan = dp(120f).coerceAtLeast(1f)
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong().coerceIn(220L, 350L)

        layoutMini.setOnClickListener {
            if (CapsuleStateBus.notifExpiresAt > System.currentTimeMillis()) {
                openNotificationApp()
                collapseAnimatedToDot()
            } else {
                SafeSystemBridge.tickHaptic(this, it)
                showExpandedAnimated()
            }
        }

        layoutMini.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    motion.applySquish(this, v, true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (CapsulePrefs.isDragMode(this)) {
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                        if (moved) {
                            params.x = (startX + dx.toInt()).coerceAtLeast(0)
                            params.y = (startY + dy.toInt()).coerceAtLeast(0)
                            overlayController.updateLayout(rootView, params)
                        }
                    } else {
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                        if (abs(dx) >= abs(dy) && abs(dx) > touchSlop) {
                            v.translationX = dx * 0.42f
                            if (!CapsuleStateBus.isPlaying) {
                                v.alpha = (1f - (abs(dx) / fadeSpan)).coerceIn(0.35f, 1f)
                            }
                        } else if (abs(dy) > touchSlop) {
                            v.translationY = dy * 0.30f
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelPendingSingleTap()
                    motion.applySquish(this, v, false)
                    v.animate().translationX(0f).translationY(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(150L).start()
                    if (moved && CapsulePrefs.isDragMode(this)) {
                        params.x = startX
                        params.y = startY
                        overlayController.updateLayout(rootView, params)
                    }
                    moved = false
                    true
                }
                MotionEvent.ACTION_UP -> {
                    motion.applySquish(this, v, false)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(180L).start()

                    if (moved && CapsulePrefs.isDragMode(this)) {
                        cancelPendingSingleTap()
                        snapDragPositionWithSpring()
                    } else if (!CapsulePrefs.isDragMode(this) && abs(dy) > abs(dx) && abs(dy) > vertSwipeThresh) {
                        cancelPendingSingleTap()
                        if (dy < 0f) {
                            SafeSystemBridge.tickHaptic(this, v)
                            collapseAnimatedToDot()
                        } else {
                            SafeSystemBridge.tickHaptic(this, v)
                            showExpandedAnimated()
                        }
                    } else if (!CapsulePrefs.isDragMode(this) && abs(dx) > horizSwipeThresh) {
                        cancelPendingSingleTap()
                        if (CapsuleStateBus.isPlaying) {
                            SafeSystemBridge.tickHaptic(this, v)
                            if (dx < 0f) {
                                SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_NEXT)
                                motion.animateSwipeNudge(v, -1)
                            } else {
                                SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                                motion.animateSwipeNudge(v, 1)
                            }
                            scheduleAutoCollapse()
                        } else {
                            collapseAnimatedToDot()
                        }
                    } else if (!moved || (abs(dx) <= touchSlop && abs(dy) <= touchSlop)) {
                        val existing = pendingSingleTapRunnable
                        if (existing != null) {
                            cancelPendingSingleTap()
                            handleDoubleTapShortcut()
                        } else {
                            val r = Runnable {
                                pendingSingleTapRunnable = null
                                if (!isServiceDestroyed) {
                                    v.performClick()
                                }
                            }
                            pendingSingleTapRunnable = r
                            mainHandler.postDelayed(r, doubleTapTimeout)
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun handleDoubleTapShortcut() {
        SafeSystemBridge.tickHaptic(this)
        when (CapsulePrefs.getDoubleTapAction(this)) {
            0 -> SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            1 -> SafeSystemBridge.dispatchMediaAction(this, KeyEvent.KEYCODE_MEDIA_NEXT)
            2 -> {
                val next = !CapsulePrefs.isFocusMode(this)
                CapsulePrefs.setFocusMode(this, next)
                Toast.makeText(this, if (next) "Odak Modu Açık" else "Odak Modu Kapalı", Toast.LENGTH_SHORT).show()
            }
            3 -> LocalLanSync.discoverAndSync(this, db) { _, msg ->
                mainHandler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun updateWindowPositionForMode(mode: CapsuleMode) {
        try {
            val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val screenW = resources.displayMetrics.widthPixels
            val density = resources.displayMetrics.density

            val isTablet = resources.configuration.smallestScreenWidthDp >= 600
            val savedX = CapsulePrefs.getPosX(this, isLand)
            val savedY = CapsulePrefs.getPosY(this, isLand)
            val miniW = (CapsulePrefs.getCapWidthDp(this) * density).toInt()
            val dotW = (76 * density).toInt()
            val expW = ((if (isTablet) 400 else 342) * density).toInt()
            if (layoutExpanded.layoutParams.width != expW) {
                layoutExpanded.layoutParams.width = expW
            }

            val anchorCenter = savedX + (miniW / 2)
            val targetW = when (mode) {
                CapsuleMode.DOT -> dotW
                CapsuleMode.MINI -> miniW
                CapsuleMode.EXPANDED -> expW
            }

            params.x = (anchorCenter - targetW / 2).coerceIn(10, (screenW - targetW - 10).coerceAtLeast(10))
            params.y = savedY

            val passThrough = (mode == CapsuleMode.DOT && CapsulePrefs.isStatusPassThrough(this) && !CapsulePrefs.isDragMode(this))
            if (passThrough) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            }
            overlayController.updateLayout(rootView, params)
        } catch (_: Exception) {}
    }

    private fun performSoftHaptic(view: View, isConfirm: Boolean = false) {
        try {
            val code = if (isConfirm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                HapticFeedbackConstants.CONTEXT_CLICK
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            view.performHapticFeedback(code)
        } catch (_: Exception) {}
    }

    private fun beginMorphTransition() {
        try {
            if (!CapsulePrefs.isEcoMode(this) && ::rootView.isInitialized && rootView.isAttachedToWindow) {
                (rootView as? ViewGroup)?.let { group ->
                    val ts = TransitionSet().apply {
                        ordering = TransitionSet.ORDERING_TOGETHER
                        addTransition(ChangeBounds())
                        addTransition(Fade())
                        duration = 210L
                        interpolator = DecelerateInterpolator(1.6f)
                    }
                    TransitionManager.beginDelayedTransition(group, ts)
                }
            }
        } catch (_: Exception) {}
    }

    private fun snapDragPositionWithSpring() {
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val curW = rootView.width.coerceAtLeast((76 * resources.displayMetrics.density).toInt())
        val curH = rootView.height.coerceAtLeast((40 * resources.displayMetrics.density).toInt())
        val targetX = params.x.coerceIn(10, (screenW - curW - 10).coerceAtLeast(10))
        val targetY = params.y.coerceIn(0, (screenH - curH - 20).coerceAtLeast(0))
        motion.animateWindowSnap(windowManager, rootView, params, targetX, targetY) {
            CapsulePrefs.setPosX(this, targetX, isLand)
            CapsulePrefs.setPosY(this, targetY, isLand)
        }
    }

    private fun showMiniAnimated(customHideMs: Long? = null) {
        transitionToken++
        if (CapsuleStateBus.isMainActivityForeground && !CapsulePrefs.isPreviewTouch(this) && !CapsuleStateBus.tourActive) {
            if (currentMode != CapsuleMode.DOT) collapseAnimatedToDot()
            return
        }
        val now = System.currentTimeMillis()
        val isUrgent = CapsuleStateBus.callExpiresAt > now || CapsuleStateBus.hwBadgeExpiresAt > now || CapsuleStateBus.chargeTargetExpiresAt > now || CapsuleStateBus.remotePeerAlertExpiresAt > now
        if (CapsulePrefs.isCinemaHide(this) && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && currentMode == CapsuleMode.DOT && !isUrgent) {
            return
        }
        layoutExpanded.animate().cancel()
        layoutMiniRow.animate().cancel()
        beginMorphTransition()
        coordinator.dispatch(PulseAction.TapDot)
        currentMode = CapsuleMode.MINI
        layoutDot.visibility = View.GONE
        layoutExpanded.visibility = View.GONE
        layoutMiniRow.visibility = View.VISIBLE

        updateWindowPositionForMode(CapsuleMode.MINI)
        SafeSystemBridge.applyLiquidGlassWindowBlur(windowManager, rootView, params, CapsulePrefs.isLiquidGlass(this), radiusPx = 16)
        updateLiveMetrics()
        bindCurrentContent()
        motion.animateModeReveal(this, layoutMiniRow, isExpand = false)

        mainHandler.removeCallbacks(tickerRunnable)
        mainHandler.post(tickerRunnable)
        scheduleAutoCollapse(customHideMs)
    }

    private fun showExpandedAnimated() {
        transitionToken++
        layoutExpanded.animate().cancel()
        layoutMiniRow.animate().cancel()
        beginMorphTransition()
        performSoftHaptic(rootView, isConfirm = false)
        coordinator.dispatch(PulseAction.TapMini)
        currentMode = CapsuleMode.EXPANDED
        layoutDot.visibility = View.GONE
        layoutMiniRow.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE

        updateWindowPositionForMode(CapsuleMode.EXPANDED)
        SafeSystemBridge.applyLiquidGlassWindowBlur(windowManager, rootView, params, CapsulePrefs.isLiquidGlass(this), radiusPx = 24)
        updateLiveMetrics()
        bindToolButtonStates()
        bindCurrentContent()
        motion.animateModeReveal(this, layoutExpanded, isExpand = true)

        mainHandler.removeCallbacks(tickerRunnable)
        mainHandler.post(tickerRunnable)
        scheduleAutoCollapse(extraMs = 6500L)
    }

    private fun collapseAnimatedToDot() {
        val token = ++transitionToken
        if (currentMode == CapsuleMode.EXPANDED && ::rootView.isInitialized) {
            performSoftHaptic(rootView, isConfirm = false)
        }
        val activeView = when (currentMode) {
            CapsuleMode.EXPANDED -> layoutExpanded
            CapsuleMode.MINI -> layoutMiniRow
            CapsuleMode.DOT -> {
                collapseToTransparentDot()
                return
            }
        }
        motion.animateCollapseToDot(this, activeView) {
            if (token == transitionToken) collapseToTransparentDot()
        }
    }

    private fun collapseToTransparentDot() {
        motion.cancelAll()
        if (currentMode != CapsuleMode.DOT) {
            coordinator.dispatch(PulseAction.CollapseToDot)
        }
        currentMode = CapsuleMode.DOT
        eqRunning = false
        layoutMiniRow.visibility = View.GONE
        layoutExpanded.visibility = View.GONE
        layoutDot.visibility = View.VISIBLE
        SafeSystemBridge.applyLiquidGlassWindowBlur(windowManager, rootView, params, false)
        updateWindowPositionForMode(CapsuleMode.DOT)
        bindDotIdleVisual()
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
    }

    private fun bindDotIdleVisual() {
        if (CapsulePrefs.isPreviewTouch(this)) {
            layoutDot.setBackgroundResource(R.drawable.bg_capsule_dot_preview)
            tvDotIdleText.visibility = View.GONE
            return
        }
        val mode = CapsulePrefs.getIdleMode(this)
        if (mode == 0) {
            layoutDot.setBackgroundResource(R.drawable.bg_capsule_dot_invisible)
            tvDotIdleText.visibility = View.GONE
        } else {
            val pct = lastLoggedLevel.coerceAtLeast(0)
            val txt = if (mode == 2) {
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                "$time • %$pct"
            } else "%$pct"
            tvDotIdleText.text = txt
            tvDotIdleText.visibility = View.VISIBLE
            layoutDot.background = SafeSystemBridge.buildCapsuleBackground(
                this, intArrayOf(0xFF334155.toInt()), 40f, 2, true, 75, false
            )
        }
    }

    private fun hasPersistentActivity(): Boolean {
        val now = System.currentTimeMillis()
        if (CapsuleStateBus.isPlaying && CapsuleStateBus.trackTitle.isNotBlank()) return true
        if (CapsuleStateBus.callExpiresAt > now) return true
        if (CapsuleStateBus.liveActivityExpiresAt > now) return true
        if (CapsuleStateBus.timerEndAt > now) return true
        if (CapsuleStateBus.downloadExpiresAt > now && CapsuleStateBus.downloadProgress in 0..99) return true
        if (CapsuleStateBus.notifExpiresAt > now || CapsuleStateBus.otpExpiresAt > now) return true
        if (CapsuleStateBus.btExpiresAt > now || CapsuleStateBus.hwBadgeExpiresAt > now) return true
        if (CapsuleStateBus.remotePeerAlertExpiresAt > now || CapsuleStateBus.chargeTargetExpiresAt > now) return true
        return false
    }

    private fun scheduleAutoCollapse(extraMs: Long? = null) {
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        if (currentMode == CapsuleMode.MINI && hasPersistentActivity()) {
            return
        }
        val token = transitionToken
        val base = (CapsulePrefs.getAutoHideSec(this).coerceAtLeast(3)) * 1000L
        val delay = extraMs ?: base
        val r = Runnable {
            if (token != transitionToken) return@Runnable
            if (currentMode == CapsuleMode.EXPANDED && hasPersistentActivity()) {
                showMiniAnimated()
            } else if (currentMode == CapsuleMode.MINI && hasPersistentActivity()) {
                // Aktif müzik/çağrı/canlı etkinlik varken mini adayı koru
            } else {
                collapseAnimatedToDot()
            }
        }
        collapseRunnable = r
        mainHandler.postDelayed(r, delay)
    }

    private fun updateLiveMetrics() {
        lastCurrentMa = SafeSystemBridge.readBatteryCurrentMa(this)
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

    private fun isNightAmoledActive(): Boolean {
        if (!CapsulePrefs.isNightAmoled(this)) return false
        val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hr >= 23 || hr < 7
    }

    private fun showLottieIcon(resId: Int, loop: Boolean = true) {
        val reducedOrMinimal = CapsuleMotionEngine.isReducedMotion(this) ||
            CapsulePrefs.getMotionMode(this) == MotionMode.MINIMAL.id
        imgMiniIcon.visibility = View.GONE
        lottieMiniIcon.visibility = View.VISIBLE
        if (currentLottieIconRes != resId) {
            currentLottieIconRes = resId
            try {
                lottieMiniIcon.setAnimation(resId)
                lottieMiniIcon.repeatCount = if (loop && !reducedOrMinimal) LottieDrawable.INFINITE else 0
                if (reducedOrMinimal) {
                    lottieMiniIcon.progress = 1f
                    lottieMiniIcon.pauseAnimation()
                } else {
                    lottieMiniIcon.playAnimation()
                }
            } catch (_: Exception) {
                hideLottieIcon()
            }
        } else if (loop && !reducedOrMinimal && !lottieMiniIcon.isAnimating) {
            try { lottieMiniIcon.playAnimation() } catch (_: Exception) {}
        } else if (reducedOrMinimal && lottieMiniIcon.isAnimating) {
            try { lottieMiniIcon.pauseAnimation() } catch (_: Exception) {}
        }
    }

    private fun hideLottieIcon() {
        if (currentLottieIconRes != 0) {
            try { lottieMiniIcon.cancelAnimation() } catch (_: Exception) {}
            currentLottieIconRes = 0
        }
        lottieMiniIcon.visibility = View.GONE
        imgMiniIcon.visibility = View.VISIBLE
    }

    private fun bindCurrentContent() {
        val now = System.currentTimeMillis()
        val hasCall = CapsuleStateBus.callExpiresAt > now
        val hasHw = CapsuleStateBus.hwBadgeExpiresAt > now
        val hasBt = CapsuleStateBus.btExpiresAt > now
        val hasVol = CapsuleStateBus.volumeExpiresAt > now
        val hasLive = CapsuleStateBus.liveActivityExpiresAt > now
        val hasNotif = CapsuleStateBus.notifExpiresAt > now
        val hasRemoteAlert = CapsuleStateBus.remotePeerAlertExpiresAt > now
        val hasDownload = CapsuleStateBus.downloadExpiresAt > now && CapsuleStateBus.downloadProgress >= 0
        val hasTargetAlert = CapsuleStateBus.chargeTargetExpiresAt > now
        val hasTimer = CapsuleStateBus.timerEndAt > now
        val hasMusic = CapsuleStateBus.isPlaying && CapsuleStateBus.trackTitle.isNotEmpty()
        val isKeyguardLocked = (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
        val hasOtp = CapsuleStateBus.otpExpiresAt > now && CapsuleStateBus.otpCode.isNotEmpty() && !isKeyguardLocked

        val art = CapsuleStateBus.albumArt
        if (art != null && art != lastArtForPalette) {
            lastArtForPalette = art
            borderColors = extract3Colors(art)
        }

        val overrideColor: Int? = when {
            hasCall || hasTargetAlert -> 0xFF528C6F.toInt()
            hasNotif && CapsuleStateBus.notifAccentColor != 0 -> CapsuleStateBus.notifAccentColor
            hasHw || hasLive || hasDownload || hasBt || hasRemoteAlert -> 0xFF64748B.toInt()
            hasVol -> 0xFF7C8594.toInt()
            else -> null
        }

        val colors = if (overrideColor != null) intArrayOf(overrideColor, overrideColor, overrideColor) else borderColors
        val density = resources.displayMetrics.density
        val cornerPx = CapsulePrefs.getCapCornerDp(this) * density
        val bwPx = (CapsulePrefs.getCapBorderWidthDp(this) * density).toInt()
        val isLiquid = CapsulePrefs.isLiquidGlass(this)
        val op = CapsulePrefs.getCapOpacity(this)
        val night = isNightAmoledActive()

        val themeAccent = SafeSystemBridge.themeAccentColor(this)
        val ambientTint = if (currentMode == CapsuleMode.EXPANDED && hasMusic) (borderColors.firstOrNull() ?: 0) else 0
        val activeTarget = if (currentMode == CapsuleMode.EXPANDED) layoutExpanded else layoutMini
        motion.applyBorderTransition(this, activeTarget, colors, cornerPx, bwPx, isLiquid, op, night, hasMusic || hasTargetAlert, ambientTint)

        val activeAccent = overrideColor ?: if (hasMusic) (borderColors.firstOrNull() ?: themeAccent) else themeAccent
        val tintList = ColorStateList.valueOf(activeAccent)
        progressCapsuleBottom.progressTintList = tintList
        seekExpMusic.progressTintList = tintList
        seekExpVolume.progressTintList = tintList
        val miniSpec = ThemeRegistry.getIslandTheme(CapsulePrefs.getMiniIslandTheme(this))
        val expSpec = ThemeRegistry.getIslandTheme(CapsulePrefs.getExpIslandTheme(this))
        val miniPrim = if (night) 0xFFF8FAFC.toInt() else miniSpec.textPrimary
        val miniSec = if (night) 0xFFCBD5E1.toInt() else miniSpec.textSecondary
        val expPrim = if (night) 0xFFF8FAFC.toInt() else expSpec.textPrimary
        val expSec = if (night) 0xFFCBD5E1.toInt() else expSpec.textSecondary
        tvMiniText.setTextColor(miniPrim)
        tvMiniSub.setTextColor(miniSec)
        tvMiniRight.setTextColor(miniSec)
        tvExpTitle.setTextColor(expPrim)
        tvExpSubtitle.setTextColor(expSec)
        tvExpBatteryInfo.setTextColor(expSec)
        tvExpPosTime.setTextColor(expSec)
        tvExpDurTime.setTextColor(expSec)
        tvExpAudioOut.setTextColor(if (expSpec.isLight && !night) 0xFF2563EB.toInt() else themeAccent)
        eqBar1.backgroundTintList = tintList
        eqBar2.backgroundTintList = tintList
        eqBar3.backgroundTintList = tintList
        eqBar4.backgroundTintList = tintList

        // Bölünmüş Çift Kapsül (Müzik + Sayaç/Şarj aynı anda)
        if (currentMode == CapsuleMode.MINI && hasMusic && (hasTimer || hasTargetAlert)) {
            layoutSplitBubble.visibility = View.VISIBLE
            layoutSplitBubble.background = SafeSystemBridge.buildCapsuleBackground(this, intArrayOf(0xFF64748B.toInt()), cornerPx, bwPx, isLiquid, op, night)
            tvSplitText.text = if (hasTimer) formatTimer(CapsuleStateBus.timerEndAt - now) else "%$lastLoggedLevel"
        } else {
            layoutSplitBubble.visibility = View.GONE
        }

        val miniLp = layoutMini.layoutParams
        if (hasNotif) {
            miniLp.width = (298 * density).toInt()
            tvMiniSub.visibility = View.VISIBLE
            btnMiniMute30.visibility = if (CapsuleStateBus.notifPkg.isNotEmpty()) View.VISIBLE else View.GONE
        } else {
            miniLp.width = (CapsulePrefs.getCapWidthDp(this) * density).toInt()
            tvMiniSub.visibility = View.GONE
            btnMiniMute30.visibility = View.GONE
        }
        layoutMini.layoutParams = miniLp

        if (hasMusic && CapsuleStateBus.trackDurationMs > 0L && !hasNotif && !hasCall) {
            progressCapsuleBottom.visibility = View.VISIBLE
            val cur = currentTrackPosMs()
            progressCapsuleBottom.progress = ((cur * 100L) / CapsuleStateBus.trackDurationMs).toInt().coerceIn(0, 100)
        } else if (hasDownload && !hasNotif && !hasCall && !hasMusic) {
            progressCapsuleBottom.visibility = View.VISIBLE
            progressCapsuleBottom.progress = CapsuleStateBus.downloadProgress.coerceIn(0, 100)
        } else {
            progressCapsuleBottom.visibility = View.GONE
        }

        var showEq = false
        progressMiniRing.visibility = View.GONE

        when {
            hasCall -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(R.drawable.ic_vec_call)
                tvMiniText.text = if (isKeyguardLocked) "Gelen Arama (Kilitli)" else CapsuleStateBus.callText
                tvMiniRight.text = "Arama"
            }
            hasRemoteAlert -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(R.drawable.ic_vec_devices)
                tvMiniText.text = CapsuleStateBus.remotePeerAlertText
                tvMiniRight.text = "Wi-Fi"
            }
            hasHw -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(if (CapsuleStateBus.hwBadgeType == 2) R.drawable.ic_vec_pencil else R.drawable.ic_vec_keyboard)
                tvMiniText.text = CapsuleStateBus.hwBadgeTitle
                tvMiniRight.text = "Bağlı"
            }
            hasBt -> {
                showLottieIcon(R.raw.lottie_bluetooth, loop = true)
                tvMiniText.text = CapsuleStateBus.btDeviceName
                tvMiniRight.text = "Bağlı"
            }
            hasVol -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(R.drawable.ic_vec_volume)
                tvMiniText.text = "Ses Düzeyi"
                tvMiniRight.text = "%${CapsuleStateBus.volumePercent}"
            }
            hasLive -> {
                hideLottieIcon()
                val ic = when (CapsuleStateBus.liveActivityType) {
                    1 -> R.drawable.ic_vec_nav
                    2 -> R.drawable.ic_vec_delivery
                    else -> R.drawable.ic_vec_spark
                }
                imgMiniIcon.setImageResource(ic)
                tvMiniText.text = CapsuleStateBus.liveActivityTitle
                tvMiniRight.text = CapsuleStateBus.liveActivitySub.take(12)
            }
            hasNotif -> {
                if (CapsuleStateBus.notifIcon != null && !CapsuleStateBus.notifIsVip) {
                    hideLottieIcon()
                    imgMiniIcon.setImageBitmap(CapsuleStateBus.notifIcon)
                } else {
                    showLottieIcon(R.raw.lottie_notification, loop = false)
                }
                tvMiniText.text = if (CapsuleStateBus.notifIsVip) "★ ${CapsuleStateBus.notifTitle}" else CapsuleStateBus.notifTitle
                tvMiniSub.text = CapsuleStateBus.notifText
                tvMiniRight.text = ""
            }
            hasDownload && !hasMusic -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(R.drawable.ic_vec_download)
                tvMiniText.text = CapsuleStateBus.downloadTitle
                tvMiniRight.text = if (lastSpeedStr.isNotEmpty()) "${CapsuleStateBus.downloadProgress}% • $lastSpeedStr" else "%${CapsuleStateBus.downloadProgress}"
            }
            hasTargetAlert -> {
                showLottieIcon(R.raw.lottie_checkmark, loop = false)
                tvMiniText.text = CapsuleStateBus.chargeTargetAlertText
                tvMiniRight.text = "Hazır"
            }
            hasMusic -> {
                hideLottieIcon()
                if (art != null) imgMiniIcon.setImageBitmap(art) else imgMiniIcon.setImageResource(R.drawable.ic_vec_play)
                tvMiniText.text = "${CapsuleStateBus.trackTitle} • ${CapsuleStateBus.trackArtist}"
                tvMiniRight.text = ""
                showEq = true
            }
            hasTimer -> {
                hideLottieIcon()
                imgMiniIcon.setImageResource(R.drawable.ic_vec_timer)
                tvMiniText.text = "Sayaç"
                tvMiniRight.text = formatTimer(CapsuleStateBus.timerEndAt - now)
            }
            else -> {
                if (lastLoggedCharging) {
                    showLottieIcon(R.raw.lottie_charging, loop = true)
                } else {
                    hideLottieIcon()
                    imgMiniIcon.setImageResource(R.drawable.ic_vec_battery)
                }
                tvMiniText.text = if (lastLoggedCharging) "Şarj Oluyor" else "Pulse"
                tvMiniRight.text = "%${lastLoggedLevel.coerceAtLeast(0)}"
            }
        }

        val allowHeavyMotion = !CapsulePrefs.isEcoMode(this) &&
            !CapsuleMotionEngine.isReducedMotion(this) &&
            CapsulePrefs.getMotionMode(this) != MotionMode.MINIMAL.id
        val useLottieEq = showEq && currentMode == CapsuleMode.MINI && allowHeavyMotion && CapsulePrefs.getEqStyle(this) != 2
        if (useLottieEq) {
            layoutMiniEq.visibility = View.GONE
            lottieMiniEq.visibility = View.VISIBLE
            try {
                if (CapsuleStateBus.isPlaying) {
                    if (!lottieMiniEq.isAnimating) lottieMiniEq.playAnimation()
                } else {
                    if (lottieMiniEq.isAnimating) lottieMiniEq.pauseAnimation()
                }
            } catch (_: Exception) {}
        } else {
            try { if (lottieMiniEq.isAnimating) lottieMiniEq.pauseAnimation() } catch (_: Exception) {}
            lottieMiniEq.visibility = View.GONE
            layoutMiniEq.visibility = if (showEq && currentMode == CapsuleMode.MINI) View.VISIBLE else View.GONE
            if (showEq && currentMode == CapsuleMode.MINI && !eqRunning) {
                eqRunning = true
                mainHandler.post(eqRunnable)
            }
        }

        val textScale = CapsulePrefs.getCapTextScale(this) / 100f
        tvMiniText.textSize = 11.5f * textScale
        tvMiniSub.textSize = 10.5f * textScale

        if (currentMode == CapsuleMode.EXPANDED) {
            tvExpTitle.textSize = 14f * textScale
            tvExpSubtitle.textSize = 11f * textScale
            val canShowOtp = hasOtp
            btnExpCopyOtp.visibility = if (canShowOtp) View.VISIBLE else View.GONE
            if (canShowOtp) btnExpCopyOtp.text = "Doğrulama Kodunu Kopyala: ${CapsuleStateBus.otpCode}"
            layoutExpTimerControls.visibility = if (hasTimer) View.VISIBLE else View.GONE

            tvExpAudioOut.text = "Ses: ${SafeSystemBridge.currentAudioOutputLabel(this)} ▾"
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                seekExpVolume.progress = ((am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / max).coerceIn(0, 100)
            } catch (_: Exception) {}

            val wattNow = (lastVoltageMv / 1000.0) * (abs(lastCurrentMa) / 1000.0)
            when {
                CapsuleStateBus.trackTitle.isNotEmpty() -> {
                    tvExpTitle.text = CapsuleStateBus.trackTitle
                    tvExpSubtitle.text = CapsuleStateBus.trackArtist.ifEmpty { "Müzik Çalar" }
                    if (art != null) imgExpArt.setImageBitmap(art) else imgExpArt.setImageResource(R.drawable.ic_vec_play)
                }
                hasNotif -> {
                    tvExpTitle.text = CapsuleStateBus.notifTitle
                    tvExpSubtitle.text = CapsuleStateBus.notifText
                    if (CapsuleStateBus.notifIcon != null) imgExpArt.setImageBitmap(CapsuleStateBus.notifIcon)
                    else imgExpArt.setImageResource(R.drawable.ic_vec_capsule)
                }
                hasDownload -> {
                    tvExpTitle.text = CapsuleStateBus.downloadTitle
                    tvExpSubtitle.text = if (lastSpeedStr.isNotEmpty()) "%${CapsuleStateBus.downloadProgress} • $lastSpeedStr" else "%${CapsuleStateBus.downloadProgress} indiriliyor"
                    imgExpArt.setImageResource(R.drawable.ic_vec_download)
                }
                hasTimer -> {
                    tvExpTitle.text = "Zamanlayıcı • ${formatTimer(CapsuleStateBus.timerEndAt - now)}"
                    tvExpSubtitle.text = "Aşağıdaki butonlarla süreyi yönetin"
                    imgExpArt.setImageResource(R.drawable.ic_vec_timer)
                }
                lastLoggedCharging -> {
                    tvExpTitle.text = "Şarj Oluyor • %$lastLoggedLevel"
                    tvExpSubtitle.text = "${String.format(Locale.US, "%.1fW", wattNow)} (+${abs(lastCurrentMa)} mA) • Hedef %${CapsulePrefs.getChargeTargetPct(this)}"
                    imgExpArt.setImageResource(R.drawable.ic_vec_charge)
                }
                else -> {
                    tvExpTitle.text = "Pulse v5.2 Hazır"
                    tvExpSubtitle.text = "Medya veya bildirim bekleniyor"
                    imgExpArt.setImageResource(R.drawable.ic_vec_capsule)
                }
            }

            btnMediaPlayPause.setImageResource(if (CapsuleStateBus.isPlaying) R.drawable.ic_vec_pause else R.drawable.ic_vec_play)

            val dur = CapsuleStateBus.trackDurationMs
            if (dur > 0L) {
                layoutExpMusicProgress.visibility = View.VISIBLE
                val cur = currentTrackPosMs()
                seekExpMusic.progress = ((cur * 1000L) / dur).toInt().coerceIn(0, 1000)
                tvExpPosTime.text = formatTimer(cur)
                tvExpDurTime.text = formatTimer(dur)
            } else {
                layoutExpMusicProgress.visibility = View.GONE
            }

            val vStr = String.format(Locale.US, "%.2fV", lastVoltageMv / 1000.0)
            val watt = (lastVoltageMv / 1000.0) * (abs(lastCurrentMa) / 1000.0)
            val tStr = String.format(Locale.US, "%.1f°C", sessionMaxTemp / 10.0)
            val sign = if (lastLoggedCharging) "+" else "-"
            tvExpBatteryInfo.text = "Pil: %$lastLoggedLevel • $tStr • $vStr • $sign${abs(lastCurrentMa)} mA (${String.format(Locale.US, "%.1fW", watt)})"
        }
    }

    private fun currentTrackPosMs(): Long {
        val dur = CapsuleStateBus.trackDurationMs
        if (dur <= 0L) return 0L
        return if (CapsuleStateBus.isPlaying && CapsuleStateBus.trackPosUpdatedAt > 0L) {
            val delta = ((SystemClock.elapsedRealtime() - CapsuleStateBus.trackPosUpdatedAt) * CapsuleStateBus.playbackSpeed).toLong()
            (CapsuleStateBus.trackPositionMs + delta).coerceIn(0L, dur)
        } else {
            CapsuleStateBus.trackPositionMs.coerceIn(0L, dur)
        }
    }

    private fun softenColor(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[1] = hsv[1].coerceAtMost(0.38f)
        hsv[2] = hsv[2].coerceIn(0.40f, 0.68f)
        return Color.HSVToColor(hsv)
    }

    private fun extract3Colors(bitmap: Bitmap): IntArray {
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
            val c1 = softenColor(scaled.getPixel(3, 4))
            val c2 = softenColor(scaled.getPixel(12, 8))
            val c3 = softenColor(scaled.getPixel(8, 12))
            if (scaled != bitmap) scaled.recycle()
            intArrayOf(c1, c2, c3)
        } catch (_: Exception) {
            intArrayOf(0xFF475569.toInt(), 0xFF64748B.toInt(), 0xFF475569.toInt())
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

        val currentMa = SafeSystemBridge.readBatteryCurrentMa(this)
        lastVoltageMv = voltageMv
        lastCurrentMa = currentMa
        if (tempTenths > sessionMaxTemp) sessionMaxTemp = tempTenths

        val plugChanged = (isCharging && !lastLoggedCharging)
        if (!isCharging) targetAlertSentThisSession = false else lowAlertSentThisSession = false

        val targetPct = CapsulePrefs.getChargeTargetPct(this)
        if (isCharging && targetPct > 0 && pct >= targetPct && !targetAlertSentThisSession) {
            targetAlertSentThisSession = true
            val msg = "${Build.MODEL} Şarj Hedefine Ulaştı (%$pct)"
            CapsuleStateBus.chargeTargetAlertText = msg
            CapsuleStateBus.chargeTargetExpiresAt = System.currentTimeMillis() + 6500L
            LanTransfer.notifyBatteryAlert(this, msg)
            showMiniAnimated()
        } else if (!isCharging && pct <= 15 && !lowAlertSentThisSession) {
            lowAlertSentThisSession = true
            LanTransfer.notifyBatteryAlert(this, "${Build.MODEL} Pili Kritik (%$pct)")
        }

        val nowMs = System.currentTimeMillis()
        val periodicDue = (nowMs - lastPeriodicLogTs) >= 300_000L
        if (pct != lastLoggedLevel || isCharging != lastLoggedCharging || periodicDue) {
            dbExecutor.execute { try { db.insertEvent(pct, isCharging, tempTenths, voltageMv, currentMa) } catch (_: Exception) {} }
            lastPeriodicLogTs = nowMs

            if (plugChanged || (isCharging && sessionStartTs == 0L)) {
                sessionStartTs = nowMs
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
                val w = (voltageMv / 1000.0) * (abs(currentMa) / 1000.0)
                if (w > 0.2) {
                    sessionWattSum += w
                    sessionWattSamples++
                }
            } else if (!isCharging && lastLoggedCharging && sessionStartTs > 0L) {
                val avgWattTenths = if (sessionWattSamples > 0) ((sessionWattSum / sessionWattSamples) * 10.0).toInt() else 0
                val endTs = System.currentTimeMillis()
                val sStartTs = sessionStartTs
                val sStartLvl = sessionStartLevel
                val sMaxTemp = sessionMaxTemp
                val sPlug = sessionPlugType
                dbExecutor.execute { try { db.insertSession(sStartTs, endTs, sStartLvl, pct, sMaxTemp, sPlug, avgWattTenths) } catch (_: Exception) {} }
                sessionStartTs = 0L
            }

            lastLoggedLevel = pct
            lastLoggedCharging = isCharging
            if (plugChanged) showMiniAnimated() else if (currentMode != CapsuleMode.DOT) bindCurrentContent()
        }
    }

    private fun bindToolButtonStates() {
        applyToolMeta(btnToolSlot1, CapsulePrefs.getToolSlot(this, 1))
        applyToolMeta(btnToolSlot2, CapsulePrefs.getToolSlot(this, 2))
        applyToolMeta(btnToolSlot3, CapsulePrefs.getToolSlot(this, 3))
    }

    private fun applyToolMeta(btn: MaterialButton, type: Int) {
        val active = if (::quickTools.isInitialized) quickTools.applyToolMeta(btn, type) else false
        btn.setStrokeColor(ColorStateList.valueOf(if (active) 0xFF94A3B8.toInt() else 0xFF2D3542.toInt()))
        btn.setBackgroundColor(if (active) 0x2694A3B8 else 0x00000000)
    }

    private fun formatTimer(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return String.format("%02d:%02d", sec / 60, sec % 60)
    }

    private fun openSpotify() {
        try {
            val i = packageManager.getLaunchIntentForPackage("com.spotify.music") ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (_: Exception) {}
    }

    private fun openNotificationApp() {
        try { CapsuleStateBus.notifIntent?.send() } catch (_: Exception) {}
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key == CapsulePrefs.KEY_LAN_SYNC) {
            if (CapsulePrefs.isLanSyncEnabled(this)) {
                LocalLanSync.startServer(this, db)
            } else {
                LocalLanSync.stopServer()
            }
        }
        mainHandler.post {
            updateWindowPositionForMode(currentMode)
            if (currentMode != CapsuleMode.DOT) {
                SafeSystemBridge.applyLiquidGlassWindowBlur(windowManager, rootView, params, CapsulePrefs.isLiquidGlass(this))
                bindCurrentContent()
            } else {
                bindDotIdleVisual()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, "Pulse", NotificationManager.IMPORTANCE_MIN)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vec_capsule)
            .setContentTitle("Pulse v5.2 Aktif")
            .setContentText("Akıllı Ada & Çift Cihaz Köprüsü")
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    private fun cleanupResources() {
        if (isServiceDestroyed) return
        isServiceDestroyed = true
        eqRunning = false
        cancelPendingSingleTap()
        mainHandler.removeCallbacksAndMessages(null)
        dbExecutor.shutdownNow()
        motion.cancelAll(if (::rootView.isInitialized) rootView else null)
        LocalLanSync.stopServer()
        try { CapsulePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(this) } catch (_: Exception) {}
        CapsuleStateBus.removeListener(stateListener)
        if (::lottieMiniIcon.isInitialized) try { lottieMiniIcon.cancelAnimation() } catch (_: Exception) {}
        if (::lottieMiniEq.isInitialized) try { lottieMiniEq.cancelAnimation() } catch (_: Exception) {}
        if (::quickTools.isInitialized) quickTools.unregister()
        try { (getSystemService(Context.INPUT_SERVICE) as InputManager).unregisterInputDeviceListener(this) } catch (_: Exception) {}
        try { unregisterReceiver(systemReceiver) } catch (_: Exception) {}
        coordinator.dispose()
        if (::overlayController.isInitialized) overlayController.detach()
        CapsulePrefs.prefs(this).edit().putBoolean(CapsulePrefs.KEY_RUNNING, false).apply()
    }

    override fun onDestroy() {
        cleanupResources()
        super.onDestroy()
    }
}
