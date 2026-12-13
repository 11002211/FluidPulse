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
import android.view.View
import kotlin.math.sin

class BatteryChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var localPoints: List<Int> = emptyList()
    private var remotePoints: List<Int> = emptyList()
    private var chargingWave = false
    private var wavePhase = 0f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val localPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4E8C6F")
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val remotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 24f
    }

    fun setSeries(local: List<Int>, remote: List<Int>, isCharging: Boolean) {
        localPoints = local.reversed()
        remotePoints = remote.reversed()
        chargingWave = isCharging
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 20f || h <= 20f) return

        val padL = 44f
        val padR = 16f
        val padT = 18f
        val padB = 26f
        val cw = w - padL - padR
        val ch = h - padT - padB

        // Yatay kılavuz çizgileri (%100, %50, %0)
        for (pct in listOf(0, 50, 100)) {
            val y = padT + ch * (1f - pct / 100f)
            canvas.drawLine(padL, y, w - padR, y, gridPaint)
            canvas.drawText("%$pct", 4f, y + 8f, labelPaint)
        }

        if (chargingWave) {
            wavePhase += 0.14f
            val wavePath = Path()
            val baseLevel = (localPoints.lastOrNull() ?: 50) / 100f
            val baseY = padT + ch * (1f - baseLevel)
            wavePath.moveTo(padL, h - padB)
            var x = padL
            while (x <= w - padR) {
                val dy = sin(((x - padL) / 35f + wavePhase).toDouble()).toFloat() * 6f
                wavePath.lineTo(x, (baseY + dy).coerceIn(padT, h - padB))
                x += 8f
            }
            wavePath.lineTo(w - padR, h - padB)
            wavePath.close()
            fillPaint.shader = LinearGradient(
                0f, baseY, 0f, h - padB,
                Color.parseColor("#284E8C6F"), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawPath(wavePath, fillPaint)
            postInvalidateDelayed(60L)
        }

        drawCurve(canvas, remotePoints, padL, padT, cw, ch, remotePaint)
        drawCurve(canvas, localPoints, padL, padT, cw, ch, localPaint)
    }

    private fun drawCurve(canvas: Canvas, pts: List<Int>, padL: Float, padT: Float, cw: Float, ch: Float, p: Paint) {
        if (pts.size < 2) return
        val path = Path()
        pts.forEachIndexed { idx, v ->
            val x = padL + (cw * idx / (pts.size - 1).coerceAtLeast(1))
            val y = padT + ch * (1f - v.coerceIn(0, 100) / 100f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, p)
    }
}
