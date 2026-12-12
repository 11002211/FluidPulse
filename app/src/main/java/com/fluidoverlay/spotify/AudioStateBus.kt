package com.fluidoverlay.spotify

import android.graphics.Bitmap

/**
 * Shared real-time telemetry between the Overlay Service, Notification Listener, and UI.
 */
object AudioStateBus {
    @Volatile var bass: Float = 0f
    @Volatile var mid: Float = 0f
    @Volatile var high: Float = 0f
    @Volatile var beatPulse: Float = 0f
    @Volatile var spectralFlux: Float = 0f
    @Volatile var spectralCentroid: Float = 0.5f
    @Volatile var isMusicPlaying: Boolean = false

    @Volatile var trackTitle: String = ""
    @Volatile var trackArtist: String = ""
    @Volatile var albumArt: Bitmap? = null
    @Volatile var isSpotifyPlaying: Boolean = false
}
