package com.fluidoverlay.spotify

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private lateinit var tvPermOverlay: TextView
    private lateinit var tvPermAudio: TextView
    private lateinit var tvPermNotifListener: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        tvPermOverlay = findViewById(R.id.tvPermOverlay)
        tvPermAudio = findViewById(R.id.tvPermAudio)
        tvPermNotifListener = findViewById(R.id.tvPermNotifListener)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        findViewById<Button>(R.id.btnGrantAudio).setOnClickListener {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }

        findViewById<Button>(R.id.btnGrantNotifListener).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnBatterySettings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                })
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        setupPerformanceControls()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    private fun refreshPermissions() {
        val ov = Settings.canDrawOverlays(this)
        val au = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val nl = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)

        tvPermOverlay.text = "1. Üstte Gösterme: ${if (ov) "✅ Verildi" else "⚠️ Gerekli"}"
        tvPermAudio.text = "2. Ses Frekansı Analizi: ${if (au) "✅ Verildi" else "⚠️ Gerekli"}"
        tvPermNotifListener.text = "3. Spotify Şarkı Adı Okuma: ${if (nl) "✅ Verildi" else "⚠️ İsteğe Bağlı (Önerilir)"}"
    }

    private fun setupPerformanceControls() {
        val fpsOptions = listOf("Pil Tasarrufu (30 FPS)", "Oppo A54 Dengeli (40 FPS)", "Maksimum Akıcılık (60 FPS)")
        val fpsValues = listOf(30, 40, 60)
        val spinnerFps = findViewById<Spinner>(R.id.spinnerFps)
        spinnerFps.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, fpsOptions)
        spinnerFps.setSelection(fpsValues.indexOf(OverlayPrefs.getTargetFps(this)).coerceAtLeast(1))
        spinnerFps.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setTargetFps(this@SettingsActivity, fpsValues[pos])
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val qualOptions = listOf("Standart (Hızlı - 96px)", "Yüksek Detay (120px - Yeniden Başlatma Gerektirir)")
        val spinnerQual = findViewById<Spinner>(R.id.spinnerQuality)
        spinnerQual.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, qualOptions)
        spinnerQual.setSelection(if (OverlayPrefs.isHighQuality(this)) 1 else 0)
        spinnerQual.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setHighQuality(this@SettingsActivity, pos == 1)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val switchSleep = findViewById<SwitchMaterial>(R.id.switchAutoSleep)
        switchSleep.isChecked = OverlayPrefs.isAutoSleep(this)
        switchSleep.setOnCheckedChangeListener { _, checked ->
            OverlayPrefs.setAutoSleep(this, checked)
        }
    }
}
