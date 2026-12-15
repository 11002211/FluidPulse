package com.pulsecapsule.oppo

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED || !CapsulePrefs.isBootAutoStart(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) return

        // Android 15+ (API 35+) BOOT_COMPLETED içinden doğrudan FGS başlatma kısıtlamaları nedeniyle
        // kullanıcıyı MainActivity'ye yönlendiren güvenli başlatma bildirimi gösterilir.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            showBootLaunchNotification(context)
            return
        }

        val svc = Intent(context, CapsuleService::class.java).apply {
            action = CapsuleService.ACTION_START
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc)
            } else {
                context.startService(svc)
            }
        } catch (e: Exception) {
            AppLog.w("BootReceiver", "Boot sonrası FGS başlatılamadı; bildirim akışına düşülüyor", e)
            showBootLaunchNotification(context)
        }
    }

    private fun showBootLaunchNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "pulse_boot_prompt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Başlangıç Hatırlatıcısı", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(context, 101, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_vec_capsule)
            .setContentTitle("Pulse başlatılmaya hazır")
            .setContentText("Dinamik Ada servisini etkinleştirmek için dokunun.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1010, notif)
    }
}
