package com.fluidoverlay.spotify

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial

class MainActivity : AppCompatActivity() {

    private lateinit var tvHeaderSubtitle: TextView
    private lateinit var viewSettingsBadge: View
    private lateinit var btnToggleOverlay: Button
    private lateinit var btnCenterOverlay: Button
    private lateinit var switchTouchThrough: SwitchMaterial

    private lateinit var imgAlbumArt: ImageView
    private lateinit var tvTrackState: TextView
    private lateinit var tvTrackTitle: TextView
    private lateinit var tvTrackArtist: TextView
    private lateinit var tvNotificationHint: TextView
    private lateinit var pbBass: ProgressBar
    private lateinit var pbMid: ProgressBar
    private lateinit var pbHigh: ProgressBar

    private val uiHandler = Handler(Looper.getMainLooper())

    private val telemetryTicker = object : Runnable {
        override fun run() {
            updateLiveTelemetry()
            uiHandler.postDelayed(this, 80L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvHeaderSubtitle = findViewById(R.id.tvHeaderSubtitle)
        viewSettingsBadge = findViewById(R.id.viewSettingsBadge)
        btnToggleOverlay = findViewById(R.id.btnToggleOverlay)
        btnCenterOverlay = findViewById(R.id.btnCenterOverlay)
        switchTouchThrough = findViewById(R.id.switchTouchThrough)

        imgAlbumArt = findViewById(R.id.imgAlbumArt)
        tvTrackState = findViewById(R.id.tvTrackState)
        tvTrackTitle = findViewById(R.id.tvTrackTitle)
        tvTrackArtist = findViewById(R.id.tvTrackArtist)
        tvNotificationHint = findViewById(R.id.tvNotificationHint)
        pbBass = findViewById(R.id.pbBass)
        pbMid = findViewById(R.id.pbMid)
        pbHigh = findViewById(R.id.pbHigh)

        findViewById<ImageButton>(R.id.btnOpenSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        setupMainButtons()
        setupSlidersAndSpinners()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (hasNotificationListenerPermission()) {
            SpotifyNotificationListener.refreshNow(this)
        }
        uiHandler.post(telemetryTicker)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(telemetryTicker)
        super.onPause()
    }

    private fun setupMainButtons() {
        btnToggleOverlay.setOnClickListener {
            val running = OverlayPrefs.prefs(this).getBoolean(OverlayPrefs.KEY_RUNNING, false)
            if (running) {
                stopService(Intent(this, FluidOverlayService::class.java))
                btnToggleOverlay.text = "Sıvıyı Başlat"
                tvHeaderSubtitle.text = "Beklemede • Oppo A54 Optimize"
            } else {
                if (!hasOverlayPermission() || !hasAudioPermission()) {
                    Toast.makeText(this, "Sağ üstteki Ayarlar'dan gerekli izinleri verin.", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this, SettingsActivity::class.java))
                    return@setOnClickListener
                }
                val svc = Intent(this, FluidOverlayService::class.java).apply {
                    action = FluidOverlayService.ACTION_START
                }
                ContextCompat.startForegroundService(this, svc)
                btnToggleOverlay.text = "Sıvıyı Durdur"
                tvHeaderSubtitle.text = "Aktif • Spotify Dinleniyor"
            }
        }

        btnCenterOverlay.setOnClickListener {
            val running = OverlayPrefs.prefs(this).getBoolean(OverlayPrefs.KEY_RUNNING, false)
            if (running) {
                val svc = Intent(this, FluidOverlayService::class.java).apply {
                    action = FluidOverlayService.ACTION_CENTER
                }
                ContextCompat.startForegroundService(this, svc)
            } else {
                Toast.makeText(this, "Önce sıvıyı başlatın.", Toast.LENGTH_SHORT).show()
            }
        }

        switchTouchThrough.isChecked = OverlayPrefs.isTouchThrough(this)
        switchTouchThrough.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setTouchThrough(this, isChecked)
        }
    }

    private fun setupSlidersAndSpinners() {
        val shapes = listOf(
            "1. Girdap Bulutsu (Nebula Vortex)",
            "2. Bas Halkası (Beat Halo)",
            "3. İkiz Dans (Twin Ribbons)",
            "4. Plazma Alevi (Rising Flame)",
            "5. Kaleydoskop (4'lü Simetri)",
            "6. Yıldırım Patlaması (Starburst)",
            "7. Serbest Kaos (Frekans Akışı)"
        )
        val spinnerShape = findViewById<Spinner>(R.id.spinnerShapeMode)
        spinnerShape.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, shapes)
        spinnerShape.setSelection(OverlayPrefs.getShapeMode(this).coerceIn(0, shapes.lastIndex))
        spinnerShape.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setShapeMode(this@MainActivity, pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val palettes = listOf(
            "1. Spotify Neon (Zümrüt-Camgöbeği)",
            "2. Siberpunk (Pembe-Mor)",
            "3. Lav & Güneş (Altın-Kızıl)",
            "4. Derin Okyanus (Turkuaz-Mavi)",
            "5. Kuzey Işıkları (Aurora)",
            "6. Zehirli Asit (Lime-Sarı)",
            "7. Gökkuşağı Spektrum",
            "8. Şarkıya Göre Otomatik Renk"
        )
        val spinnerPalette = findViewById<Spinner>(R.id.spinnerPalette)
        spinnerPalette.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, palettes)
        spinnerPalette.setSelection(OverlayPrefs.getPalette(this).coerceIn(0, palettes.lastIndex))
        spinnerPalette.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                OverlayPrefs.setPalette(this@MainActivity, pos)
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

        val seekTurb = findViewById<SeekBar>(R.id.seekTurbulence)
        val tvTurb = findViewById<TextView>(R.id.tvTurbulenceLabel)
        val curTurb = (OverlayPrefs.getTurbulence(this) * 100).toInt()
        seekTurb.progress = (curTurb - 30).coerceIn(0, 180)
        tvTurb.text = "Türbülans & Girdap Şiddeti: %$curTurb"
        seekTurb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                val pct = 30 + p
                tvTurb.text = "Türbülans & Girdap Şiddeti: %$pct"
                if (fromUser) OverlayPrefs.setTurbulence(this@MainActivity, pct / 100f)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun updateLiveTelemetry() {
        pbBass.progress = (AudioStateBus.bass * 50f).toInt().coerceIn(0, 100)
        pbMid.progress = (AudioStateBus.mid * 50f).toInt().coerceIn(0, 100)
        pbHigh.progress = (AudioStateBus.high * 50f).toInt().coerceIn(0, 100)

        val title = AudioStateBus.trackTitle
        val artist = AudioStateBus.trackArtist
        if (title.isNotEmpty()) {
            tvTrackTitle.text = title
            tvTrackArtist.text = if (artist.isNotEmpty()) artist else "Spotify"
            tvTrackState.text = if (AudioStateBus.isSpotifyPlaying || AudioStateBus.isMusicPlaying) {
                "SPOTIFY • ÇALIYOR"
            } else {
                "SPOTIFY • DURAKLATILDI"
            }
            val art = AudioStateBus.albumArt
            if (art != null) {
                imgAlbumArt.setImageBitmap(art)
            }
        }
    }

    private fun refreshStatus() {
        val missingPerm = !hasOverlayPermission() || !hasAudioPermission() || !hasNotificationListenerPermission()
        viewSettingsBadge.visibility = if (missingPerm) View.VISIBLE else View.GONE
        tvNotificationHint.visibility = if (hasNotificationListenerPermission()) View.GONE else View.VISIBLE

        val running = OverlayPrefs.prefs(this).getBoolean(OverlayPrefs.KEY_RUNNING, false)
        btnToggleOverlay.text = if (running) "Sıvıyı Durdur" else "Sıvıyı Başlat"
        tvHeaderSubtitle.text = if (running) "Aktif • Spotify Dinleniyor" else "Beklemede • Oppo A54 Optimize"
        switchTouchThrough.isChecked = OverlayPrefs.isTouchThrough(this)
    }

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(this)

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationListenerPermission(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        return flat.contains(packageName)
    }
}
