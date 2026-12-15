package com.pulsecapsule.oppo

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController
import java.util.concurrent.CopyOnWriteArrayList

object CapsuleStateBus {
    interface Listener {
        fun onCapsuleStateChanged(triggerReveal: Boolean, isTrackChange: Boolean)
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile var trackTitle: String = ""
    @Volatile var trackArtist: String = ""
    @Volatile var isPlaying: Boolean = false
    @Volatile var albumArt: Bitmap? = null
    @Volatile var activeController: MediaController? = null
    @Volatile var trackDurationMs: Long = 0L
    @Volatile var trackPositionMs: Long = 0L
    @Volatile var trackPosUpdatedAt: Long = 0L
    @Volatile var playbackSpeed: Float = 1f

    @Volatile var notifTitle: String = ""
    @Volatile var notifText: String = ""
    @Volatile var notifKey: String = ""
    @Volatile var notifPkg: String = ""
    @Volatile var notifIcon: Bitmap? = null
    @Volatile var notifAccentColor: Int = 0
    @Volatile var notifIsVip: Boolean = false
    @Volatile var notifIntent: PendingIntent? = null
    @Volatile var notifExpiresAt: Long = 0L

    @Volatile var otpCode: String = ""
    @Volatile var otpExpiresAt: Long = 0L

    @Volatile var liveActivityKey: String = ""
    @Volatile var liveActivityTitle: String = ""
    @Volatile var liveActivitySub: String = ""
    @Volatile var liveActivityType: Int = 0 // 1=Nav, 2=Delivery, 3=VoiceRec
    @Volatile var liveActivityExpiresAt: Long = 0L

    @Volatile var downloadKey: String = ""
    @Volatile var downloadTitle: String = ""
    @Volatile var downloadProgress: Int = -1
    @Volatile var downloadExpiresAt: Long = 0L

    @Volatile var volumePercent: Int = -1
    @Volatile var volumeExpiresAt: Long = 0L

    @Volatile var btDeviceName: String = ""
    @Volatile var btBattery: Int = -1
    @Volatile var btExpiresAt: Long = 0L

    @Volatile var hwBadgeTitle: String = ""
    @Volatile var hwBadgeType: Int = 0 // 1=Keyboard, 2=Pencil
    @Volatile var hwBadgeExpiresAt: Long = 0L

    @Volatile var callNotifKey: String = ""
    @Volatile var callText: String = ""
    @Volatile var callExpiresAt: Long = 0L

    @Volatile var chargeTargetAlertText: String = ""
    @Volatile var chargeTargetExpiresAt: Long = 0L

    @Volatile var remotePeerAlertText: String = ""
    @Volatile var remotePeerAlertExpiresAt: Long = 0L

    @Volatile var timerEndAt: Long = 0L
    @Volatile var isMainActivityForeground: Boolean = false
    @Volatile var tourActive: Boolean = false
    @Volatile var tourStatusText: String = ""

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    fun notifyChanged(triggerReveal: Boolean = true, isTrackChange: Boolean = false) {
        for (l in listeners) {
            l.onCapsuleStateChanged(triggerReveal, isTrackChange)
        }
    }
}
