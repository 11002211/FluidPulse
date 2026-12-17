package com.pulsecapsule.oppo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

class BatteryChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class ChartPoint(val timestamp: Long, val level: Int)

    private var localPoints: List<ChartPoint> = emptyList()
    private var remotePoints: List<ChartPoint> = emptyList()
    private var chargingWave = false
    private var wavePhase = 0f
    private var waveScheduled = false

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val wavePath = Path()
    private val curvePath = Path()
    private var cachedShader: LinearGradient? = null
    private var cachedBaseY: Float = -1f
    private var cachedBottomY: Float = -1f

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A3648")
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
    }
    private val localPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4E8C6F")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val remotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7E91A8")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.9f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(10f)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(11.5f)
        textAlign = Paint.Align.CENTER
    }

    private val waveTickRunnable = object : Runnable {
        override fun run() {
            waveScheduled = false
            if (shouldAnimateWave()) {
                wavePhase += 0.22f
                invalidate()
                scheduleWaveTick()
            }
        }
    }

    fun setEventSeries(local: List<BatteryEventRow>, remote: List<BatteryEventRow>, isCharging: Boolean) {
        localPoints = local.sortedBy { it.timestamp }.map { ChartPoint(it.timestamp, it.level) }
        remotePoints = remote.sortedBy { it.timestamp }.map { ChartPoint(it.timestamp, it.level) }
        chargingWave = isCharging
        updateWaveLoop()
        invalidate()
    }

    fun setSeries(local: List<Int>, remote: List<Int>, isCharging: Boolean) {
        val now = System.currentTimeMillis()
        val lOrdered = local.reversed()
        val rOrdered = remote.reversed()
        localPoints = lOrdered.mapIndexed { idx, lvl -> ChartPoint(now - (lOrdered.size - 1 - idx) * 60_000L, lvl) }
        remotePoints = rOrdered.mapIndexed { idx, lvl -> ChartPoint(now - (rOrdered.size - 1 - idx) * 60_000L, lvl) }
        chargingWave = isCharging
        updateWaveLoop()
        invalidate()
    }

    private fun shouldAnimateWave(): Boolean {
        return chargingWave &&
            isAttachedToWindow &&
            visibility == View.VISIBLE &&
            isShown &&
            CapsulePrefs.isExperimentalAnim(context)
    }

    private fun scheduleWaveTick() {
        if (waveScheduled || !shouldAnimateWave()) return
        waveScheduled = true
        postDelayed(waveTickRunnable, 120L)
    }

    private fun stopWaveLoop() {
        waveScheduled = false
        removeCallbacks(waveTickRunnable)
    }

    private fun updateWaveLoop() {
        if (shouldAnimateWave()) scheduleWaveTick() else stopWaveLoop()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateWaveLoop()
    }

    override fun onDetachedFromWindow() {
        stopWaveLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateWaveLoop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= dp(24f) || h <= dp(24f)) return

        val padL = dp(38f)
        val padR = dp(14f)
        val padT = dp(12f)
        val padB = dp(22f)
        val cw = (w - padL - padR).coerceAtLeast(1f)
        val ch = (h - padT - padB).coerceAtLeast(1f)

        // Yatay kılavuz çizgileri (%100, %50, %0)
        labelPaint.textAlign = Paint.Align.LEFT
        for (pct in intArrayOf(0, 50, 100)) {
            val y = padT + ch * (1f - pct / 100f)
            canvas.drawLine(padL, y, w - padR, y, gridPaint)
            canvas.drawText("%$pct", dp(3f), y + dp(3.5f), labelPaint)
        }

        val allPoints = localPoints + remotePoints
        if (allPoints.isEmpty()) {
            canvas.drawText(
                "Grafik için yeterli veri henüz yok.",
                padL + cw / 2f,
                padT + ch / 2f + dp(4f),
                emptyPaint
            )
            return
        }

        val minTs = allPoints.minOf { it.timestamp }
        val maxTs = allPoints.maxOf { it.timestamp }
        val spanTs = (maxTs - minTs).coerceAtLeast(1L)

        // X ekseni zaman etiketleri
        val timeY = h - dp(4f)
        if (maxTs > minTs) {
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(timeFmt.format(Date(minTs)), padL, timeY, labelPaint)
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(timeFmt.format(Date((minTs + maxTs) / 2L)), padL + cw / 2f, timeY, labelPaint)
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(timeFmt.format(Date(maxTs)), w - padR, timeY, labelPaint)
        } else {
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(timeFmt.format(Date(minTs)), padL + cw / 2f, timeY, labelPaint)
        }

        if (chargingWave && localPoints.isNotEmpty()) {
            val baseLevel = (localPoints.lastOrNull()?.level ?: 50) / 100f
            val baseY = padT + ch * (1f - baseLevel)
            val bottomY = h - padB
            wavePath.reset()
            wavePath.moveTo(padL, bottomY)
            val step = dp(4f).coerceAtLeast(4f)
            val waveLen = dp(18f).coerceAtLeast(12f)
            val amp = dp(3f)
            var x = padL
            while (x <= w - padR) {
                val dy = sin(((x - padL) / waveLen + wavePhase).toDouble()).toFloat() * amp
                wavePath.lineTo(x, (baseY + dy).coerceIn(padT, bottomY))
                x += step
            }
            wavePath.lineTo(w - padR, bottomY)
            wavePath.close()

            if (cachedShader == null || cachedBaseY != baseY || cachedBottomY != bottomY) {
                cachedShader = LinearGradient(
                    0f, baseY, 0f, bottomY,
                    Color.parseColor("#284E8C6F"), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                cachedBaseY = baseY
                cachedBottomY = bottomY
            }
            fillPaint.shader = cachedShader
            canvas.drawPath(wavePath, fillPaint)
        }

        drawCurve(canvas, remotePoints, minTs, maxTs, spanTs, padL, padT, cw, ch, remotePaint)
        drawCurve(canvas, localPoints, minTs, maxTs, spanTs, padL, padT, cw, ch, localPaint)

        if (localPoints.size < 2 && remotePoints.size < 2) {
            canvas.drawText(
                "Grafik için yeterli veri henüz yok (tek ölçüm).",
                padL + cw / 2f,
                padT + dp(16f),
                emptyPaint
            )
        }
    }

    private fun drawCurve(
        canvas: Canvas,
        pts: List<ChartPoint>,
        minTs: Long,
        maxTs: Long,
        spanTs: Long,
        padL: Float,
        padT: Float,
        cw: Float,
        ch: Float,
        p: Paint
    ) {
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            val pt = pts.first()
            val x = if (maxTs > minTs) {
                padL + cw * ((pt.timestamp - minTs).toFloat() / spanTs.toFloat())
            } else {
                padL + cw / 2f
            }
            val y = padT + ch * (1f - pt.level.coerceIn(0, 100) / 100f)
            dotPaint.color = p.color
            canvas.drawCircle(x, y, dp(3.8f), dotPaint)
            return
        }

        curvePath.reset()
        pts.forEachIndexed { idx, pt ->
            val x = if (maxTs > minTs) {
                padL + cw * ((pt.timestamp - minTs).toFloat() / spanTs.toFloat())
            } else {
                padL + (cw * idx / (pts.size - 1).coerceAtLeast(1))
            }
            val y = padT + ch * (1f - pt.level.coerceIn(0, 100) / 100f)
            if (idx == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
        }
        canvas.drawPath(curvePath, p)
    }
}
