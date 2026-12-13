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
            CapsuleNotificationListener.refreshNow(ctx)
            val ctrl = CapsuleStateBus.activeController
            val tc = ctrl?.transportControls
            if (tc != null) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (CapsuleStateBus.isPlaying) tc.pause() else tc.play()
                        handled = true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> { tc.skipToNext(); handled = true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { tc.skipToPrevious(); handled = true }
                }
                if (!handled) {
                    val now = SystemClock.uptimeMillis()
                    ctrl.dispatchMediaButtonEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                    ctrl.dispatchMediaButtonEvent(KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0))
                    handled = true
                }
            }
        } catch (_: Exception) {}

        if (!handled) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val now = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                am.dispatchMediaKeyEvent(KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0))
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
        if (bmp == null) return null
        return try {
            if (bmp.width <= maxDim && bmp.height <= maxDim) bmp
            else Bitmap.createScaledBitmap(bmp, maxDim, maxDim, true)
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

    fun applyLiquidGlassWindowBlur(wm: WindowManager, root: View, params: WindowManager.LayoutParams, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
                params.blurBehindRadius = if (enabled) 14 else 0
                if (enabled) {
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

    fun buildCapsuleBackground(
        ctx: Context,
        colors: IntArray,
        cornerPx: Float,
        borderWidthPx: Int,
        isLiquid: Boolean,
        opacityPct: Int,
        nightAmoled: Boolean,
        ambientTintColor: Int = 0
    ): Drawable {
        val themeId = CapsulePrefs.getThemeId(ctx)
        val alphaTop = when {
            nightAmoled || themeId == 2 -> 244
            isLiquid -> ((opacityPct * 165) / 100).coerceIn(26, 195)
            else -> ((opacityPct * 238) / 100).coerceIn(50, 246)
        }
        val alphaBot = (alphaTop * 0.78f).toInt().coerceIn(18, 246)

        val (baseTopRgb, baseBotRgb) = when {
            nightAmoled || themeId == 2 -> Triple(4, 5, 8) to Triple(2, 3, 5)
            themeId == 1 -> if (isLiquid) Triple(34, 38, 46) to Triple(18, 20, 26) else Triple(22, 24, 29) to Triple(13, 15, 18)
            else -> if (isLiquid) Triple(26, 36, 54) to Triple(14, 20, 32) else Triple(13, 18, 26) to Triple(9, 12, 18)
        }

        var colTop = Color.argb(alphaTop, baseTopRgb.first, baseTopRgb.second, baseTopRgb.third)
        var colBot = Color.argb(alphaBot, baseBotRgb.first, baseBotRgb.second, baseBotRgb.third)

        if (ambientTintColor != 0 && !nightAmoled && themeId != 2) {
            colTop = blendColor(colTop, ambientTintColor, 0.16f)
            colBot = blendColor(colBot, ambientTintColor, 0.08f)
        }

        val rawStroke = colors.firstOrNull() ?: 0xFF64748B.toInt()
        val strokeAlpha = if (nightAmoled || themeId == 2) 95 else if (isLiquid) 105 else 130
        val strokeCol = Color.argb(strokeAlpha, Color.red(rawStroke), Color.green(rawStroke), Color.blue(rawStroke))

        val body = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(colTop, colBot)).apply {
            cornerRadius = cornerPx
            setStroke(borderWidthPx, strokeCol)
        }

        val rimAlphaTop = if (nightAmoled) 0x14 else if (isLiquid) 0x38 else 0x22
        val specularRim = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(rimAlphaTop, 255, 255, 255),
                Color.argb(0x08, 255, 255, 255),
                Color.TRANSPARENT
            )
        ).apply {
            cornerRadius = (cornerPx - 1f).coerceAtLeast(4f)
        }

        val layer = LayerDrawable(arrayOf<Drawable>(body, specularRim))
        val insetPx = (ctx.resources.displayMetrics.density * 1f).toInt().coerceAtLeast(1)
        layer.setLayerInset(1, insetPx, insetPx, insetPx, insetPx)
        return layer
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
