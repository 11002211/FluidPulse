package com.pulsecapsule.oppo

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var tabCapsule: View
    private lateinit var tabStats: View
    private lateinit var tabSensors: View
    private lateinit var tabSettings: View

    private lateinit var btnToggleCapsule: Button
    private lateinit var tvTopStatus: TextView
    private lateinit var db: BatteryLogDb
    private lateinit var statsAdapter: BatteryRowAdapter

    private var sensorManager: SensorManager? = null
    private var sensorsActive = false
    private val sensorHandler = Handler(Looper.getMainLooper())

    @Volatile private var accStr = "-"
    @Volatile private var gyroStr = "-"
    @Volatile private var lightStr = "-"
    @Volatile private var magStr = "-"
    @Volatile private var stepStr = "-"

    private var showSessions = false

    private val sensorUiTicker = object : Runnable {
        override fun run() {
            if (!sensorsActive) return
            renderSensorsDump()
            sensorHandler.postDelayed(this, 450L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        db = BatteryLogDb(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager

        tabCapsule = findViewById(R.id.tabCapsule)
        tabStats = findViewById(R.id.tabStats)
        tabSensors = findViewById(R.id.tabSensors)
        tabSettings = findViewById(R.id.tabSettings)
        btnToggleCapsule = findViewById(R.id.btnToggleCapsule)
        tvTopStatus = findViewById(R.id.tvTopStatus)

        setupTabs()
        setupCapsuleTab()
        setupStatsTab()
        setupSettingsTab()
    }

    override fun onResume() {
        super.onResume()
        refreshButtonAndPerms()
        if (tabStats.visibility == View.VISIBLE) refreshStatsTable()
        if (tabSensors.visibility == View.VISIBLE) startSensors()
    }

    override fun onPause() {
        stopSensors()
        super.onPause()
    }

    private fun setupTabs() {
        val nav1 = findViewById<Button>(R.id.navTabCapsule)
        val nav2 = findViewById<Button>(R.id.navTabStats)
        val nav3 = findViewById<Button>(R.id.navTabSensors)
        val nav4 = findViewById<Button>(R.id.navTabSettings)

        fun selectTab(idx: Int) {
            tabCapsule.visibility = if (idx == 0) View.VISIBLE else View.GONE
            tabStats.visibility = if (idx == 1) View.VISIBLE else View.GONE
            tabSensors.visibility = if (idx == 2) View.VISIBLE else View.GONE
            tabSettings.visibility = if (idx == 3) View.VISIBLE else View.GONE

            val active = 0xFF22C55E.toInt()
            val inactive = 0xFF9CA3AF.toInt()
            nav1.setTextColor(if (idx == 0) active else inactive)
            nav2.setTextColor(if (idx == 1) active else inactive)
            nav3.setTextColor(if (idx == 2) active else inactive)
            nav4.setTextColor(if (idx == 3) active else inactive)

            if (idx == 1) refreshStatsTable()
            if (idx == 2) startSensors() else stopSensors()
            if (idx == 3) refreshButtonAndPerms()
        }

        nav1.setOnClickListener { selectTab(0) }
        nav2.setOnClickListener { selectTab(1) }
        nav3.setOnClickListener { selectTab(2) }
        nav4.setOnClickListener { selectTab(3) }
    }

    private fun setupCapsuleTab() {
        btnToggleCapsule.setOnClickListener {
            val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
            if (running) {
                stopService(Intent(this, CapsuleService::class.java))
                btnToggleCapsule.text = "Kapsülü Başlat"
                tvTopStatus.text = "Hazır"
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Önce Ayarlar sekmesinden Üstte Gösterme iznini verin.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java).apply {
                    action = CapsuleService.ACTION_START
                })
                btnToggleCapsule.text = "Kapsülü Durdur"
                tvTopStatus.text = "Aktif"
            }
        }

        val swNotif = findViewById<SwitchMaterial>(R.id.switchShowNotifs)
        swNotif.isChecked = CapsulePrefs.isShowNotifs(this)
        swNotif.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setShowNotifs(this, checked) }

        val swCancelSys = findViewById<SwitchMaterial>(R.id.switchCancelSysNotif)
        swCancelSys.isChecked = CapsulePrefs.isCancelSysNotif(this)
        swCancelSys.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setCancelSysNotif(this, checked) }

        val swPreview = findViewById<SwitchMaterial>(R.id.switchPreviewTouch)
        swPreview.isChecked = CapsulePrefs.isPreviewTouch(this)
        swPreview.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setPreviewTouch(this, checked) }

        val seekAutoHide = findViewById<SeekBar>(R.id.seekAutoHide)
        val tvAutoHide = findViewById<TextView>(R.id.tvAutoHideSec)
        val curHide = CapsulePrefs.getAutoHideSec(this).coerceIn(0, 12)
        seekAutoHide.progress = curHide
        tvAutoHide.text = if (curHide == 0) "Otomatik Şeffaflaşma: Sürekli Açık" else "Otomatik Şeffaflaşma Süresi: $curHide sn"
        seekAutoHide.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvAutoHide.text = if (p == 0) "Otomatik Şeffaflaşma: Sürekli Açık" else "Otomatik Şeffaflaşma Süresi: $p sn"
                if (fromUser) CapsulePrefs.setAutoHideSec(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val seekAnimSpeed = findViewById<SeekBar>(R.id.seekAnimSpeed)
        val tvAnimSpeed = findViewById<TextView>(R.id.tvAnimSpeed)
        val curSpeed = CapsulePrefs.getAnimSpeed(this).coerceIn(0, 2)
        seekAnimSpeed.progress = curSpeed
        tvAnimSpeed.text = animSpeedLabel(curSpeed)
        seekAnimSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvAnimSpeed.text = animSpeedLabel(p)
                if (fromUser) CapsulePrefs.setAnimSpeed(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val seekX = findViewById<SeekBar>(R.id.seekPosX)
        val tvX = findViewById<TextView>(R.id.tvPosX)
        val seekY = findViewById<SeekBar>(R.id.seekPosY)
        val tvY = findViewById<TextView>(R.id.tvPosY)
        val seekW = findViewById<SeekBar>(R.id.seekCapWidth)
        val tvW = findViewById<TextView>(R.id.tvCapWidth)

        seekX.progress = CapsulePrefs.getPosX(this).coerceIn(0, 600)
        tvX.text = "Yatay (X): ${seekX.progress} px"
        seekX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvX.text = "Yatay (X): $p px"
                if (fromUser) CapsulePrefs.setPosX(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        seekY.progress = CapsulePrefs.getPosY(this).coerceIn(0, 160)
        tvY.text = "Dikey (Y): ${seekY.progress} px"
        seekY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvY.text = "Dikey (Y): $p px"
                if (fromUser) CapsulePrefs.setPosY(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        seekW.progress = (CapsulePrefs.getCapWidthDp(this) - 120).coerceIn(0, 180)
        tvW.text = "Genişlik: ${120 + seekW.progress} dp"
        seekW.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val dp = 120 + p
                tvW.text = "Genişlik: $dp dp"
                if (fromUser) CapsulePrefs.setCapWidthDp(this@MainActivity, dp)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnPresetOppo).setOnClickListener {
            CapsulePrefs.setPosX(this, 16)
            CapsulePrefs.setPosY(this, 6)
            seekX.progress = 16
            seekY.progress = 6
        }

        findViewById<Button>(R.id.btnPresetCenter).setOnClickListener {
            val centerX = (resources.displayMetrics.widthPixels / 2) - (CapsulePrefs.getCapWidthDp(this) * resources.displayMetrics.density / 2).toInt()
            CapsulePrefs.setPosX(this, centerX.coerceAtLeast(0))
            CapsulePrefs.setPosY(this, 6)
            seekX.progress = centerX.coerceIn(0, 600)
            seekY.progress = 6
        }

        findViewById<Button>(R.id.btnTimer5).setOnClickListener { startCapsuleTimer(5) }
        findViewById<Button>(R.id.btnTimer25).setOnClickListener { startCapsuleTimer(25) }
        findViewById<Button>(R.id.btnTimerStop).setOnClickListener {
            CapsuleStateBus.timerEndAt = 0L
            CapsuleStateBus.notifyChanged(false)
        }
    }

    private fun animSpeedLabel(v: Int): String = when (v) {
        0 -> "Animasyon Hızı: Hızlı (320 ms)"
        2 -> "Animasyon Hızı: Yavaş & Gösterişli (700 ms)"
        else -> "Animasyon Hızı: Dengeli (520 ms)"
    }

    private fun startCapsuleTimer(minutes: Int) {
        CapsuleStateBus.timerEndAt = System.currentTimeMillis() + minutes * 60_000L
        if (CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
            ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java))
        }
        CapsuleStateBus.notifyChanged(true)
        Toast.makeText(this, "$minutes dakikalık sayaç başlatıldı.", Toast.LENGTH_SHORT).show()
    }

    private fun setupStatsTab() {
        val recycler = findViewById<RecyclerView>(R.id.recyclerStats)
        recycler.layoutManager = LinearLayoutManager(this)
        statsAdapter = BatteryRowAdapter()
        recycler.adapter = statsAdapter

        findViewById<Button>(R.id.btnFilterLogs).setOnClickListener {
            showSessions = false
            refreshStatsTable()
        }
        findViewById<Button>(R.id.btnFilterSessions).setOnClickListener {
            showSessions = true
            refreshStatsTable()
        }
        findViewById<Button>(R.id.btnExportCsv).setOnClickListener {
            val csv = db.exportCsvString()
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "PulseCapsule Pil Geçmişi (CSV)")
                putExtra(Intent.EXTRA_TEXT, csv)
            }
            startActivity(Intent.createChooser(send, "Pil Tablosunu Paylaş / Kaydet"))
        }
    }

    private fun refreshStatsTable() {
        val tvSummary = findViewById<TextView>(R.id.tvBatteryLiveSummary)
        val tvSub = findViewById<TextView>(R.id.tvBatterySubStats)

        val total = db.getEventCount()
        val events = db.getRecentEvents(200)
        val latest = events.firstOrNull()
        if (latest != null) {
            val st = if (latest.isCharging) "Şarj Oluyor" else "Deşarj"
            val voltV = String.format(Locale.US, "%.2fV", latest.voltageMv / 1000f)
            tvSummary.text = "Pil: %${latest.level} ($st) • ${latest.tempTenths / 10f}°C • $voltV"
        } else {
            tvSummary.text = "Henüz pil kaydı yok (Kapsülü başlatın)"
        }
        tvSub.text = "Saklanan toplam kayıt: $total"

        if (!showSessions) {
            findViewById<TextView>(R.id.tvCol1).text = "Zaman"
            findViewById<TextView>(R.id.tvCol2).text = "Durum"
            findViewById<TextView>(R.id.tvCol3).text = "Pil"
            findViewById<TextView>(R.id.tvCol4).text = "Isı"
            findViewById<TextView>(R.id.tvCol5).text = "Güç"
            statsAdapter.submitList(BatteryRowAdapter.fromEvents(events))
        } else {
            findViewById<TextView>(R.id.tvCol1).text = "Başlangıç"
            findViewById<TextView>(R.id.tvCol2).text = "Tip"
            findViewById<TextView>(R.id.tvCol3).text = "Dolum"
            findViewById<TextView>(R.id.tvCol4).text = "Maks"
            findViewById<TextView>(R.id.tvCol5).text = "Süre"
            statsAdapter.submitList(BatteryRowAdapter.fromSessions(db.getRecentSessions(60)))
        }
    }

    private fun startSensors() {
        if (sensorsActive) return
        sensorsActive = true
        val sm = sensorManager ?: return
        listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_STEP_COUNTER
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        sensorHandler.removeCallbacks(sensorUiTicker)
        sensorHandler.post(sensorUiTicker)
    }

    private fun stopSensors() {
        if (!sensorsActive) return
        sensorsActive = false
        sensorHandler.removeCallbacks(sensorUiTicker)
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !sensorsActive) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> accStr = String.format(Locale.US, "X %.2f   Y %.2f   Z %.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_GYROSCOPE -> gyroStr = String.format(Locale.US, "X %.2f   Y %.2f   Z %.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_LIGHT -> lightStr = String.format(Locale.US, "%.1f lux", event.values[0])
            Sensor.TYPE_MAGNETIC_FIELD -> magStr = String.format(Locale.US, "X %.1f   Y %.1f   Z %.1f µT", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_STEP_COUNTER -> stepStr = "${event.values[0].toInt()} adım"
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun renderSensorsDump() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val availMb = mi.availMem / (1024 * 1024)
            val totalMb = mi.totalMem / (1024 * 1024)

            val stat = StatFs(Environment.getDataDirectory().path)
            val freeGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
            val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)

            var wifiStr = "Bağlı değil"
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val wi = wm.connectionInfo
                if (wi != null && wi.networkId != -1) {
                    wifiStr = "${wi.rssi} dBm (${wi.linkSpeed} Mbps)"
                }
            } catch (_: Exception) {}

            val text = """
                Bellek (RAM)
                $availMb MB boş / $totalMb MB toplam

                Depolama
                ${String.format(Locale.US, "%.1f GB boş / %.1f GB toplam", freeGb, totalGb)}

                Wi-Fi Sinyali
                $wifiStr

                İvmeölçer: $accStr
                Jiroskop: $gyroStr
                Ortam Işığı: $lightStr
                Manyetometre: $magStr
                Adım Sayacı: $stepStr
            """.trimIndent()

            findViewById<TextView>(R.id.tvSensorsDump).text = text
        } catch (_: Exception) {
        }
    }

    private fun setupSettingsTab() {
        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnPermNotif).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnPermCamera).setOnClickListener {
            val perms = mutableListOf(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 202)
        }
        findViewById<Button>(R.id.btnPermBattery).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun refreshButtonAndPerms() {
        val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        btnToggleCapsule.text = if (running) "Kapsülü Durdur" else "Kapsülü Başlat"
        tvTopStatus.text = if (running) "Aktif" else "Hazır"

        val ov = Settings.canDrawOverlays(this)
        val nl = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)
        val cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        findViewById<TextView>(R.id.tvPermStatusAll).text =
            "1. Üstte Gösterme: ${if (ov) "✅ Verildi" else "⚠️ Gerekli"}\n" +
            "2. Bildirim Erişimi (Spotify/Mesaj): ${if (nl) "✅ Verildi" else "⚠️ Önerilir"}\n" +
            "3. El Feneri / Kamera: ${if (cam) "✅ Verildi" else "İsteğe Bağlı"}"
    }
}
