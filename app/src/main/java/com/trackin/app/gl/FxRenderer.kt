package com.trackin.app.gl

import android.content.res.AssetManager
import android.opengl.GLES30.*
import com.trackin.app.Quality
import com.trackin.app.core.Engine
import com.trackin.app.core.Kind
import com.trackin.app.core.Orb
import com.trackin.app.core.Particles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.pow

/** Draws the engine's state over a camera texture. Pass order matches the desktop preview used to design the look. */
class FxRenderer(assets: AssetManager) {
    private val orb = Program(assets, "orb.vert", "orb.frag")
    private val caps = Program(assets, "caps.vert", "caps.frag")
    private val blur = Program(assets, "quad.vert", "blur.frag")
    private val comp = Program(assets, "quad.vert", "composite.frag")
    private val noise: Int
    private val vbo: Int
    private val data = ByteBuffer.allocateDirect(Particles.MAX_CAPS * Particles.STRIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val half: Boolean
    private var fx: Target? = null
    private var b1: Target? = null
    private var b2: Target? = null
    private val nO = Array(4) { "uO[$it]" }; private val nC = Array(4) { "uOC[$it]" }; private val nK = Array(4) { "uOK[$it]" }; private val nS = Array(2) { "uS[$it]" }

    init {
        val ext = glGetString(GL_EXTENSIONS) ?: ""
        half = ext.contains("EXT_color_buffer_half_float") || ext.contains("EXT_color_buffer_float")
        val a = IntArray(1)
        glGenTextures(1, a, 0); noise = a[0]
        // Two channels hold neighbouring slices, so one bilinear fetch gives a full 3D noise sample.
        val n = 256; val s = ByteArray(n * n); var r = 1234567
        for (i in s.indices) { r = r * 1103515245 + 12345; s[i] = (r ushr 16).toByte() }
        val px = ByteBuffer.allocateDirect(n * n * 2)
        for (y in 0 until n) for (x in 0 until n) { px.put(s[((y + 239) and 255) * n + ((x + 37) and 255)]); px.put(s[y * n + x]) }
        px.position(0)
        glBindTexture(GL_TEXTURE_2D, noise); glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, n, n, 0, GL_RG, GL_UNSIGNED_BYTE, px); params(GL_TEXTURE_2D, GL_LINEAR, GL_REPEAT)
        glGenBuffers(1, a, 0); vbo = a[0]
        glBindBuffer(GL_ARRAY_BUFFER, vbo); glBufferData(GL_ARRAY_BUFFER, data.capacity() * 4, null, GL_STREAM_DRAW); glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    private fun make(w: Int, h: Int): Target {
        if (half) { val t = Target(w, h, GL_RGBA16F); if (t.ok) return t; t.delete() }
        return Target(w, h, GL_RGBA8)
    }

    private fun size(w: Int, h: Int) {
        if (fx?.w == w && fx?.h == h) return
        fx?.delete(); b1?.delete(); b2?.delete()
        fx = make(w, h); val k = max(1f, h / 220f)
        b1 = make((w / k).toInt().coerceAtLeast(8), (h / k).toInt().coerceAtLeast(8)); b2 = make(b1!!.w, b1!!.h)
    }

    /** [load]: 0..1 share of the level's cost that is allowed right now. */
    fun draw(e: Engine, cam: Int, map: FloatArray, w: Int, h: Int, q: Quality, load: Float, time: Float) {
        val aspect = w.toFloat() / h
        val on = e.anyActive
        if (on) layer(e, w, h, q, load, time, aspect)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, w, h)
        comp.use(); comp.tex("uCam", 0, cam)
        comp.f("uMap", map[0], map[1], map[2], map[3]); comp.f("uAspect", aspect); comp.i("uOn", if (on) 1 else 0)
        if (on) {
            comp.tex("uFx", 1, fx!!.tex); comp.tex("uBloom", 2, b2!!.tex)
            comp.f("uDim", e.dim); comp.f("uFlash", e.flash); comp.f("uTime", time)
            comp.f("uBloomK", .3f * e.params.bloom); comp.f("uWarp", e.params.warp)
            comp.i("uChroma", if (q.chroma && load > .7f) 1 else 0)
            var n = 0
            val gain = e.params.brightness
            fun light(kind: Int, base: Int, x: Float, y: Float, r: Float, s: Float) {
                if (n >= 4) return
                comp.f(nO[n], x, y, r, s); comp.i(nK[n], kind); val c = LIGHT[base]; comp.f(nC[n], c[0], c[1], c[2]); n++
            }
            val b = e.blast
            if (b.on) light(b.kind.ordinal + 3, b.kind.ordinal, b.x, b.y, b.r * .8f, 2.2f * (1 - b.t) * (1 - b.t) * gain)
            for (o in e.orbs) if (o.active) light(o.kind.ordinal, o.kind.ordinal, o.x, o.y, max(o.r, 1e-3f), o.form * o.energy * gain)
            comp.i("uN", n)
            for (i in 0..1) {
                val s = e.shocks[i]; val t = s.age / s.life
                if (t < 1f) comp.f(nS[i], s.x, s.y, s.size * .55f * (1 - (1 - t).pow(2.2f)), (1 - t) * (1 - t) * s.size) else comp.f(nS[i], 0f, 0f, 0f, 0f)
            }
        }
        fullScreen()
    }

    private fun layer(e: Engine, w: Int, h: Int, q: Quality, load: Float, time: Float, aspect: Float) {
        val k = q.fxScale * load
        size((w * k).toInt().coerceAtLeast(16), (h * k).toInt().coerceAtLeast(16))
        val t = fx!!
        t.begin(); glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT)
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        orb.use(); orb.tex("uNoise", 0, noise)
        orb.f("uAspect", aspect); orb.i("uSteps", max(6, (q.steps * (.5f + .5f * load)).toInt())); orb.i("uOct", q.octaves); orb.f("uTime", time)
        val gain = e.params.brightness
        val b = e.blast
        if (b.on) one(b.kind.ordinal + 3, b.x, b.y, b.r * (1 - (1 - b.t).pow(3)) * 1.15f + .02f, 1f, gain, 0f, b.t, 1.2f)
        for (o in e.orbs) if (o.active && o.form > .004f) body(o, gain)

        val n = e.particles.capCount
        if (n > 0) {
            caps.use(); caps.f("uAspect", aspect); caps.f("uPx", 1f / t.h)
            data.clear(); data.put(e.particles.caps, 0, n * Particles.STRIDE); data.flip()
            glBindBuffer(GL_ARRAY_BUFFER, vbo)
            glBufferData(GL_ARRAY_BUFFER, data.capacity() * 4, null, GL_STREAM_DRAW) // orphan: never wait for the GPU
            glBufferSubData(GL_ARRAY_BUFFER, 0, n * Particles.STRIDE * 4, data)
            attr(0, 4, 0); attr(1, 1, 16); attr(2, 4, 20)
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, n)
            for (i in 0..2) { glVertexAttribDivisor(i, 0); glDisableVertexAttribArray(i) }
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }
        glDisable(GL_BLEND)
        blur.use()
        pass(t, b1!!, 1f, 0f); pass(b1!!, b2!!, 0f, 1f); pass(b2!!, b1!!, 2.2f, 0f); pass(b1!!, b2!!, 0f, 2.2f)
    }

    private fun body(o: Orb, gain: Float) = one(o.kind.ordinal, o.x, o.y, o.r, o.form.coerceAtMost(1f), o.energy * gain, o.spin, 0f, if (o.kind == Kind.PURPLE) 3f else 2.6f)

    private fun one(kind: Int, x: Float, y: Float, r: Float, form: Float, energy: Float, spin: Float, t: Float, ext: Float) {
        orb.i("uKind", kind); orb.f("uOrb", x, y, r); orb.f("uForm", form); orb.f("uEnergy", energy)
        orb.f("uSpin", spin); orb.f("uT", t); orb.f("uExt", ext)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun attr(i: Int, n: Int, off: Int) {
        glEnableVertexAttribArray(i); glVertexAttribPointer(i, n, GL_FLOAT, false, Particles.STRIDE * 4, off); glVertexAttribDivisor(i, 1)
    }

    private fun pass(s: Target, d: Target, x: Float, y: Float) {
        d.begin(); blur.tex("uTex", 0, s.tex); blur.f("uStep", x / d.w, y / d.h); fullScreen()
    }

    private companion object {
        val LIGHT = arrayOf(floatArrayOf(2.1f, .16f, .10f), floatArrayOf(.12f, .62f, 2.1f), floatArrayOf(1.0f, .30f, 2.0f))
    }
}
