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

class FluidGLRenderer(
    private val context: Context,
    private val audio: AudioAnalyzer
) : GLSurfaceView.Renderer {

    companion object {
        private const val SIM_SIZE = 96
        private const val DYE_SIZE = 192
        private const val JACOBI_ITERS = 8
    }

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

    private var timeSec = 0f
    private var lastFrameNs = System.nanoTime()

    private val quadCoords = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)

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

        velFbo = DoubleFbo(SIM_SIZE, SIM_SIZE)
        divFbo = Fbo(SIM_SIZE, SIM_SIZE)
        curlFbo = Fbo(SIM_SIZE, SIM_SIZE)
        pressFbo = DoubleFbo(SIM_SIZE, SIM_SIZE)
        dyeFbo = DoubleFbo(DYE_SIZE, DYE_SIZE)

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
        timeSec += dt

        val bass = audio.bass
        val mid = audio.mid
        val high = audio.high
        val beat = audio.beatPulse
        val playing = audio.isMusicPlaying

        val shapeMode = OverlayPrefs.getShapeMode(context)
        val palette = OverlayPrefs.getPalette(context)
        val opacity = OverlayPrefs.getOpacity(context)

        emitAudioForces(bass, mid, high, beat, playing, shapeMode, palette)

        runCurl()
        runVorticity(dt, 14f + high * 22f)

        runDivergence()
        clearVelocity(pressFbo.read)
        for (i in 0 until JACOBI_ITERS) {
            runPressure()
        }

        runGradSub()

        runAdvect(velFbo, velFbo.read.texId, dt, 0.965f, isVelocity = true)
        runAdvect(dyeFbo, velFbo.read.texId, dt, if (playing) 0.955f else 0.90f, isVelocity = false)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        GLES30.glUseProgram(progDisplay)
        bindTex(progDisplay, "uTexture", dyeFbo.read.texId, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progDisplay, "uOpacity"), opacity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progDisplay, "uGlow"), 0.85f + beat * 0.45f)
        drawQuad(progDisplay)
    }

    private fun emitAudioForces(
        bass: Float,
        mid: Float,
        high: Float,
        beat: Float,
        playing: Boolean,
        shapeMode: Int,
        palette: Int
    ) {
        if (!playing && bass < 0.03f && mid < 0.03f) {
            val angle = timeSec * 0.7f
            val px = 0.5f + 0.14f * cos(angle)
            val py = 0.5f + 0.14f * sin(angle)
            val col = pickColor(palette, timeSec * 0.15f)
            splat(px, py, -sin(angle) * 0.35f, cos(angle) * 0.35f, col[0] * 0.25f, col[1] * 0.25f, col[2] * 0.25f, 0.008f)
            return
        }

        val energy = 0.4f + bass * 1.4f + mid * 0.8f

        when (shapeMode) {
            0 -> {
                for (k in 0 until 2) {
                    val phase = timeSec * (1.8f + mid * 1.5f) + k * Math.PI.toFloat()
                    val r = 0.18f + 0.08f * sin(timeSec * 2.2f + k)
                    val px = 0.5f + r * cos(phase)
                    val py = 0.5f + r * sin(phase)
                    val vx = (-sin(phase) * 2.6f + cos(phase) * bass * 3.0f) * energy
                    val vy = (cos(phase) * 2.6f + sin(phase) * bass * 3.0f) * energy
                    val c = pickColor(palette, timeSec * 0.35f + k * 0.5f)
                    splat(px, py, vx, vy, c[0] * energy, c[1] * energy, c[2] * energy, 0.006f + bass * 0.006f)
                }
                if (beat > 0.35f) {
                    val c = pickColor(palette, timeSec * 0.6f + 0.25f)
                    for (j in 0 until 4) {
                        val a = timeSec * 3f + j * (Math.PI.toFloat() / 2f)
                        splat(0.5f, 0.5f, cos(a) * beat * 5.0f, sin(a) * beat * 5.0f, c[0] * 1.3f, c[1] * 1.3f, c[2] * 1.3f, 0.011f)
                    }
                }
            }
            1 -> {
                val count = 4
                val ringR = 0.22f + bass * 0.08f
                for (i in 0 until count) {
                    val a = timeSec * 1.4f + i * (2f * Math.PI.toFloat() / count)
                    val px = 0.5f + ringR * cos(a)
                    val py = 0.5f + ringR * sin(a)
                    val push = (1.5f + beat * 4.5f)
                    val vx = cos(a) * push - sin(a) * (1.2f + high * 2f)
                    val vy = sin(a) * push + cos(a) * (1.2f + high * 2f)
                    val c = pickColor(palette, timeSec * 0.4f + i * 0.22f)
                    splat(px, py, vx, vy, c[0] * energy, c[1] * energy, c[2] * energy, 0.0055f + beat * 0.005f)
                }
            }
            2 -> {
                val px1 = 0.30f + 0.06f * sin(timeSec * 2.5f)
                val py1 = 0.50f + 0.14f * cos(timeSec * 1.9f)
                val px2 = 0.70f - 0.06f * sin(timeSec * 2.5f)
                val py2 = 0.50f - 0.14f * cos(timeSec * 1.9f)
                val c1 = pickColor(palette, timeSec * 0.3f)
                val c2 = pickColor(palette, timeSec * 0.3f + 0.5f)
                val power = 2.4f + bass * 4.0f
                splat(px1, py1, power, sin(timeSec * 3f) * 1.8f, c1[0] * energy, c1[1] * energy, c1[2] * energy, 0.007f + bass * 0.004f)
                splat(px2, py2, -power, -sin(timeSec * 3f) * 1.8f, c2[0] * energy, c2[1] * energy, c2[2] * energy, 0.007f + bass * 0.004f)
            }
            else -> {
                for (i in 0 until 3) {
                    val px = 0.25f + i * 0.25f + 0.05f * sin(timeSec * 3f + i)
                    val py = 0.16f
                    val vx = sin(timeSec * 4.2f + i * 2f) * (1.2f + high * 2.5f)
                    val vy = (2.8f + bass * 4.5f + beat * 2.5f)
                    val c = pickColor(palette, timeSec * 0.3f + i * 0.18f)
                    splat(px, py, vx, vy, c[0] * energy, c[1] * energy, c[2] * energy, 0.007f + bass * 0.005f)
                }
            }
        }
    }

    private fun pickColor(palette: Int, t: Float): FloatArray {
        val w = (sin(t * 6.2831f) * 0.5f + 0.5f)
        return when (palette) {
            0 -> floatArrayOf(0.10f + 0.25f * w, 0.85f - 0.20f * w, 0.35f + 0.60f * w)
            1 -> floatArrayOf(0.95f - 0.35f * w, 0.18f + 0.45f * w, 0.85f)
            2 -> floatArrayOf(1.00f, 0.25f + 0.55f * w, 0.10f + 0.30f * w)
            else -> floatArrayOf(0.15f + 0.80f * w, 0.45f + 0.45f * (1f - w), 0.95f)
        }
    }

    private fun splat(x: Float, y: Float, vx: Float, vy: Float, r: Float, g: Float, b: Float, radius: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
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
        GLES30.glViewport(0, 0, DYE_SIZE, DYE_SIZE)
        bindTex(progSplat, "uTarget", dyeFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progSplat, "uPoint"), x, y)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(progSplat, "uColor"), r, g, b)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progSplat, "uRadius"), radius * 1.25f)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progSplat, "uIsVelocity"), 0)
        drawQuad(progSplat)
        dyeFbo.swap()
    }

    private fun runCurl() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, curlFbo.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
        GLES30.glUseProgram(progCurl)
        bindTex(progCurl, "uVelocity", velFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progCurl, "uTexelSize"), 1f / SIM_SIZE, 1f / SIM_SIZE)
        drawQuad(progCurl)
    }

    private fun runVorticity(dt: Float, strength: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
        GLES30.glUseProgram(progVorticity)
        bindTex(progVorticity, "uVelocity", velFbo.read.texId, 0)
        bindTex(progVorticity, "uCurl", curlFbo.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progVorticity, "uTexelSize"), 1f / SIM_SIZE, 1f / SIM_SIZE)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progVorticity, "uCurlStrength"), strength)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progVorticity, "uDt"), dt)
        drawQuad(progVorticity)
        velFbo.swap()
    }

    private fun runDivergence() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, divFbo.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
        GLES30.glUseProgram(progDivergence)
        bindTex(progDivergence, "uVelocity", velFbo.read.texId, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progDivergence, "uTexelSize"), 1f / SIM_SIZE, 1f / SIM_SIZE)
        drawQuad(progDivergence)
    }

    private fun runPressure() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pressFbo.write.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
        GLES30.glUseProgram(progPressure)
        bindTex(progPressure, "uPressure", pressFbo.read.texId, 0)
        bindTex(progPressure, "uDivergence", divFbo.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progPressure, "uTexelSize"), 1f / SIM_SIZE, 1f / SIM_SIZE)
        drawQuad(progPressure)
        pressFbo.swap()
    }

    private fun runGradSub() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, velFbo.write.fboId)
        GLES30.glViewport(0, 0, SIM_SIZE, SIM_SIZE)
        GLES30.glUseProgram(progGradSub)
        bindTex(progGradSub, "uPressure", pressFbo.read.texId, 0)
        bindTex(progGradSub, "uVelocity", velFbo.read.texId, 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progGradSub, "uTexelSize"), 1f / SIM_SIZE, 1f / SIM_SIZE)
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
        vec3 col = base.rgb + uColor * splat;
        fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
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
    vec2 coord = clamp(vUv - uDt * vel * uTexelSize * 30.0, vec2(0.01), vec2(0.99));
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
uniform float uGlow;
void main() {
    vec3 c = texture(uTexture, vUv).rgb * uGlow;
    vec2 centered = vUv * 2.0 - 1.0;
    float edgeFade = smoothstep(1.0, 0.65, length(centered));
    c *= edgeFade;
    float lum = max(c.r, max(c.g, c.b));
    float alpha = clamp(lum * 1.25 * uOpacity, 0.0, 1.0);
    fragColor = vec4(c, alpha);
}
"""
