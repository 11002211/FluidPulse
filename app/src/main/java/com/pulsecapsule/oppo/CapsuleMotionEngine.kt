package com.pulsecapsule.oppo

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator

class CapsuleMotionEngine {

    private var morphAnim: ValueAnimator? = null
    private var borderSweepAnim: ValueAnimator? = null
    private var colorFadeAnim: ValueAnimator? = null
    private var haloAnim: ValueAnimator? = null

    private var currentGlowColors = intArrayOf(0xFF22C55E.toInt(), 0xFF38BDF8.toInt(), 0xFF22C55E.toInt())

    fun cancelAll() {
        morphAnim?.cancel()
        borderSweepAnim?.cancel()
        colorFadeAnim?.cancel()
        haloAnim?.cancel()
        morphAnim = null
        borderSweepAnim = null
        colorFadeAnim = null
        haloAnim = null
    }

    fun animateModeReveal(ctx: Context, target: View, isExpand: Boolean) {
        morphAnim?.cancel()
        val experimental = CapsulePrefs.isExperimentalAnim(ctx)
        val speedMul = when (CapsulePrefs.getAnimSpeed(ctx)) {
            0 -> 1.45f
            2 -> 0.65f
            else -> 1.0f
        }
        val dur = ((if (isExpand) 320L else 240L) * speedMul).toLong().coerceAtLeast(110L)

        target.alpha = 0f
        target.scaleX = if (experimental) (if (isExpand) 0.72f else 0.84f) else 0.90f
        target.scaleY = if (experimental) (if (isExpand) 0.68f else 0.84f) else 0.90f

        val interp = if (experimental) {
            PathInterpolator(0.22f, 1.25f, 0.36f, 1f)
        } else {
            DecelerateInterpolator()
        }

        target.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(dur)
            .setInterpolator(interp)
            .start()

        if (experimental && isExpand && target is ViewGroup) {
            for (i in 0 until target.childCount) {
                val child = target.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                child.alpha = 0f
                child.translationY = 14f
                child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((i * 28L).coerceAtMost(120L))
                    .setDuration((dur * 0.8f).toLong())
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
    }

    fun animateTrackPulse(ctx: Context, target: View, artView: View) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        target.animate().cancel()
        target.scaleX = 0.95f
        target.scaleY = 0.96f
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(280L)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()

        artView.animate().cancel()
        artView.scaleX = 0.82f
        artView.scaleY = 0.82f
        artView.alpha = 0.6f
        artView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(300L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun triggerPulseHalo(ctx: Context, haloView: View, accentColor: Int) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) {
            haloView.visibility = View.GONE
            return
        }
        haloAnim?.cancel()
        haloView.visibility = View.VISIBLE
        val d = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 60f
            setColor(Color.TRANSPARENT)
            setStroke(4, accentColor)
        }
        haloView.background = d
        haloView.alpha = 0.9f
        haloView.scaleX = 0.95f
        haloView.scaleY = 0.95f

        haloAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val f = va.animatedFraction
                haloView.scaleX = 0.95f + f * 0.22f
                haloView.scaleY = 0.95f + f * 0.35f
                haloView.alpha = (1f - f).coerceIn(0f, 1f)
                if (f >= 0.99f) haloView.visibility = View.GONE
            }
            start()
        }
    }

    fun applyBorderTransition(
        ctx: Context,
        target: View,
        targetColors: IntArray,
        cornerPx: Float,
        borderWidthPx: Int,
        isLiquid: Boolean,
        opacityPct: Int,
        nightAmoled: Boolean,
        enableSweep: Boolean
    ) {
        borderSweepAnim?.cancel()
        if (!CapsulePrefs.isExperimentalAnim(ctx) || !enableSweep) {
            currentGlowColors = targetColors
            target.background = SafeSystemBridge.buildCapsuleBackground(
                ctx, targetColors, cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled
            )
            return
        }

        val startCol = currentGlowColors[0]
        val endCol = targetColors[0]
        colorFadeAnim?.cancel()
        colorFadeAnim = ValueAnimator.ofObject(ArgbEvaluator(), startCol, endCol).apply {
            duration = 380L
            addUpdateListener { va ->
                val c = va.animatedValue as Int
                currentGlowColors = intArrayOf(c, targetColors.getOrElse(1) { c }, targetColors.getOrElse(2) { c })
                val bg = SafeSystemBridge.buildCapsuleBackground(
                    ctx, currentGlowColors, cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled
                )
                target.background = bg
            }
            start()
        }
    }

    fun applySquish(ctx: Context, v: View, pressed: Boolean) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        val s = if (pressed) 0.96f else 1f
        v.animate().scaleX(s).scaleY(s).setDuration(110L).start()
    }
}
