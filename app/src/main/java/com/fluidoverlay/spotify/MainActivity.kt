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
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggleOverlay: Button
    private lateinit var switchTouchThrough: SwitchMaterial
    private lateinit var tvPermissionStatus: TextView
    private lateinit var btnGrantOverlay: Button
    private lateinit var btnGrantAudio: Button
    private lateinit var btnBatterySettings: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnToggleOverlay = findViewById(R.id.btnToggleOverlay)
        switchTouchThrough = findViewById(R.id.switchTouchThrough)
        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        btnGrantAudio = findViewById(R.id.btnGrantAudio)
        btnBatterySettings = findViewById(R.id.btnBatterySettings)

        setupControls()
        setupPermissionButtons()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun setupPermissionButtons() {
        btnGrantOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnGrantAudio.setOnClickListener {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }

        btnBatterySettings.setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        btnToggleOverlay.setOnClickListener {
            val running = OverlayPrefs.prefs(this).getBoolean(OverlayPrefs.KEY_RUNNING, false)
            if (running) {
                stopService(Intent(this, FluidOverlayService::class.java))
                btnToggleOverlay.text = "Sıvı Overlay'i Başlat"
            } else {
                if (!hasOverlayPermission() || !hasAudioPermission()) {
                    Toast.makeText(this, "Önce Üstte Göster ve Ses Analizi izinlerini verin.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val svc = Intent(this, FluidOverlayService::class.java).apply {
                    action = FluidOverlayService.ACTION_START
                }
                ContextCompat.startForegroundService(this, svc)
                btnToggleOverlay.text = "Overlay'i Durdur"
            }
        }
    }

    private fun setupControls() {
        switchTouchThrough.isChecked = OverlayPrefs.isTouchThrough(this)
        switchTouchThrough.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setTouchThrough(this, isChecked)
        }

        val shapes = listOf("Nebula Girdabı (Orbit)", "Bas Halkası (Halo)", "İkiz Akım (Twin Jets)", "Plazma Alevi (Alt Kenar)")
        val spinnerShape = findViewById<Spinner>(R.id.spinnerShapeMode)
        spinnerShape.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, shapes)
        spinnerShape.setSelection(OverlayPrefs.getShapeMode(this))
        spinnerShape.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setShapeMode(this@MainActivity, pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val palettes = listOf("Spotify Neon (Yeşil-Camgöbeği)", "Siber Mor-Pembe", "Güneş Ateşi", "Derin Okyanus")
        val spinnerPalette = findViewById<Spinner>(R.id.spinnerPalette)
        spinnerPalette.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, palettes)
        spinnerPalette.setSelection(OverlayPrefs.getPalette(this))
        spinnerPalette.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setPalette(this@MainActivity, pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val fpsOptions = listOf("Pil Tasarrufu (30 FPS)", "Oppo A54 Dengeli (40 FPS)", "Akıcı (60 FPS)")
        val fpsValues = listOf(30, 40, 60)
        val spinnerFps = findViewById<Spinner>(R.id.spinnerFps)
        spinnerFps.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, fpsOptions)
        val curFps = OverlayPrefs.getTargetFps(this)
        spinnerFps.setSelection(fpsValues.indexOf(curFps).coerceAtLeast(1))
        spinnerFps.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setTargetFps(this@MainActivity, fpsValues[pos])
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val seekSize = findViewById<SeekBar>(R.id.seekSize)
        val tvSize = findViewById<TextView>(R.id.tvSizeLabel)
        val curSize = OverlayPrefs.getSizeDp(this)
        seekSize.progress = (curSize - 120).coerceIn(0, 280)
        tvSize.text = "Pencere Boyutu: $curSize dp"
        seekSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                val dp = 120 + p
                tvSize.text = "Pencere Boyutu: $dp dp"
                if (fromUser) OverlayPrefs.setSizeDp(this@MainActivity, dp)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        val seekOpacity = findViewById<SeekBar>(R.id.seekOpacity)
        val tvOpacity = findViewById<TextView>(R.id.tvOpacityLabel)
        val curOp = (OverlayPrefs.getOpacity(this) * 100).toInt()
        seekOpacity.progress = (curOp - 20).coerceIn(0, 80)
        tvOpacity.text = "Saydamlık: %$curOp"
        seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                val pct = 20 + p
                tvOpacity.text = "Saydamlık: %$pct"
                if (fromUser) OverlayPrefs.setOpacity(this@MainActivity, pct / 100f)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        val seekSens = findViewById<SeekBar>(R.id.seekSensitivity)
        val tvSens = findViewById<TextView>(R.id.tvSensitivityLabel)
        val curSens = (OverlayPrefs.getSensitivity(this) * 100).toInt()
        seekSens.progress = (curSens - 50).coerceIn(0, 250)
        tvSens.text = "Müzik Hassasiyeti: %$curSens"
        seekSens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                val pct = 50 + p
                tvSens.text = "Müzik Hassasiyeti: %$pct"
                if (fromUser) OverlayPrefs.setSensitivity(this@MainActivity, pct / 100f)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun refreshUi() {
        val ov = hasOverlayPermission()
        val au = hasAudioPermission()
        tvPermissionStatus.text = "Üstte Göster: ${if (ov) "Verildi" else "Gerekli"}  |  Ses Analizi: ${if (au) "Verildi" else "Gerekli"}"
        val running = OverlayPrefs.prefs(this).getBoolean(OverlayPrefs.KEY_RUNNING, false)
        btnToggleOverlay.text = if (running) "Overlay'i Durdur" else "Sıvı Overlay'i Başlat"
    }

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(this)

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}
