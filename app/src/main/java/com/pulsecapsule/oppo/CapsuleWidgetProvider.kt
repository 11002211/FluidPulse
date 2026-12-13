package com.pulsecapsule.oppo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.widget.RemoteViews

class CapsuleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateSingle(context, appWidgetManager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == "com.pulsecapsule.oppo.WIDGET_SYNC") {
            val db = BatteryLogDb(context)
            LocalLanSync.discoverAndSync(context, db) { _, _ ->
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, CapsuleWidgetProvider::class.java))
                for (id in ids) updateSingle(context, mgr, id)
            }
        }
    }

    companion object {
        fun updateSingle(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val rv = RemoteViews(ctx.packageName, R.layout.widget_dual_battery)
            val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val chg = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
            val localTxt = if (lvl >= 0) "Bu Cihaz: %$lvl${if (chg) " ⚡" else ""}" else "Bu Cihaz: --%"

            val remote = BatteryLogDb(ctx).getRemoteSummary()
            val remoteTxt = if (remote != null) "${remote.deviceName.take(10)}: %${remote.level}${if (remote.isCharging) " ⚡" else ""}" else "Diğer: Bekleniyor"

            rv.setTextViewText(R.id.tvWidgetLocal, localTxt)
            rv.setTextViewText(R.id.tvWidgetRemote, remoteTxt)

            val syncIntent = Intent(ctx, CapsuleWidgetProvider::class.java).apply {
                action = "com.pulsecapsule.oppo.WIDGET_SYNC"
            }
            val pi = PendingIntent.getBroadcast(ctx, 102, syncIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            rv.setOnClickPendingIntent(R.id.btnWidgetSync, pi)

            val openPi = PendingIntent.getActivity(ctx, 103, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            rv.setOnClickPendingIntent(R.id.tvWidgetTitle, openPi)

            mgr.updateAppWidget(id, rv)
        }
    }
}
