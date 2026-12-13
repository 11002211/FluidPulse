package com.pulsecapsule.oppo

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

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
            val i = Intent(this, CapsuleService::class.java).apply { action = CapsuleService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        }
        updateTileState()
    }

    private fun updateTileState() {
        val t = qsTile ?: return
        val running = CapsulePrefs.prefs(this).getBoolean(CapsulePrefs.KEY_RUNNING, false)
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = if (running) "PulseCapsule Açık" else "PulseCapsule Kapalı"
        t.updateTile()
    }
}
