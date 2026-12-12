package com.fluidoverlay.spotify

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.Visualizer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class AudioAnalyzer(private val context: Context) {

    @Volatile var bass: Float = 0f
        private set
    @Volatile var mid: Float = 0f
        private set
    @Volatile var high: Float = 0f
        private set
    @Volatile var beatPulse: Float = 0f
        private set
    @Volatile var isMusicPlaying: Boolean = false
        private set

    private var visualizer: Visualizer? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var avgBass = 0.05f
    private var lastBeatTime = 0L

    fun start() {
        stop()
        try {
            val vis = Visualizer(0)
            vis.enabled = false
            val sizeRange = Visualizer.getCaptureSizeRange()
            val captureSize = min(512, max(sizeRange[0], 256))
            vis.captureSize = captureSize
            vis.scalingMode = Visualizer.SCALING_MODE_NORMALIZED

            vis.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    waveform: ByteArray?,
                    samplingRate: Int
                ) {}

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                    if (fft == null || fft.size < 4) return
                    processFft(fft)
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)

            vis.enabled = true
            visualizer = vis
        } catch (_: Exception) {
        }
    }

    private fun processFft(fft: ByteArray) {
        val active = audioManager.isMusicActive
        isMusicPlaying = active

        val n = fft.size / 2
        var bassSum = 0f
        var midSum = 0f
        var highSum = 0f

        var bassCount = 0
        var midCount = 0
        var highCount = 0

        for (i in 1 until n) {
            val re = fft[2 * i].toFloat()
            val im = fft[2 * i + 1].toFloat()
            val mag = hypot(re, im) / 128f

            when {
                i <= 5 -> {
                    bassSum += mag
                    bassCount++
                }
                i <= 28 -> {
                    midSum += mag
                    midCount++
                }
                else -> {
                    highSum += mag
                    highCount++
                }
            }
        }

        val sens = OverlayPrefs.getSensitivity(context)
        val rawBass = (if (bassCount > 0) bassSum / bassCount else 0f) * sens * 1.4f
        val rawMid = (if (midCount > 0) midSum / midCount else 0f) * sens * 1.6f
        val rawHigh = (if (highCount > 0) highSum / highCount else 0f) * sens * 2.0f

        bass = if (rawBass > bass) bass * 0.45f + rawBass * 0.55f else bass * 0.82f + rawBass * 0.18f
        mid = if (rawMid > mid) mid * 0.50f + rawMid * 0.50f else mid * 0.85f + rawMid * 0.15f
        high = if (rawHigh > high) high * 0.50f + rawHigh * 0.50f else high * 0.85f + rawHigh * 0.15f

        bass = bass.coerceIn(0f, 2.5f)
        mid = mid.coerceIn(0f, 2.5f)
        high = high.coerceIn(0f, 2.5f)

        avgBass = avgBass * 0.94f + rawBass * 0.06f
        val now = System.currentTimeMillis()
        if (rawBass > avgBass * 1.38f && rawBass > 0.22f && now - lastBeatTime > 150L) {
            beatPulse = min(1.5f, rawBass * 1.15f)
            lastBeatTime = now
        } else {
            beatPulse *= 0.84f
        }
    }

    fun checkPlaying(): Boolean {
        isMusicPlaying = audioManager.isMusicActive
        return isMusicPlaying
    }

    fun stop() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }
        visualizer = null
    }
}
