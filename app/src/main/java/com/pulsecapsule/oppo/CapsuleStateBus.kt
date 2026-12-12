package com.pulsecapsule.oppo

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController

object CapsuleStateBus {
    @Volatile var trackTitle: String = ""
    @Volatile var trackArtist: String = ""
    @Volatile var albumArt: Bitmap? = null
    @Volatile var isPlaying: Boolean = false
    @Volatile var activeController: MediaController? = null

    @Volatile var notifTitle: String = ""
    @Volatile var notifText: String = ""
    @Volatile var notifPkg: String = ""
    @Volatile var notifIntent: PendingIntent? = null
    @Volatile var notifExpiresAt: Long = 0L

    @Volatile var btDeviceName: String = ""
    @Volatile var btBattery: Int = -1
    @Volatile var btExpiresAt: Long = 0L

    @Volatile var timerEndAt: Long = 0L
    @Volatile var isTorchOn: Boolean = false

    @Volatile var onStateChanged: ((Boolean) -> Unit)? = null

    fun notifyChanged(triggerReveal: Boolean = true) {
        onStateChanged?.invoke(triggerReveal)
    }
}
