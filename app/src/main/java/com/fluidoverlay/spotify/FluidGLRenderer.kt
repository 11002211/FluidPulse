package com.fluidoverlay.spotify

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * High-definition OpenGL ES 3.0 Navier-Stokes Fluid Solver.
 * Key fixes over v1:
 *  1) Hue-preserving max-channel compression prevents RGB from ever washing out to white.
 *  2) Tight splat radii (0.0012 - 0.0032) produce crisp, curling liquid ribbons instead of blurry clouds.
 *  3) Audio-driven phase, spectral flux bursts, and centroid color shifting eliminate repetitive loops.
 */
class FluidGLRenderer(
    private val context: Context,
    private val audio: AudioAnalyzer
) : GLSurfaceView.Renderer {

    private var simSize = 96
    private var dyeSize = 224
    private val jacobiIters = 8

    private lateinit var quadBuffer: FloatBuffer

    private var progSplat = 0
    private var progAdvect = 0
    private var progDivergence = 0
    private var progCurl = 0
    private var progVorticity = 0
    private var progPressure = 0
    private var progGradSub = 0
    private var progDisplay = 0

    private lateinit var velFbo: DoubleFbo
    private lateinit var dyeFbo: DoubleFbo
    private lateinit var divFbo: Fbo
    private lateinit var curlFbo: Fbo
    private lateinit var pressFbo: DoubleFbo

    private var dynamicAngle = 0f
    private var colorPhase = 0f
    private var lastFrameNs = System.nanoTime()
    private var burstSeed = 0.37f

    private val quadCoords = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)

        val highQ = OverlayPrefs.isHighQuality(context)
        simSize = if (highQ) 120 else 96
        dyeSize = if (highQ) 256 else 208

        quadBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(quadCoords)
                position(0)
            }

        progSplat = buildProgram(VERT_SHADER, FRAG_SPLAT)
        progAdvect = buildProgram(VERT_SHADER, FRAG_ADVECT)
        progDivergence = buildProgram(VERT_SHADER, FRAG_DIVERGENCE)
        progCurl = buildProgram(VERT_SHADER, FRAG_CURL)
        progVorticity = buildProgram(VERT_SHADER, FRAG_VORTICITY)
        progPressure = buildProgram(VERT_SHADER, FRAG_PRESSURE)
        progGradSub = buildProgram(VERT_SHADER, FRAG_GRAD_SUB)
        progDisplay = buildProgram(VERT_SHADER, FRAG_DISPLAY)

        velFbo = DoubleFbo(simSize, simSize)
        divFbo = Fbo(simSize, simSize)
        curlFbo = Fbo(simSize, simSize)
        pressFbo = DoubleFbo(simSize, simSize)
        dyeFbo = DoubleFbo(dyeSize, dyeSize)

        clearVelocity(velFbo.read)
        clearVelocity(velFbo.write)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    private var viewW = 1
    private var viewH = 1

    fun updateViewSize(w: Int, h: Int) {
        viewW = maxOf(1, w)
        viewH = maxOf(1, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.008f, 0.033f)
        lastFrameNs = now

        val bass = audio.bass
        val mid = audio.mid
        val high = audio.high
        val beat = audio.beatPulse
        val flux = audio.spectralFlux
        val centroid = audio.spectralCentroid
        val playing = audio.isMusicPlaying

        // Music-driven progression (not a fixed clock loop!)
        val speed = if (playing) (0.6f + mid * 2.6f + flux * 1.8f) else 0.4f
        dynamicAngle += dt * speed
        colorPhase += dt * (0.15f + flux * 0.85f)

        val shapeMode = OverlayPrefs.getShapeMode(context)
        val palette = OverlayPrefs.getPalette(context)
        val opacity = OverlayPrefs.getOpacity(context)
        val turb = OverlayPrefs.getTurbulence(context)

        emitAudioForces(bass, mid, high, beat, flux, centroid, playing, shapeMode, palette)

        runCurl()
        runVorticity(dt, (16f + high * 26f + flux * 12f) * turb)

        runDivergence()
        clearVelocity(pressFbo.read)
        for (i in 0 until jacobiIters) {
            runPressure()
        }

        runGradSub()

        runAdvect(velFbo, velFbo.read.texId, dt, 0.968f, isVelocity = true)
        runAdvect(dyeFbo, velFbo.read.texId, dt, if (playing) 0.922f else 0.88f, isVelocity = false)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        GLES30.glUseProgram(progDisplay)
        bindTex(progDisplay, "uTexture", dyeFbo.read.texId, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progDisplay, "uOpacity"), opacity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progDisplay, "uBeatBoost"), 1.0f + beat * 0.25f)
        drawQuad(progDisplay)
    }

    private fun emitAudioForces(
        bass: Float,
        mid: Float,
        high: Float,
        beat: Float,
        flux: Float,
        centroid: Float,
        playing: Boolean,
        shapeMode: Int,
        palette: Int
    ) {
        if (!playing && bass < 0.03f && mid < 0.03f) {
            // Soft idle glow
            val a = dynamicAngle
            val px = 0.5f + 0.12f * cos(a)
            val py = 0.5f + 0.12f * sin(a)
            val c = pickColor(palette, colorPhase, centroid)
            splat(px, py, -sin(a) * 0.4f, cos(a) * 0.4f, c[0] * 0.35f, c[1] * 0.35f, c[2] * 0.35f, 0.0022f)
            return
        }

        if (beat > 0.45f) {
            burstSeed = Random.nextFloat() * 6.2831f
        }

        val intensity = (0.45f + bass * 0.75f + mid * 0.45f).coerceIn(0.3f, 1.35f)
        val velScale = 1.8f + bass * 3.8f + flux * 2.2f

        when (shapeMode) {
            0 -> {
                // 0: Girdap Bulutsu (Vortex Nebula) - asymmetric swirling ribbons
                for (k in 0 until 2) {
                    val a = dynamicAngle * (1.2f + k * 0.35f) + k * 3.14159f + burstSeed * 0.4f
                    val r = 0.14f + 0.10f * sin(dynamicAngle * 0.7f + mid * 2f + k)
                    val px = 0.5f + r * cos(a)
                    val py = 0.5f + r * sin(a)
                    val vx = (-sin(a) * velScale + cos(a) * bass * 2.5f)
                    val vy = (cos(a) * velScale + sin(a) * bass * 2.5f)
                    val c = pickColor(palette, colorPhase + k * 0.45f, centroid)
                    splat(px, py, vx, vy, c[0] * intensity, c[1] * intensity, c[2] * intensity, 0.0018f + bass * 0.0012f)
                }
            }
            1 -> {
                // 1: Bas Halkası (Beat Halo) - radial shockwaves on kick
                val count = 5
                val ringR = 0.20f + bass * 0.07f
                for (i in 0 until count) {
                    val a = dynamicAngle * 0.8f + i * (6.2831f / count)
                    val px = 0.5f + ringR * cos(a)
                    val py = 0.5f + ringR * sin(a)
                    val push = 1.2f + beat * 4.2f
                    val vx = cos(a) * push - sin(a) * (1.4f + high * 2.4f)
                    val vy = sin(a) * push + cos(a) * (1.4f + high * 2.4f)
                    val c = pickColor(palette, colorPhase + i * 0.18f, centroid)
                    splat(px, py, vx, vy, c[0] * intensity, c[1] * intensity, c[2] * intensity, 0.0016f + beat * 0.0010f)
                }
            }
            2 -> {
                // 2: İkiz Dans (Twin Ribbons)
                val swing = 0.16f * sin(dynamicAngle * 1.1f + mid)
                val px1 = 0.28f + 0.07f * cos(dynamicAngle * 1.4f)
                val py1 = 0.50f + swing
                val px2 = 0.72f - 0.07f * cos(dynamicAngle * 1.4f)
                val py2 = 0.50f - swing
                val c1 = pickColor(palette, colorPhase, centroid)
                val c2 = pickColor(palette, colorPhase + 0.5f, centroid)
                splat(px1, py1, velScale, cos(dynamicAngle * 2f) * 2.0f, c1[0] * intensity, c1[1] * intensity, c1[2] * intensity, 0.0019f + bass * 0.001f)
                splat(px2, py2, -velScale, -cos(dynamicAngle * 2f) * 2.0f, c2[0] * intensity, c2[1] * intensity, c2[2] * intensity, 0.0019f + bass * 0.001f)
            }
            3 -> {
                // 3: Plazma Alevi (Rising Flame)
                for (i in 0 until 3) {
                    val px = 0.28f + i * 0.22f + 0.05f * sin(dynamicAngle * 2.2f + i * 1.7f)
                    val py = 0.16f
                    val vx = sin(dynamicAngle * 3.1f + i * 2.1f) * (1.5f + high * 3.0f)
                    val vy = 2.6f + bass * 4.8f + beat * 2.4f
                    val c = pickColor(palette, colorPhase + i * 0.22f, centroid)
                    splat(px, py, vx, vy, c[0] * intensity, c[1] * intensity, c[2] * intensity, 0.0020f + bass * 0.0012f)
                }
            }
            4 -> {
                // 4: Kaleydoskop (4-Way Symmetry Petals)
                val r = 0.14f + mid * 0.10f
                val a = dynamicAngle * 0.9f
                val dx = r * cos(a)
                val dy = r * sin(a)
                val vx = cos(a + 0.8f) * velScale
                val vy = sin(a + 0.8f) * velScale
                val c1 = pickColor(palette, colorPhase, centroid)
                val c2 = pickColor(palette, colorPhase + 0.33f, centroid)
                splat(0.5f + dx, 0.5f + dy, vx, vy, c1[0] * intensity, c1[1] * intensity, c1[2] * intensity, 0.0016f)
                splat(0.5f - dx, 0.5f - dy, -vx, -vy, c1[0] * intensity, c1[1] * intensity, c1[2] * intensity, 0.0016f)
                splat(0.5f - dy, 0.5f + dx, -vy, vx, c2[0] * intensity, c2[1] * intensity, c2[2] * intensity, 0.0016f)
                splat(0.5f + dy, 0.5f - dx, vy, -vx, c2[0] * intensity, c2[1] * intensity, c2[2] * intensity, 0.0016f)
            }
            5 -> {
                // 5: Yıldırım Patlaması (Starburst)
                val rays = if (beat > 0.35f) 6 else 2
                for (i in 0 until rays) {
                    val a = burstSeed + i * (6.2831f / rays) + dynamicAngle * 0.5f
                    val c = pickColor(palette, colorPhase + i * 0.16f, centroid)
                    val speed = 2.0f + beat * 5.2f + high * 1.8f
                    splat(0.5f + 0.05f * cos(a), 0.5f + 0.05f * sin(a), cos(a) * speed, sin(a) * speed, c[0] * intensity, c[1] * intensity, c[2] * intensity, 0.0015f + beat * 0.0012f)
                }
            }
            else -> {
                // 6: Serbest Kaos (Organic Flux)
                val px = 0.5f + 0.24f * sin(dynamicAngle * 1.3f + flux)
                val py = 0.5f + 0.24f * cos(dynamicAngle * 1.7f - bass)
                val a = burstSeed + high * 4.0f
                val c = pickColor(palette, colorPhase + flux * 0.3f, centroid)
                splat(px, py, cos(a) * velScale * 1.3f, sin(a) * velScale * 1.3f, c[0] * intensity, c[1] * intensity, c[2] * intensity, 0.0020f + flux * 0.001f)
            }
        }
    }

    private fun pickColor(palette: Int, t: Float, centroid: Float): FloatArray {
        val w = (sin(t * 6.2831f) * 0.5f + 0.5f)
        return when (palette) {
            0 -> floatArrayOf(0.05f + 0.15f * w, 0.95f - 0.15f * w, 0.35f + 0.65f * w) // Spotify Neon
            1 -> floatArrayOf(0.95f - 0.40f * w, 0.08f + 0.15f * w, 0.85f + 0.15f * w) // Siberpunk Pembe-Mor
            2 -> floatArrayOf(1.00f, 0.18f + 0.62f * w, 0.04f + 0.12f * w)              // Lav & Güneş
            3 -> floatArrayOf(0.05f + 0.15f * w, 0.45f + 0.50f * (1f - w), 1.00f)        // Derin Okyanus
            4 -> floatArrayOf(0.10f + 0.60f * w, 0.95f - 0.55f * w, 0.45f + 0.50f * w)   // Aurora
            5 -> floatArrayOf(0.55f + 0.45f * w, 1.00f, 0.05f + 0.15f * (1f - w))        // Zehirli Asit
            6 -> hsvToRgb((t % 1.0f + 1.0f) % 1.0f, 0.95f, 1.0f)                         // Gökkuşağı Spektrum
            else -> hsvToRgb((centroid * 0.85f + t * 0.25f) % 1.0f, 0.95f, 1.0f)         // Şarkı Frekansına Göre
        }
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
        val i = (h * 6f).toInt()
        val f = h * 6f - i
        val p = v * (1f - s)
        val q = v * (1f - f * s)
        val t = v * (1f - (1f - f) * s)
        return when (i % 6) {
            0 -> floatArrayOf(v, t, p)
            1 -> floatArrayOf(q, v, p)
            2 -> floatArrayOf(p, v, t)
            3 -> floatArrayOf(p, q, v)
            4 -> floatArrayOf(t, p, v)
            else -> floatArrayOf(v, p, q)
        }
    }

    private fun splat(x: Float, y: Float, vx: Float, vy: Float, r: Float, g: Float, b: Float, radius: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(progSplat)
        bindTex(progSplat, "uTarget", velFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progSplat, "uPoint"), x, y)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progSplat, "uColor"), vx, vy, 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uRadius"), radius)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progSplat, "uIsVelocity"), 1)
        drawQuad(progSplat)
        velFbo.swap()

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, dyeFbo.write.fboId)
        GLES30.glViewport(0, 0, dyeSize, dyeSize)
        bindTex(progSplat, "uTarget", dyeFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progSplat, "uPoint"), x, y)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progSplat, "uColor"), r, g, b)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uRadius"), radius * 1.15f)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progSplat, "uIsVelocity"), 0)
        drawQuad(progSplat)
        dyeFbo.swap()
    }

    private fun runCurl() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, curlFbo.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glUseProgram(progCurl)
        bindTex(progCurl, "uVelocity", velFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progCurl, "uTexelSize"), 1f / simSize, 1f / simSize)
        drawQuad(progCurl)
    }

    private fun runVorticity(dt: Float, strength: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glUseProgram(progVorticity)
        bindTex(progVorticity, "uVelocity", velFbo.read.texId, 0)
        bindTex(progVorticity, "uCurl", curlFbo.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progVorticity, "uTexelSize"), 1f / simSize, 1f / simSize)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progVorticity, "uCurlStrength"), strength)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progVorticity, "uDt"), dt)
        drawQuad(progVorticity)
        velFbo.swap()
    }

    private fun runDivergence() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, divFbo.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glUseProgram(progDivergence)
        bindTex(progDivergence, "uVelocity", velFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progDivergence, "uTexelSize"), 1f / simSize, 1f / simSize)
        drawQuad(progDivergence)
    }

    private fun runPressure() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pressFbo.write.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glUseProgram(progPressure)
        bindTex(progPressure, "uPressure", pressFbo.read.texId, 0)
        bindTex(progPressure, "uDivergence", divFbo.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progPressure, "uTexelSize"), 1f / simSize, 1f / simSize)
        drawQuad(progPressure)
        pressFbo.swap()
    }

    private fun runGradSub() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, simSize, simSize)
        GLES30.glUseProgram(progGradSub)
        bindTex(progGradSub, "uPressure", pressFbo.read.texId, 0)
        bindTex(progGradSub, "uVelocity", velFbo.read.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progGradSub, "uTexelSize"), 1f / simSize, 1f / simSize)
        drawQuad(progGradSub)
        velFbo.swap()
    }

    private fun runAdvect(target: DoubleFbo, velTexId: Int, dt: Float, dissipation: Float, isVelocity: Boolean) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.write.fboId)
        GLES30.glViewport(0, 0, target.width, target.height)
        GLES30.glUseProgram(progAdvect)
        bindTex(progAdvect, "uVelocity", velTexId, 0)
        bindTex(progAdvect, "uSource", target.read.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progAdvect, "uTexelSize"), 1f / target.width, 1f / target.height)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progAdvect, "uDt"), dt)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progAdvect, "uDissipation"), dissipation)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progAdvect, "uIsVelocity"), if (isVelocity) 1 else 0)
        drawQuad(progAdvect)
        target.swap()
    }

    private fun clearVelocity(fbo: Fbo) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo.fboId)
        GLES30.glViewport(0, 0, fbo.width, fbo.height)
        GLES30.glClearColor(0.5f, 0.5f, 0.5f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    private fun bindTex(prog: Int, name: String, texId: Int, unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, name), unit)
    }

    private fun drawQuad(prog: Int) {
        val loc = GLES30.glGetAttribLocation(prog, "aPos")
        GLES30.glEnableVertexAttribArray(loc)
        GLES30.glVertexAttribPointer(loc, 2, GLES30.GL_FLOAT, false, 0, quadBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun buildProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        return s
    }

    private class Fbo(val width: Int, val height: Int) {
        val texId: Int
        val fboId: Int

        init {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            texId = tex[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)

            val fbo = IntArray(1)
            GLES30.glGenFramebuffers(1, fbo, 0)
            fboId = fbo[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texId, 0)
        }
    }

    private class DoubleFbo(val width: Int, val height: Int) {
        var read = Fbo(width, height)
        var write = Fbo(width, height)
        fun swap() {
            val tmp = read
            read = write
            write = tmp
        }
    }
}

private const val VERT_SHADER = """#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

private const val ENCODE_HELPERS = """
const float MAX_VAL = 8.0;
vec2 decodeV(vec2 c) { return (c - 0.5) * 2.0 * MAX_VAL; }
vec2 encodeV(vec2 v) { return clamp(v / MAX_VAL, -1.0, 1.0) * 0.5 + 0.5; }
float decodeS(float c) { return (c - 0.5) * 2.0 * MAX_VAL; }
float encodeS(float s) { return clamp(s / MAX_VAL, -1.0, 1.0) * 0.5 + 0.5; }
"""

private const val FRAG_SPLAT = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTarget;
uniform vec2 uPoint;
uniform vec3 uColor;
uniform float uRadius;
uniform int uIsVelocity;
$ENCODE_HELPERS
void main() {
    vec2 p = vUv - uPoint;
    float splat = exp(-dot(p, p) / uRadius);
    vec4 base = texture(uTarget, vUv);
    if (uIsVelocity == 1) {
        vec2 vel = decodeV(base.xy) + uColor.xy * splat;
        fragColor = vec4(encodeV(vel), 0.5, 1.0);
    } else {
        // Hue-preserving compression: prevents RGB from ever washing out to white!
        vec3 col = mix(base.rgb, uColor, clamp(splat * 0.60, 0.0, 1.0)) + uColor * splat * 0.35;
        float maxC = max(col.r, max(col.g, col.b));
        if (maxC > 1.0) {
            col /= maxC;
        }
        fragColor = vec4(col, 1.0);
    }
}
"""

private const val FRAG_ADVECT = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uVelocity;
uniform sampler2D uSource;
uniform vec2 uTexelSize;
uniform float uDt;
uniform float uDissipation;
uniform int uIsVelocity;
$ENCODE_HELPERS
void main() {
    vec2 vel = decodeV(texture(uVelocity, vUv).xy);
    vec2 coord = clamp(vUv - uDt * vel * uTexelSize * 36.0, vec2(0.01), vec2(0.99));
    vec4 res = texture(uSource, coord);
    if (uIsVelocity == 1) {
        vec2 v = decodeV(res.xy) * uDissipation;
        fragColor = vec4(encodeV(v), 0.5, 1.0);
    } else {
        fragColor = vec4(res.rgb * uDissipation, 1.0);
    }
}
"""

private const val FRAG_CURL = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uVelocity;
uniform vec2 uTexelSize;
$ENCODE_HELPERS
void main() {
    float L = decodeV(texture(uVelocity, vUv - vec2(uTexelSize.x, 0.0)).xy).y;
    float R = decodeV(texture(uVelocity, vUv + vec2(uTexelSize.x, 0.0)).xy).y;
    float T = decodeV(texture(uVelocity, vUv + vec2(0.0, uTexelSize.y)).xy).x;
    float B = decodeV(texture(uVelocity, vUv - vec2(0.0, uTexelSize.y)).xy).x;
    float curl = 0.5 * (R - L - T + B);
    fragColor = vec4(encodeS(curl), 0.5, 0.5, 1.0);
}
"""

private const val FRAG_VORTICITY = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uVelocity;
uniform sampler2D uCurl;
uniform vec2 uTexelSize;
uniform float uCurlStrength;
uniform float uDt;
$ENCODE_HELPERS
void main() {
    float L = abs(decodeS(texture(uCurl, vUv - vec2(uTexelSize.x, 0.0)).x));
    float R = abs(decodeS(texture(uCurl, vUv + vec2(uTexelSize.x, 0.0)).x));
    float T = abs(decodeS(texture(uCurl, vUv + vec2(0.0, uTexelSize.y)).x));
    float B = abs(decodeS(texture(uCurl, vUv - vec2(0.0, uTexelSize.y)).x));
    float C = decodeS(texture(uCurl, vUv).x);

    vec2 force = 0.5 * vec2(T - B, L - R);
    force /= (length(force) + 0.0001);
    force *= uCurlStrength * C;

    vec2 vel = decodeV(texture(uVelocity, vUv).xy) + force * uDt;
    fragColor = vec4(encodeV(vel), 0.5, 1.0);
}
"""

private const val FRAG_DIVERGENCE = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uVelocity;
uniform vec2 uTexelSize;
$ENCODE_HELPERS
void main() {
    float L = decodeV(texture(uVelocity, vUv - vec2(uTexelSize.x, 0.0)).xy).x;
    float R = decodeV(texture(uVelocity, vUv + vec2(uTexelSize.x, 0.0)).xy).x;
    float T = decodeV(texture(uVelocity, vUv + vec2(0.0, uTexelSize.y)).xy).y;
    float B = decodeV(texture(uVelocity, vUv - vec2(0.0, uTexelSize.y)).xy).y;
    float div = 0.5 * (R - L + T - B);
    fragColor = vec4(encodeS(div), 0.5, 0.5, 1.0);
}
"""

private const val FRAG_PRESSURE = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uPressure;
uniform sampler2D uDivergence;
uniform vec2 uTexelSize;
$ENCODE_HELPERS
void main() {
    float L = decodeS(texture(uPressure, vUv - vec2(uTexelSize.x, 0.0)).x);
    float R = decodeS(texture(uPressure, vUv + vec2(uTexelSize.x, 0.0)).x);
    float T = decodeS(texture(uPressure, vUv + vec2(0.0, uTexelSize.y)).x);
    float B = decodeS(texture(uPressure, vUv - vec2(0.0, uTexelSize.y)).x);
    float div = decodeS(texture(uDivergence, vUv).x);
    float p = (L + R + B + T - div) * 0.25;
    fragColor = vec4(encodeS(p), 0.5, 0.5, 1.0);
}
"""

private const val FRAG_GRAD_SUB = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uPressure;
uniform sampler2D uVelocity;
uniform vec2 uTexelSize;
$ENCODE_HELPERS
void main() {
    float L = decodeS(texture(uPressure, vUv - vec2(uTexelSize.x, 0.0)).x);
    float R = decodeS(texture(uPressure, vUv + vec2(uTexelSize.x, 0.0)).x);
    float T = decodeS(texture(uPressure, vUv + vec2(0.0, uTexelSize.y)).x);
    float B = decodeS(texture(uPressure, vUv - vec2(0.0, uTexelSize.y)).x);
    vec2 vel = decodeV(texture(uVelocity, vUv).xy) - 0.5 * vec2(R - L, T - B);
    fragColor = vec4(encodeV(vel), 0.5, 1.0);
}
"""

private const val FRAG_DISPLAY = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uTexture;
uniform float uOpacity;
uniform float uBeatBoost;
void main() {
    vec3 c = texture(uTexture, vUv).rgb;
    // Contrast curve keeps ribbons sharp and prevents milky center
    c = pow(c, vec3(1.18)) * uBeatBoost;
    float maxC = max(c.r, max(c.g, c.b));
    if (maxC > 1.0) {
        c /= maxC;
    }
    vec2 centered = vUv * 2.0 - 1.0;
    float edgeFade = smoothstep(1.0, 0.70, length(centered));
    c *= edgeFade;
    float alpha = clamp(max(c.r, max(c.g, c.b)) * 1.15 * uOpacity, 0.0, 1.0);
    fragColor = vec4(c, alpha);
}
"""
