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
    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        if (running) {
            startService(Intent(this, CapsuleService::class.java).apply { action = CapsuleService.ACTION_STOP })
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
        val running = hasOverlay && CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = when {
            !hasOverlay -> "Pulse (İzin Gerekli)"
            running -> "Pulse Açık"
            else -> "Pulse Kapalı"
        }
        t.updateTile()
    }
}
