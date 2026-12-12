package com.fluidoverlay.spotify

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.Visualizer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Multi-band FFT + Waveform RMS + Spectral Flux & Centroid analyzer.
 * Designed with Automatic Gain Control (AGC) so both soft acoustic songs
 * and heavy bass tracks produce distinct, expressive fluid reactions.
 */
class AudioAnalyzer(private val context: Context) {

    @Volatile var bass: Float = 0f
        private set
    @Volatile var mid: Float = 0f
        private set
    @Volatile var high: Float = 0f
        private set
    @Volatile var beatPulse: Float = 0f
        private set
    @Volatile var spectralFlux: Float = 0f
        private set
    @Volatile var spectralCentroid: Float = 0.5f
        private set
    @Volatile var isMusicPlaying: Boolean = false
        private set

    private var visualizer: Visualizer? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var prevMags = FloatArray(64)
    private var avgBass = 0.05f
    private var agcPeak = 0.35f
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
                ) {
                    // Waveform fallback boost if needed
                    if (waveform != null && waveform.isNotEmpty() && bass < 0.02f && audioManager.isMusicActive) {
                        var sum = 0f
                        for (b in waveform) {
                            val v = ((b.toInt() and 0xFF) - 128) / 128f
                            sum += abs(v)
                        }
                        val rms = (sum / waveform.size) * OverlayPrefs.getSensitivity(context) * 2.5f
                        if (rms > 0.02f) {
                            bass = max(bass, rms)
                            AudioStateBus.bass = bass
                        }
                    }
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                    if (fft == null || fft.size < 4) return
                    processFft(fft)
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, true)

            vis.enabled = true
            visualizer = vis
        } catch (_: Exception) {
        }
    }

    private fun processFft(fft: ByteArray) {
        isMusicPlaying = audioManager.isMusicActive
        val n = min(64, fft.size / 2)

        var bassSum = 0f
        var midSum = 0f
        var highSum = 0f
        var bassCount = 0
        var midCount = 0
        var highCount = 0

        var fluxSum = 0f
        var weightedFreqSum = 0f
        var totalMagSum = 0.0001f

        for (i in 1 until n) {
            val re = fft[2 * i].toFloat()
            val im = fft[2 * i + 1].toFloat()
            val mag = hypot(re, im) / 128f

            val diff = max(0f, mag - prevMags[i])
            fluxSum += diff
            prevMags[i] = mag

            weightedFreqSum += mag * (i.toFloat() / n.toFloat())
            totalMagSum += mag

            when {
                i <= 5 -> {
                    bassSum += mag
                    bassCount++
                }
                i <= 24 -> {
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
        val bRaw = if (bassCount > 0) bassSum / bassCount else 0f
        val mRaw = if (midCount > 0) midSum / midCount else 0f
        val hRaw = if (highCount > 0) highSum / highCount else 0f

        // Automatic Gain Control so quiet and loud songs both shine
        val framePeak = max(bRaw, max(mRaw, hRaw))
        agcPeak = max(0.15f, agcPeak * 0.992f + framePeak * 0.008f)
        val normFactor = (0.45f / agcPeak).coerceIn(0.6f, 3.2f) * sens

        val scaledBass = bRaw * normFactor * 1.25f
        val scaledMid = mRaw * normFactor * 1.45f
        val scaledHigh = hRaw * normFactor * 1.85f

        bass = if (scaledBass > bass) bass * 0.35f + scaledBass * 0.65f else bass * 0.80f + scaledBass * 0.20f
        mid = if (scaledMid > mid) mid * 0.40f + scaledMid * 0.60f else mid * 0.82f + scaledMid * 0.18f
        high = if (scaledHigh > high) high * 0.40f + scaledHigh * 0.60f else high * 0.82f + scaledHigh * 0.18f

        bass = bass.coerceIn(0f, 2.2f)
        mid = mid.coerceIn(0f, 2.2f)
        high = high.coerceIn(0f, 2.2f)

        spectralFlux = (fluxSum * 0.35f * sens).coerceIn(0f, 2.5f)
        val rawCentroid = (weightedFreqSum / totalMagSum).coerceIn(0f, 1f)
        spectralCentroid = spectralCentroid * 0.88f + rawCentroid * 0.12f

        avgBass = avgBass * 0.92f + bRaw * 0.08f
        val now = System.currentTimeMillis()
        if (bRaw > avgBass * 1.32f && bRaw > 0.08f && now - lastBeatTime > 130L) {
            beatPulse = min(1.8f, scaledBass * 1.2f)
            lastBeatTime = now
        } else {
            beatPulse *= 0.80f
        }

        AudioStateBus.bass = bass
        AudioStateBus.mid = mid
        AudioStateBus.high = high
        AudioStateBus.beatPulse = beatPulse
        AudioStateBus.spectralFlux = spectralFlux
        AudioStateBus.spectralCentroid = spectralCentroid
        AudioStateBus.isMusicPlaying = isMusicPlaying
    }

    fun checkPlaying(): Boolean {
        isMusicPlaying = audioManager.isMusicActive
        AudioStateBus.isMusicPlaying = isMusicPlaying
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
