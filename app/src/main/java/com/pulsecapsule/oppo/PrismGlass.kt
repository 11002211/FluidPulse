package com.pulsecapsule.oppo

import android.graphics.*
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** All shaders are built once per size. No frame buffers or screen capture. */
class PrismGlass(
    private val spec: IslandThemeSpec,
    private val radius: Float,
    private val rim: Float,
    private val opacity: Int,
    private val accent: Int,
    private val frost: Int,
    private val art: Bitmap? = null
) : Drawable() {
    private val area = RectF()
    private val edge = RectF()
    // Average a small copy of album artwork, then let GPU filtering interpolate
    // between cells. Only the cover is sampled, never the screen under the overlay.
    private val album = if (art != null && spec.isAdaptiveAlbum && !art.isRecycled) runCatching {
        val copy = Bitmap.createScaledBitmap(requireNotNull(art),24,24,true)
        val readable = if (copy.config == Bitmap.Config.HARDWARE) copy.copy(Bitmap.Config.ARGB_8888,false) else copy
        val pixels = IntArray(24*24)
        readable.getPixels(pixels,0,24,0,0,24,24)
        val field = Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        val spread = 1+frost/20
        for (y in 0..7) for (x in 0..7) {
            var r=0; var g=0; var b=0; var n=0
            for (j in -spread..spread) for (i in -spread..spread) {
                val sample = pixels[(3*y+1+j).coerceIn(0,23)*24+(3*x+1+i).coerceIn(0,23)]
                r += Color.red(sample)
                g += Color.green(sample)
                b += Color.blue(sample)
                n++
            }
            field.setPixel(x,y,Color.rgb(r/n,g/n,b/n))
        }
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 62
            shader = BitmapShader(field,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
        }
    }.getOrNull() else null
    private val paints = Array(5) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private var corner = radius
    private fun tint(c: Int, a: Int) = ColorUtils.setAlphaComponent(c, a.coerceIn(0, 255))
    private fun mix(a: Int, b: Int, f: Float) = ColorUtils.blendARGB(a,b,f)
    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        area.set(bounds)
        edge.set(area)
        edge.inset(rim/2, rim/2)
        val w = area.width()
        val h = area.height()
        corner = minOf(radius, h/2, w/2)
        album?.shader?.setLocalMatrix(Matrix().apply {
            setScale(w/8f,w/8f)
            postTranslate(0f,(h-w)/2)
        })
        val c = spec.borderColors.first()
        val a = if (spec.isAdaptiveAlbum && accent != 0) accent else c
        val b = spec.borderColors.last()
        val white = Color.WHITE
        val alpha = (if (spec.isLight) 153 else 147) + (opacity - 15) * 3 / 4 + frost / 3
        val ice = if (spec.isLight) 0xffebf9ff.toInt() else 0xff27425a.toInt()
        val top = mix(spec.topColor, ice, .34f)
        val bottom = mix(spec.botColor, a, if (spec.isAdaptiveAlbum) .18f else .09f)
        paints[0].shader = LinearGradient(0f,0f,w*.18f,h,
            intArrayOf(tint(top,alpha+12), tint(spec.botColor,alpha),tint(bottom,alpha+19)),
            floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
        paints[1].shader = RadialGradient(w*.06f,h*1.12f,w*.56f,
            tint(a,if (spec.isAdaptiveAlbum) 86 else 56),tint(a,0),Shader.TileMode.CLAMP)
        paints[2].shader = RadialGradient(w*.98f,-h*.16f,w*.49f,
            tint(b,70),tint(b,0),Shader.TileMode.CLAMP)
        paints[3].shader = LinearGradient(0f,0f,0f,h,
            intArrayOf(tint(white,74),tint(white,13),0x00ffffff,0x00ffffff,tint(white,29)),
            floatArrayOf(0f,.10f,.38f,.86f,1f),Shader.TileMode.CLAMP)
        paints[4].apply {
            style = Paint.Style.STROKE
            strokeWidth = rim
            shader = LinearGradient(0f,0f,w,h,intArrayOf(
                tint(white,232),tint(mix(white,a,.4f),145),tint(white,34),
                tint(b,111),tint(white,207)),null,Shader.TileMode.CLAMP)
        }
    }
    override fun draw(canvas: Canvas) {
        if (area.isEmpty) return
        canvas.drawRoundRect(area,corner,corner,paints[0])
        album?.let { canvas.drawRoundRect(area,corner,corner,it) }
        for (i in 1..3) canvas.drawRoundRect(area,corner,corner,paints[i])
        canvas.drawRoundRect(edge,corner-rim/2,corner-rim/2,paints[4])
    }
    override fun getOutline(outline: Outline) { outline.setRoundRect(bounds,corner) }
    override fun setAlpha(alpha: Int) { paints.forEach { it.alpha = alpha }; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paints.forEach { it.colorFilter = filter }; invalidateSelf() }
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
