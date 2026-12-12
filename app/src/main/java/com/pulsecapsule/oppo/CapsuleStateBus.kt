package com.pulsecapsule.oppo

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController

object CapsuleStateBus {
    @Volatile var trackTitle: String = ""
    @Volatile var trackArtist: String = ""
    @Volatile var albumArt: Bitmap? = null
    @Volatile var isPlaying: Boolean = false
    @Volatile var trackPositionMs: Long = 0L
    @Volatile var trackDurationMs: Long = 0L
    @Volatile var trackPosUpdatedAt: Long = 0L
    @Volatile var playbackSpeed: Float = 1f
    @Volatile var activeController: MediaController? = null

    @Volatile var notifTitle: String = ""
    @Volatile var notifText: String = ""
    @Volatile var notifPkg: String = ""
    @Volatile var notifIcon: Bitmap? = null
    @Volatile var notifAccentColor: Int = 0
    @Volatile var notifIsVip: Boolean = false
    @Volatile var notifIntent: PendingIntent? = null
    @Volatile var notifExpiresAt: Long = 0L

    @Volatile var downloadTitle: String = ""
    @Volatile var downloadProgress: Int = -1
    @Volatile var downloadExpiresAt: Long = 0L

    @Volatile var callText: String = ""
    @Volatile var callExpiresAt: Long = 0L

    @Volatile var volumeText: String = ""
    @Volatile var volumeExpiresAt: Long = 0L

    @Volatile var btDeviceName: String = ""
    @Volatile var btBattery: Int = -1
    @Volatile var btExpiresAt: Long = 0L

    @Volatile var chargeTargetAlertText: String = ""
    @Volatile var chargeTargetExpiresAt: Long = 0L

    @Volatile var timerEndAt: Long = 0L
    @Volatile var isTorchOn: Boolean = false

    @Volatile var onStateChanged: ((Boolean, Boolean) -> Unit)? = null
    @Volatile var onForceExpand: (() -> Unit)? = null
    @Volatile var onForceCollapse: (() -> Unit)? = null

    fun notifyChanged(triggerReveal: Boolean = true, isTrackChange: Boolean = false) {
        onStateChanged?.invoke(triggerReveal, isTrackChange)
    }

    fun requestExpand() {
        onForceExpand?.invoke()
    }

    fun requestCollapse() {
        onForceCollapse?.invoke()
    }
}
