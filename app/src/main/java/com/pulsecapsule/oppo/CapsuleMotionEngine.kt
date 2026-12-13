package com.pulsecapsule.oppo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.cos
import kotlin.math.exp

private class SpringInterpolator(
    private val damping: Float = 0.68f,
    private val frequency: Float = 1.65f
) : Interpolator {
    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        val decay = exp((-damping * 6.5f * input).toDouble())
        val wave = cos((frequency * Math.PI * 2.0 * input).toDouble())
        return (1.0 - decay * wave).toFloat()
    }
}

class CapsuleMotionEngine {

    private var colorFadeAnim: ValueAnimator? = null
    private var haloAnim: ValueAnimator? = null
    private var currentGlowColor: Int = 0xFF64748B.toInt()
    private var lastBgSignature: String = ""

    fun cancelAll() {
        colorFadeAnim?.cancel()
        haloAnim?.cancel()
        colorFadeAnim = null
        haloAnim = null
        lastBgSignature = ""
    }

    private fun speedMultiplier(ctx: Context): Float {
        return when (CapsulePrefs.getAnimSpeed(ctx)) {
            0 -> 1.40f
            2 -> 0.72f
            else -> 1.0f
        }
    }

    fun animateModeReveal(ctx: Context, target: View, isExpand: Boolean) {
        target.animate().cancel()
        val experimental = CapsulePrefs.isExperimentalAnim(ctx)
        val speedMul = speedMultiplier(ctx)
        val baseDur = if (isExpand) 470L else 390L
        val dur = (baseDur * speedMul).toLong().coerceAtLeast(220L)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) {
            target.pivotX = target.width / 2f
        } else {
            target.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            target.pivotX = (target.measuredWidth / 2f).coerceAtLeast(120f)
        }
        target.pivotY = 0f
        target.alpha = 0.15f
        target.translationY = -10f * density
        target.scaleX = if (experimental) 0.72f else 0.88f
        target.scaleY = if (experimental) 0.64f else 0.86f

        val interp: Interpolator = if (experimental) {
            SpringInterpolator(damping = 0.70f, frequency = if (isExpand) 1.45f else 1.65f)
        } else {
            DecelerateInterpolator(1.8f)
        }

        target.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(dur)
            .setInterpolator(interp)
            .start()

        if (isExpand && target is ViewGroup) {
            staggerChildrenIn(target, speedMul)
        }
    }

    private fun staggerChildrenIn(group: ViewGroup, speedMul: Float) {
        var visibleIdx = 0
        val density = group.resources.displayMetrics.density
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            child.animate().cancel()
            child.alpha = 0f
            child.translationY = 8f * density
            val delay = (visibleIdx * 36L * speedMul).toLong()
            val dur = (240L * speedMul).toLong().coerceAtLeast(140L)
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(dur)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
            visibleIdx++
        }
    }

    fun animateCollapseToDot(ctx: Context, target: View, onEnd: () -> Unit) {
        target.animate().cancel()
        val speedMul = speedMultiplier(ctx)
        val dur = (230L * speedMul).toLong().coerceAtLeast(140L)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) target.pivotX = target.width / 2f
        target.pivotY = 0f

        target.animate()
            .alpha(0f)
            .scaleX(0.58f)
            .scaleY(0.45f)
            .translationY(-8f * density)
            .setDuration(dur)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .setListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                    target.animate().setListener(null)
                    target.alpha = 1f
                    target.scaleX = 1f
                    target.scaleY = 1f
                    target.translationY = 0f
                }
                override fun onAnimationEnd(animation: Animator) {
                    target.animate().setListener(null)
                    target.alpha = 1f
                    target.scaleX = 1f
                    target.scaleY = 1f
                    target.translationY = 0f
                    if (!cancelled) onEnd()
                }
            })
            .start()
    }

    fun animateSwipeNudge(v: View, direction: Int) {
        val density = v.resources.displayMetrics.density
        v.animate().cancel()
        v.translationX = direction * 26f * density
        v.alpha = 0.85f
        v.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(320L)
            .setInterpolator(SpringInterpolator(0.65f, 1.8f))
            .start()
    }

    fun animateTrackPulse(ctx: Context, target: View, artView: View) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        target.animate().cancel()
        target.scaleX = 0.92f
        target.scaleY = 0.92f
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(380L)
            .setInterpolator(SpringInterpolator(0.66f, 1.7f))
            .start()

        artView.animate().cancel()
        artView.scaleX = 0.78f
        artView.scaleY = 0.78f
        artView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(380L)
            .setInterpolator(OvershootInterpolator(1.1f))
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
        haloView.alpha = 0.85f
        haloView.scaleX = 0.95f
        haloView.scaleY = 0.95f

        haloAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val f = va.animatedFraction
                haloView.scaleX = 0.95f + f * 0.22f
                haloView.scaleY = 0.95f + f * 0.34f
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
        enableSweep: Boolean,
        ambientTintColor: Int = 0
    ) {
        val themeId = CapsulePrefs.getThemeId(ctx)
        val endCol = targetColors.firstOrNull() ?: SafeSystemBridge.themeAccentColor(ctx)
        val sig = "${target.id}|$themeId|$endCol|$cornerPx|$borderWidthPx|$isLiquid|$opacityPct|$nightAmoled|$ambientTintColor"
        if (sig == lastBgSignature && target.background != null) return
        lastBgSignature = sig

        val bg = SafeSystemBridge.buildCapsuleBackground(
            ctx, intArrayOf(endCol), cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled, ambientTintColor
        )
        target.background = bg

        if (!CapsulePrefs.isExperimentalAnim(ctx) || !enableSweep || currentGlowColor == endCol) {
            currentGlowColor = endCol
            return
        }

        val startCol = currentGlowColor
        currentGlowColor = endCol
        val bodyDrawable = (bg as? LayerDrawable)?.getDrawable(0) as? GradientDrawable ?: (bg as? GradientDrawable) ?: return
        colorFadeAnim?.cancel()
        colorFadeAnim = ValueAnimator.ofObject(ArgbEvaluator(), startCol, endCol).apply {
            duration = 420L
            addUpdateListener { va ->
                val c = va.animatedValue as Int
                bodyDrawable.setStroke(borderWidthPx, c)
            }
            start()
        }
    }

    fun applySquish(ctx: Context, v: View, pressed: Boolean) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        val s = if (pressed) 0.95f else 1f
        v.animate()
            .scaleX(s)
            .scaleY(s)
            .setDuration(if (pressed) 110L else 220L)
            .setInterpolator(if (pressed) DecelerateInterpolator() else SpringInterpolator(0.72f, 1.8f))
            .start()
    }
}
