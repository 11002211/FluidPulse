package com.pulsecapsule.oppo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.view.ViewOutlineProvider
import androidx.core.view.doOnPreDraw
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
import java.util.concurrent.atomic.AtomicLong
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

enum class MorphStyle {
    SOFT_EXPAND,
    ORGANIC_CLIP,
    FADE_ONLY,
    STAGED_MORPH
}

data class MotionSpec(
    val mode: MotionMode,
    val morphStyle: MorphStyle,
    val isTablet: Boolean,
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

/**
 * Thread-safe pure-JVM generation tracker ensuring stale animation callbacks
 * never overwrite or complete a newer transition on the same view target.
 */
class MotionGenerationTracker {
    private val counter = AtomicLong(0L)
    private val tokens = ConcurrentHashMap<Int, Long>()

    fun nextToken(targetKey: Int): Long {
        val tok = counter.incrementAndGet()
        tokens[targetKey] = tok
        return tok
    }

    fun invalidate(targetKey: Int): Long = nextToken(targetKey)

    fun isCurrent(targetKey: Int, token: Long): Boolean = tokens[targetKey] == token

    fun clear() {
        tokens.clear()
    }
}

class CapsuleMotionEngine {

    private data class SpringKey(val view: View, val prop: DynamicAnimation.ViewProperty)

    private val activeAnimators = CopyOnWriteArrayList<Animator>()
    private val activeSprings = ConcurrentHashMap<SpringKey, SpringAnimation>()
    private val clipAnimatorsByKey = ConcurrentHashMap<Int, ValueAnimator>()
    private val activeViews = CopyOnWriteArrayList<View>()
    private val bgSignatureByKey = ConcurrentHashMap<Int, String>()
    private val genTracker = MotionGenerationTracker()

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

        fun isTabletContext(ctx: Context): Boolean {
            return try {
                ctx.resources.configuration.smallestScreenWidthDp >= 600
            } catch (_: Exception) {
                false
            }
        }

        fun resolveBaseSpec(mode: MotionMode, isTablet: Boolean = false): MotionSpec {
            val base = when (mode) {
                MotionMode.BALANCED -> MotionSpec(
                    mode = MotionMode.BALANCED,
                    morphStyle = MorphStyle.SOFT_EXPAND,
                    isTablet = false,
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
                    miniStartScaleX = 0.94f,
                    miniStartScaleY = 0.96f,
                    expandStartScaleX = 0.92f,
                    expandStartScaleY = 0.90f,
                    collapseEndScaleX = 0.92f,
                    collapseEndScaleY = 0.90f,
                    revealOffsetDp = -5f,
                    expandOffsetDp = -9f,
                    haloDurationMs = 320L
                )
                MotionMode.FLUID -> MotionSpec(
                    mode = MotionMode.FLUID,
                    morphStyle = MorphStyle.ORGANIC_CLIP,
                    isTablet = false,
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
                    miniStartScaleX = 0.93f,
                    miniStartScaleY = 0.95f,
                    expandStartScaleX = 0.90f,
                    expandStartScaleY = 0.88f,
                    collapseEndScaleX = 0.90f,
                    collapseEndScaleY = 0.88f,
                    revealOffsetDp = -6f,
                    expandOffsetDp = -12f,
                    haloDurationMs = 420L
                )
                MotionMode.MINIMAL -> MotionSpec(
                    mode = MotionMode.MINIMAL,
                    morphStyle = MorphStyle.FADE_ONLY,
                    isTablet = false,
                    revealDurationMs = 145L,
                    expandDurationMs = 175L,
                    collapseFadeMs = 0L,
                    collapseShellMs = 135L,
                    staggerStepMs = 0L,
                    stiffness = 500f,
                    dampingRatio = 1.0f,
                    useSpring = false,
                    useStagger = false,
                    useHalo = false,
                    miniStartScaleX = 1.0f,
                    miniStartScaleY = 1.0f,
                    expandStartScaleX = 1.0f,
                    expandStartScaleY = 1.0f,
                    collapseEndScaleX = 1.0f,
                    collapseEndScaleY = 1.0f,
                    revealOffsetDp = -2f,
                    expandOffsetDp = -3f,
                    haloDurationMs = 0L
                )
                MotionMode.DYNAMIC -> MotionSpec(
                    mode = MotionMode.DYNAMIC,
                    morphStyle = MorphStyle.STAGED_MORPH,
                    isTablet = false,
                    revealDurationMs = 260L,
                    expandDurationMs = 345L,
                    collapseFadeMs = 95L,
                    collapseShellMs = 210L,
                    staggerStepMs = 32L,
                    stiffness = 380f,
                    dampingRatio = 0.70f,
                    useSpring = true,
                    useStagger = true,
                    useHalo = true,
                    miniStartScaleX = 0.90f,
                    miniStartScaleY = 0.94f,
                    expandStartScaleX = 0.88f,
                    expandStartScaleY = 0.84f,
                    collapseEndScaleX = 0.88f,
                    collapseEndScaleY = 0.84f,
                    revealOffsetDp = -7f,
                    expandOffsetDp = -14f,
                    haloDurationMs = 380L
                )
            }
            if (!isTablet || mode == MotionMode.MINIMAL) return base
            return base.copy(
                isTablet = true,
                revealDurationMs = (base.revealDurationMs * 1.10f).toLong(),
                expandDurationMs = (base.expandDurationMs * 1.12f).toLong(),
                collapseShellMs = (base.collapseShellMs * 1.08f).toLong(),
                revealOffsetDp = base.revealOffsetDp * 1.35f,
                expandOffsetDp = base.expandOffsetDp * 1.40f,
                dampingRatio = (base.dampingRatio + 0.04f).coerceAtMost(0.96f)
            )
        }

        /**
         * Pure-JVM effective policy resolver used by runtime and unit tests alike.
         */
        fun resolveEffectiveSpec(
            mode: MotionMode,
            reducedMotion: Boolean,
            enhancedEnabled: Boolean,
            speedPreset: Int,
            isTablet: Boolean
        ): MotionSpec {
            if (reducedMotion) return resolveBaseSpec(MotionMode.MINIMAL, isTablet = false)
            val base = resolveBaseSpec(mode, isTablet = isTablet)
            val mul = when (speedPreset) {
                0 -> 1.25f
                2 -> 0.82f
                else -> 1.0f
            }
            return base.copy(
                revealDurationMs = (base.revealDurationMs * mul).toLong().coerceIn(110L, 480L),
                expandDurationMs = (base.expandDurationMs * mul).toLong().coerceIn(140L, 580L),
                collapseFadeMs = if (base.collapseFadeMs > 0L) (base.collapseFadeMs * mul).toLong().coerceIn(60L, 190L) else 0L,
                collapseShellMs = (base.collapseShellMs * mul).toLong().coerceIn(110L, 380L),
                staggerStepMs = if (enhancedEnabled && base.useStagger) (base.staggerStepMs * mul).toLong().coerceIn(16L, 60L) else 0L,
                stiffness = (base.stiffness / mul).coerceIn(200f, 650f),
                useSpring = enhancedEnabled && base.useSpring,
                useStagger = base.useStagger && mode != MotionMode.MINIMAL,
                useHalo = enhancedEnabled && base.useHalo,
                morphStyle = if (!enhancedEnabled && base.morphStyle == MorphStyle.STAGED_MORPH) {
                    MorphStyle.SOFT_EXPAND
                } else {
                    base.morphStyle
                }
            )
        }
    }

    private fun viewKey(v: View): Int = System.identityHashCode(v)

    private fun resolveSpec(ctx: Context): MotionSpec {
        return resolveEffectiveSpec(
            mode = MotionMode.fromId(CapsulePrefs.getMotionMode(ctx)),
            reducedMotion = isReducedMotion(ctx),
            enhancedEnabled = CapsulePrefs.isExperimentalAnim(ctx),
            speedPreset = CapsulePrefs.getAnimSpeed(ctx),
            isTablet = isTabletContext(ctx)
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

    private fun cancelSpringsForView(v: View) {
        val keysToCancel = activeSprings.keys.filter { it.view === v }
        for (key in keysToCancel) {
            try { activeSprings.remove(key)?.cancel() } catch (_: Exception) {}
        }
    }

    private fun resetViewVisualState(v: View) {
        v.alpha = 1f
        v.scaleX = 1f
        v.scaleY = 1f
        v.translationX = 0f
        v.translationY = 0f
        try { v.clipBounds = null } catch (_: Exception) {}
    }

    /**
     * Cancels ViewPropertyAnimator, SpringAnimation, and clip morph animators
     * targeting [view] (and optionally its children), bumps generation tokens so
     * stale callbacks are ignored, and optionally restores clean visual state.
     */
    fun cancelForView(view: View, recursive: Boolean = true, resetVisuals: Boolean = true) {
        val key = viewKey(view)
        genTracker.invalidate(key)
        cancelSpringsForView(view)
        try { clipAnimatorsByKey.remove(key)?.cancel() } catch (_: Exception) {}
        try {
            view.animate().setListener(null).cancel()
            view.clearAnimation()
        } catch (_: Exception) {}
        if (resetVisuals) resetViewVisualState(view)
        if (recursive && view is ViewGroup) {
            for (i in 0 until view.childCount) {
                cancelForView(view.getChildAt(i), recursive = true, resetVisuals = resetVisuals)
            }
        }
    }

    fun evictViewCache(view: View) {
        bgSignatureByKey.remove(viewKey(view))
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                evictViewCache(view.getChildAt(i))
            }
        }
    }

    private fun launchSpring(
        view: View,
        prop: DynamicAnimation.ViewProperty,
        finalPos: Float,
        stiffness: Float,
        dampingRatio: Float,
        expectedToken: Long? = null
    ) {
        val vKey = viewKey(view)
        val key = SpringKey(view, prop)
        try { activeSprings.remove(key)?.cancel() } catch (_: Exception) {}
        val spring = SpringAnimation(view, prop, finalPos).apply {
            spring = SpringForce(finalPos).apply {
                this.stiffness = stiffness
                this.dampingRatio = dampingRatio
            }
            addEndListener { anim, _, _, _ ->
                if (activeSprings[key] === anim) activeSprings.remove(key)
                if (expectedToken != null && !genTracker.isCurrent(vKey, expectedToken)) {
                    return@addEndListener
                }
            }
        }
        activeSprings[key] = spring
        spring.start()
    }

    fun cancelAll(root: View? = null) {
        genTracker.clear()
        try { windowSnapAnimator?.cancel() } catch (_: Exception) {}
        windowSnapAnimator = null
        for (sp in activeSprings.values.toList()) {
            try { sp.cancel() } catch (_: Exception) {}
        }
        activeSprings.clear()
        for (ca in clipAnimatorsByKey.values.toList()) {
            try { ca.cancel() } catch (_: Exception) {}
        }
        clipAnimatorsByKey.clear()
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
                resetViewVisualState(v)
            } catch (_: Exception) {}
        }
        activeViews.clear()
        bgSignatureByKey.clear()
        if (root != null) cancelForView(root, recursive = true, resetVisuals = true)
    }

    // A single clock owns the shell aperture, content reveal and settling.
    // Resize via a rounded outline rather than remeasuring the window on each frame.
    fun animateModeReveal(ctx: Context, target: View, isExpand: Boolean) {
        morph(ctx,target,isExpand,false) {}
    }

    fun animateCollapseToDot(ctx: Context, target: View, onEnd: () -> Unit) {
        morph(ctx,target,target.id == R.id.layoutExpanded,true,onEnd)
    }

    private fun morph(ctx: Context, v: View, expanded: Boolean, closing: Boolean, done: () -> Unit) {
        cancelForView(v)
        val spec = resolveSpec(ctx)
        val key = viewKey(v)
        val token = genTracker.nextToken(key)
        trackView(v)
        val simple = spec.morphStyle == MorphStyle.FADE_ONLY || !CapsulePrefs.isExperimentalAnim(ctx)
        if (!closing) v.alpha = 0f
        v.doOnPreDraw {
            if (!genTracker.isCurrent(key,token)) return@doOnPreDraw
            val oldOutline = v.outlineProvider
            val wasClipped = v.clipToOutline
            val w = v.width
            val h = v.height
            val d = v.resources.displayMetrics.density
            val startW = minOf(w.toFloat(), (if (expanded && !closing) CapsulePrefs.getCapWidthDp(ctx) else 56)*d)
            val startH = minOf(h.toFloat(), (if (expanded && !closing) 46 else 22)*d)
            var side = 0
            var bottom = h
            val radius = CapsulePrefs.getCapCornerDp(ctx)*d
            val outline = object : ViewOutlineProvider() {
                override fun getOutline(view: View, out: Outline) {
                    out.setRoundRect(side,0,w-side,bottom,minOf(radius,bottom/2f))
                }
            }
            if (!simple) {
                v.outlineProvider = outline
                v.clipToOutline = true
            }
            val group = (v as? ExpandedIsland)?.getChildAt(0) as? ViewGroup
            val children = if (!simple && expanded && spec.useStagger && group != null) {
                (0 until group.childCount).map { group.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            } else emptyList()
            val curve = when(spec.mode) {
                MotionMode.FLUID -> android.view.animation.PathInterpolator(.21f,.78f,.20f,1f)
                MotionMode.DYNAMIC -> android.view.animation.PathInterpolator(.27f,.88f,.18f,1f)
                else -> android.view.animation.PathInterpolator(.25f,.55f,.15f,1f)
            }
            val anim = ValueAnimator.ofFloat(0f,1f).apply {
                duration = when {
                    simple -> 115L
                    closing -> 205L
                    expanded -> spec.expandDurationMs.coerceAtLeast(310L)
                    else -> spec.revealDurationMs.coerceAtLeast(240L)
                }
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener {
                    val t = it.animatedFraction
                    val raw = if (closing) 1f-t else t
                    val x = curve.getInterpolation(raw)
                    val delay = if (spec.mode == MotionMode.DYNAMIC) .16f else .045f
                    val y = curve.getInterpolation(((raw-delay)/(1f-delay)).coerceIn(0f,1f))
                    v.alpha = if (simple) raw else (raw*3.5f).coerceAtMost(1f)
                    if (!simple) {
                        side = ((w-startW)*.5f*(1f-x)).toInt()
                        bottom = (startH+(h-startH)*y).toInt()
                        v.invalidateOutline()
                        val elastic = if (spec.mode == MotionMode.DYNAMIC) .035f else .013f
                        v.scaleX = .95f+.05f*x
                        v.scaleY = 1f - (1f-y)*.09f + elastic*kotlin.math.sin(raw*3.141593f)
                        v.translationY = -d*5f*(1f-y)
                    }
                    children.forEachIndexed { i, child ->
                        val f = ((raw-i.coerceAtMost(6)*.042f)/.60f).coerceIn(0f,1f)
                        child.alpha = f
                        child.translationY = d*8f*(1f-curve.getInterpolation(f))
                    }
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var aborted = false
                    override fun onAnimationCancel(animation: Animator) { aborted = true }
                    override fun onAnimationEnd(animation: Animator) {
                        clipAnimatorsByKey.remove(key,this@apply)
                        v.outlineProvider = oldOutline
                        v.clipToOutline = wasClipped
                        children.forEach { it.alpha = 1f; it.translationY = 0f }
                        resetViewVisualState(v)
                        if (!aborted && genTracker.isCurrent(key,token)) done()
                    }
                })
            }
            clipAnimatorsByKey[key] = anim
            anim.start()
        }
    }

    fun animateSwipeNudge(v: View, direction: Int) {
        cancelForView(v, recursive = false, resetVisuals = false)
        trackView(v)
        val density = v.resources.displayMetrics.density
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
        cancelForView(target, recursive = false, resetVisuals = false)
        cancelForView(artView, recursive = false, resetVisuals = false)
        trackView(target)
        trackView(artView)
        target.scaleX = 0.96f
        target.scaleY = 0.96f
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(SpringInterpolator(0.74f, 1.5f))
            .start()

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
        val key = viewKey(target)
        val isExpanded = target.id == R.id.layoutExpanded
        val islandId = if (isExpanded) CapsulePrefs.getExpIslandTheme(ctx) else CapsulePrefs.getMiniIslandTheme(ctx)
        val islandSpec = ThemeRegistry.getIslandTheme(islandId)
        val endCol = targetColors.firstOrNull() ?: SafeSystemBridge.themeAccentColor(ctx)
        val cover = if (islandSpec.isAdaptiveAlbum && enableSweep) CapsuleStateBus.albumArt else null
        val sig = "${cover?.generationId}|${CapsulePrefs.frost(ctx)}|$key|$islandId|$endCol|$cornerPx|$borderWidthPx|$isLiquid|$opacityPct|$nightAmoled|$ambientTintColor"
        if (sig == bgSignatureByKey[key] && target.background != null) return
        bgSignatureByKey[key] = sig

        val bg = SafeSystemBridge.buildCapsuleBackground(
            ctx, intArrayOf(endCol), cornerPx, borderWidthPx, isLiquid, opacityPct, nightAmoled, ambientTintColor, isExpanded, cover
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
        cancelSpringsForView(v)
        v.animate().setListener(null).cancel()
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
        wm: com.pulsecapsule.oppo.overlay.OverlayWindowController,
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
                    if (root.isAttachedToWindow) wm.updateLayout(root, params)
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
