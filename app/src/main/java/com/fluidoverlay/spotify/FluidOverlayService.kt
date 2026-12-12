package com.fluidoverlay.spotify

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.core.app.NotificationCompat

class FluidOverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        const val ACTION_START = "com.fluidoverlay.spotify.START"
        const val ACTION_STOP = "com.fluidoverlay.spotify.STOP"
        const val ACTION_TOGGLE_LOCK = "com.fluidoverlay.spotify.TOGGLE_LOCK"
        const val ACTION_CENTER = "com.fluidoverlay.spotify.CENTER"
        private const val CHANNEL_ID = "fluid_overlay_channel"
        private const val NOTIF_ID = 4054
    }

    private lateinit var windowManager: WindowManager
    private lateinit var glView: GLSurfaceView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var audioAnalyzer: AudioAnalyzer
    private lateinit var renderer: FluidGLRenderer

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false

    private val renderTicker = object : Runnable {
        override fun run() {
            if (!isRunning) return
            glView.requestRender()
            val playing = audioAnalyzer.checkPlaying()
            val autoSleep = OverlayPrefs.isAutoSleep(this@FluidOverlayService)
            val fps = if (playing || !autoSleep) {
                OverlayPrefs.getTargetFps(this@FluidOverlayService)
            } else {
                12
            }
            handler.postDelayed(this, (1000L / fps).coerceAtLeast(16L))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        audioAnalyzer = AudioAnalyzer(this)
        audioAnalyzer.start()

        setupOverlayView()
        OverlayPrefs.prefs(this).registerOnSharedPreferenceChangeListener(this)

        isRunning = true
        OverlayPrefs.prefs(this).edit().putBoolean(OverlayPrefs.KEY_RUNNING, true).apply()
        handler.post(renderTicker)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOverlayView() {
        val sizePx = dpToPx(OverlayPrefs.getSizeDp(this))
        val touchThrough = OverlayPrefs.isTouchThrough(this)

        val flags = if (touchThrough) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = OverlayPrefs.getPosX(this@FluidOverlayService)
            y = OverlayPrefs.getPosY(this@FluidOverlayService)
        }

        renderer = FluidGLRenderer(this, audioAnalyzer)
        renderer.updateViewSize(sizePx, sizePx)

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            setZOrderOnTop(true)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        glView.setOnTouchListener { _, event ->
            if (OverlayPrefs.isTouchThrough(this)) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(glView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    OverlayPrefs.setPos(this, params.x, params.y)
                    true
                }
                else -> false
            }
        }

        windowManager.addView(glView, params)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_LOCK -> {
                val next = !OverlayPrefs.isTouchThrough(this)
                OverlayPrefs.setTouchThrough(this, next)
            }
            ACTION_CENTER -> {
                val dm = resources.displayMetrics
                val sizePx = dpToPx(OverlayPrefs.getSizeDp(this))
                params.x = (dm.widthPixels - sizePx) / 2
                params.y = (dm.heightPixels - sizePx) / 2
                OverlayPrefs.setPos(this, params.x, params.y)
                windowManager.updateViewLayout(glView, params)
            }
        }
        return START_STICKY
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (!isRunning) return
        when (key) {
            OverlayPrefs.KEY_SIZE_DP -> {
                val sizePx = dpToPx(OverlayPrefs.getSizeDp(this))
                params.width = sizePx
                params.height = sizePx
                renderer.updateViewSize(sizePx, sizePx)
                windowManager.updateViewLayout(glView, params)
            }
            OverlayPrefs.KEY_TOUCH_THROUGH -> {
                val touchThrough = OverlayPrefs.isTouchThrough(this)
                params.flags = if (touchThrough) {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                }
                windowManager.updateViewLayout(glView, params)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification())
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val lockIntent = PendingIntent.getService(
            this, 1,
            Intent(this, FluidOverlayService::class.java).apply { action = ACTION_TOGGLE_LOCK },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, FluidOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val lockLabel = if (OverlayPrefs.isTouchThrough(this)) "Taşıma Modu" else "Konumu Kilitle"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openIntent)
            .addAction(0, lockLabel, lockIntent)
            .addAction(0, "Kapat", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        OverlayPrefs.prefs(this).edit().putBoolean(OverlayPrefs.KEY_RUNNING, false).apply()
        OverlayPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        audioAnalyzer.stop()
        try {
            windowManager.removeView(glView)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
