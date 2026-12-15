package com.pulsecapsule.oppo

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.content.Intent
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import java.io.File
import kotlin.math.abs

data class DisplayHardwareInfo(
    val refreshHz: Float,
    val widthPx: Int,
    val heightPx: Int,
    val dpi: Int,
    val brightnessPct: Int,
    val cpuCores: Int,
    val osVersion: String,
    val wifiSpeedMbps: Int,
    val wifiRssiDbm: Int,
    val localIp: String
)

object SafeSystemBridge {

    private fun readBatteryManagerRaw(ctx: Context): Int? {
        return try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val nowVal = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (nowVal != Int.MIN_VALUE && nowVal != 0) return nowVal
            val avgVal = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            if (avgVal != Int.MIN_VALUE && avgVal != 0) return avgVal
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun readSysfsRaw(): Int? {
        val paths = listOf(
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/Battery/current_now"
        )
        for (p in paths) {
            try {
                val f = File(p)
                if (f.exists() && f.canRead()) {
                    val v = f.readText().trim().toIntOrNull()
                    if (v != null && v != 0) return v
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun readBatteryCurrentMa(ctx: Context): Int {
        val bmRaw = readBatteryManagerRaw(ctx)
        if (bmRaw != null) {
            // Standart Android µA döndürür (aktif yükte >= 25.000 µA); bazı MediaTek/Oppo çekirdekleri doğrudan mA döndürür
            return if (abs(bmRaw) >= 25_000) bmRaw / 1000 else bmRaw
        }
        val sysRaw = readSysfsRaw() ?: return 0
        return if (abs(sysRaw) >= 25_000) sysRaw / 1000 else sysRaw
    }

    fun dispatchMediaAction(ctx: Context, keyCode: Int) {
        var handled = false
        try {
            var ctrl = CapsuleStateBus.activeController
            if (ctrl == null) {
                try {
                    val sm = ctx.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
                    val comp = android.content.ComponentName(ctx.applicationContext, CapsuleNotificationListener::class.java)
                    val list = sm.getActiveSessions(comp)
                    ctrl = list.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
                    if (ctrl != null) CapsuleStateBus.activeController = ctrl
                } catch (_: Exception) {}
            }
            val tc = ctrl?.transportControls
            val pbState = ctrl?.playbackState?.state
            val actions = ctrl?.playbackState?.actions ?: 0L
            if (ctrl != null && tc != null) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        val isCurrentlyPlaying = pbState == android.media.session.PlaybackState.STATE_PLAYING ||
                            pbState == android.media.session.PlaybackState.STATE_BUFFERING
                        if (isCurrentlyPlaying) tc.pause() else tc.play()
                        handled = true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        if (actions == 0L || (actions and android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT) != 0L) {
                            tc.skipToNext()
                            handled = true
                        }
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (actions == 0L || (actions and android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L) {
                            tc.skipToPrevious()
                            handled = true
                        }
                    }
                }
                if (!handled) {
                    val now = SystemClock.uptimeMillis()
                    val d1 = ctrl.dispatchMediaButtonEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                    val d2 = ctrl.dispatchMediaButtonEvent(KeyEvent(now, now + 15, KeyEvent.ACTION_UP, keyCode, 0))
                    handled = d1 || d2
                }
            }
        } catch (_: Exception) {}

        if (!handled) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val now = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                am.dispatchMediaKeyEvent(KeyEvent(now, now + 15, KeyEvent.ACTION_UP, keyCode, 0))
            } catch (_: Exception) {}
        }
    }

    fun currentAudioOutputLabel(ctx: Context): String {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val bt = devs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (bt != null) return "BT: ${bt.productName}"
            val wired = devs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (wired != null) "Kulaklık" else "Hoparlör"
        } catch (_: Exception) {
            "Hoparlör"
        }
    }

    fun scaleArtSafe(bmp: Bitmap?, maxDim: Int = 256): Bitmap? {
        if (bmp == null || bmp.width <= 0 || bmp.height <= 0) return null
        return try {
            if (bmp.width <= maxDim && bmp.height <= maxDim) return bmp
            val ratio = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height)
            val tw = (bmp.width * ratio).toInt().coerceAtLeast(1)
            val th = (bmp.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bmp, tw, th, true)
        } catch (_: Exception) {
            bmp
        }
    }

    fun tickHaptic(ctx: Context, view: View? = null) {
        if (!CapsulePrefs.isHapticEnabled(ctx)) return
        try {
            if (view != null) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            }
        } catch (_: Exception) {}
    }

    fun switchAppIcon(ctx: Context, styleIndex: Int) {
        CapsulePrefs.setIconStyle(ctx, styleIndex)
        val aliases = listOf(
            "com.pulsecapsule.oppo.MainAliasClassic",
            "com.pulsecapsule.oppo.MainAliasTitanium",
            "com.pulsecapsule.oppo.MainAliasDualSync",
            "com.pulsecapsule.oppo.MainAliasMinimal"
        )
        val pm = ctx.packageManager
        aliases.forEachIndexed { idx, cls ->
            try {
                val state = if (idx == styleIndex) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                pm.setComponentEnabledSetting(
                    ComponentName(ctx.packageName, cls),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            } catch (_: Exception) {}
        }
    }

    fun themeAccentColor(ctx: Context): Int {
        return when (CapsulePrefs.getThemeId(ctx)) {
            1 -> 0xFFA8B3C2.toInt() // Grafit Titanyum
            2 -> 0xFFD4DCE6.toInt() // Saf AMOLED
            else -> 0xFF7B9BC4.toInt() // Obsidian Slate
        }
    }

    fun openMediaOutputSwitcher(ctx: Context) {
        val candidates = listOf(
            Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").putExtra("package_name", ctx.packageName),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        )
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return
            } catch (_: Exception) {}
        }
    }

    fun applyLiquidGlassWindowBlur(wm: WindowManager, root: View, params: WindowManager.LayoutParams, enabled: Boolean, radiusPx: Int = 18) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val crossBlurAllowed = try { wm.isCrossWindowBlurEnabled } catch (_: Exception) { true }
                val active = enabled && crossBlurAllowed
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
                params.blurBehindRadius = if (active) radiusPx else 0
                if (active) {
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                } else {
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                }
                wm.updateViewLayout(root, params)
            } catch (_: Exception) {}
        }
    }

    private fun blendColor(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(base) * inv + Color.red(tint) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(tint) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(tint) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(base), r, g, b)
    }

    private fun boostColorVibrancy(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        if (hsv[1] > 0.08f) {
            hsv[1] = (hsv[1] * 1.25f).coerceIn(0.45f, 0.96f)
        }
        hsv[2] = hsv[2].coerceIn(0.48f, 0.94f)
        return Color.HSVToColor(255, hsv)
    }

    fun buildCapsuleBackground(
        ctx: Context,
        colors: IntArray,
        cornerPx: Float,
        borderWidthPx: Int,
        isLiquid: Boolean,
        opacityPct: Int,
        nightAmoled: Boolean,
        ambientTintColor: Int = 0,
        isExpanded: Boolean = false
    ): Drawable {
        val islandId = if (isExpanded) CapsulePrefs.getExpIslandTheme(ctx) else CapsulePrefs.getMiniIslandTheme(ctx)
        val spec = ThemeRegistry.getIslandTheme(islandId)

        val alphaTop = when {
            nightAmoled || islandId == 0 -> 248
            isLiquid -> ((opacityPct * 208) / 100).coerceIn(68, 224)
            else -> ((opacityPct * 244) / 100).coerceIn(90, 250)
        }
        val alphaBot = (alphaTop * 0.88f).toInt().coerceIn(54, 248)

        var colTop = if (nightAmoled) Color.argb(alphaTop, 3, 4, 7) else Color.argb(
            alphaTop,
            Color.red(spec.topColor),
            Color.green(spec.topColor),
            Color.blue(spec.topColor)
        )
        var colBot = if (nightAmoled) Color.argb(alphaBot, 1, 2, 4) else Color.argb(
            alphaBot,
            Color.red(spec.botColor),
            Color.green(spec.botColor),
            Color.blue(spec.botColor)
        )

        val rawAlbum = when {
            ambientTintColor != 0 -> ambientTintColor
            colors.isNotEmpty() -> colors.first()
            else -> 0
        }
        val vibrantAlbum = if (rawAlbum != 0) boostColorVibrancy(rawAlbum) else 0

        if (vibrantAlbum != 0 && !nightAmoled && islandId != 0 && !spec.isLight) {
            val ratioTop = if (spec.isAdaptiveAlbum) 0.65f else 0.16f
            val ratioBot = if (spec.isAdaptiveAlbum) 0.42f else 0.08f
            colTop = blendColor(colTop, vibrantAlbum, ratioTop)
            colBot = blendColor(colBot, vibrantAlbum, ratioBot)
        }

        val activeBorderCol = when {
            spec.isAdaptiveAlbum && vibrantAlbum != 0 -> vibrantAlbum
            else -> spec.borderColors.firstOrNull() ?: 0xFF64748B.toInt()
        }

        val strokeAlpha = when {
            nightAmoled -> 90
            spec.isAdaptiveAlbum && vibrantAlbum != 0 -> 235
            spec.isNeon -> 230
            isLiquid -> 150
            else -> 170
        }
        val strokeCol = Color.argb(
            strokeAlpha,
            Color.red(activeBorderCol),
            Color.green(activeBorderCol),
            Color.blue(activeBorderCol)
        )

        val effectiveBorderW = if (spec.isNeon || (spec.isAdaptiveAlbum && vibrantAlbum != 0)) {
            (borderWidthPx + 1).coerceAtMost(6)
        } else borderWidthPx

        val body = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(colTop, colBot)).apply {
            cornerRadius = cornerPx
            setStroke(effectiveBorderW, strokeCol)
        }

        if (!nightAmoled && ((spec.isAdaptiveAlbum && vibrantAlbum != 0) || (spec.borderColors.size >= 2 && (spec.isNeon || spec.id == 3)))) {
            val rimAlphaTop = if (spec.isLight) 0x55 else if (spec.isAdaptiveAlbum) 0x58 else if (isLiquid) 0x42 else 0x2A
            val b0 = if (spec.isAdaptiveAlbum && vibrantAlbum != 0) vibrantAlbum else spec.borderColors[0]
            val b1 = if (spec.isAdaptiveAlbum && colors.size >= 2) boostColorVibrancy(colors.last()) else spec.borderColors.last()
            val accentRim = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(rimAlphaTop, Color.red(b0), Color.green(b0), Color.blue(b0)),
                    Color.argb(rimAlphaTop / 4, Color.red(b1), Color.green(b1), Color.blue(b1))
                )
            ).apply {
                cornerRadius = cornerPx
            }
            return android.graphics.drawable.LayerDrawable(arrayOf(body, accentRim))
        }

        val rimAlphaTop = if (nightAmoled) 0x12 else if (spec.isLight) 0x55 else if (isLiquid) 0x38 else 0x22
        val specularRim = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(rimAlphaTop, 255, 255, 255),
                0x00FFFFFF
            )
        ).apply {
            cornerRadius = cornerPx
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(body, specularRim))
    }

    fun getLocalIpv4(): String {
        try {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces() ?: return ""
            var fallback = ""
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is java.net.Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (iface.name.startsWith("wlan") || iface.name.startsWith("ap")) return host
                        if (fallback.isEmpty()) fallback = host
                    }
                }
            }
            return fallback
        } catch (_: Exception) {
            return ""
        }
    }

    @Suppress("DEPRECATION")
    fun readDisplayHardwareInfo(ctx: Context): DisplayHardwareInfo {
        var hz = 60f
        var w = ctx.resources.displayMetrics.widthPixels
        var h = ctx.resources.displayMetrics.heightPixels
        val dpi = ctx.resources.displayMetrics.densityDpi
        try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val d = dm.getDisplay(Display.DEFAULT_DISPLAY)
            if (d != null) {
                hz = d.mode.refreshRate
                w = d.mode.physicalWidth
                h = d.mode.physicalHeight
            }
        } catch (_: Exception) {}

        val brightPct = try {
            val raw = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            ((raw * 100) / 255).coerceIn(0, 100)
        } catch (_: Exception) {
            50
        }

        var speed = 0
        var rssi = -127
        val nifIp = getLocalIpv4()
        var ipStr = if (nifIp.isNotEmpty()) nifIp else "Bağlı değil"
        try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wm.connectionInfo
            if (info != null && info.networkId != -1) {
                speed = info.linkSpeed
                rssi = info.rssi
                val ip = info.ipAddress
                if (ip != 0) {
                    ipStr = "${ip and 0xff}.${ip shr 8 and 0xff}.${ip shr 16 and 0xff}.${ip shr 24 and 0xff}"
                }
            }
        } catch (_: Exception) {}

        return DisplayHardwareInfo(
            refreshHz = hz,
            widthPx = w,
            heightPx = h,
            dpi = dpi,
            brightnessPct = brightPct,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            osVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            wifiSpeedMbps = speed,
            wifiRssiDbm = rssi,
            localIp = ipStr
        )
    }
}
