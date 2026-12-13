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
        val lvl = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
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
