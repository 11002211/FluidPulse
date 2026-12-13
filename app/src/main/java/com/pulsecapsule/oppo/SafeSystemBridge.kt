package com.pulsecapsule.oppo

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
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

    fun readBatteryCurrentMa(ctx: Context): Int {
        return try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            var raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (raw == Int.MIN_VALUE || raw == 0) {
                raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            }
            if (raw == Int.MIN_VALUE || raw == 0) {
                raw = readSysfsCurrent()
            }
            if (raw == Int.MIN_VALUE || raw == 0) return 0
            // Bazı Oppo/Huawei çekirdekleri doğrudan mA döndürür (< 5500), bazıları µA döndürür (>= 5500)
            if (abs(raw) >= 5500) raw / 1000 else raw
        } catch (_: Exception) {
            0
        }
    }

    private fun readSysfsCurrent(): Int {
        val paths = listOf(
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/Battery/current_now"
        )
        for (p in paths) {
            try {
                val f = File(p)
                if (f.exists() && f.canRead()) {
                    val txt = f.readText().trim()
                    val v = txt.toIntOrNull()
                    if (v != null && v != 0) return v
                }
            } catch (_: Exception) {}
        }
        return 0
    }

    fun dispatchMediaAction(ctx: Context, keyCode: Int) {
        try {
            CapsuleNotificationListener.refreshNow(ctx)
            val ctrl = CapsuleStateBus.activeController
            val tc = ctrl?.transportControls
            if (tc != null) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (CapsuleStateBus.isPlaying) tc.pause() else tc.play()
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> tc.skipToNext()
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> tc.skipToPrevious()
                }
            }
        } catch (_: Exception) {}

        // HarmonyOS ve bazı ROM'lar arka plan MediaController komutunu yok saydığı için donanım tuşu yedeği
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0))
        } catch (_: Exception) {}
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

    fun applyLiquidGlassWindowBlur(wm: WindowManager, root: View, params: WindowManager.LayoutParams, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                params.blurBehindRadius = if (enabled) 28 else 0
                if (enabled) {
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                } else {
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                }
                wm.updateViewLayout(root, params)
            } catch (_: Exception) {}
        }
    }

    fun buildCapsuleBackground(
        ctx: Context,
        colors: IntArray,
        cornerPx: Float,
        borderWidthPx: Int,
        isLiquid: Boolean,
        opacityPct: Int,
        nightAmoled: Boolean
    ): GradientDrawable {
        val alphaBase = when {
            nightAmoled -> 248
            isLiquid -> ((opacityPct * 215) / 100).coerceIn(115, 225)
            else -> ((opacityPct * 245) / 100).coerceIn(170, 248)
        }
        val bgCol = if (nightAmoled) Color.argb(alphaBase, 5, 7, 10)
        else if (isLiquid) Color.argb(alphaBase, 16, 22, 32)
        else Color.argb(alphaBase, 11, 14, 19)

        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(bgCol, bgCol)).apply {
            cornerRadius = cornerPx
            setStroke(borderWidthPx, colors.firstOrNull() ?: 0xFF334155.toInt())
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
        var ipStr = "Bağlı değil"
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
