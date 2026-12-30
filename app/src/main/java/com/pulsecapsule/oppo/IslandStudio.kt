package com.pulsecapsule.oppo

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils

/** A private, interactive sample. Never writes test notifications into the live event stream. */
class IslandStudio(context: Context, attrs: AttributeSet) : View(context,attrs),
    SharedPreferences.OnSharedPreferenceChangeListener {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Path()
    private val path = Path()
    private val contour = Path()
    private var base: Shader? = null
    private var glow: Shader? = null
    private var wave: Shader? = null
    private var thumb: Shader? = null
    private var body: Drawable? = null
    private var tone = Color.WHITE
    private var expanded = false
    private var progress = 0f
    private var animation: ValueAnimator? = null
    private var radius = 0f
    private var mini = 0f
    private var type = 1f
    private val medium = Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val bars = intArrayOf(5,11,19,9,14,7)
    init {
        isClickable = true
        isFocusable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        CapsulePrefs.prefs(context).registerOnSharedPreferenceChangeListener(this)
        rebuild()
    }
    override fun onDetachedFromWindow() {
        animation?.cancel()
        progress = if (expanded) 1f else 0f
        CapsulePrefs.prefs(context).unregisterOnSharedPreferenceChangeListener(this)
        super.onDetachedFromWindow()
    }
    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when (key) {
            null, CapsulePrefs.KEY_MINI_ISLAND_THEME, CapsulePrefs.KEY_EXP_ISLAND_THEME,
            CapsulePrefs.KEY_FROST, CapsulePrefs.KEY_LIQUID_GLASS, CapsulePrefs.KEY_CAP_CORNER,
            CapsulePrefs.KEY_CAP_OPACITY, CapsulePrefs.KEY_CAP_TEXT_SCALE, CapsulePrefs.KEY_CAP_WIDTH -> rebuild()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        expanded = !expanded
        contentDescription = if (expanded) "Önizlemeyi küçült" else "Önizlemeyi genişlet"
        rebuild()
        animation?.cancel()
        val mode = MotionMode.fromId(CapsulePrefs.getMotionMode(context))
        val spec = CapsuleMotionEngine.resolveBaseSpec(mode)
        val goal = if (expanded) 1f else 0f
        if (CapsuleMotionEngine.isReducedMotion(context) || mode == MotionMode.MINIMAL || !CapsulePrefs.isExperimentalAnim(context)) {
            progress = goal
            invalidate()
        } else {
            animation = ValueAnimator.ofFloat(progress,goal).apply {
                duration = if (expanded) spec.expandDurationMs else 245L
                interpolator = PathInterpolator(.21f,.81f,.19f,1f)
                addUpdateListener { progress = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        return true
    }

    private fun rebuild() {
        val id = if (expanded) CapsulePrefs.getExpIslandTheme(context) else CapsulePrefs.getMiniIslandTheme(context)
        val theme = ThemeRegistry.getIslandTheme(id)
        tone = theme.textPrimary
        radius = CapsulePrefs.getCapCornerDp(context)*d
        mini = CapsulePrefs.getCapWidthDp(context)*d
        type = CapsulePrefs.getCapTextScale(context)/100f
        body = SafeSystemBridge.buildCapsuleBackground(context,theme.borderColors,radius,
            d.toInt().coerceAtLeast(1),CapsulePrefs.isLiquidGlass(context),CapsulePrefs.getCapOpacity(context),
            false,0xff6a8cfa.toInt(),expanded)
        invalidate()
    }

    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        if (w<=0 || h<=0) return
        val x=w.toFloat()
        val y=h.toFloat()
        base = LinearGradient(0f,0f,x,y,intArrayOf(0xff132353.toInt(),0xff454589.toInt(),0xff122240.toInt()),null,Shader.TileMode.CLAMP)
        glow = RadialGradient(x*.24f,y*.19f,x*.58f,0xff18bcbb.toInt(),0x0016e4c7,Shader.TileMode.CLAMP)
        wave = LinearGradient(0f,y*.2f,x*.1f,y,intArrayOf(0xffe9fffc.toInt(),0xff5ed7ec.toInt(),
            0xff6658cc.toInt(),0xff111a40.toInt()),null,Shader.TileMode.CLAMP)
        thumb = LinearGradient(0f,0f,36*d,36*d,0xff85ffdc.toInt(),0xff6373fb.toInt(),Shader.TileMode.CLAMP)
        path.reset()
        path.addRoundRect(0f,0f,x,y,18*d,18*d,Path.Direction.CW)
        shine.reset()
        shine.moveTo(0f,y*.76f)
        shine.cubicTo(x*.38f,y*-.18f,x*.51f,y*1.09f,x,y*.06f)
        contour.set(shine)
        shine.lineTo(x,y); shine.lineTo(0f,y); shine.close()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w=width.toFloat()
        val h=height.toFloat()
        val t=progress
        val cx=w/2
        val cy=h*.437f
        c.save()
        c.clipPath(path)
        p.style=Paint.Style.FILL
        p.color=Color.WHITE
        p.shader=base
        c.drawRect(0f,0f,w,h,p)
        p.shader=glow
        c.drawRect(0f,0f,w,h,p)
        p.shader=wave
        c.drawPath(shine,p)
        p.shader=null
        p.style=Paint.Style.STROKE
        p.strokeWidth=d*.6f
        for (i in 1..6) {
            p.color=ColorUtils.setAlphaComponent(Color.WHITE,92-i*12)
            c.save()
            c.translate(0f,-i*i*d*.65f)
            c.drawPath(contour,p)
            c.restore()
        }
        p.style=Paint.Style.FILL
        val maxW=minOf(w-20*d,342*d)
        val mw=mini.coerceIn(minOf(162*d,maxW),maxW)
        val bw=mw+(maxW-mw)*t
        val bh=minOf(h*.73f,(48f+58*t)*d)
        val left=cx-bw/2
        val top=cy-bh/2
        c.save()
        c.translate(left,top)
        p.color=0x3807112b
        c.drawRoundRect(0f,3*d,bw,bh+4*d,radius,radius,p)
        body?.setBounds(0,0,bw.toInt(),bh.toInt())
        body?.draw(c)
        val icon=(29f+7*t)*d
        c.save()
        c.translate(11*d,(bh-icon)/2-t*20*d)
        p.color=Color.WHITE
        p.shader=thumb
        c.drawRoundRect(0f,0f,icon,icon,9*d,9*d,p)
        p.shader=null
        p.color=0xff0f2544.toInt()
        c.drawCircle(icon/2,icon/2,icon*.27f,p)
        p.color=Color.WHITE
        c.drawCircle(icon/2,icon/2,icon*.07f,p)
        c.restore()
        p.typeface=medium
        p.textAlign=Paint.Align.LEFT
        p.color=tone
        p.textSize=minOf(13f*d*type,(bw-icon-70*d)/5.2f).coerceAtLeast(9*d)
        c.drawText("Gece Mavisi",icon+20*d,bh/2+(4-29*t)*d,p)
        if (t>.35f) {
            p.color=ColorUtils.setAlphaComponent(tone,(185*t).toInt())
            p.textSize=11*d
            c.drawText("Pulse Radio",icon+20*d,bh/2-8*d,p)
            c.drawRoundRect(18*d,bh-38*d,bw-18*d,bh-35*d,2*d,2*d,p)
            p.color=ColorUtils.setAlphaComponent(tone,(255*t).toInt())
            c.drawRoundRect(18*d,bh-38*d,bw*.36f,bh-35*d,2*d,2*d,p)
            c.drawText("01:16",18*d,bh-14*d,p)
            c.drawText("03:48",bw-48*d,bh-14*d,p)
            for (i in -1..1 step 2) {
                val x=bw/2+i*3*d
                c.drawRoundRect(x-1.5f*d,bh-27*d,x+1.5f*d,bh-12*d,d,d,p)
            }
        }
        p.color=tone
        for (i in bars.indices) {
            val x=bw-(36-4*i)*d
            val y=bh/2-20*t*d
            val a=bars[i]*d*.5f
            c.drawRoundRect(x,y-a,x+2*d,y+a,d,d,p)
        }
        c.restore()
        p.textAlign=Paint.Align.CENTER
        p.color=Color.WHITE
        p.textSize=11.5f*d
        c.drawText(if (expanded) "Küçültmek için dokun" else "Genişletmek için dokun",cx,h-12*d,p)
        c.restore()
    }
}
