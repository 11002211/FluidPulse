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
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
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

    private data class SpringKey(val view: View, val prop: DynamicAnimation.ViewProperty)

    private val activeAnimators = CopyOnWriteArrayList<Animator>()
    private val activeSprings = ConcurrentHashMap<SpringKey, SpringAnimation>()
    private val activeViews = CopyOnWriteArrayList<View>()
    private var windowSnapAnimator: ValueAnimator? = null
    private var colorFadeAnim: ValueAnimator? = null
    private var haloAnim: ValueAnimator? = null
    private var currentGlowColor: Int = 0xFF64748B.toInt()
    private var lastBgSignature: String = ""

    private fun trackView(v: View) {
        if (!activeViews.contains(v)) {
            activeViews.add(v)
        }
    }

    private fun trackAnimator(anim: Animator) {
        activeAnimators.add(anim)
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                activeAnimators.remove(animation)
            }
            override fun onAnimationCancel(animation: Animator) {
                activeAnimators.remove(animation)
            }
        })
    }

    private fun launchSpring(
        view: View,
        prop: DynamicAnimation.ViewProperty,
        finalPos: Float,
        stiffness: Float,
        dampingRatio: Float
    ) {
        val key = SpringKey(view, prop)
        try { activeSprings.remove(key)?.cancel() } catch (_: Exception) {}
        val spring = SpringAnimation(view, prop, finalPos).apply {
            spring = SpringForce(finalPos).apply {
                this.stiffness = stiffness
                this.dampingRatio = dampingRatio
            }
            addEndListener { anim, _, _, _ ->
                if (activeSprings[key] === anim) activeSprings.remove(key)
            }
        }
        activeSprings[key] = spring
        spring.start()
    }

    fun cancelAll(root: View? = null) {
        try { windowSnapAnimator?.cancel() } catch (_: Exception) {}
        windowSnapAnimator = null
        for (sp in activeSprings.values.toList()) {
            try { sp.cancel() } catch (_: Exception) {}
        }
        activeSprings.clear()
        for (anim in activeAnimators.toList()) {
            try { anim.cancel() } catch (_: Exception) {}
        }
        activeAnimators.clear()
        colorFadeAnim?.cancel()
        haloAnim?.cancel()
        colorFadeAnim = null
        haloAnim = null
        for (v in activeViews.toList()) {
            try {
                v.animate().setListener(null).cancel()
                v.clearAnimation()
            } catch (_: Exception) {}
        }
        activeViews.clear()
        lastBgSignature = ""
        if (root != null) cancelViewAnimsRecursive(root)
    }

    private fun cancelViewAnimsRecursive(v: View) {
        v.animate().setListener(null).cancel()
        v.clearAnimation()
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                cancelViewAnimsRecursive(v.getChildAt(i))
            }
        }
    }

    private fun speedMultiplier(ctx: Context): Float {
        return when (CapsulePrefs.getAnimSpeed(ctx)) {
            0 -> 1.30f
            2 -> 0.78f
            else -> 1.0f
        }
    }

    fun animateModeReveal(ctx: Context, target: View, isExpand: Boolean) {
        trackView(target)
        target.animate().setListener(null).cancel()
        val experimental = CapsulePrefs.isExperimentalAnim(ctx)
        val speedMul = speedMultiplier(ctx)
        // Tasarım hedefleri: Küçük açılma 190ms (160-210), Büyük açılma 240ms (210-260)
        val baseDur = if (isExpand) 240L else 190L
        val dur = (baseDur * speedMul).toLong().coerceIn(130L, 320L)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) {
            target.pivotX = target.width / 2f
        } else {
            target.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            target.pivotX = (target.measuredWidth / 2f).coerceAtLeast(120f)
        }
        target.pivotY = 0f
        target.alpha = 0.2f
        target.translationY = -8f * density
        target.scaleX = if (experimental) 0.78f else 0.90f
        target.scaleY = if (experimental) 0.70f else 0.88f

        if (experimental) {
            val stiffness = ((if (isExpand) 360f else 440f) / speedMul).coerceIn(220f, 650f)
            val damping = if (isExpand) 0.72f else 0.68f
            target.animate()
                .alpha(1f)
                .setDuration((dur * 0.7f).toLong().coerceAtLeast(100L))
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            launchSpring(target, DynamicAnimation.SCALE_X, 1f, stiffness, damping)
            launchSpring(target, DynamicAnimation.SCALE_Y, 1f, stiffness, damping)
            launchSpring(target, DynamicAnimation.TRANSLATION_Y, 0f, stiffness, damping)
        } else {
            target.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(DecelerateInterpolator(1.8f))
                .start()
        }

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
            trackView(child)
            child.animate().setListener(null).cancel()
            child.alpha = 0f
            child.translationY = 6f * density
            val delay = (visibleIdx * 26L * speedMul).toLong()
            val dur = (200L * speedMul).toLong().coerceIn(140L, 260L)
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
        trackView(target)
        target.animate().setListener(null).cancel()
        val speedMul = speedMultiplier(ctx)
        // Tasarım hedefi: Kapanma 175ms (150-190ms)
        val dur = (175L * speedMul).toLong().coerceIn(130L, 240L)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) target.pivotX = target.width / 2f
        target.pivotY = 0f

        target.animate()
            .alpha(0f)
            .scaleX(0.62f)
            .scaleY(0.50f)
            .translationY(-6f * density)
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
        trackView(v)
        val density = v.resources.displayMetrics.density
        v.animate().setListener(null).cancel()
        v.translationX = direction * 20f * density
        v.alpha = 0.88f
        v.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(190L)
            .setInterpolator(SpringInterpolator(0.70f, 1.8f))
            .start()
    }

    fun animateTrackPulse(ctx: Context, target: View, artView: View) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        trackView(target)
        trackView(artView)
        target.animate().setListener(null).cancel()
        target.scaleX = 0.94f
        target.scaleY = 0.94f
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210L)
            .setInterpolator(SpringInterpolator(0.70f, 1.7f))
            .start()

        artView.animate().setListener(null).cancel()
        artView.scaleX = 0.84f
        artView.scaleY = 0.84f
        artView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210L)
            .setInterpolator(OvershootInterpolator(1.05f))
            .start()
    }

    fun triggerPulseHalo(ctx: Context, haloView: View, accentColor: Int) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) {
            haloView.visibility = View.GONE
            return
        }
        trackView(haloView)
        haloAnim?.cancel()
        haloView.visibility = View.VISIBLE
        val d = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 60f
            setColor(Color.TRANSPARENT)
            setStroke(4, accentColor)
        }
        haloView.background = d
        haloView.alpha = 0.80f
        haloView.scaleX = 0.95f
        haloView.scaleY = 0.95f

        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 350L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val f = va.animatedFraction
                haloView.scaleX = 0.95f + f * 0.20f
                haloView.scaleY = 0.95f + f * 0.30f
                haloView.alpha = (1f - f).coerceIn(0f, 1f)
                if (f >= 0.99f) haloView.visibility = View.GONE
            }
        }
        haloAnim = anim
        trackAnimator(anim)
        anim.start()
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
        val isExpanded = target.id == R.id.layoutExpanded
        val islandId = if (isExpanded) CapsulePrefs.getExpIslandTheme(ctx) else CapsulePrefs.getMiniIslandTheme(ctx)
        val islandSpec = ThemeRegistry.getIslandTheme(islandId)
        val endCol = targetColors.firstOrNull() ?: SafeSystemBridge.themeAccentColor(ctx)
        val sig = "${target.id}|$islandId|$endCol|$cornerPx|$borderWidthPx|$isLiquid|$opacityPct|$nightAmoled|$ambientTintColor"
        if (sig == lastBgSignature && target.background != null) return
        lastBgSignature = sig

        val bg = SafeSystemBridge.buildCapsuleBackground(
            ctx, intArrayOf(endCol), cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled, ambientTintColor, isExpanded
        )
        target.background = bg

        if (!CapsulePrefs.isExperimentalAnim(ctx) || !enableSweep || !islandSpec.isAdaptiveAlbum || currentGlowColor == endCol) {
            currentGlowColor = endCol
            return
        }

        val startCol = currentGlowColor
        currentGlowColor = endCol
        val bodyDrawable = (bg as? LayerDrawable)?.getDrawable(0) as? GradientDrawable ?: (bg as? GradientDrawable) ?: return
        colorFadeAnim?.cancel()
        val anim = ValueAnimator.ofObject(ArgbEvaluator(), startCol, endCol).apply {
            duration = 220L
            addUpdateListener { va ->
                val c = va.animatedValue as Int
                bodyDrawable.setStroke(borderWidthPx, c)
            }
        }
        colorFadeAnim = anim
        trackAnimator(anim)
        anim.start()
    }

    fun applySquish(ctx: Context, v: View, pressed: Boolean) {
        if (!CapsulePrefs.isExperimentalAnim(ctx)) return
        trackView(v)
        val s = if (pressed) 0.94f else 1f
        if (pressed) {
            v.animate()
                .scaleX(s)
                .scaleY(s)
                .setDuration(95L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            launchSpring(v, DynamicAnimation.SCALE_X, 1f, SpringForce.STIFFNESS_MEDIUM, SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY)
            launchSpring(v, DynamicAnimation.SCALE_Y, 1f, SpringForce.STIFFNESS_MEDIUM, SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY)
        }
    }

    fun animateWindowSnap(
        wm: android.view.WindowManager,
        root: View,
        params: android.view.WindowManager.LayoutParams,
        targetX: Int,
        targetY: Int,
        onComplete: () -> Unit
    ) {
        try { windowSnapAnimator?.cancel() } catch (_: Exception) {}
        val startX = params.x
        val startY = params.y
        if (startX == targetX && startY == targetY) {
            onComplete()
            return
        }
        var wasCanceled = false
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = SpringInterpolator(damping = 0.74f, frequency = 1.4f)
            addUpdateListener { va ->
                val f = va.animatedFraction
                params.x = startX + ((targetX - startX) * f).toInt()
                params.y = startY + ((targetY - startY) * f).toInt()
                try {
                    if (root.isAttachedToWindow) wm.updateViewLayout(root, params)
                } catch (_: Exception) {}
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    wasCanceled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    if (windowSnapAnimator === animation) windowSnapAnimator = null
                    if (!wasCanceled) onComplete()
                }
            })
        }
        windowSnapAnimator = anim
        trackAnimator(anim)
        anim.start()
    }
}
