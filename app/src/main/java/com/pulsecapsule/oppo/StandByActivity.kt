package com.pulsecapsule.oppo

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class StandByActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 3000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_standby)
        findViewById<Button>(R.id.btnStandByClose).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun refreshUi() {
        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val raw = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val lvl = if (raw >= 0 && scale>0) raw*100/scale else -1
        // Keep the clock away from exactly the same pixels during a long charge.
        val tick = System.currentTimeMillis() / 60000L
        val content = findViewById<android.view.View>(android.R.id.content)
        val density = resources.displayMetrics.density
        content.translationX = ((tick%9)-4)*density
        content.translationY = ((tick/3%7)-3)*density
        val chg = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
        findViewById<TextView>(R.id.tvStandByBattery).text = if (lvl >= 0) "%$lvl${if (chg) " ⚡" else ""}" else "--%"
        val track = if (CapsuleStateBus.isPlaying && CapsuleStateBus.trackTitle.isNotEmpty()) {
            "♫ ${CapsuleStateBus.trackTitle} — ${CapsuleStateBus.trackArtist}"
        } else {
            "Müzik Çalmıyor"
        }
        findViewById<TextView>(R.id.tvStandByTrack).text = track
    }
}
