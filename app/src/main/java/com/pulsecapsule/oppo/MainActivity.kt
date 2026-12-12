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
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var tabCapsule: View
    private lateinit var tabStats: View
    private lateinit var tabSensors: View
    private lateinit var tabSettings: View

    private lateinit var btnToggleCapsule: Button
    private lateinit var db: BatteryLogDb

    private var sensorManager: SensorManager? = null
    private var sensorsActive = false

    private var accStr = "-"
    private var gyroStr = "-"
    private var lightStr = "-"
    private var magStr = "-"
    private var stepStr = "-"

    private var showSessions = false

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

            val active = 0xFF1DB954.toInt()
            val inactive = 0xFF94A3B8.toInt()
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
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Önce Ayarlar sekmesinden Üstte Gösterme iznini verin.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java).apply {
                    action = CapsuleService.ACTION_START
                })
                btnToggleCapsule.text = "Kapsülü Durdur"
            }
        }

        val swHide = findViewById<SwitchMaterial>(R.id.switchAutoHide)
        swHide.isChecked = CapsulePrefs.isAutoHide(this)
        swHide.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setAutoHide(this, checked) }

        val swNotif = findViewById<SwitchMaterial>(R.id.switchShowNotifs)
        swNotif.isChecked = CapsulePrefs.isShowNotifs(this)
        swNotif.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setShowNotifs(this, checked) }

        val seekX = findViewById<SeekBar>(R.id.seekPosX)
        val tvX = findViewById<TextView>(R.id.tvPosX)
        val seekY = findViewById<SeekBar>(R.id.seekPosY)
        val tvY = findViewById<TextView>(R.id.tvPosY)
        val seekW = findViewById<SeekBar>(R.id.seekCapWidth)
        val tvW = findViewById<TextView>(R.id.tvCapWidth)

        seekX.progress = CapsulePrefs.getPosX(this).coerceIn(0, 600)
        tvX.text = "Yatay Konum (X): ${seekX.progress} px"
        seekX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvX.text = "Yatay Konum (X): $p px"
                if (fromUser) CapsulePrefs.setPosX(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        seekY.progress = CapsulePrefs.getPosY(this).coerceIn(0, 200)
        tvY.text = "Dikey Konum (Y): ${seekY.progress} px"
        seekY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvY.text = "Dikey Konum (Y): $p px"
                if (fromUser) CapsulePrefs.setPosY(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        seekW.progress = (CapsulePrefs.getCapWidthDp(this) - 110).coerceIn(0, 200)
        tvW.text = "Kapsül Genişliği: ${110 + seekW.progress} dp"
        seekW.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val dp = 110 + p
                tvW.text = "Kapsül Genişliği: $dp dp"
                if (fromUser) CapsulePrefs.setCapWidthDp(this@MainActivity, dp)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnPresetOppo).setOnClickListener {
            CapsulePrefs.setPosX(this, 24)
            CapsulePrefs.setPosY(this, 12)
            seekX.progress = 24
            seekY.progress = 12
        }

        findViewById<Button>(R.id.btnPresetCenter).setOnClickListener {
            val centerX = (resources.displayMetrics.widthPixels / 2) - (CapsulePrefs.getCapWidthDp(this) * resources.displayMetrics.density / 2).toInt()
            CapsulePrefs.setPosX(this, centerX.coerceAtLeast(0))
            CapsulePrefs.setPosY(this, 14)
            seekX.progress = centerX.coerceIn(0, 600)
            seekY.progress = 14
        }

        findViewById<Button>(R.id.btnTimer5).setOnClickListener { startCapsuleTimer(5) }
        findViewById<Button>(R.id.btnTimer25).setOnClickListener { startCapsuleTimer(25) }
        findViewById<Button>(R.id.btnTimerStop).setOnClickListener {
            CapsuleStateBus.timerEndAt = 0L
            CapsuleStateBus.notifyChanged()
        }
    }

    private fun startCapsuleTimer(minutes: Int) {
        CapsuleStateBus.timerEndAt = System.currentTimeMillis() + minutes * 60_000L
        if (CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
            ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java))
        }
        CapsuleStateBus.notifyChanged()
        Toast.makeText(this, "$minutes dakikalık sayaç başlatıldı.", Toast.LENGTH_SHORT).show()
    }

    private fun setupStatsTab() {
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
        val tvHeader = findViewById<TextView>(R.id.tvTableHeader)
        val tvRows = findViewById<TextView>(R.id.tvTableRows)

        val total = db.getEventCount()
        val events = db.getRecentEvents(150)
        val latest = events.firstOrNull()
        if (latest != null) {
            val st = if (latest.isCharging) "Şarj Oluyor" else "Deşarj"
            tvSummary.text = "Pil: %${latest.level} ($st) • ${latest.tempTenths / 10f}°C • ${latest.voltageMv} mV"
        } else {
            tvSummary.text = "Henüz pil kaydı yok (Kapsülü başlatın)"
        }
        tvSub.text = "Veritabanında saklanan toplam kayıt: $total"

        val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        if (!showSessions) {
            tvHeader.text = "Tarih       | %   | Durum  | Sıcaklık | Akım"
            if (events.isEmpty()) {
                tvRows.text = "Henüz kayıt yok. Servis çalıştıkça pil %1 değiştikçe otomatik eklenecektir."
                return
            }
            val sb = StringBuilder()
            for (e in events) {
                val d = sdf.format(Date(e.timestamp))
                val st = if (e.isCharging) "Şarj  " else "Deşarj"
                val t = String.format(Locale.US, "%4.1f°C", e.tempTenths / 10f)
                sb.append(String.format("%-11s | %3d%%| %s | %s | %d mA\n", d, e.level, st, t, e.currentMa))
            }
            tvRows.text = sb.toString()
        } else {
            tvHeader.text = "Başlangıç   | Bitiş | Dolum | Maks °C | Tip"
            val sessions = db.getRecentSessions(60)
            if (sessions.isEmpty()) {
                tvRows.text = "Henüz tamamlanmış şarj oturumu yok."
                return
            }
            val tFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val sb = StringBuilder()
            for (s in sessions) {
                val d = sdf.format(Date(s.startTime))
                val e = tFmt.format(Date(s.endTime))
                val gain = "+%${(s.endLevel - s.startLevel).coerceAtLeast(0)}"
                val t = String.format(Locale.US, "%.1f°C", s.maxTempTenths / 10f)
                sb.append(String.format("%-11s | %s | %4s  | %6s  | %s\n", d, e, gain, t, s.plugType))
            }
            tvRows.text = sb.toString()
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
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
        renderSensorsDump()
    }

    private fun stopSensors() {
        if (!sensorsActive) return
        sensorsActive = false
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> accStr = String.format(Locale.US, "X=%.2f Y=%.2f Z=%.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_GYROSCOPE -> gyroStr = String.format(Locale.US, "X=%.2f Y=%.2f Z=%.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_LIGHT -> lightStr = String.format(Locale.US, "%.1f lux", event.values[0])
            Sensor.TYPE_MAGNETIC_FIELD -> magStr = String.format(Locale.US, "X=%.1f Y=%.1f Z=%.1f µT", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_STEP_COUNTER -> stepStr = "${event.values[0].toInt()} adım"
        }
        renderSensorsDump()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun renderSensorsDump() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availMb = mi.availMem / (1024 * 1024)
        val totalMb = mi.totalMem / (1024 * 1024)

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = (stat.availableBytes / (1024.0 * 1024.0 * 1024.0))
        val totalGb = (stat.totalBytes / (1024.0 * 1024.0 * 1024.0))

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val wi = wm.connectionInfo
        val wifiStr = if (wi != null && wi.networkId != -1) {
            "${wi.rssi} dBm (${wi.linkSpeed} Mbps)"
        } else {
            "Bağlı değil"
        }

        val text = """
            [BELLEK & DEPOLAMA]
            RAM Boş / Toplam : $availMb MB / $totalMb MB
            Depolama Boş     : ${String.format(Locale.US, "%.1f GB / %.1f GB", freeGb, totalGb)}
            Wi-Fi Sinyali    : $wifiStr

            [FİZİKSEL SENSÖRLER]
            İvmeölçer        : $accStr
            Jiroskop         : $gyroStr
            Ortam Işığı      : $lightStr
            Manyetometre     : $magStr
            Adım Sayacı      : $stepStr
        """.trimIndent()

        findViewById<TextView>(R.id.tvSensorsDump).text = text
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

        val ov = Settings.canDrawOverlays(this)
        val nl = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)
        val cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        findViewById<TextView>(R.id.tvPermStatusAll).text =
            "1. Üstte Gösterme: ${if (ov) "✅ Verildi" else "⚠️ Gerekli"}\n" +
            "2. Bildirim Erişimi (Spotify/Mesaj): ${if (nl) "✅ Verildi" else "⚠️ Önerilir"}\n" +
            "3. Kamera / El Feneri: ${if (cam) "✅ Verildi" else "İsteğe Bağlı"}"
    }
}
