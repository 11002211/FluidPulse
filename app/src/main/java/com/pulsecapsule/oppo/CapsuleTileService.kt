package com.pulsecapsule.oppo

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class CapsuleTileService : TileService() {
    private val statusListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == CapsulePrefs.KEY_RUNNING) updateTileState()
    }
    override fun onStopListening() {
        CapsulePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(statusListener)
        super.onStopListening()
    }

    override fun onStartListening() {
        super.onStartListening()
        CapsulePrefs.prefs(this).registerOnSharedPreferenceChangeListener(statusListener)
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val running = CapsuleService.running
        if (running) {
            stopService(Intent(this, CapsuleService::class.java))
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Önce uygulama içinden 'Üstte Gösterme' iznini verin.", Toast.LENGTH_LONG).show()
                try {
                    val mainIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val pi = PendingIntent.getActivity(
                            this,
                            201,
                            mainIntent,
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                        )
                        startActivityAndCollapse(pi)
                    } else {
                        launchLegacyTileActivity(mainIntent)
                    }
                } catch (_: Exception) {}
                updateTileState()
                return
            }
            val i = Intent(this, CapsuleService::class.java).apply { action = CapsuleService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        }
        updateTileState()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchLegacyTileActivity(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private fun updateTileState() {
        val t = qsTile ?: return
        val hasOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        val running = hasOverlay && CapsuleService.running
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = when {
            !hasOverlay -> "Pulse (İzin Gerekli)"
            running -> "Pulse Açık"
            else -> "Pulse Kapalı"
        }
        t.updateTile()
    }
}
