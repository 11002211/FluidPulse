package com.pulsecapsule.oppo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.provider.Settings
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
    private val damping: Float = 0.72f,
    private val frequency: Float = 1.50f
) : Interpolator {
    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        val decay = exp((-damping * 6.5f * input).toDouble())
        val wave = cos((frequency * Math.PI * 2.0 * input).toDouble())
        return (1.0 - decay * wave).toFloat()
    }
}

enum class MotionMode(val id: Int, val label: String) {
    BALANCED(0, "Dengeli"),
    FLUID(1, "Akıcı"),
    MINIMAL(2, "Sade"),
    DYNAMIC(3, "Dinamik");

    companion object {
        fun fromId(id: Int): MotionMode = values().firstOrNull { it.id == id } ?: BALANCED
    }
}

data class MotionSpec(
    val mode: MotionMode,
    val revealDurationMs: Long,
    val expandDurationMs: Long,
    val collapseFadeMs: Long,
    val collapseShellMs: Long,
    val staggerStepMs: Long,
    val stiffness: Float,
    val dampingRatio: Float,
    val useSpring: Boolean,
    val useStagger: Boolean,
    val useHalo: Boolean,
    val miniStartScaleX: Float,
    val miniStartScaleY: Float,
    val expandStartScaleX: Float,
    val expandStartScaleY: Float,
    val collapseEndScaleX: Float,
    val collapseEndScaleY: Float,
    val revealOffsetDp: Float,
    val expandOffsetDp: Float,
    val haloDurationMs: Long
)

class CapsuleMotionEngine {

    private data class SpringKey(val view: View, val prop: DynamicAnimation.ViewProperty)

    private val activeAnimators = CopyOnWriteArrayList<Animator>()
    private val activeSprings = ConcurrentHashMap<SpringKey, SpringAnimation>()
    private val activeViews = CopyOnWriteArrayList<View>()
    private val bgSignatureByView = ConcurrentHashMap<Int, String>()
    private var windowSnapAnimator: ValueAnimator? = null
    private var colorFadeAnim: ValueAnimator? = null
    private var haloAnim: ValueAnimator? = null
    private var haloDrawable: GradientDrawable? = null
    private var currentGlowColor: Int = 0xFF64748B.toInt()

    companion object {
        fun modeLabel(modeId: Int): String = MotionMode.fromId(modeId).label

        fun isReducedMotion(ctx: Context): Boolean {
            return try {
                if (!ValueAnimator.areAnimatorsEnabled()) return true
                val scale = Settings.Global.getFloat(
                    ctx.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                )
                scale <= 0f
            } catch (_: Exception) {
                false
            }
        }

        fun resolveBaseSpec(mode: MotionMode): MotionSpec {
            return when (mode) {
                MotionMode.BALANCED -> MotionSpec(
                    mode = MotionMode.BALANCED,
                    revealDurationMs = 240L,
                    expandDurationMs = 310L,
                    collapseFadeMs = 95L,
                    collapseShellMs = 195L,
                    staggerStepMs = 28L,
                    stiffness = 340f,
                    dampingRatio = 0.84f,
                    useSpring = false,
                    useStagger = true,
                    useHalo = false,
                    miniStartScaleX = 0.88f,
                    miniStartScaleY = 0.94f,
                    expandStartScaleX = 0.84f,
                    expandStartScaleY = 0.78f,
                    collapseEndScaleX = 0.86f,
                    collapseEndScaleY = 0.82f,
                    revealOffsetDp = -5f,
                    expandOffsetDp = -9f,
                    haloDurationMs = 320L
                )
                MotionMode.FLUID -> MotionSpec(
                    mode = MotionMode.FLUID,
                    revealDurationMs = 280L,
                    expandDurationMs = 360L,
                    collapseFadeMs = 110L,
                    collapseShellMs = 225L,
                    staggerStepMs = 34L,
                    stiffness = 280f,
                    dampingRatio = 0.78f,
                    useSpring = true,
                    useStagger = true,
                    useHalo = true,
                    miniStartScaleX = 0.86f,
                    miniStartScaleY = 0.92f,
                    expandStartScaleX = 0.80f,
                    expandStartScaleY = 0.72f,
                    collapseEndScaleX = 0.82f,
                    collapseEndScaleY = 0.78f,
                    revealOffsetDp = -6f,
                    expandOffsetDp = -12f,
                    haloDurationMs = 420L
                )
                MotionMode.MINIMAL -> MotionSpec(
                    mode = MotionMode.MINIMAL,
                    revealDurationMs = 150L,
                    expandDurationMs = 185L,
                    collapseFadeMs = 0L,
                    collapseShellMs = 140L,
                    staggerStepMs = 0L,
                    stiffness = 500f,
                    dampingRatio = 1.0f,
                    useSpring = false,
                    useStagger = false,
                    useHalo = false,
                    miniStartScaleX = 0.97f,
                    miniStartScaleY = 0.98f,
                    expandStartScaleX = 0.96f,
                    expandStartScaleY = 0.96f,
                    collapseEndScaleX = 0.96f,
                    collapseEndScaleY = 0.96f,
                    revealOffsetDp = -2f,
                    expandOffsetDp = -4f,
                    haloDurationMs = 0L
                )
                MotionMode.DYNAMIC -> MotionSpec(
                    mode = MotionMode.DYNAMIC,
                    revealDurationMs = 250L,
                    expandDurationMs = 330L,
                    collapseFadeMs = 90L,
                    collapseShellMs = 205L,
                    staggerStepMs = 30L,
                    stiffness = 380f,
                    dampingRatio = 0.68f,
                    useSpring = true,
                    useStagger = true,
                    useHalo = true,
                    miniStartScaleX = 0.82f,
                    miniStartScaleY = 0.90f,
                    expandStartScaleX = 0.76f,
                    expandStartScaleY = 0.68f,
                    collapseEndScaleX = 0.78f,
                    collapseEndScaleY = 0.72f,
                    revealOffsetDp = -7f,
                    expandOffsetDp = -14f,
                    haloDurationMs = 380L
                )
            }
        }
    }

    private fun speedMultiplier(ctx: Context): Float {
        return when (CapsulePrefs.getAnimSpeed(ctx)) {
            0 -> 1.25f
            2 -> 0.82f
            else -> 1.0f
        }
    }

    private fun resolveSpec(ctx: Context): MotionSpec {
        if (isReducedMotion(ctx)) {
            return resolveBaseSpec(MotionMode.MINIMAL)
        }
        val mode = MotionMode.fromId(CapsulePrefs.getMotionMode(ctx))
        val base = resolveBaseSpec(mode)
        val mul = speedMultiplier(ctx)
        val enhanced = CapsulePrefs.isExperimentalAnim(ctx)
        return base.copy(
            revealDurationMs = (base.revealDurationMs * mul).toLong().coerceIn(110L, 420L),
            expandDurationMs = (base.expandDurationMs * mul).toLong().coerceIn(140L, 520L),
            collapseFadeMs = if (base.collapseFadeMs > 0L) (base.collapseFadeMs * mul).toLong().coerceIn(60L, 180L) else 0L,
            collapseShellMs = (base.collapseShellMs * mul).toLong().coerceIn(110L, 340L),
            staggerStepMs = if (enhanced && base.useStagger) (base.staggerStepMs * mul).toLong().coerceIn(16L, 55L) else 0L,
            stiffness = (base.stiffness / mul).coerceIn(200f, 650f),
            useSpring = enhanced && base.useSpring,
            useStagger = base.useStagger && mode != MotionMode.MINIMAL,
            useHalo = enhanced && base.useHalo
        )
    }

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
        bgSignatureByView.clear()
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

    fun animateModeReveal(ctx: Context, target: View, isExpand: Boolean) {
        trackView(target)
        target.animate().setListener(null).cancel()
        val spec = resolveSpec(ctx)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) {
            target.pivotX = target.width / 2f
        } else {
            target.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            target.pivotX = (target.measuredWidth / 2f).coerceAtLeast(120f)
        }
        target.pivotY = 0f

        val startScaleX = if (isExpand) spec.expandStartScaleX else spec.miniStartScaleX
        val startScaleY = if (isExpand) spec.expandStartScaleY else spec.miniStartScaleY
        val startOffsetY = (if (isExpand) spec.expandOffsetDp else spec.revealOffsetDp) * density
        val dur = if (isExpand) spec.expandDurationMs else spec.revealDurationMs

        target.alpha = if (spec.mode == MotionMode.MINIMAL) 0.35f else 0.12f
        target.translationY = startOffsetY
        target.scaleX = startScaleX
        target.scaleY = startScaleY

        if (spec.useSpring) {
            target.animate()
                .alpha(1f)
                .setDuration((dur * 0.68f).toLong().coerceAtLeast(95L))
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            launchSpring(target, DynamicAnimation.SCALE_X, 1f, spec.stiffness, spec.dampingRatio)
            launchSpring(target, DynamicAnimation.SCALE_Y, 1f, spec.stiffness * (if (isExpand) 0.94f else 1.06f), spec.dampingRatio)
            launchSpring(target, DynamicAnimation.TRANSLATION_Y, 0f, spec.stiffness, spec.dampingRatio.coerceAtLeast(0.72f))
        } else {
            val interp = if (spec.mode == MotionMode.MINIMAL) DecelerateInterpolator(1.3f) else DecelerateInterpolator(2.0f)
            target.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(interp)
                .start()
        }

        if (isExpand && spec.useStagger && target is ViewGroup) {
            staggerChildrenIn(target, spec)
        } else if (target is ViewGroup) {
            resetChildrenImmediate(target)
        }
    }

    private fun resetChildrenImmediate(group: ViewGroup) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            child.animate().setListener(null).cancel()
            child.alpha = 1f
            child.translationY = 0f
        }
    }

    private fun staggerChildrenIn(group: ViewGroup, spec: MotionSpec) {
        var visibleIdx = 0
        val density = group.resources.displayMetrics.density
        val stepMs = spec.staggerStepMs.coerceAtLeast(0L)
        val childDur = (spec.expandDurationMs * 0.72f).toLong().coerceIn(130L, 280L)
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            trackView(child)
            child.animate().setListener(null).cancel()
            child.alpha = 0f
            child.translationY = 5f * density
            val delay = visibleIdx * stepMs
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(childDur)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
            visibleIdx++
        }
    }

    fun animateCollapseToDot(ctx: Context, target: View, onEnd: () -> Unit) {
        trackView(target)
        target.animate().setListener(null).cancel()
        val spec = resolveSpec(ctx)
        val density = ctx.resources.displayMetrics.density

        if (target.width > 0) target.pivotX = target.width / 2f
        target.pivotY = 0f

        val isExpandedGroup = target.id == R.id.layoutExpanded && target is ViewGroup
        val contentFadeDelay = if (isExpandedGroup && spec.collapseFadeMs > 0L) spec.collapseFadeMs else 0L

        if (isExpandedGroup && spec.collapseFadeMs > 0L) {
            val group = target as ViewGroup
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                trackView(child)
                child.animate().setListener(null).cancel()
                child.animate()
                    .alpha(0f)
                    .translationY(-3f * density)
                    .setDuration(spec.collapseFadeMs)
                    .setInterpolator(AccelerateInterpolator(1.2f))
                    .start()
            }
        }

        target.animate()
            .alpha(0f)
            .scaleX(spec.collapseEndScaleX)
            .scaleY(spec.collapseEndScaleY)
            .translationY(-4f * density)
            .setStartDelay(contentFadeDelay / 2L)
            .setDuration(spec.collapseShellMs)
            .setInterpolator(AccelerateInterpolator(1.35f))
            .setListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                    target.animate().setListener(null)
                    target.alpha = 1f
                    target.scaleX = 1f
                    target.scaleY = 1f
                    target.translationY = 0f
                    if (target is ViewGroup) resetChildrenImmediate(target)
                }
                override fun onAnimationEnd(animation: Animator) {
                    target.animate().setListener(null)
                    target.alpha = 1f
                    target.scaleX = 1f
                    target.scaleY = 1f
                    target.translationY = 0f
                    if (target is ViewGroup) resetChildrenImmediate(target)
                    if (!cancelled) onEnd()
                }
            })
            .start()
    }

    fun animateSwipeNudge(v: View, direction: Int) {
        trackView(v)
        val density = v.resources.displayMetrics.density
        v.animate().setListener(null).cancel()
        v.translationX = direction * 18f * density
        v.alpha = 0.90f
        v.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(210L)
            .setInterpolator(SpringInterpolator(0.74f, 1.55f))
            .start()
    }

    fun animateTrackPulse(ctx: Context, target: View, artView: View) {
        val spec = resolveSpec(ctx)
        if (spec.mode == MotionMode.MINIMAL) return
        trackView(target)
        trackView(artView)
        target.animate().setListener(null).cancel()
        target.scaleX = 0.96f
        target.scaleY = 0.96f
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(SpringInterpolator(0.74f, 1.5f))
            .start()

        artView.animate().setListener(null).cancel()
        artView.scaleX = 0.88f
        artView.scaleY = 0.88f
        artView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(OvershootInterpolator(0.95f))
            .start()
    }

    fun triggerPulseHalo(ctx: Context, haloView: View, accentColor: Int) {
        val spec = resolveSpec(ctx)
        if (!spec.useHalo) {
            haloView.visibility = View.GONE
            return
        }
        trackView(haloView)
        haloAnim?.cancel()
        haloView.visibility = View.VISIBLE
        val d = haloDrawable ?: GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 60f
            setColor(Color.TRANSPARENT)
        }.also { haloDrawable = it }
        d.setStroke(4, accentColor)
        if (haloView.background !== d) haloView.background = d
        haloView.alpha = 0.72f
        haloView.scaleX = 0.96f
        haloView.scaleY = 0.96f

        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = spec.haloDurationMs.coerceAtLeast(240L)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { va ->
                val f = va.animatedFraction
                haloView.scaleX = 0.96f + f * 0.16f
                haloView.scaleY = 0.96f + f * 0.24f
                haloView.alpha = ((1f - f) * 0.72f).coerceIn(0f, 1f)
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
        if (sig == bgSignatureByView[target.id] && target.background != null) return
        bgSignatureByView[target.id] = sig

        val bg = SafeSystemBridge.buildCapsuleBackground(
            ctx, intArrayOf(endCol), cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled, ambientTintColor, isExpanded
        )
        target.background = bg

        val spec = resolveSpec(ctx)
        if (!spec.useHalo || !enableSweep || !islandSpec.isAdaptiveAlbum || currentGlowColor == endCol) {
            currentGlowColor = endCol
            return
        }

        val startCol = currentGlowColor
        currentGlowColor = endCol
        val bodyDrawable = (bg as? LayerDrawable)?.getDrawable(0) as? GradientDrawable ?: (bg as? GradientDrawable) ?: return
        colorFadeAnim?.cancel()
        val anim = ValueAnimator.ofObject(ArgbEvaluator(), startCol, endCol).apply {
            duration = 240L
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
        val spec = resolveSpec(ctx)
        if (spec.mode == MotionMode.MINIMAL) return
        trackView(v)
        val s = if (pressed) 0.95f else 1f
        if (pressed) {
            v.animate()
                .scaleX(s)
                .scaleY(s)
                .setDuration(90L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else if (spec.useSpring) {
            launchSpring(v, DynamicAnimation.SCALE_X, 1f, spec.stiffness, spec.dampingRatio.coerceAtLeast(0.68f))
            launchSpring(v, DynamicAnimation.SCALE_Y, 1f, spec.stiffness, spec.dampingRatio.coerceAtLeast(0.68f))
        } else {
            v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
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
            interpolator = SpringInterpolator(damping = 0.76f, frequency = 1.4f)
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
