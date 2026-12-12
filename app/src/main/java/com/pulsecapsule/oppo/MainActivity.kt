package com.pulsecapsule.oppo

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var tabCapsule: View
    private lateinit var tabStats: View
    private lateinit var tabDevices: View
    private lateinit var tabSensors: View
    private lateinit var tabSettings: View

    private lateinit var btnToggleCapsule: Button
    private lateinit var tvTopStatus: TextView
    private lateinit var tvDashboardSummary: TextView
    private lateinit var tvShowcaseStatus: TextView
    private lateinit var db: BatteryLogDb
    private lateinit var statsAdapter: BatteryRowAdapter
    private lateinit var remoteAdapter: BatteryRowAdapter

    private var sensorManager: SensorManager? = null
    private var sensorsActive = false
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var accStr = "-"
    @Volatile private var gyroStr = "-"
    @Volatile private var lightStr = "-"
    @Volatile private var magStr = "-"
    @Volatile private var stepStr = "-"

    private var showSessions = false
    private var permWizardStep = -1
    private var showcaseRunning = false

    private val sensorUiTicker = object : Runnable {
        override fun run() {
            if (!sensorsActive) return
            renderSensorsCards()
            mainHandler.postDelayed(this, 450L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        db = BatteryLogDb(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager

        tabCapsule = findViewById(R.id.tabCapsule)
        tabStats = findViewById(R.id.tabStats)
        tabDevices = findViewById(R.id.tabDevices)
        tabSensors = findViewById(R.id.tabSensors)
        tabSettings = findViewById(R.id.tabSettings)
        btnToggleCapsule = findViewById(R.id.btnToggleCapsule)
        tvTopStatus = findViewById(R.id.tvTopStatus)
        tvDashboardSummary = findViewById(R.id.tvDashboardSummary)
        tvShowcaseStatus = findViewById(R.id.tvShowcaseStatus)

        setupTabs()
        setupCapsuleTab()
        setupStatsTab()
        setupDevicesTab()
        setupSettingsTab()
    }

    override fun onResume() {
        super.onResume()
        refreshButtonAndPerms()
        if (permWizardStep >= 0) {
            advancePermissionWizardOnResume()
        }
        if (tabStats.visibility == View.VISIBLE) refreshStatsTable()
        if (tabDevices.visibility == View.VISIBLE) refreshDevicesTab()
        if (tabSensors.visibility == View.VISIBLE) startSensors()
    }

    override fun onPause() {
        stopSensors()
        super.onPause()
    }

    private fun setupTabs() {
        val navs = listOf<View>(
            findViewById(R.id.navTabCapsule),
            findViewById(R.id.navTabStats),
            findViewById(R.id.navTabDevices),
            findViewById(R.id.navTabSensors),
            findViewById(R.id.navTabSettings)
        )
        val labels = listOf<TextView>(
            findViewById(R.id.navLabel1),
            findViewById(R.id.navLabel2),
            findViewById(R.id.navLabel3),
            findViewById(R.id.navLabel4),
            findViewById(R.id.navLabel5)
        )
        val icons = listOf<ImageView>(
            findViewById(R.id.navIcon1),
            findViewById(R.id.navIcon2),
            findViewById(R.id.navIcon3),
            findViewById(R.id.navIcon4),
            findViewById(R.id.navIcon5)
        )
        val inds = listOf<View>(
            findViewById(R.id.navInd1),
            findViewById(R.id.navInd2),
            findViewById(R.id.navInd3),
            findViewById(R.id.navInd4),
            findViewById(R.id.navInd5)
        )
        val pages = listOf(tabCapsule, tabStats, tabDevices, tabSensors, tabSettings)

        fun selectTab(idx: Int) {
            val active = 0xFF22C55E.toInt()
            val inactive = 0xFF9CA3AF.toInt()
            for (i in pages.indices) {
                if (i == idx) {
                    if (pages[i].visibility != View.VISIBLE) {
                        pages[i].alpha = 0f
                        pages[i].visibility = View.VISIBLE
                        pages[i].animate().alpha(1f).setDuration(150L).start()
                    }
                } else {
                    pages[i].visibility = View.GONE
                }
                labels[i].setTextColor(if (i == idx) active else inactive)
                icons[i].imageTintList = ColorStateList.valueOf(if (i == idx) active else inactive)
                inds[i].visibility = if (i == idx) View.VISIBLE else View.INVISIBLE
            }
            if (idx == 1) refreshStatsTable()
            if (idx == 2) refreshDevicesTab()
            if (idx == 3) startSensors() else stopSensors()
            if (idx == 4) refreshButtonAndPerms()
        }

        navs.forEachIndexed { idx, v -> v.setOnClickListener { selectTab(idx) } }
        selectTab(0)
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

        findViewById<Button>(R.id.btnTestNotif).setOnClickListener {
            val wasRunning = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
            if (!ensureCapsuleRunning()) return@setOnClickListener
            val delay = if (wasRunning) 50L else 550L
            mainHandler.postDelayed({
                CapsuleStateBus.notifTitle = "Test Mesajı"
                CapsuleStateBus.notifText = "Akıllı mesaj boyutlandırması ve çok renkli kenar ışığı çalışıyor."
                CapsuleStateBus.notifAccentColor = 0xFF25D366.toInt()
                CapsuleStateBus.notifIsVip = false
                CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + 5000L
                CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = false)
            }, delay)
        }

        findViewById<Button>(R.id.btnRunShowcase).setOnClickListener {
            runFullFeatureShowcase()
        }

        val swNotif = findViewById<SwitchMaterial>(R.id.switchShowNotifs)
        swNotif.isChecked = CapsulePrefs.isShowNotifs(this)
        swNotif.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setShowNotifs(this, checked) }

        val swCancelSys = findViewById<SwitchMaterial>(R.id.switchCancelSysNotif)
        swCancelSys.isChecked = CapsulePrefs.isCancelSysNotif(this)
        swCancelSys.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setCancelSysNotif(this, checked) }

        val swVol = findViewById<SwitchMaterial>(R.id.switchVolumeCapsule)
        swVol.isChecked = CapsulePrefs.isVolumeCapsule(this)
        swVol.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setVolumeCapsule(this, checked) }

        val swNet = findViewById<SwitchMaterial>(R.id.switchNetSpeed)
        swNet.isChecked = CapsulePrefs.isNetSpeed(this)
        swNet.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setNetSpeed(this, checked) }

        val swGlass = findViewById<SwitchMaterial>(R.id.switchGlassStyle)
        swGlass.isChecked = CapsulePrefs.isGlassStyle(this)
        swGlass.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setGlassStyle(this, checked) }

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

        val seekGlow = findViewById<SeekBar>(R.id.seekGlowLevel)
        val tvGlow = findViewById<TextView>(R.id.tvGlowLevel)
        val curGlow = CapsulePrefs.getGlowLevel(this).coerceIn(0, 3)
        seekGlow.progress = curGlow
        tvGlow.text = glowLabel(curGlow)
        seekGlow.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tvGlow.text = glowLabel(p)
                if (fromUser) CapsulePrefs.setGlowLevel(this@MainActivity, p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val seekTarget = findViewById<SeekBar>(R.id.seekChargeTarget)
        val tvTarget = findViewById<TextView>(R.id.tvChargeTarget)
        val targetSteps = intArrayOf(0, 80, 85, 90, 100)
        val savedTarget = CapsulePrefs.getChargeTargetPct(this)
        val idxTarget = targetSteps.indexOf(savedTarget).let { if (it >= 0) it else 3 }
        seekTarget.progress = idxTarget
        tvTarget.text = if (targetSteps[idxTarget] == 0) "Şarj Hedef Uyarısı: Kapalı" else "Şarj Hedef Uyarısı: %${targetSteps[idxTarget]}"
        seekTarget.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = targetSteps[p.coerceIn(0, 4)]
                tvTarget.text = if (v == 0) "Şarj Hedef Uyarısı: Kapalı" else "Şarj Hedef Uyarısı: %$v"
                if (fromUser) CapsulePrefs.setChargeTargetPct(this@MainActivity, v)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val etVip = findViewById<EditText>(R.id.etVipKeywords)
        etVip.setText(CapsulePrefs.getVipKeywords(this))
        findViewById<Button>(R.id.btnSaveVip).setOnClickListener {
            CapsulePrefs.setVipKeywords(this, etVip.text.toString())
            Toast.makeText(this, "VIP kelimeler kaydedildi.", Toast.LENGTH_SHORT).show()
        }

        val bSpot = findViewById<Button>(R.id.btnLongActSpotify)
        val bFlash = findViewById<Button>(R.id.btnLongActFlash)
        val bNone = findViewById<Button>(R.id.btnLongActNone)
        fun refreshLongButtons(sel: Int) {
            val active = 0xFF22C55E.toInt()
            val normal = 0xFF9CA3AF.toInt()
            bSpot.setTextColor(if (sel == 0) active else normal)
            bFlash.setTextColor(if (sel == 1) active else normal)
            bNone.setTextColor(if (sel == 2) active else normal)
        }
        refreshLongButtons(CapsulePrefs.getDotLongAction(this))
        bSpot.setOnClickListener { CapsulePrefs.setDotLongAction(this, 0); refreshLongButtons(0) }
        bFlash.setOnClickListener { CapsulePrefs.setDotLongAction(this, 1); refreshLongButtons(1) }
        bNone.setOnClickListener { CapsulePrefs.setDotLongAction(this, 2); refreshLongButtons(2) }

        val seekX = findViewById<SeekBar>(R.id.seekPosX)
        val tvX = findViewById<TextView>(R.id.tvPosX)
        val seekY = findViewById<SeekBar>(R.id.seekPosY)
        val tvY = findViewById<TextView>(R.id.tvPosY)
        val seekW = findViewById<SeekBar>(R.id.seekCapWidth)
        val tvW = findViewById<TextView>(R.id.tvCapWidth)

        seekX.progress = CapsulePrefs.getPosX(this).coerceIn(0, 1200)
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
            seekX.progress = centerX.coerceIn(0, 1200)
            seekY.progress = 6
        }

        findViewById<Button>(R.id.btnTimer5).setOnClickListener { startCapsuleTimer(5) }
        findViewById<Button>(R.id.btnTimer25).setOnClickListener { startCapsuleTimer(25) }
        findViewById<Button>(R.id.btnTimerStop).setOnClickListener {
            CapsuleStateBus.timerEndAt = 0L
            CapsuleStateBus.notifyChanged(false)
        }
    }

    private fun setupDevicesTab() {
        val rec = findViewById<RecyclerView>(R.id.recyclerRemoteStats)
        rec.layoutManager = LinearLayoutManager(this)
        remoteAdapter = BatteryRowAdapter()
        rec.adapter = remoteAdapter

        val swLan = findViewById<SwitchMaterial>(R.id.switchLanSync)
        swLan.isChecked = CapsulePrefs.isLanSyncEnabled(this)
        swLan.setOnCheckedChangeListener { _, checked -> CapsulePrefs.setLanSyncEnabled(this, checked) }

        findViewById<Button>(R.id.btnSyncDevices).setOnClickListener {
            val tvStatus = findViewById<TextView>(R.id.tvSyncStatus)
            tvStatus.text = "Aynı Wi-Fi'da diğer cihaz aranıyor..."
            LocalLanSync.discoverAndSync(db) { ok, msg ->
                mainHandler.post {
                    tvStatus.text = msg
                    if (ok) refreshDevicesTab()
                }
            }
        }
    }

    private fun refreshDevicesTab() {
        findViewById<TextView>(R.id.tvLocalDevName).text = LocalLanSync.deviceDisplayName()
        val localLatest = db.getRecentEvents(1).firstOrNull()
        findViewById<TextView>(R.id.tvLocalDevStats).text = if (localLatest != null) {
            val st = if (localLatest.isCharging) "Şarj" else "Deşarj"
            "%${localLatest.level} ($st) • ${localLatest.tempTenths / 10f}°C"
        } else {
            "Kapsülü başlatın"
        }

        val remote = db.getRemoteSummary()
        val tvRemName = findViewById<TextView>(R.id.tvRemoteDevName)
        val tvRemStats = findViewById<TextView>(R.id.tvRemoteDevStats)
        if (remote != null) {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val st = if (remote.isCharging) "Şarj" else "Deşarj"
            tvRemName.text = remote.deviceName
            tvRemStats.text = "%${remote.level} ($st) • ${remote.tempTenths / 10f}°C • Son: ${sdf.format(Date(remote.lastSyncTs))}"
            remoteAdapter.submitList(BatteryRowAdapter.fromEvents(db.getRemoteEvents(120)))
        } else {
            tvRemName.text = "Diğer Cihaz"
            tvRemStats.text = "Henüz eşleşmedi"
            remoteAdapter.submitList(emptyList())
        }
    }

    private fun ensureCapsuleRunning(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Önce Ayarlar'dan Üstte Gösterme iznini verin.", Toast.LENGTH_SHORT).show()
            return false
        }
        val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        if (!running) {
            ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java).apply {
                action = CapsuleService.ACTION_START
            })
            btnToggleCapsule.text = "Kapsülü Durdur"
            tvTopStatus.text = "Aktif"
        }
        return true
    }

    private fun makeDemoCover(c1: Int, c2: Int): Bitmap {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 96f, 96f, c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 96f, 96f, p)
        return bmp
    }

    private fun runFullFeatureShowcase() {
        if (showcaseRunning || !ensureCapsuleRunning()) return
        showcaseRunning = true

        val ov = Settings.canDrawOverlays(this)
        val nl = isNotifListenerGranted()
        val cam = isCameraGranted()
        val diagHeader = "Kontrol: Overlay ${if (ov) "✅" else "❌"} | Bildirim/Spotify ${if (nl) "✅" else "⚠️"} | Fener ${if (cam) "✅" else "İsteğe Bağlı"}"

        tvShowcaseStatus.visibility = View.VISIBLE

        fun step(delayMs: Long, label: String, block: () -> Unit) {
            mainHandler.postDelayed({
                if (!showcaseRunning) return@postDelayed
                tvShowcaseStatus.text = "$diagHeader\n▶ Test: $label"
                block()
            }, delayMs)
        }

        step(550L, "1/7 • Spotify Şarkı 1 + Çok Renkli Kenar Işığı + Ekolayzır") {
            CapsuleStateBus.isPlaying = true
            CapsuleStateBus.trackTitle = "Gece Yolculuğu"
            CapsuleStateBus.trackArtist = "Demo Sanatçı"
            CapsuleStateBus.trackDurationMs = 215_000L
            CapsuleStateBus.trackPositionMs = 68_000L
            CapsuleStateBus.trackPosUpdatedAt = SystemClock.elapsedRealtime()
            CapsuleStateBus.albumArt = makeDemoCover(0xFFEF4444.toInt(), 0xFF8B5CF6.toInt())
            CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = false)
        }

        step(3750L, "2/7 • Belirgin Şarkı Değişim Animasyonu (Şarkı 2'ye Morph)") {
            CapsuleStateBus.trackTitle = "Mavi Ufuklar"
            CapsuleStateBus.trackArtist = "Yeni Albüm"
            CapsuleStateBus.trackPositionMs = 12_000L
            CapsuleStateBus.trackPosUpdatedAt = SystemClock.elapsedRealtime()
            CapsuleStateBus.albumArt = makeDemoCover(0xFF06B6D4.toInt(), 0xFF22C55E.toInt())
            CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = true)
        }

        step(7150L, "3/7 • Canlı İndirme İlerleme Çubuğu (%68)") {
            CapsuleStateBus.downloadTitle = "Dosya İndiriliyor"
            CapsuleStateBus.downloadProgress = 68
            CapsuleStateBus.downloadExpiresAt = System.currentTimeMillis() + 3000L
            CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = false)
        }

        step(10350L, "4/7 • VIP Mesaj Bildirimi & Akıllı Boyutlandırma") {
            CapsuleStateBus.downloadExpiresAt = 0L
            CapsuleStateBus.notifTitle = "VIP Mesaj"
            CapsuleStateBus.notifText = "Bu önemli bir test mesajıdır; VIP altın kenar ışığı aktif!"
            CapsuleStateBus.notifAccentColor = 0xFFF59E0B.toInt()
            CapsuleStateBus.notifIsVip = true
            CapsuleStateBus.notifExpiresAt = System.currentTimeMillis() + 3200L
            CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = false)
        }

        step(13750L, "5/7 • Bluetooth Kulaklık Pil Seviyesi (%85)") {
            CapsuleStateBus.notifExpiresAt = 0L
            CapsuleStateBus.btDeviceName = "Oppo Enco"
            CapsuleStateBus.btBattery = 85
            CapsuleStateBus.btExpiresAt = System.currentTimeMillis() + 2800L
            CapsuleStateBus.notifyChanged(triggerReveal = true, isTrackChange = false)
        }

        step(16750L, "6/7 • Genişletilmiş Kart (İlerleme Çubuğu + Canlı mA/W)") {
            CapsuleStateBus.btExpiresAt = 0L
            CapsuleStateBus.requestExpand()
        }

        step(20650L, "7/7 • Kapanış Animasyonu & Şeffaf Dokunma Alanına Dönüş") {
            CapsuleStateBus.requestCollapse()
            CapsuleStateBus.isPlaying = false
            showcaseRunning = false
            tvShowcaseStatus.text = "$diagHeader\n✅ Tüm görsel test turu tamamlandı!"
        }
    }

    private fun animSpeedLabel(v: Int): String = when (v) {
        0 -> "Animasyon Hızı: Hızlı (320 ms)"
        2 -> "Animasyon Hızı: Yavaş & Gösterişli (700 ms)"
        else -> "Animasyon Hızı: Dengeli (520 ms)"
    }

    private fun glowLabel(v: Int): String = when (v) {
        0 -> "Albüm Kenar Işığı: İnce Sade (0.8 dp)"
        1 -> "Albüm Kenar Işığı: Hafif (1.6 dp)"
        3 -> "Albüm Kenar Işığı: Parlak Geniş (3.4 dp)"
        else -> "Albüm Kenar Işığı: Orta (2.5 dp)"
    }

    private fun startCapsuleTimer(minutes: Int) {
        CapsuleStateBus.timerEndAt = System.currentTimeMillis() + minutes * 60_000L
        if (CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)) {
            ContextCompat.startForegroundService(this, Intent(this, CapsuleService::class.java))
        }
        CapsuleStateBus.notifyChanged(triggerReveal = true)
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
        findViewById<Button>(R.id.btnClearStats).setOnClickListener {
            db.clearAllStats()
            refreshStatsTable()
            Toast.makeText(this, "Pil kayıtları temizlendi.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshStatsTable() {
        val tvSummary = findViewById<TextView>(R.id.tvBatteryLiveSummary)
        val tvSub = findViewById<TextView>(R.id.tvBatterySubStats)
        val tvHealth = findViewById<TextView>(R.id.tvBatteryHealthSummary)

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

        val peakTenths = db.getPeakChargeWattTenths()
        val peakStr = if (peakTenths > 0) String.format(Locale.US, "%.1fW", peakTenths / 10f) else "--"
        val lastEnd = db.getLastChargeEndTime()
        val sinceStr = if (lastEnd > 0L) {
            val mins = ((System.currentTimeMillis() - lastEnd) / 60_000L).coerceAtLeast(0L)
            if (mins >= 60) "${mins / 60} sa ${mins % 60} dk" else "$mins dk"
        } else "--"
        tvHealth.text = "Tepe Şarj Gücü: $peakStr • Son Şarjdan Beri: $sinceStr"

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
            findViewById<TextView>(R.id.tvCol5).text = "Ort. Güç"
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
        mainHandler.removeCallbacks(sensorUiTicker)
        mainHandler.post(sensorUiTicker)
    }

    private fun stopSensors() {
        if (!sensorsActive) return
        sensorsActive = false
        mainHandler.removeCallbacks(sensorUiTicker)
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !sensorsActive) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> accStr = String.format(Locale.US, "%.2f / %.2f / %.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_GYROSCOPE -> gyroStr = String.format(Locale.US, "%.2f / %.2f / %.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_LIGHT -> lightStr = String.format(Locale.US, "%.1f lux", event.values[0])
            Sensor.TYPE_MAGNETIC_FIELD -> magStr = String.format(Locale.US, "%.0f / %.0f µT", event.values[0], event.values[1])
            Sensor.TYPE_STEP_COUNTER -> stepStr = "${event.values[0].toInt()} adım"
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun renderSensorsCards() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val availMb = mi.availMem / (1024 * 1024)
            val totalMb = (mi.totalMem / (1024 * 1024)).coerceAtLeast(1L)
            val usedPct = (((totalMb - availMb) * 100) / totalMb).toInt().coerceIn(0, 100)
            findViewById<TextView>(R.id.tvSensorRam).text = "RAM: $availMb MB boş / $totalMb MB toplam (%$usedPct dolu)"
            findViewById<ProgressBar>(R.id.progSensorRam).progress = usedPct

            val stat = StatFs(Environment.getDataDirectory().path)
            val freeGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
            val totalGb = (stat.totalBytes / (1024.0 * 1024.0 * 1024.0)).coerceAtLeast(0.1)
            val stoUsedPct = (((totalGb - freeGb) * 100.0) / totalGb).toInt().coerceIn(0, 100)
            findViewById<TextView>(R.id.tvSensorStorage).text = String.format(Locale.US, "Depolama: %.1f GB boş / %.1f GB toplam", freeGb, totalGb)
            findViewById<ProgressBar>(R.id.progSensorStorage).progress = stoUsedPct

            var wifiStr = "Wi-Fi: Bağlı değil"
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val wi = wm.connectionInfo
                if (wi != null && wi.networkId != -1) {
                    wifiStr = "Wi-Fi Sinyali: ${wi.rssi} dBm (${wi.linkSpeed} Mbps)"
                }
            } catch (_: Exception) {}
            findViewById<TextView>(R.id.tvSensorWifi).text = wifiStr

            findViewById<TextView>(R.id.tvSensorAcc).text = accStr
            findViewById<TextView>(R.id.tvSensorGyro).text = gyroStr
            findViewById<TextView>(R.id.tvSensorLight).text = lightStr
            findViewById<TextView>(R.id.tvSensorMag).text = magStr
            findViewById<TextView>(R.id.tvSensorSteps).text = stepStr
        } catch (_: Exception) {
        }
    }

    private fun setupSettingsTab() {
        findViewById<Button>(R.id.btnStartPermWizard).setOnClickListener {
            permWizardStep = 0
            launchNextMissingWizardStep(fromUserClick = true)
        }
        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnPermNotif).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnPermCamera).setOnClickListener {
            requestCameraAndNotifPerms()
        }
        findViewById<Button>(R.id.btnPermBattery).setOnClickListener {
            openBatteryOptSettings()
        }
    }

    private fun isNotifListenerGranted(): Boolean =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)

    private fun isCameraGranted(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun isBatteryOptIgnored(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun launchNextMissingWizardStep(fromUserClick: Boolean) {
        when {
            !Settings.canDrawOverlays(this) -> {
                permWizardStep = 1
                Toast.makeText(this, "Adım 1: Üstte Gösterme iznini açıp Geri dönün", Toast.LENGTH_SHORT).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
            !isNotifListenerGranted() -> {
                permWizardStep = 2
                Toast.makeText(this, "Adım 2: PulseCapsule Bildirim Erişimini açıp Geri dönün", Toast.LENGTH_SHORT).show()
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            !isCameraGranted() -> {
                permWizardStep = 3
                requestCameraAndNotifPerms()
            }
            !isBatteryOptIgnored() -> {
                permWizardStep = 4
                Toast.makeText(this, "Adım 4: Pil Optimizasyonunu kapatıp Geri dönün", Toast.LENGTH_SHORT).show()
                openBatteryOptSettings()
            }
            else -> {
                permWizardStep = -1
                if (fromUserClick) {
                    Toast.makeText(this, "Tüm izinler zaten verilmiş!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun advancePermissionWizardOnResume() {
        val grantedCurrent = when (permWizardStep) {
            1 -> Settings.canDrawOverlays(this)
            2 -> isNotifListenerGranted()
            3 -> isCameraGranted()
            4 -> isBatteryOptIgnored()
            else -> false
        }
        if (!grantedCurrent) {
            permWizardStep = -1
            Toast.makeText(this, "İzin adımı duraklatıldı.", Toast.LENGTH_SHORT).show()
            return
        }
        val nextMissing = !Settings.canDrawOverlays(this) || !isNotifListenerGranted() || !isCameraGranted() || !isBatteryOptIgnored()
        if (nextMissing) {
            Toast.makeText(this, "✅ İzin alındı! Sıradaki adım açılıyor...", Toast.LENGTH_SHORT).show()
            mainHandler.postDelayed({ launchNextMissingWizardStep(fromUserClick = false) }, 350L)
        } else {
            permWizardStep = -1
            Toast.makeText(this, "🎉 Tüm izinler tamamlandı!", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 202 && permWizardStep == 3) {
            advancePermissionWizardOnResume()
        }
    }

    private fun requestCameraAndNotifPerms() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 202)
    }

    private fun openBatteryOptSettings() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun refreshButtonAndPerms() {
        val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        btnToggleCapsule.text = if (running) "Kapsülü Durdur" else "Kapsülü Başlat"
        tvTopStatus.text = if (running) "Aktif" else "Hazır"

        val spInfo = if (CapsuleStateBus.trackTitle.isNotEmpty()) "🎵 ${CapsuleStateBus.trackTitle}" else "Spotify bekleniyor"
        val btInfo = if (CapsuleStateBus.btDeviceName.isNotEmpty()) "🎧 ${CapsuleStateBus.btDeviceName}" else "Kulaklık bağlı değil"
        tvDashboardSummary.text = "$spInfo • $btInfo"

        val ov = Settings.canDrawOverlays(this)
        val nl = isNotifListenerGranted()
        val cam = isCameraGranted()
        val bat = isBatteryOptIgnored()

        findViewById<TextView>(R.id.tvPermStatusAll).text =
            "1. Üstte Gösterme: ${if (ov) "✅ Verildi" else "⚠️ Gerekli"}\n" +
            "2. Bildirim Erişimi (Spotify/Mesaj): ${if (nl) "✅ Verildi" else "⚠️ Önerilir"}\n" +
            "3. El Feneri / Kamera: ${if (cam) "✅ Verildi" else "İsteğe Bağlı"}\n" +
            "4. Pil Optimizasyonu: ${if (bat) "✅ Kapatıldı" else "⚠️ Önerilir"}"
    }
}
