package com.pulsecapsule.oppo

import android.app.NotificationManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.widget.Toast
import com.google.android.material.button.MaterialButton

class CapsuleQuickTools(
    private val context: Context,
    private val mainHandler: Handler,
    private val onStateChanged: () -> Unit
) {
    @Volatile var flashOn: Boolean = false
        private set
    private var torchCameraId: String? = null
    private var torchCallback: CameraManager.TorchCallback? = null

    fun registerTorchCallback() {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            torchCameraId = findFlashCameraId(cm)
            val cb = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (torchCameraId == null || cameraId == torchCameraId) {
                        torchCameraId = cameraId
                        flashOn = enabled
                        mainHandler.post { onStateChanged() }
                    }
                }

                override fun onTorchModeUnavailable(cameraId: String) {
                    if (cameraId == torchCameraId) {
                        flashOn = false
                        mainHandler.post { onStateChanged() }
                    }
                }
            }
            torchCallback = cb
            cm.registerTorchCallback(cb, mainHandler)
        } catch (e: Exception) {
            AppLog.w("QuickTools", "TorchCallback kaydedilemedi", e)
        }
    }

    fun unregister() {
        try {
            torchCallback?.let {
                (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterTorchCallback(it)
            }
        } catch (e: Exception) {
            AppLog.w("QuickTools", "TorchCallback kaldırılamadı", e)
        } finally {
            torchCallback = null
        }
    }

    private fun findFlashCameraId(cm: CameraManager): String? {
        var fallback: String? = null
        for (id in cm.cameraIdList) {
            val chars = try { cm.getCameraCharacteristics(id) } catch (_: Exception) { continue }
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) return id
            if (fallback == null) fallback = id
        }
        return fallback
    }

    fun toggleFlashlight() {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = torchCameraId ?: findFlashCameraId(cm)
            if (id == null) {
                Toast.makeText(context, "Bu cihazda flaş donanımı bulunamadı", Toast.LENGTH_SHORT).show()
                return
            }
            val target = !flashOn
            cm.setTorchMode(id, target)
            torchCameraId = id
            flashOn = target
            onStateChanged()
        } catch (e: Exception) {
            AppLog.w("QuickTools", "Fener değiştirilemedi", e)
            Toast.makeText(context, "Fener açılamadı (kamera meşgul olabilir)", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleMute() {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val canDnd = nm.isNotificationPolicyAccessGranted
            am.ringerMode = when (am.ringerMode) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> if (canDnd) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            onStateChanged()
        } catch (e: Exception) {
            AppLog.w("QuickTools", "Zil modu değiştirilemedi", e)
        }
    }

    fun applyToolMeta(btn: MaterialButton, type: Int): Boolean {
        var active = false
        when (type) {
            0 -> {
                active = flashOn
                btn.text = if (flashOn) "Fener Açık" else "Fener"
                btn.setIconResource(R.drawable.ic_vec_flash)
            }
            1 -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                when (am.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> { active = true; btn.text = "Sessiz" }
                    AudioManager.RINGER_MODE_VIBRATE -> { active = true; btn.text = "Titreşim" }
                    else -> { active = false; btn.text = "Titreşim" }
                }
                btn.setIconResource(R.drawable.ic_vec_mute)
            }
            2 -> {
                active = CapsuleStateBus.timerEndAt > System.currentTimeMillis()
                btn.text = "+5 Dk"
                btn.setIconResource(R.drawable.ic_vec_timer)
            }
            3 -> { btn.text = "Pano"; btn.setIconResource(R.drawable.ic_vec_clip) }
            4 -> { btn.text = "Eşitle"; btn.setIconResource(R.drawable.ic_vec_devices) }
            5 -> { btn.text = "Çaldır"; btn.setIconResource(R.drawable.ic_vec_ping) }
            else -> {
                val foc = CapsulePrefs.isFocusMode(context)
                active = foc
                btn.text = if (foc) "Odak Açık" else "Odak"
                btn.setIconResource(R.drawable.ic_vec_focus)
            }
        }
        return active
    }
}
