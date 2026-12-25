package com.trackin.app.gl

import android.content.res.AssetManager
import android.opengl.GLES30.*
import com.trackin.app.Quality
import com.trackin.app.core.Fire
import kotlin.math.exp

/**
 * Fire as a fluid: heat makes the air rise, the hand stirs it, thin parts burn out. One step per drawn frame on small grids,
 * so it costs about as much as a blur. Rests completely when nothing burns.
 */
class Fluid(assets: AssetManager, private val make: (Int, Int) -> Target, private val capsules: (Program, FloatArray, Int, Int, Target, Float) -> Unit) {
    private val pass = List(6) { Program(assets, "quad.vert", "fluid.frag", "PASS ${it + 1}") }
    private val splat = Program(assets, "caps.vert", "splat.frag")
    private val vel = arrayOfNulls<Target>(2); private val prs = arrayOfNulls<Target>(2); private val dye = arrayOfNulls<Target>(2)
    private var curl: Target? = null; private var div: Target? = null
    private var rounds = 12

    val heat get() = dye[0]!!
    val ready get() = dye[0] != null

    private fun size(aspect: Float, q: Quality) {
        val vh = when (q) { Quality.LOW -> 112; Quality.MEDIUM -> 144; Quality.HIGH -> 192 }
        val dh = when (q) { Quality.LOW -> 320; Quality.MEDIUM -> 416; Quality.HIGH -> 576 }
        rounds = when (q) { Quality.LOW -> 10; Quality.MEDIUM -> 14; Quality.HIGH -> 20 }
        val vw = Math.round(vh * aspect / 2) * 2; val dw = Math.round(dh * aspect / 2) * 2
        if (vel[0]?.w == vw && vel[0]?.h == vh && dye[0]?.h == dh) return
        for (a in listOf(vel, prs, dye)) for (i in 0..1) a[i]?.delete()
        curl?.delete(); div?.delete()
        for (i in 0..1) { vel[i] = make(vw, vh); prs[i] = make(vw, vh); dye[i] = make(dw, dh) }
        curl = make(vw, vh); div = make(vw, vh)
        clear()
    }

    fun clear() {
        glClearColor(0f, 0f, 0f, 0f)
        for (t in listOf(vel[0], vel[1], prs[0], prs[1], dye[0], dye[1])) if (t != null) { t.begin(); glClear(GL_COLOR_BUFFER_BIT) }
    }

    fun step(f: Fire, dtRaw: Float, time: Float, aspect: Float, q: Quality, noise: Int) {
        size(aspect, q)
        val dt = dtRaw.coerceIn(.004f, .034f)
        if (f.count > 0) {
            glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
            for (what in 0..1) {
                val t = if (what == 0) vel[0]!! else dye[0]!!
                glBindFramebuffer(GL_FRAMEBUFFER, t.fbo); glViewport(0, 0, t.w, t.h) // adds to what is there: no begin()
                splat.use(); splat.tex("uNoise", 0, noise); splat.i("uWhat", what); splat.f("uRate", 1 - exp(-dt * (if (what == 0) 28f else 20f)))
                splat.f("uTime", time); splat.f("uGrid", 1f / t.w, 1f / t.h)
                capsules(splat, f.emit, 0, f.count, t, aspect)
            }
            glDisable(GL_BLEND)
        }
        run(1, curl!!, vel[0], null, null, f, dt, time, aspect)
        run(2, vel[1]!!, vel[0], dye[0], curl!!.tex, f, dt, time, aspect); vel.reverse()
        run(3, div!!, vel[0], null, null, f, dt, time, aspect)
        repeat(rounds) { run(4, prs[1]!!, prs[0], div, null, f, dt, time, aspect); prs.reverse() }
        run(5, vel[1]!!, vel[0], prs[0], null, f, dt, time, aspect); vel.reverse()
        run(6, dye[1]!!, vel[0], dye[0], noise, f, dt, time, aspect); dye.reverse()
    }

    private fun run(n: Int, d: Target, a: Target?, b: Target?, c: Int?, f: Fire, dt: Float, time: Float, aspect: Float) {
        val p = pass[n - 1]; val g = vel[0]!!
        d.begin(); p.use()
        a?.let { p.tex("uA", 0, it.tex) }; b?.let { p.tex("uB", 1, it.tex) }; c?.let { p.tex("uC", 2, it) }
        p.f("uPx", 1f / g.w, 1f / g.h); p.f("uDt", dt); p.f("uAspect", aspect); p.f("uTime", time)
        p.f("uPush", f.push[0], f.push[1], f.push[2], f.push[3])
        fullScreen()
    }
}
