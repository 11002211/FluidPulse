package com.pulsecapsule.oppo

import android.Manifest
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var db: BatteryLogDb
    private lateinit var statsAdapter: BatteryRowAdapter
    private lateinit var remoteAdapter: BatteryRowAdapter

    private lateinit var tabBattery: View
    private lateinit var tabDevices: View
    private lateinit var tabSensors: View
    private lateinit var tabSettings: View

    private lateinit var navBattery: Button
    private lateinit var navDevices: Button
    private lateinit var navSensors: Button
    private lateinit var navSettings: Button

    private lateinit var switchMainService: SwitchMaterial
    private lateinit var tvHealthBadge: TextView

    private val dbExecutor = Executors.newSingleThreadExecutor()
    private val exportBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { os ->
                os.write(CapsulePrefs.exportAllToJson(this).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Yedek seçilen konuma kaydedildi", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Yedek hatası: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    private val importBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val jsonStr = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (jsonStr.isNotEmpty() && CapsulePrefs.importAllFromJson(this, jsonStr)) {
                recreate()
                Toast.makeText(this, "Ayarlar yedekten geri yüklendi!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Geçersiz yedek dosyası", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Geri yükleme hatası: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private val dashboard by lazy { Dashboard(this) }
    private var activeTabIndex = 0
    private var initFailed = false
    private var showSessionsMode = false
    private val tour by lazy { IslandTour(this) }

    private var sensorManager: SensorManager? = null
    private var sensorsActive = false
    private var accArr: FloatArray? = null
    private var magArr: FloatArray? = null
    private var accStr = "--"
    private var gyroStr = "--"
    private var lightStr = "Bekleniyor..."
    private var hasLightSensor = false
    private var stepStr = "--"
    private var compassDeg = -1

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sensorUiTicker = object : Runnable {
        override fun run() {
            if (sensorsActive) {
                renderSensorsCards()
                mainHandler.postDelayed(this, 650L)
            }
        }
    }

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshHealthBadge()
    }

    private val filePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            Toast.makeText(this, "Dosya Wi-Fi üzerinden gönderiliyor...", Toast.LENGTH_SHORT).show()
            LanTransfer.sendUriFile(this, uri) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            setContentView(R.layout.activity_main)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            findViewById<View>(R.id.rootMainBg)?.let { root ->
                ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                    val bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() or
                            WindowInsetsCompat.Type.displayCutout() or
                            WindowInsetsCompat.Type.ime()
                    )
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }

            db = BatteryLogDb(this)
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
            hasLightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT) != null
            if (!hasLightSensor) lightStr = "Desteklenmiyor"

            bindViews()
            applyInAppTheme()
            setupBatteryTab()
            setupDevicesTab()
            setupSensorsTab()
            setupSettingsTab()
            setupTabs()
            if (savedInstanceState != null) switchTab(savedInstanceState.getInt("tab",0).coerceIn(0,3))

            if (!CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_FIRST_WIZARD_DONE, false)) {
                showFirstLaunchProfileWizard()
            }
        } catch (t: Throwable) {
            initFailed = true
            val trace = android.util.Log.getStackTraceString(t).take(12000)
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#0E1116"))
                setPadding(32, 48, 32, 32)
            }
            val btn = Button(this).apply {
                text = "Açılış Hatasını Kopyala"
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("PulseInitCrash", trace))
                    Toast.makeText(this@MainActivity, "Kopyalandı!", Toast.LENGTH_SHORT).show()
                }
            }
            val tv = TextView(this).apply {
                text = "Açılış Hatası:\n$trace"
                setTextColor(Color.parseColor("#EF4444"))
                textSize = 11f
                setTextIsSelectable(true)
            }
            val sv = android.widget.ScrollView(this).apply { addView(tv) }
            box.addView(btn)
            box.addView(sv)
            setContentView(box)
        }
    }

    private val landscape: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (initFailed || !::tabBattery.isInitialized) return
        refreshPositionControls()
        val theme = ThemeRegistry.getInAppTheme(this, CapsulePrefs.getThemeId(this))
        dashboard.arrange(CapsulePrefs.getMenuLayoutMode(this), theme)
        updateGlassStatus()
        refreshBatteryDashboard()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab",activeTabIndex)
        super.onSaveInstanceState(outState)
    }

    private val serviceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        if (initFailed) return@OnSharedPreferenceChangeListener
        if (key == CapsulePrefs.KEY_RUNNING) {
            syncServiceSwitchState()
            refreshHealthBadge()
        }
        if (key == CapsulePrefs.KEY_LIQUID_GLASS || key == CapsulePrefs.KEY_EXP_ANIM ||
            key == CapsulePrefs.KEY_MOTION_MODE || key == CapsulePrefs.KEY_GLOW_LEVEL) {
            dashboard.highlightProfile()
        }
    }

    override fun onResume() {
        super.onResume()
        CapsuleStateBus.isMainActivityForeground = true
        CapsuleStateBus.notifyChanged(triggerReveal = false)
        if (initFailed) return
        CapsulePrefs.prefs(this).registerOnSharedPreferenceChangeListener(serviceListener)
        updateGlassStatus()
        dashboard.highlightProfile()
        refreshHealthBadge()
        syncServiceSwitchState()
        refreshPositionControls()
        refreshBatteryDashboard()
        refreshDevicesDashboard()
        if (activeTabIndex == 2) startSensors()
    }

    override fun onPause() {
        super.onPause()
        CapsulePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(serviceListener)
        if (!initFailed) tour.close()
        CapsuleStateBus.isMainActivityForeground = false
        CapsuleStateBus.notifyChanged(triggerReveal = false)
        if (initFailed) return
        stopSensors()
    }

    override fun onDestroy() {
        dbExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        tabBattery = findViewById(R.id.tabBattery)
        tabDevices = findViewById(R.id.tabDevices)
        tabSensors = findViewById(R.id.tabSensors)
        tabSettings = findViewById(R.id.tabSettings)

        navBattery = findViewById(R.id.navBattery)
        navDevices = findViewById(R.id.navDevices)
        navSensors = findViewById(R.id.navSensors)
        navSettings = findViewById(R.id.navSettings)

        switchMainService = findViewById(R.id.switchMainService)
        tvHealthBadge = findViewById(R.id.tvHealthBadge)
        findViewById<Button>(R.id.btnOpenGuide).setOnClickListener { showUserGuideDialog() }

        tvHealthBadge.setOnClickListener {
            showAccessPanel()
        }

    }

    private fun syncServiceSwitchState() {
        val running = CapsuleService.running
        switchMainService.setOnCheckedChangeListener(null)
        switchMainService.isChecked = running
        switchMainService.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    switchMainService.isChecked = false
                    showAccessPanel()
                    return@setOnCheckedChangeListener
                }
                val svc = Intent(this, CapsuleService::class.java).apply { action = CapsuleService.ACTION_START }
                runCatching { startForegroundService(svc) }.onFailure {
                    syncServiceSwitchState()
                    Toast.makeText(this,"Ada başlatılamadı. İzinleri kontrol et.",Toast.LENGTH_LONG).show()
                }
            } else {
                stopService(Intent(this,CapsuleService::class.java))
            }
        }
    }

    private fun setupTabs() {
        navBattery.setOnClickListener { switchTab(0) }
        navDevices.setOnClickListener { switchTab(1) }
        navSensors.setOnClickListener { switchTab(2) }
        navSettings.setOnClickListener { switchTab(3) }
        switchTab(0)
    }

    private fun switchTab(idx: Int) {
        activeTabIndex = idx
        val views = listOf(tabBattery, tabDevices, tabSensors, tabSettings)

        views.forEachIndexed { i, v ->
            v.animate().cancel()
            v.alpha = 1f
            v.translationY = 0f
            if (i == idx) {
                v.visibility = View.VISIBLE
                if (CapsulePrefs.isExperimentalAnim(this) && !CapsuleMotionEngine.isReducedMotion(this) && CapsulePrefs.getMotionMode(this) != 2) {
                    v.alpha = .42f
                    v.translationY = 14f
                    v.animate().alpha(1f).translationY(0f).setDuration(220L).start()
                }
            } else {
                v.visibility = View.GONE
            }
        }
        dashboard.select(idx)
        if (idx == 2) startSensors() else stopSensors()
        if (idx == 0) refreshBatteryDashboard()
        if (idx == 1) refreshDevicesDashboard()
    }

    private fun themeAccentColor(): Int = ThemeRegistry.getInAppTheme(this, CapsulePrefs.getThemeId(this)).accentColor

    private fun applyInAppTheme() {
        val root = findViewById<View>(R.id.rootMainBg)
        val header = findViewById<View>(R.id.topHeaderBar)
        val spec = ThemeRegistry.getInAppTheme(this, CapsulePrefs.getThemeId(this))
        val menuMode = CapsulePrefs.getMenuLayoutMode(this)
        val density = resources.displayMetrics.density

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = spec.isLight
            isAppearanceLightNavigationBars = spec.isLight
        }

        root.setBackgroundColor(spec.bgColor)
        header.setBackgroundColor(spec.barColor)
        findViewById<View?>(R.id.tabletNavRail)?.setBackgroundColor(spec.barColor)
        findViewById<TextView?>(R.id.tvBatteryHeroPct)?.setTextColor(spec.accentColor)

        tintCardsRecursive(root, spec, menuMode, density)
        applyMenuLayoutMode(menuMode, spec, density)

        dashboard.arrange(menuMode, spec)
        dashboard.select(activeTabIndex)
        if (::statsAdapter.isInitialized) { statsAdapter.notifyDataSetChanged(); refreshBatteryDashboard() }
        if (::remoteAdapter.isInitialized) remoteAdapter.notifyDataSetChanged()
    }

    private fun stylePickerButton(btnId: Int, accentColor: Int, spec: InAppThemeSpec, density: Float) {
        val btn = findViewById<Button?>(btnId) ?: return
        btn.backgroundTintList = android.content.res.ColorStateList.valueOf(spec.surfaceElevated)
        if (btn is com.google.android.material.button.MaterialButton) {
            btn.strokeWidth = density.toInt().coerceAtLeast(1)
            btn.strokeColor = android.content.res.ColorStateList.valueOf(accentColor)
            btn.minHeight = (66*density).toInt()
        } else btn.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(spec.surfaceElevated)
            cornerRadius = 12f * density
            setStroke((1.3f * density).toInt().coerceAtLeast(1), Color.argb(175, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
        }
        btn.setTextColor(spec.textPrimary)
    }

    private fun applyMenuLayoutMode(menuMode: Int, spec: InAppThemeSpec, density: Float) {
        findViewById<View?>(R.id.bottomNavBar)?.let { navBar ->
            val lp = navBar.layoutParams as? ViewGroup.MarginLayoutParams
            if (menuMode == 3) {
                val pillBg = android.graphics.drawable.GradientDrawable().apply {
                    val alphaBar = Color.argb(232, Color.red(spec.barColor), Color.green(spec.barColor), Color.blue(spec.barColor))
                    setColor(alphaBar)
                    cornerRadius = 28f * density
                    setStroke((1.5f * density).toInt().coerceAtLeast(1), spec.accentColor)
                }
                navBar.background = pillBg
                lp?.setMargins((16 * density).toInt(), 0, (16 * density).toInt(), (12 * density).toInt())
            } else {
                navBar.setBackgroundColor(spec.barColor)
                lp?.setMargins(0, 0, 0, 0)
            }
            if (lp != null) navBar.layoutParams = lp
        }

        findViewById<View?>(R.id.tabletNavRail)?.let { rail ->
            val lp = rail.layoutParams as? ViewGroup.MarginLayoutParams
            if (menuMode == 3) {
                rail.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.argb(232, Color.red(spec.barColor), Color.green(spec.barColor), Color.blue(spec.barColor)))
                    cornerRadius = 24f * density
                    setStroke((1.5f * density).toInt().coerceAtLeast(1), spec.accentColor)
                }
                lp?.setMargins((10 * density).toInt(), (10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt())
            } else {
                rail.setBackgroundColor(spec.barColor)
                lp?.setMargins(0, 0, 0, 0)
            }
            if (lp != null) rail.layoutParams = lp
        }

        val hideAdvanced = (menuMode == 4)
        val vis = if (hideAdvanced) View.GONE else View.VISIBLE
        findViewById<View?>(R.id.batteryChartView)?.visibility = vis
        findViewById<View?>(R.id.rvBatteryRows)?.visibility = vis
        findViewById<View?>(R.id.tvHabitInsight)?.visibility = vis
        findViewById<View?>(R.id.tvHealthScoreLine)?.visibility = vis
        listOf(
            R.id.tvPosX, R.id.seekPosX,
            R.id.tvPosY, R.id.seekPosY,
            R.id.tvCapW, R.id.seekCapW,
            R.id.tvOpacity, R.id.seekOpacity,
            R.id.tvCorner, R.id.seekCorner
        ).forEach { id -> findViewById<View?>(id)?.visibility = vis }

        // Tema ve dizayn seçim butonlarını renkli çerçeveli rozet olarak biçimlendir
        val miniSpec = ThemeRegistry.getIslandTheme(CapsulePrefs.getMiniIslandTheme(this))
        val expSpec = ThemeRegistry.getIslandTheme(CapsulePrefs.getExpIslandTheme(this))
        val miniAccent = miniSpec.borderColors.firstOrNull() ?: spec.accentColor
        val expAccent = expSpec.borderColors.firstOrNull() ?: spec.accentColor
        stylePickerButton(R.id.btnThemeCycle, spec.accentColor, spec, density)
        stylePickerButton(R.id.btnMenuLayoutMode, spec.accentColor, spec, density)
        stylePickerButton(R.id.btnMiniIslandTheme, miniAccent, spec, density)
        stylePickerButton(R.id.btnExpIslandTheme, expAccent, spec, density)
    }

    private fun tintCardsRecursive(v: View, spec: InAppThemeSpec, menuMode: Int, density: Float) {
        val cardRadius = when (menuMode) {
            1 -> 22f * density
            2 -> 10f * density
            3 -> 20f * density
            else -> 22f * density
        }
        val cardStroke = when (menuMode) {
            1 -> Color.argb(140, Color.red(spec.accentColor), Color.green(spec.accentColor), Color.blue(spec.accentColor))
            3 -> Color.argb(165, Color.red(spec.accentColor), Color.green(spec.accentColor), Color.blue(spec.accentColor))
            else -> spec.strokeColor
        }
        val strokeWidthPx = when (menuMode) {
            1, 3 -> (1.5f * density).toInt().coerceAtLeast(1)
            else -> (1.0f * density).toInt().coerceAtLeast(1)
        }

        if (v is com.google.android.material.card.MaterialCardView) {
            v.setCardBackgroundColor(spec.cardColor)
            v.strokeColor = cardStroke
            v.strokeWidth = strokeWidthPx
            v.radius = cardRadius
            val innerPad = when (menuMode) {
                1 -> (14 * density).toInt()
                2 -> (8 * density).toInt()
                else -> (14 * density).toInt()
            }
            if (v.childCount == 1 && v.getChildAt(0) is LinearLayout) {
                val child = v.getChildAt(0)
                if (child.paddingLeft > 0) child.setPadding(innerPad, innerPad, innerPad, innerPad)
            }
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null && v.id != R.id.topHeaderBar) {
                val mb = when (menuMode) {
                    1 -> (12 * density).toInt()
                    2 -> (6 * density).toInt()
                    else -> (12 * density).toInt()
                }
                if (lp.bottomMargin > 0) {
                    lp.bottomMargin = mb
                    v.layoutParams = lp
                }
            }
        } else if (v.id == R.id.grpAppearance || v.id == R.id.grpNotif || v.id == R.id.grpAdvanced) {
            v.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(spec.cardColor)
                cornerRadius = cardRadius
                setStroke(strokeWidthPx, cardStroke)
            }
            val pad = when (menuMode) {
                1 -> (14 * density).toInt()
                2 -> (8 * density).toInt()
                else -> (12 * density).toInt()
            }
            v.setPadding(pad, pad, pad, pad)
        } else if (v is EditText) {
            v.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(spec.surfaceElevated)
                cornerRadius = 12f * density
                setStroke((1 * density).toInt().coerceAtLeast(1), spec.strokeColor)
            }
            v.setTextColor(spec.textPrimary)
            v.setHintTextColor(spec.textSecondary)
        } else if (v is SwitchMaterial) {
            v.setTextColor(spec.textPrimary)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            v.thumbTintList = android.content.res.ColorStateList(states, intArrayOf(spec.accentColor, spec.textSecondary))
            val trackOn = Color.argb(120, Color.red(spec.accentColor), Color.green(spec.accentColor), Color.blue(spec.accentColor))
            v.trackTintList = android.content.res.ColorStateList(states, intArrayOf(trackOn, spec.strokeColor))
        } else if (v is SeekBar) {
            v.progressTintList = android.content.res.ColorStateList.valueOf(spec.accentColor)
            v.thumbTintList = android.content.res.ColorStateList.valueOf(spec.accentColor)
            v.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(spec.strokeColor)
        } else if (v is Button) {
            val id = v.id
            dashboard.button(v,menuMode,spec)
            val isNav = (id == R.id.navBattery || id == R.id.navDevices || id == R.id.navSensors || id == R.id.navSettings)
            val isPicker = (id == R.id.btnThemeCycle || id == R.id.btnMenuLayoutMode || id == R.id.btnMiniIslandTheme || id == R.id.btnExpIslandTheme)
            if (!isNav && !isPicker) {
                val isSectionHeader = (id == R.id.hdrAppearance || id == R.id.hdrNotif || id == R.id.hdrAdvanced)
                val isPrimary = (id == R.id.btnLanSyncNow || id == R.id.btnStartTour || id == R.id.btnPermWizard)
                val isDanger = (id == R.id.btnClearLogs)
                when {
                    isSectionHeader -> {
                        v.backgroundTintList = android.content.res.ColorStateList.valueOf(spec.surfaceElevated)
                        v.setTextColor(spec.accentColor)
                    }
                    isPrimary -> {
                        v.backgroundTintList = android.content.res.ColorStateList.valueOf(spec.accentColor)
                        val lum = (Color.red(spec.accentColor) * 0.299 + Color.green(spec.accentColor) * 0.587 + Color.blue(spec.accentColor) * 0.114)
                        v.setTextColor(if (lum > 155) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt())
                    }
                    isDanger -> {
                        // Kırmızı uyarı butonlarını koru
                    }
                    else -> {
                        v.backgroundTintList = android.content.res.ColorStateList.valueOf(spec.surfaceElevated)
                        v.setTextColor(spec.textPrimary)
                    }
                }
            }
        } else if (v is TextView) {
            val id = v.id
            if (id != R.id.tvHealthBadge && id != R.id.tvBatteryHeroPct) {
                var role = v.getTag(R.id.tag_text_role) as? String
                if (role == null) {
                    val cur = v.currentTextColor
                    role = when (cur) {
                        0xFF94A3B8.toInt(), 0xFFCBD5E1.toInt(), 0xFF475569.toInt(), 0xFF64748B.toInt() -> "secondary"
                        0xFF60A5FA.toInt(), 0xFF93C5FD.toInt(), 0xFF38BDF8.toInt() -> "accent"
                        else -> "primary"
                    }
                    v.setTag(R.id.tag_text_role, role)
                }
                when (role) {
                    "secondary" -> v.setTextColor(spec.textSecondary)
                    "accent" -> v.setTextColor(spec.accentColor)
                    else -> v.setTextColor(spec.textPrimary)
                }
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) tintCardsRecursive(v.getChildAt(i), spec, menuMode, density)
        }
    }

    private fun setupBatteryTab() {
        val rv = findViewById<RecyclerView>(R.id.rvBatteryRows)
        rv.layoutManager = LinearLayoutManager(this)
        statsAdapter = BatteryRowAdapter()
        rv.adapter = statsAdapter

        findViewById<Button>(R.id.btnOpenStandBy).setOnClickListener {
            startActivity(Intent(this, StandByActivity::class.java))
        }
        findViewById<Button>(R.id.btnModeEvents).setOnClickListener {
            showSessionsMode = false
            refreshBatteryDashboard()
        }
        findViewById<Button>(R.id.btnModeSessions).setOnClickListener {
            showSessionsMode = true
            refreshBatteryDashboard()
        }
        findViewById<Button>(R.id.btnClearLogs).setOnClickListener {
            val options = arrayOf(
                "Yerel pil geçmişini temizle",
                "Eşleşen cihazın pil geçmişini temizle",
                "Bildirim / olay geçmişini temizle",
                "Hepsini temizle"
            )
            AlertDialog.Builder(this)
                .setTitle("Geçmiş Temizleme")
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> {
                            db.clearLocal()
                            refreshBatteryDashboard()
                            Toast.makeText(this, "Yerel pil geçmişi temizlendi", Toast.LENGTH_SHORT).show()
                        }
                        1 -> {
                            db.clearRemote()
                            refreshBatteryDashboard()
                            Toast.makeText(this, "Eşleşen cihazın pil geçmişi temizlendi", Toast.LENGTH_SHORT).show()
                        }
                        2 -> {
                            CapsulePrefs.clearTimeline(this)
                            Toast.makeText(this, "Bildirim ve olay geçmişi temizlendi", Toast.LENGTH_SHORT).show()
                        }
                        3 -> {
                            AlertDialog.Builder(this)
                                .setTitle("Tüm Geçmişi Sil")
                                .setMessage("Yerel pil kayıtları, eşleşen cihaz geçmişi ve olay/bildirim geçmişi kalıcı olarak silinecek. Onaylıyor musunuz?")
                                .setPositiveButton("Evet, Hepsini Sil") { _, _ ->
                                    db.clearAll()
                                    CapsulePrefs.clearTimeline(this)
                                    refreshBatteryDashboard()
                                    Toast.makeText(this, "Tüm pil, uzak cihaz ve olay geçmişi temizlendi", Toast.LENGTH_SHORT).show()
                                }
                                .setNegativeButton("Vazgeç", null)
                                .show()
                        }
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }
    }

    private fun refreshBatteryDashboard() {
        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val valid = scale > 0 && level in 0..scale
        val pct = if (valid) (level * 100) / scale else 0
        val status = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val chg = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val voltMv = bat?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val curMa = SafeSystemBridge.readBatteryCurrentMa(this)
        val watt = (voltMv / 1000.0) * (abs(curMa) / 1000.0)

        findViewById<TextView>(R.id.tvBatteryHeroPct).text = if (valid) "%$pct" else "—"
        val power = if (watt > 0) String.format(Locale.US,"%.1f W",watt) else "—"
        findViewById<TextView>(R.id.tvBatteryFlow).text = if (!valid) "Ölçüm bekleniyor" else if (chg) "Şarjda\n$power" else "Tüketim\n$power"
        val heat = if (bat?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true) String.format(Locale.US,"%.1f °C",tempTenths/10.0) else "— °C"
        val voltage = if (voltMv > 0) String.format(Locale.US,"%.2f V",voltMv/1000.0) else "— V"
        val current = if (curMa != 0) "${abs(curMa)} mA" else "— mA"
        findViewById<TextView>(R.id.tvBatteryMetricsLine).text = "$heat     /     $voltage     /     $current"

        val sessionsMode = showSessionsMode
        if (!sessionsMode) {
            findViewById<TextView>(R.id.tvCol1).text = "Saat"
            findViewById<TextView>(R.id.tvCol2).text = "Durum"
            findViewById<TextView>(R.id.tvCol3).text = "Seviye"
            findViewById<TextView>(R.id.tvCol4).text = "Isı"
            findViewById<TextView>(R.id.tvCol5).text = "Güç"
        } else {
            findViewById<TextView>(R.id.tvCol1).text = "Başlangıç"
            findViewById<TextView>(R.id.tvCol2).text = "Kaynak"
            findViewById<TextView>(R.id.tvCol3).text = "Artış"
            findViewById<TextView>(R.id.tvCol4).text = "Maks"
            findViewById<TextView>(R.id.tvCol5).text = "Ort. Güç"
        }

        dbExecutor.execute {
            val report = db.buildHealthReport(pct, chg, tempTenths, watt)
            val localEv = db.getRecentEvents(40)
            val remoteEv = db.getRemoteEvents(40)
            val rows = if (!sessionsMode) {
                BatteryRowAdapter.fromEvents(db.getRecentEvents(60))
            } else {
                BatteryRowAdapter.fromSessions(db.getRecentSessions(60))
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                findViewById<TextView>(R.id.tvHealthScoreLine).text =
                    if (!valid) "" else if (report.efficiencyScore > 0) "Termal/Güç İndeksi (Tahmini): ${report.efficiencyScore}/100 (${report.efficiencyLabel}) • ${report.estTimeText}" else "${report.efficiencyLabel} • ${report.estTimeText}"
                findViewById<TextView>(R.id.tvHabitInsight).text = report.habitInsight
                findViewById<BatteryChartView>(R.id.batteryChartView).setEventSeries(localEv, remoteEv, chg)
                val visible = rows.isNotEmpty() && CapsulePrefs.getMenuLayoutMode(this) != 4
                findViewById<View>(R.id.rvBatteryRows).visibility = if (visible) View.VISIBLE else View.GONE
                findViewById<View>(R.id.historyColumns).visibility = if (visible) View.VISIBLE else View.GONE
                statsAdapter.submitList(rows)
            }
        }

        val tl = CapsulePrefs.getTimeline(this)
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        findViewById<TextView>(R.id.tvTimelineFeed).text = if (tl.isEmpty()) {
            "Henüz olay kaydı yok."
        } else {
            tl.joinToString("\n") { (ts, tag, det) -> "${sdf.format(Date(ts))}  [$tag]  $det" }
        }
    }

    private fun setupDevicesTab() {
        val rv = findViewById<RecyclerView>(R.id.rvRemoteEvents)
        rv.layoutManager = LinearLayoutManager(this)
        remoteAdapter = BatteryRowAdapter()
        rv.adapter = remoteAdapter

        findViewById<Button>(R.id.btnLanSyncNow).setOnClickListener {
            findViewById<TextView>(R.id.tvLanSyncStatus).text = "Aynı Wi-Fi'daki cihaz aranıyor..."
            LocalLanSync.discoverAndSync(this, db) { ok, msg ->
                runOnUiThread {
                    findViewById<TextView>(R.id.tvLanSyncStatus).text = msg
                    if (ok) refreshDevicesDashboard()
                }
            }
        }

        findViewById<Button>(R.id.btnSendClipboard).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val txt = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
            if (txt.isEmpty()) {
                Toast.makeText(this, "Panoda kopyalanmış metin yok.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            LanTransfer.sendClipboard(this, txt) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }

        findViewById<Button>(R.id.btnRingPeer).setOnClickListener {
            LanTransfer.sendRing(this) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }

        findViewById<Button>(R.id.btnRemotePrev).setOnClickListener {
            LanTransfer.sendRemoteMedia(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }
        findViewById<Button>(R.id.btnRemotePlayPause).setOnClickListener {
            LanTransfer.sendRemoteMedia(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }
        findViewById<Button>(R.id.btnRemoteNext).setOnClickListener {
            LanTransfer.sendRemoteMedia(this, KeyEvent.KEYCODE_MEDIA_NEXT) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }
        val etPeerIp = findViewById<EditText>(R.id.etManualPeerIp)
        etPeerIp.setText(CapsulePrefs.getManualPeerIp(this))
        findViewById<Button>(R.id.btnSavePeerIp).setOnClickListener {
            val ip = etPeerIp.text.toString().trim()
            CapsulePrefs.setManualPeerIp(this, ip)
            LocalLanSync.lastPeerIp = ip.ifEmpty { null }
            Toast.makeText(this, if (ip.isEmpty()) "Otomatik keşif aktif" else "Sabit IP kaydedildi: $ip", Toast.LENGTH_SHORT).show()
        }

        val etPairKey = findViewById<EditText>(R.id.etLanPairKey)
        etPairKey.setText(CapsulePrefs.getLanPairKey(this))
        findViewById<Button>(R.id.btnSaveLanPairKey).setOnClickListener {
            val key = etPairKey.text.toString().trim()
            if (key.length < 16) {
                Toast.makeText(this, "En az 16 karakterlik bir anahtar girin.", Toast.LENGTH_SHORT).show()
            } else {
                CapsulePrefs.setLanPairKey(this, key)
                Toast.makeText(this, "Eşleştirme anahtarı kaydedildi", Toast.LENGTH_SHORT).show()
            }
        }

        val swRemote = findViewById<SwitchMaterial>(R.id.swLanAllowRemote)
        swRemote.isChecked = CapsulePrefs.isLanAllowRemote(this)
        swRemote.setOnCheckedChangeListener { _, isChecked -> CapsulePrefs.setLanAllowRemote(this, isChecked) }

        val swFiles = findViewById<SwitchMaterial>(R.id.swLanAllowFiles)
        swFiles.isChecked = CapsulePrefs.isLanAllowFiles(this)
        swFiles.setOnCheckedChangeListener { _, isChecked -> CapsulePrefs.setLanAllowFiles(this, isChecked) }

        findViewById<Button>(R.id.btnSendFileLocalSend).setOnClickListener {
            filePickerLauncher.launch("*/*")
        }
    }

    private fun refreshDevicesDashboard() {
        val myIp = SafeSystemBridge.getLocalIpv4()
        val lanStatus = when {
            !CapsulePrefs.isLanSyncEnabled(this) -> "LAN Kapalı"
            LocalLanSync.lastServerError != null -> "LAN Hatası: ${LocalLanSync.lastServerError}"
            LocalLanSync.isServerBound -> "LAN Aktif"
            else -> "LAN Beklemede"
        }
        findViewById<TextView>(R.id.tvLocalDeviceName).text = listOf(LocalLanSync.deviceDisplayName(), myIp, lanStatus).filter { it.isNotBlank() }.joinToString(" • ")
        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val curMa = SafeSystemBridge.readBatteryCurrentMa(this)
        val readings = buildList {
            if (scale > 0 && lvl in 0..scale) add("Pil %${lvl * 100 / scale}")
            if (bat?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true) {
                add(String.format(Locale.getDefault(), "%.1f °C", bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0))
            }
            if (curMa != 0) add("${abs(curMa)} mA")
        }
        findViewById<TextView>(R.id.tvLocalDeviceSummary).text =
            readings.joinToString(" • ").ifEmpty { "Pil ölçümü bekleniyor" }

        dbExecutor.execute {
            val rem = db.getRemoteSummary()
            val remRows = if (rem != null) BatteryRowAdapter.fromEvents(db.getRemoteEvents(60)) else emptyList()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                findViewById<View>(R.id.rvRemoteEvents).visibility = if (remRows.isEmpty()) View.GONE else View.VISIBLE
                if (rem == null) {
                    findViewById<TextView>(R.id.tvRemoteDeviceName).text = "Diğer cihaz"
                    findViewById<TextView>(R.id.tvRemoteDeviceSummary).text = "Henüz eşleşme yok"
                    remoteAdapter.submitList(emptyList())
                } else {
                    findViewById<TextView>(R.id.tvRemoteDeviceName).text = rem.deviceName
                    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                    findViewById<TextView>(R.id.tvRemoteDeviceSummary).text =
                        "Pil: %${rem.level}${if (rem.isCharging) " ⚡" else ""} • ${String.format(Locale.US, "%.1f°C", rem.tempTenths / 10.0)} • Son: ${sdf.format(Date(rem.lastSyncTs))}"
                    remoteAdapter.submitList(remRows)
                }
            }
        }
    }

    private fun setupSensorsTab() {
        findViewById<Button>(R.id.btnPingPeer).setOnClickListener {
            findViewById<TextView>(R.id.tvPingResult).text = "Ölçülüyor..."
            LanTransfer.pingPeer(this) { _, msg ->
                runOnUiThread { findViewById<TextView>(R.id.tvPingResult).text = msg }
            }
        }
    }

    private fun startSensors() {
        if (sensorsActive) return
        sensorsActive = true
        val sm = sensorManager ?: return
        accStr = if (sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) "Desteklenmiyor" else "—"
        gyroStr = if (sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) == null) "Desteklenmiyor" else "—"
        listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_STEP_COUNTER
        ).forEach { type ->
            if (type == Sensor.TYPE_STEP_COUNTER && sm.getDefaultSensor(type) == null) {
                stepStr = "Desteklenmiyor"
                return@forEach
            }
            if (type == Sensor.TYPE_STEP_COUNTER && Build.VERSION.SDK_INT >= 29 &&
                ContextCompat.checkSelfPermission(this,Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
                stepStr = "İzinler bölümünden açılabilir"
                return@forEach
            }
            sm.getDefaultSensor(type)?.let {
                val rate = if (type == Sensor.TYPE_LIGHT) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_NORMAL
                sm.registerListener(this, it, rate)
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
            Sensor.TYPE_ACCELEROMETER -> {
                accArr = event.values.clone()
                accStr = String.format(Locale.US, "%.2f / %.2f / %.2f", event.values[0], event.values[1], event.values[2])
                updateCompass()
            }
            Sensor.TYPE_GYROSCOPE -> gyroStr = String.format(Locale.US, "%.2f / %.2f / %.2f", event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_LIGHT -> lightStr = String.format(Locale.US, "%.1f lux", event.values[0])
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magArr = event.values.clone()
                updateCompass()
            }
            Sensor.TYPE_STEP_COUNTER -> stepStr = "${event.values[0].toInt()} adım"
        }
    }

    private fun updateCompass() {
        val a = accArr ?: return
        val m = magArr ?: return
        val r = FloatArray(9)
        val i = FloatArray(9)
        if (SensorManager.getRotationMatrix(r, i, a, m)) {
            val ori = FloatArray(3)
            SensorManager.getOrientation(r, ori)
            var deg = Math.toDegrees(ori[0].toDouble()).toInt()
            if (deg < 0) deg += 360
            compassDeg = deg
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun renderSensorsCards() {
        try {
            val hw = SafeSystemBridge.readDisplayHardwareInfo(this)
            findViewById<TextView>(R.id.tvDisplaySpecs).text =
                "Yenileme: ${hw.refreshHz.toInt()} Hz • Çözünürlük: ${hw.widthPx}×${hw.heightPx} px (${hw.dpi} dpi) • Parlaklık: %${hw.brightnessPct} • ${hw.cpuCores} Çekirdek • ${hw.osVersion}"
            findViewById<TextView>(R.id.tvNetDiagInfo).text =
                if (hw.wifiSpeedMbps > 0 && hw.wifiRssiDbm in -126..-1)
                    "Wi-Fi · ${hw.wifiSpeedMbps} Mbps • ${hw.wifiRssiDbm} dBm • ${hw.localIp}"
                else if (hw.localIp == "Bağlı değil") "Wi-Fi bağlantısı yok"
                else "Wi-Fi ölçümü alınamadı • ${hw.localIp}"

            val dirName = if (compassDeg < 0) "--" else when {
                compassDeg < 23 || compassDeg >= 338 -> "Kuzey (K)"
                compassDeg < 68 -> "Kuzeydoğu (KD)"
                compassDeg < 113 -> "Doğu (D)"
                compassDeg < 158 -> "Güneydoğu (GD)"
                compassDeg < 203 -> "Güney (G)"
                compassDeg < 248 -> "Güneybatı (GB)"
                compassDeg < 293 -> "Batı (B)"
                else -> "Kuzeybatı (KB)"
            }
            findViewById<TextView>(R.id.tvCompassHeading).text = when {
                sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) == null ||
                    sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null -> "Pusula desteklenmiyor"
                compassDeg >= 0 -> "Pusula · $compassDeg° • $dirName"
                else -> "Pusula · Kalibrasyon bekleniyor"
            }

            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val totalRam = mi.totalMem / (1024 * 1024)
            val availRam = mi.availMem / (1024 * 1024)
            val ramUsedPct = (((totalRam - availRam) * 100L) / totalRam.coerceAtLeast(1L)).toInt().coerceIn(0, 100)

            val sf = StatFs(Environment.getDataDirectory().path)
            val totalSto = sf.totalBytes / (1024 * 1024 * 1024)
            val availSto = sf.availableBytes / (1024 * 1024 * 1024)
            val stoUsedPct = (((totalSto - availSto) * 100L) / totalSto.coerceAtLeast(1L)).toInt().coerceIn(0, 100)

            findViewById<ProgressBar>(R.id.progSensorRam).progress = ramUsedPct
            findViewById<ProgressBar>(R.id.progSensorStorage).progress = stoUsedPct

            val ram = if (totalRam > 0) "%$ramUsedPct dolu ($availRam MB boş)" else "—"
            val storage = if (totalSto > 0) "%$stoUsedPct dolu ($availSto GB boş)" else "—"
            findViewById<TextView>(R.id.tvSensorsBody).text =
                "Işık Sensörü: $lightStr\nİvmeölçer: $accStr\nJiroskop: $gyroStr\nAdım Sayar: $stepStr\nRAM: $ram • Depolama: $storage"
        } catch (_: Exception) {}
    }

    private fun setupSettingsTab() {
        // Katlanır gruplar
        wireAccordion(R.id.hdrAppearance, R.id.grpAppearance, "1. Görünüm & Tema")
        wireAccordion(R.id.hdrNotif, R.id.grpNotif, "2. Bildirim & Medya")
        wireAccordion(R.id.hdrAdvanced, R.id.grpAdvanced, "3. Gelişmiş & Yedek")

        // Özellik Ara
        val etSearch = findViewById<EditText>(R.id.etSearchSettings)
        val grp1 = findViewById<LinearLayout>(R.id.grpAppearance)
        val grp2 = findViewById<LinearLayout>(R.id.grpNotif)
        val grp3 = findViewById<LinearLayout>(R.id.grpAdvanced)
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val locale = Locale.forLanguageTag("tr")
                val query = s?.toString()?.trim()?.lowercase(locale).orEmpty()
                val compact = CapsulePrefs.getMenuLayoutMode(this@MainActivity) == 4
                val hidden = setOf(R.id.tvPosX,R.id.seekPosX,R.id.tvPosY,R.id.seekPosY,R.id.tvCapW,R.id.seekCapW,
                    R.id.tvOpacity,R.id.seekOpacity,R.id.tvCorner,R.id.seekCorner)
                val headers = intArrayOf(R.id.hdrAppearance,R.id.hdrNotif,R.id.hdrAdvanced)
                var results = 0
                listOf(grp1,grp2,grp3).forEachIndexed { index,g ->
                    val header = findViewById<Button>(headers[index])
                    var visible = 0
                    for (i in 0 until g.childCount) {
                        val ch = g.getChildAt(i)
                        val source = if (ch is SeekBar && i>0) g.getChildAt(i-1) else ch
                        val matches = if (query.isEmpty()) !compact || ch.id !in hidden
                            else collectSearchText(source).lowercase(locale).contains(query)
                        ch.visibility = if (matches) View.VISIBLE else View.GONE
                        if (matches) visible++
                    }
                    header.visibility = if (visible>0) View.VISIBLE else View.GONE
                    val open = visible>0 && (query.isNotEmpty() || index==0)
                    g.visibility = if (open) View.VISIBLE else View.GONE
                    header.text = (if (open) "▾ " else "▸ ")+header.text.drop(2)
                    results += visible
                }
                etSearch.error = if (results==0) "Eşleşen ayar yok" else null
            }
        })

        fun slider(seek: Int, label: Int, offset: Int, initial: Int, name: String, save: (Int)->Unit) {
            val bar = findViewById<SeekBar>(seek)
            val text = findViewById<TextView>(label)
            bar.progress = initial-offset
            text.text = "$name  ·  $initial"
            bar.setOnSeekBarChangeListener(simpleSeek { p ->
                save(p+offset)
                text.text = "$name  ·  ${p+offset}"
            })
        }
        slider(R.id.seekFrost,R.id.tvFrost,0,CapsulePrefs.frost(this),"Buzlanma (%)") { CapsulePrefs.setFrost(this,it) }
        slider(R.id.seekTypeScale,R.id.tvTypeScale,85,CapsulePrefs.getCapTextScale(this),"Metin boyutu (%)") { CapsulePrefs.setCapTextScale(this,it) }
        slider(R.id.seekDwell,R.id.tvDwell,3,CapsulePrefs.getAutoHideSec(this),"Görünme süresi (sn)") { CapsulePrefs.setAutoHideSec(this,it) }

        slider(R.id.seekBTLevel,R.id.tvBTLevel,0,CapsulePrefs.getBtVolPct(this),"Bluetooth ses düzeyi (%)") { CapsulePrefs.setBtVolPct(this,it) }
        slider(R.id.seekCharge,R.id.tvCharge,50,CapsulePrefs.getChargeTargetPct(this),"Şarj hedefi (%)") { CapsulePrefs.setChargeTargetPct(this,it) }

        // 3 Hazır Mod Profili
        findViewById<Button>(R.id.btnProfileMinimal).setOnClickListener {
            CapsulePrefs.setLiquidGlass(this, false)
            CapsulePrefs.setExperimentalAnim(this, false)
            CapsulePrefs.setMotionMode(this, MotionMode.MINIMAL.id)
            CapsulePrefs.setFocusMode(this, true)
            CapsulePrefs.setGlowLevel(this, 1)
            CapsulePrefs.setCapOpacity(this, 75)
            refreshSettingsWidgets()
            Toast.makeText(this, "Minimal profil uygulandı", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnProfileTabletShow).setOnClickListener {
            CapsulePrefs.setLiquidGlass(this, true)
            CapsulePrefs.setExperimentalAnim(this, true)
            CapsulePrefs.setMotionMode(this, MotionMode.FLUID.id)
            CapsulePrefs.setFocusMode(this, false)
            CapsulePrefs.setHapticEnabled(this, true)
            CapsulePrefs.setCapOpacity(this, 40)
            CapsulePrefs.setGlowLevel(this, 2)
            CapsulePrefs.setNetSpeed(this, true)
            refreshSettingsWidgets()
            Toast.makeText(this, "Akıcı görünüm profili etkinleştirildi", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnProfileEco).setOnClickListener {
            CapsulePrefs.setLiquidGlass(this, false)
            CapsulePrefs.setExperimentalAnim(this, false)
            CapsulePrefs.setMotionMode(this, MotionMode.MINIMAL.id)
            CapsulePrefs.setHapticEnabled(this, false)
            CapsulePrefs.setNetSpeed(this, false)
            CapsulePrefs.setIdleMode(this, 0)
            CapsulePrefs.setGlowLevel(this, 0)
            CapsulePrefs.setEqStyle(this, 0)
            CapsulePrefs.setLanSyncEnabled(this, false)
            LocalLanSync.stopServer()
            refreshSettingsWidgets()
            Toast.makeText(this, "Görsel ve ağ tasarrufu uygulandı", Toast.LENGTH_SHORT).show()
        }

        // Önizleme ve İzin Kontrolü
        findViewById<Button>(R.id.btnStartTour).setOnClickListener { tour.advance() }
        findViewById<Button>(R.id.btnPermWizard).setOnClickListener {
            showAccessPanel()
        }

        // Switchler
        wireSwitch(R.id.swLiquidGlass, { CapsulePrefs.isLiquidGlass(this) }, { CapsulePrefs.setLiquidGlass(this, it); updateGlassStatus() })
        wireSwitch(R.id.swExpAnim, { CapsulePrefs.isExperimentalAnim(this) }, { CapsulePrefs.setExperimentalAnim(this, it) })
        findViewById<Button>(R.id.btnMotionMode)?.setOnClickListener {
            val next = (CapsulePrefs.getMotionMode(this) + 1) % MotionMode.values().size
            CapsulePrefs.setMotionMode(this, next)
            val label = CapsuleMotionEngine.modeLabel(next)
            (it as Button).text = "Hareket Modu: $label"
            Toast.makeText(this, "Hareket modu: $label", Toast.LENGTH_SHORT).show()
        }
        wireSwitch(R.id.swHaptic, { CapsulePrefs.isHapticEnabled(this) }, { CapsulePrefs.setHapticEnabled(this, it) })
        wireSwitch(R.id.swNightAmoled, { CapsulePrefs.isNightAmoled(this) }, { CapsulePrefs.setNightAmoled(this, it) })
        wireSwitch(R.id.swCinemaHide, { CapsulePrefs.isCinemaHide(this) }, { CapsulePrefs.setCinemaHide(this, it) })
        wireSwitch(R.id.swPassThrough, { CapsulePrefs.isStatusPassThrough(this) }, { CapsulePrefs.setStatusPassThrough(this, it) })
        wireSwitch(R.id.swPreviewTouch, { CapsulePrefs.isPreviewTouch(this) }, { CapsulePrefs.setPreviewTouch(this, it) })
        wireSwitch(R.id.swDragMode, { CapsulePrefs.isDragMode(this) }, {
            CapsulePrefs.setDragMode(this, it)
            if (it) Toast.makeText(this, "Şimdi üstteki adayı tutup sürükleyebilirsiniz", Toast.LENGTH_SHORT).show()
        })

        wireSwitch(R.id.swShowNotifs, { CapsulePrefs.isShowNotifs(this) }, { CapsulePrefs.setShowNotifs(this, it) })
        wireSwitch(R.id.swSmartOtp, { CapsulePrefs.isSmartOtpEnabled(this) }, { CapsulePrefs.setSmartOtpEnabled(this, it) })
        wireSwitch(R.id.swPrivacyMask, { CapsulePrefs.isPrivacyMask(this) }, { CapsulePrefs.setPrivacyMask(this, it) })
        wireSwitch(R.id.swFocusMode, { CapsulePrefs.isFocusMode(this) }, { CapsulePrefs.setFocusMode(this, it) })
        wireSwitch(R.id.swVolumeCap, { CapsulePrefs.isVolumeCapsule(this) }, { CapsulePrefs.setVolumeCapsule(this, it) })
        wireSwitch(R.id.swNetSpeed, { CapsulePrefs.isNetSpeed(this) }, { CapsulePrefs.setNetSpeed(this, it) })
        wireSwitch(R.id.swBtAutoVol, { CapsulePrefs.isBtAutoVol(this) }, { CapsulePrefs.setBtAutoVol(this, it) })
        wireSwitch(R.id.swLanSync, { CapsulePrefs.isLanSyncEnabled(this) }, { CapsulePrefs.setLanSyncEnabled(this, it) })
        wireSwitch(R.id.swBootAuto, { CapsulePrefs.isBootAutoStart(this) }, { CapsulePrefs.setBootAutoStart(this, it) })

        // Tema / EQ / Boşta döngü butonları
        findViewById<Button>(R.id.btnThemeCycle).setOnClickListener {
            val items = ThemeRegistry.getInAppThemes(this)
            val labels = items.map { it.name }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Uygulama Renk Teması (9 Seçenek)")
                .setSingleChoiceItems(labels, CapsulePrefs.getThemeId(this)) { d, which ->
                    CapsulePrefs.setThemeId(this, which)
                    applyInAppTheme()
                    refreshSettingsWidgets()
                    d.dismiss()
                }
                .setNegativeButton("Kapat", null)
                .show()
        }

        findViewById<Button>(R.id.btnMenuLayoutMode).setOnClickListener {
            val items = ThemeRegistry.menuLayouts
            val labels = items.map { "${it.name} — ${it.subtitle}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Menü Görünüm & Dizayn Modu (5 Seçenek)")
                .setSingleChoiceItems(labels, CapsulePrefs.getMenuLayoutMode(this)) { d, which ->
                    CapsulePrefs.setMenuLayoutMode(this, which)
                    applyInAppTheme()
                    refreshSettingsWidgets()
                    d.dismiss()
                }
                .setNegativeButton("Kapat", null)
                .show()
        }

        findViewById<Button>(R.id.btnMiniIslandTheme).setOnClickListener {
            val items = ThemeRegistry.islandThemes
            val labels = items.map { "[${it.category}] ${it.name}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Mini Dinamik Ada Teması (14 Seçenek)")
                .setSingleChoiceItems(labels, CapsulePrefs.getMiniIslandTheme(this)) { d, which ->
                    CapsulePrefs.setMiniIslandTheme(this, which)
                    CapsuleStateBus.notifyChanged(triggerReveal = true)
                    refreshSettingsWidgets()
                    d.dismiss()
                }
                .setNegativeButton("Kapat", null)
                .show()
        }

        findViewById<Button>(R.id.btnExpIslandTheme).setOnClickListener {
            val items = ThemeRegistry.islandThemes
            val labels = items.map { "[${it.category}] ${it.name}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Büyük Dinamik Ada Teması (14 Seçenek)")
                .setSingleChoiceItems(labels, CapsulePrefs.getExpIslandTheme(this)) { d, which ->
                    CapsulePrefs.setExpIslandTheme(this, which)
                    CapsuleStateBus.notifyChanged(triggerReveal = true)
                    refreshSettingsWidgets()
                    d.dismiss()
                }
                .setNegativeButton("Kapat", null)
                .show()
        }
        findViewById<Button>(R.id.btnEqStyleCycle).setOnClickListener {
            CapsulePrefs.setEqStyle(this, (CapsulePrefs.getEqStyle(this) + 1) % 3)
            refreshSettingsWidgets()
        }
        findViewById<Button>(R.id.btnIdleModeCycle).setOnClickListener {
            CapsulePrefs.setIdleMode(this, (CapsulePrefs.getIdleMode(this) + 1) % 3)
            refreshSettingsWidgets()
        }
        findViewById<Button>(R.id.btnTrackBehaviorCycle).setOnClickListener {
            CapsulePrefs.setTrackBehavior(this, (CapsulePrefs.getTrackBehavior(this) + 1) % 3)
            refreshSettingsWidgets()
        }
        findViewById<Button>(R.id.btnDoubleTapCycle).setOnClickListener {
            CapsulePrefs.setDoubleTapAction(this, (CapsulePrefs.getDoubleTapAction(this) + 1) % 4)
            refreshSettingsWidgets()
        }

        listOf(1 to R.id.btnTool1Cycle, 2 to R.id.btnTool2Cycle, 3 to R.id.btnTool3Cycle).forEach { (slot, id) ->
            findViewById<Button>(id).setOnClickListener {
                CapsulePrefs.setToolSlot(this, slot, (CapsulePrefs.getToolSlot(this, slot) + 1) % 7)
                refreshSettingsWidgets()
            }
        }

        // Kaydırıcılar (X, Y, Genişlik, Saydamlık, Köşe)
        val seekX = findViewById<SeekBar>(R.id.seekPosX)
        val tvX = findViewById<TextView>(R.id.tvPosX)
        seekX.setOnSeekBarChangeListener(simpleSeek { p ->
            CapsulePrefs.setPosX(this, p, landscape)
            tvX.text = "Yatay (X) · $p px"
        })

        val seekY = findViewById<SeekBar>(R.id.seekPosY)
        val tvY = findViewById<TextView>(R.id.tvPosY)
        seekY.setOnSeekBarChangeListener(simpleSeek { p ->
            CapsulePrefs.setPosY(this, p, landscape)
            tvY.text = "Dikey (Y) · $p px"
        })

        val seekW = findViewById<SeekBar>(R.id.seekCapW)
        val tvW = findViewById<TextView>(R.id.tvCapW)
        seekW.setOnSeekBarChangeListener(simpleSeek { p ->
            val w = 140 + p
            CapsulePrefs.setCapWidthDp(this, w)
            refreshPositionControls()
            tvW.text = "Genişlik: $w dp"
        })

        val seekOp = findViewById<SeekBar>(R.id.seekOpacity)
        val tvOp = findViewById<TextView>(R.id.tvOpacity)
        seekOp.setOnSeekBarChangeListener(simpleSeek { p ->
            val op = 15 + p
            CapsulePrefs.setCapOpacity(this, op)
            tvOp.text = "Opaklık: %$op"
        })

        val seekCorner = findViewById<SeekBar>(R.id.seekCorner)
        val tvCorner = findViewById<TextView>(R.id.tvCorner)
        seekCorner.setOnSeekBarChangeListener(simpleSeek { p ->
            val c = 12 + p
            CapsulePrefs.setCapCornerDp(this, c)
            tvCorner.text = "Köşe Yuvarlaklığı: $c dp"
        })

        findViewById<Button>(R.id.btnCenterCapsule).setOnClickListener {
            val screenW = resources.displayMetrics.widthPixels
            val capPx = (CapsulePrefs.getCapWidthDp(this) * resources.displayMetrics.density).toInt()
            val cx = ((screenW - capPx) / 2).coerceAtLeast(0)
            CapsulePrefs.setPosX(this, cx, landscape)
            seekX.progress = cx
            tvX.text = "Yatay (X) · $cx px"
            Toast.makeText(this, "Ekranın tam ortasına hizalandı", Toast.LENGTH_SHORT).show()
        }

        findViewById<EditText>(R.id.etVipKeywords).setText(CapsulePrefs.getVipKeywords(this))
        findViewById<EditText>(R.id.etWhitelistPkgs).setText(CapsulePrefs.getWhitelistPkgs(this))
        findViewById<Button>(R.id.btnSaveKeywords).setOnClickListener {
            CapsulePrefs.setVipKeywords(this, findViewById<EditText>(R.id.etVipKeywords).text.toString())
            CapsulePrefs.setWhitelistPkgs(this, findViewById<EditText>(R.id.etWhitelistPkgs).text.toString())
            Toast.makeText(this, "VIP & Uygulama filtreleri kaydedildi", Toast.LENGTH_SHORT).show()
        }

        // İkon seçimi
        findViewById<Button>(R.id.btnIconClassic).setOnClickListener { applyAppIcon(0) }
        findViewById<Button>(R.id.btnIconTitanium).setOnClickListener { applyAppIcon(1) }
        findViewById<Button>(R.id.btnIconDualSync).setOnClickListener { applyAppIcon(2) }
        findViewById<Button>(R.id.btnIconMinimal).setOnClickListener { applyAppIcon(3) }

        // JSON Yedekleme (SAF) & APK Gönderimi
        findViewById<Button>(R.id.btnExportBackup).setOnClickListener {
            exportBackupLauncher.launch("Pulse_6_Backup.json")
        }
        findViewById<Button>(R.id.btnImportBackup).setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        findViewById<Button>(R.id.btnSendSelfApk).setOnClickListener {
            Toast.makeText(this, "APK diğer cihaza gönderiliyor...", Toast.LENGTH_SHORT).show()
            LanTransfer.sendSelfApk(this) { _, msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
            }
        }

        refreshSettingsWidgets()
    }

    private fun applyAppIcon(idx: Int) {
        SafeSystemBridge.switchAppIcon(this, idx)
        Toast.makeText(this, "İkon değiştirildi (Ana ekran 1-2 sn içinde güncellenir)", Toast.LENGTH_LONG).show()
    }

    private fun collectSearchText(v: View): String {
        if (v is EditText) return v.hint?.toString().orEmpty()
        if (v is TextView) return v.text?.toString().orEmpty()
        if (v is ViewGroup) {
            val sb = StringBuilder()
            for (i in 0 until v.childCount) sb.append(" ").append(collectSearchText(v.getChildAt(i)))
            return sb.toString()
        }
        return ""
    }

    private fun wireAccordion(btnId: Int, grpId: Int, label: String) {
        val btn = findViewById<Button>(btnId)
        val grp = findViewById<View>(grpId)
        btn.setOnClickListener {
            val open = grp.visibility != View.VISIBLE
            grp.visibility = if (open) View.VISIBLE else View.GONE
            btn.text = if (open) "▾ $label" else "▸ $label"
        }
    }

    private fun wireSwitch(id: Int, getter: () -> Boolean, setter: (Boolean) -> Unit) {
        val sw = findViewById<SwitchMaterial>(id)
        sw.isChecked = getter()
        sw.setOnCheckedChangeListener { _, b -> setter(b) }
    }

    private fun simpleSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
            if (fromUser) onChange(p)
        }
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    }

    private fun updateGlassStatus() {
        val native = Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled
        findViewById<TextView>(R.id.tvGlassStatus).text = when {
            !CapsulePrefs.isLiquidGlass(this) -> "Mat yüzey seçili"
            native -> "Sistem bulanıklığı destekleniyor • AMOLED teması tam siyahtır"
            else -> "Katmanlı cam • Sistem arka plan bulanıklığı kullanılamıyor"
        }
        findViewById<SeekBar>(R.id.seekFrost).isEnabled = CapsulePrefs.isLiquidGlass(this)
    }

    private fun refreshPositionControls() {
        val dm = resources.displayMetrics
        val x = CapsulePrefs.getPosX(this, landscape).coerceIn(0, dm.widthPixels)
        val y = CapsulePrefs.getPosY(this, landscape).coerceIn(0, dm.heightPixels)
        findViewById<SeekBar>(R.id.seekPosX).apply { max = dm.widthPixels; progress = x }
        findViewById<SeekBar>(R.id.seekPosY).apply { max = dm.heightPixels; progress = y }
        findViewById<TextView>(R.id.tvPosX).text = "Yatay (X) · $x px"
        findViewById<TextView>(R.id.tvPosY).text = "Dikey (Y) · $y px"
    }

    private fun refreshSettingsWidgets() {
        updateGlassStatus()
        findViewById<SwitchMaterial>(R.id.swLanSync).isChecked = CapsulePrefs.isLanSyncEnabled(this)
        findViewById<SwitchMaterial>(R.id.swLiquidGlass).isChecked = CapsulePrefs.isLiquidGlass(this)
        findViewById<SwitchMaterial>(R.id.swExpAnim).isChecked = CapsulePrefs.isExperimentalAnim(this)
        findViewById<Button>(R.id.btnMotionMode)?.text = "Hareket Modu: ${CapsuleMotionEngine.modeLabel(CapsulePrefs.getMotionMode(this))}"
        findViewById<SwitchMaterial>(R.id.swHaptic).isChecked = CapsulePrefs.isHapticEnabled(this)
        findViewById<SwitchMaterial>(R.id.swFocusMode).isChecked = CapsulePrefs.isFocusMode(this)
        findViewById<SwitchMaterial>(R.id.swNetSpeed).isChecked = CapsulePrefs.isNetSpeed(this)

        val appThemeName = ThemeRegistry.getInAppTheme(this, CapsulePrefs.getThemeId(this)).name.substringBefore(" (")
        val layoutName = ThemeRegistry.getMenuLayout(CapsulePrefs.getMenuLayoutMode(this)).name.substringBefore(" (")
        val miniName = ThemeRegistry.getIslandTheme(CapsulePrefs.getMiniIslandTheme(this)).name.substringBefore(" (")
        val expName = ThemeRegistry.getIslandTheme(CapsulePrefs.getExpIslandTheme(this)).name.substringBefore(" (")
        findViewById<Button>(R.id.btnThemeCycle).text = "Menü Teması:\n$appThemeName"
        findViewById<Button>(R.id.btnMenuLayoutMode).text = "Düzen:\n$layoutName"
        findViewById<Button>(R.id.btnMiniIslandTheme).text = "Mini Ada:\n$miniName"
        findViewById<Button>(R.id.btnExpIslandTheme).text = "Büyük Ada:\n$expName"

        val eqs = listOf("Çubuk", "Nabız", "Nokta")
        findViewById<Button>(R.id.btnEqStyleCycle).text = "Çubuk: ${eqs[CapsulePrefs.getEqStyle(this).coerceIn(0, 2)]}"

        val idles = listOf("Gizli", "Pil %", "Saat+Pil")
        findViewById<Button>(R.id.btnIdleModeCycle).text = "Boşta: ${idles[CapsulePrefs.getIdleMode(this).coerceIn(0, 2)]}"

        val tracks = listOf("Mini", "3 Sn", "Sessiz")
        findViewById<Button>(R.id.btnTrackBehaviorCycle).text = "Şarkı: ${tracks[CapsulePrefs.getTrackBehavior(this).coerceIn(0, 2)]}"

        val taps = listOf("Oynat/Dur", "Sonraki", "Odak", "Eşitle")
        findViewById<Button>(R.id.btnDoubleTapCycle).text = "2x Tık: ${taps[CapsulePrefs.getDoubleTapAction(this).coerceIn(0, 3)]}"

        val tools = listOf("Fener", "Titreşim", "+5 Dk", "Pano", "Eşitle", "Çaldır", "Odak")
        findViewById<Button>(R.id.btnTool1Cycle).text = "1: ${tools[CapsulePrefs.getToolSlot(this, 1).coerceIn(0, 6)]}"
        findViewById<Button>(R.id.btnTool2Cycle).text = "2: ${tools[CapsulePrefs.getToolSlot(this, 2).coerceIn(0, 6)]}"
        findViewById<Button>(R.id.btnTool3Cycle).text = "3: ${tools[CapsulePrefs.getToolSlot(this, 3).coerceIn(0, 6)]}"

        refreshPositionControls()
        val w = CapsulePrefs.getCapWidthDp(this)
        findViewById<SeekBar>(R.id.seekCapW).progress = (w - 140).coerceIn(0, 220)
        findViewById<TextView>(R.id.tvCapW).text = "Genişlik: $w dp"

        val op = CapsulePrefs.getCapOpacity(this)
        findViewById<SeekBar>(R.id.seekOpacity).progress = (op - 15).coerceIn(0, 80)
        findViewById<TextView>(R.id.tvOpacity).text = "Opaklık: %$op"

        val c = CapsulePrefs.getCapCornerDp(this)
        findViewById<SeekBar>(R.id.seekCorner).progress = (c - 12).coerceIn(0, 22)
        findViewById<TextView>(R.id.tvCorner).text = "Köşe Yuvarlaklığı: $c dp"

    }

    private data class Access(val name: String, val granted: Boolean, val open: () -> Unit)

    private fun accesses(): List<Access> {
        val appUri = Uri.parse("package:$packageName")
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        val result = mutableListOf(
            Access("Diğer uygulamaların üstünde göster", Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,appUri))
            },
            Access("Bildirimler ve medya erişimi",isNotificationListenerEnabled()) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            Access("Arka planda çalışma",power.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        )
        fun runtime(label: String, key: String) {
            val granted = ContextCompat.checkSelfPermission(this,key)==PackageManager.PERMISSION_GRANTED
            result.add(Access(label,granted) {
                if (!granted) permissionRequest.launch(key)
                else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,appUri))
            })
        }
        if (Build.VERSION.SDK_INT>=33) runtime("Servis bildirimleri",Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT>=31) runtime("Bluetooth cihaz adları",Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 29 && sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null) {
            runtime("Adım sayacı (isteğe bağlı)", Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            runtime("Fener için kamera (isteğe bağlı)", Manifest.permission.CAMERA)
        }
        return result
    }

    private fun refreshHealthBadge() {
        val access = accesses()
        val ready = access.first().granted
        tvHealthBadge.text = when {
            !ready -> "İzin gerekli"
            !access[1].granted -> "Medya kapalı"
            CapsuleService.running -> "Ada açık"
            else -> "Ada kapalı"
        }
        tvHealthBadge.setTextColor(if (ready) 0xff73e9c8.toInt() else 0xffffd391.toInt())
        tvHealthBadge.setBackgroundResource(if (ready) R.drawable.bg_badge_charge else R.drawable.bg_badge_discharge)
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val listener = ComponentName(this,CapsuleNotificationListener::class.java)
        return Settings.Secure.getString(contentResolver,"enabled_notification_listeners")
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it)==listener }
    }

    private fun showAccessPanel() {
        val entries = accesses()
        val items = entries.map { (if (it.granted) "✓   " else "○   ")+it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pulse erişimleri")
            .setItems(items) { _,which ->
                runCatching { entries[which].open() }.onFailure {
                    Toast.makeText(this,"Bu ayarı cihaz ayarlarından açabilirsin.",Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Kapat",null)
            .setNeutralButton("Uygulama bilgisi") { _,_ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
            }.show()
    }

    private fun showFirstLaunchProfileWizard() {
        val cfg = resources.configuration
        val dm = resources.displayMetrics
        val minWidthDp = minOf(cfg.screenWidthDp, cfg.screenHeightDp)
        val isLargeScreen = cfg.smallestScreenWidthDp >= 600 || minWidthDp >= 600
        val recommendedWidthDp = when {
            isLargeScreen -> 272
            cfg.screenWidthDp >= 410 && dm.densityDpi <= 440 -> 246
            else -> 224
        }
        CapsulePrefs.prefs(this).edit()
            .putBoolean(CapsulePrefs.KEY_FIRST_WIZARD_DONE, true)
            .putBoolean(CapsulePrefs.KEY_PROFILE_IS_TABLET, isLargeScreen)
            .apply()
        if (!CapsulePrefs.prefs(this).contains(CapsulePrefs.KEY_MOTION_MODE)) {
            CapsulePrefs.setMotionMode(this, MotionMode.FLUID.id)
        }
        CapsulePrefs.setCapWidthDp(this, recommendedWidthDp)
        CapsulePrefs.setExperimentalAnim(this, true)
        CapsulePrefs.setLiquidGlass(this, true)
        if (cfg.fontScale > 1.15f) {
            CapsulePrefs.setCapTextScale(this, 100)
        }
        refreshSettingsWidgets()
    }

    private fun showUserGuideDialog() {
        val guideText = """
            İlk adım
            Ana sayfadaki İzinler düğmesiyle üstte gösterme ve bildirim erişimini denetle. Üstteki anahtarla adayı çalıştır.

            Hareketler
            Mini adaya dokun veya aşağı kaydır. Yukarı kaydırarak gizle. Müzikte sağa ve sola kaydırarak parça değiştir. Çift dokunma kısayolu ayarlardan değişir.

            Cam
            Önizlemeye dokunarak iki boyutu da dene. Android 12 ve üzerinde sistem izin verirse pencerenin arka planı bulanıklaşır. Diğer cihazlarda renk, ışık ve şeffaf katmanlar kullanılır.

            Cihazlar
            İki cihazda da yerel eşitlemeyi açıp aynı özel eşleştirme anahtarını kaydet. Yalnızca güvendiğin ağda kullan. Dosya alma ve uzaktan kontrol ayrı ayrı açılır.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Pulse 6.0 Kullanım Kılavuzu")
            .setMessage(guideText)
            .setPositiveButton("Anladım", null)
            .show()
    }
}
