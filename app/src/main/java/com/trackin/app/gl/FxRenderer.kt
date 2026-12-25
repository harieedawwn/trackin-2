package com.trackin.app.gl

import android.content.res.AssetManager
import android.opengl.GLES30.*
import com.trackin.app.Quality
import com.trackin.app.core.Engine
import com.trackin.app.core.HandPose
import com.trackin.app.core.Kind
import com.trackin.app.core.Orb
import com.trackin.app.core.Particles
import com.trackin.app.core.View3D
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
    private val cut = Program(assets, "quad.vert", "rift.frag")
    private val flame = Program(assets, "quad.vert", "fire.frag")
    private var fluid: Fluid? = null
    private var burning = false
    private val assetsRef = assets
    private val noise: Int
    private val vbo: Int
    private val data = ByteBuffer.allocateDirect(Particles.MAX_CAPS * Particles.STRIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val half: Boolean
    private var fx: Target? = null
    private var b1: Target? = null
    private var b2: Target? = null
    private val nO = Array(6) { "uO[$it]" }; private val nC = Array(6) { "uOC[$it]" }; private val nK = Array(6) { "uOK[$it]" }; private val nS = Array(4) { "uS[$it]" }
    private var rt: Target? = null
    private var hand: Target? = null
    private val fr = FloatArray(13); private val ca = FloatArray(3)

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
    fun draw(e: Engine, dt: Float, view: View3D, pose: HandPose, cam: Int, map: FloatArray, w: Int, h: Int, q: Quality, load: Float, time: Float) {
        val aspect = w.toFloat() / h
        val on = e.anyActive
        if (e.fire.alive && half) {
            val f = fluid ?: Fluid(assetsRef, ::make) { p, src, from, n, t, a -> capsules(p, src, from, n, t, a) }.also { fluid = it }
            if (!burning) { burning = true; if (f.ready) f.clear() }
            f.step(e.fire, dt, time, aspect, if (load < .6f) Quality.LOW else q, noise)
        } else burning = false
        if (on) layer(e, view, w, h, q, load, time, aspect)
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
            fun light(kind: Int, base: Int, x: Float, y: Float, r: Float, s: Float, power: Float = 0f) {
                if (n >= 6) return
                comp.f(nO[n], x, y, r, s); comp.i(nK[n], kind); val c = LIGHT[base]; val k = LIGHT[4]
                comp.f(nC[n], c[0] + (k[0] - c[0]) * power, c[1] + (k[1] - c[1]) * power, c[2] + (k[2] - c[2]) * power); n++
            }
            val fi = e.fire
            comp.i("uFireOn", if (burning) 1 else 0)
            if (burning) {
                comp.tex("uFire", 5, fluid!!.heat.tex)
                if (fi.push[3] > 0f) light(7, 3, fi.push[0], fi.push[1], .2f, 2f * fi.push[3] * gain, fi.push[4])
                if (fi.ball.on) light(7, 3, fi.ballX, fi.ballY, max(fi.ballR, .02f), 1.1f * gain, fi.charge)
                else if (fi.glow > .02f) light(7, 3, fi.x, fi.y - .05f, .09f, fi.glow * 1.1f * gain, fi.charge)
            }
            for (b in e.blasts) if (b.on) light(if (b.charging) 6 else b.kind.ordinal + 3, b.kind.ordinal, b.x, b.y, if (b.charging) b.radius * 2.2f else b.radius * .8f, if (b.charging) 1f else b.light * gain)
            for (o in e.orbs) if (o.active) light(o.kind.ordinal, o.kind.ordinal, o.x, o.y, max(o.r, 1e-3f), o.form * o.energy * gain)
            comp.i("uN", n); comp.f("uShake", e.shakeX, e.shakeY)
            val rf = e.rift
            comp.i("uRift", if (rf.visible) 1 else 0)
            if (rf.visible) {
                comp.tex("uRiftT", 3, rt!!.tex); comp.tex("uHand", 4, hand!!.tex)
                view.toCam(rf.a, ca); val z0 = max(ca[2], .03f); ca[2] = z0; val ax = view.viewX(ca); val ay = view.viewY(ca)
                view.toCam(rf.b, ca); ca[2] = max(ca[2], .03f)
                comp.f("uRL", ax, ay, view.viewX(ca), view.viewY(ca))
                comp.f("uRW", rf.width); comp.f("uRF", rf.form.coerceIn(0f, 1f)); comp.f("uROpen", rf.open.coerceIn(0f, 1f))
                comp.f("uSkin", (pose.img[0] + pose.img[18]) / 2, (pose.img[1] + pose.img[19]) / 2)
            }
            for (i in 0..3) {
                val s = e.shocks[i]; val t = s.age.coerceAtLeast(0f) / s.life
                if (t < 1f) comp.f(nS[i], s.x, s.y, s.size * .55f * (1 - (1 - t).pow(2.2f)), (1 - t) * (1 - t) * s.size) else comp.f(nS[i], 0f, 0f, 0f, 0f)
            }
        }
        fullScreen()
    }

    private fun layer(e: Engine, view: View3D, w: Int, h: Int, q: Quality, load: Float, time: Float, aspect: Float) {
        val k = q.fxScale * load
        size((w * k).toInt().coerceAtLeast(16), (h * k).toInt().coerceAtLeast(16))
        val t = fx!!
        t.begin(); glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT)
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        orb.use(); orb.tex("uNoise", 0, noise)
        orb.f("uAspect", aspect); orb.i("uSteps", max(6, (q.steps * (.5f + .5f * load)).toInt())); orb.i("uOct", q.octaves); orb.f("uTime", time)
        val gain = e.params.brightness
        for (b in e.blasts) if (b.on) one(b.kind.ordinal + 3, b.x, b.y, max(b.radius, .002f), 1f, gain, 0f, b.t, if (b.kind == Kind.PURPLE) 2.4f else 1.8f)
        for (o in e.orbs) if (o.active && o.form > .004f) body(o, gain)

        if (burning) {
            val d = fluid!!.heat
            flame.use(); flame.tex("uDye", 0, d.tex); flame.tex("uNoise", 1, noise)
            flame.f("uAspect", aspect); flame.f("uTime", time); flame.f("uGain", gain); flame.f("uPx", 1f / d.w, 1f / d.h)
            fullScreen()
        }
        capsules(caps, e.particles.caps, e.riftCaps, e.particles.capCount - e.riftCaps, t, aspect)
        glDisable(GL_BLEND)
        blur.use()
        pass(t, b1!!, 1f, 0f); pass(b1!!, b2!!, 0f, 1f); pass(b2!!, b1!!, 2.2f, 0f); pass(b1!!, b2!!, 0f, 2.2f)
        if (e.rift.visible) rift(e, view, w, h, q, load, time, aspect)
    }

    /** The cut and its cracks go to their own picture, because the hand can be in front of them. */
    private fun rift(e: Engine, view: View3D, w: Int, h: Int, q: Quality, load: Float, time: Float, aspect: Float) {
        val k = (if (q == Quality.LOW) .6f else 1f) * (.4f + .6f * load)
        val rw = (w * k).toInt(); val rh = (h * k).toInt()
        if (rt?.w != rw || rt?.h != rh) { rt?.delete(); rt = make(rw, rh) }
        if (hand?.w != w / 4 || hand?.h != h / 4) { hand?.delete(); hand = Target(w / 4, h / 4, GL_RGBA8) }
        val t = rt!!; val r = e.rift
        r.frame(view, fr)
        t.begin(); glClear(GL_COLOR_BUFFER_BIT)
        if (fr[2] > .03f) {
            cut.use(); cut.tex("uNoise", 0, noise)
            cut.f("uM", fr[0], fr[1], fr[2]); cut.f("uA", fr[3], fr[4], fr[5]); cut.f("uB", fr[6], fr[7], fr[8]); cut.f("uN", fr[9], fr[10], fr[11])
            cut.f("uH", fr[12]); cut.f("uW", r.width); cut.f("uTan", view.tan); cut.f("uAspect", aspect); cut.f("uTime", time)
            cut.f("uForm", r.form); cut.f("uDmg", r.damage); cut.f("uSeed", r.seed); cut.f("uOpen", r.open)
            cut.i("uSteps", max(6, (q.steps * (.5f + .5f * load)).toInt())); cut.i("uOct", q.octaves)
            fullScreen()
        }
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        capsules(caps, e.particles.caps, 0, e.riftCaps, t, aspect)
        glBlendFunc(GL_ONE, GL_ONE)
        glBindFramebuffer(GL_FRAMEBUFFER, b2!!.fbo); glViewport(0, 0, b2!!.w, b2!!.h)
        blur.use(); blur.tex("uTex", 0, t.tex); blur.f("uStep", 2f / b2!!.w, 2f / b2!!.h); fullScreen()
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        val m = hand!!
        m.begin(); glClear(GL_COLOR_BUFFER_BIT)
        capsules(caps, r.mask, 0, r.maskCount, m, aspect)
        glDisable(GL_BLEND)
    }

    private fun capsules(p: Program, src: FloatArray, from: Int, n: Int, t: Target, aspect: Float) {
        if (n <= 0) return
        p.use(); p.f("uAspect", aspect); p.f("uPx", 1f / t.h)
        data.clear(); data.put(src, from * Particles.STRIDE, n * Particles.STRIDE); data.flip()
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data.capacity() * 4, null, GL_STREAM_DRAW) // orphan: never wait for the GPU
        glBufferSubData(GL_ARRAY_BUFFER, 0, n * Particles.STRIDE * 4, data)
        attr(0, 4, 0); attr(1, 1, 16); attr(2, 4, 20)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, n)
        for (i in 0..2) { glVertexAttribDivisor(i, 0); glDisableVertexAttribArray(i) }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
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
        val LIGHT = arrayOf(floatArrayOf(2.1f, .16f, .10f), floatArrayOf(.12f, .62f, 2.1f), floatArrayOf(1.0f, .30f, 2.0f), floatArrayOf(2.6f, 1.05f, .30f), floatArrayOf(.45f, .95f, 2.6f))
    }
}
