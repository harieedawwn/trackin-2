package com.trackin.app.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Sparks, dust and filaments. Everything is emitted as capsules (two ends, width, HDR colour) for one instanced draw call. */
class Particles(private val rnd: Random = Random(7)) {
    companion object { const val MAX = 2400; const val STRIDE = 9; const val MAX_CAPS = MAX + 1100; private const val PTS = 13 }

    private val x = FloatArray(MAX); private val y = FloatArray(MAX)
    private val vx = FloatArray(MAX); private val vy = FloatArray(MAX)
    private val age = FloatArray(MAX); private val life = FloatArray(MAX)
    private val size = FloatArray(MAX); private val kind = IntArray(MAX)
    var count = 0; private set

    /** ax ay bx by width r g b opacity (opacity 0 = pure light, 1 = solid matter) */
    val caps = FloatArray(MAX_CAPS * STRIDE)
    var capCount = 0; private set

    /** Hard cap for the current quality level. */
    var limit = MAX

    private class Arc { val px = FloatArray(PTS); val py = FloatArray(PTS); var age = 1f; var life = 0f; var n = 0; var gain = 1f }
    private val arcs = Array(3) { Array(7) { Arc() } }
    private val carry = FloatArray(3)

    fun clear() { count = 0; capCount = 0 }
    private fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    /** Many tiny, few big: real sparks are not all the same size. */
    private fun mote(a: Float, b: Float): Float { val u = rnd.nextFloat(); return a + (b - a) * u * u * u }
    private fun ang() = r(0f, (2 * PI).toFloat())

    private fun add(k: Int, px: Float, py: Float, ux: Float, uy: Float, l: Float, s: Float) {
        val i = if (count < min(limit, MAX)) count++ else return
        x[i] = px; y[i] = py; vx[i] = ux; vy[i] = uy; age[i] = 0f; life[i] = l; size[i] = s; kind[i] = k
    }

    fun emit(o: Orb, dt: Float, rate: Float) {
        val k = o.kind.ordinal
        carry[k] += rate * dt * o.form
        while (carry[k] >= 1f) {
            carry[k] -= 1f
            val a = ang(); val c = cos(a); val s = sin(a)
            when (o.kind) {
                Kind.RED -> { // thrown outwards, a few fast ones
                    val v = o.r * (if (rnd.nextInt(6) == 0) r(7f, 12f) else r(1.5f, 5f))
                    add(0, o.x + c * o.r * .9f, o.y + s * o.r * .9f, c * v + o.vx * .3f, s * v + o.vy * .3f, r(.25f, .75f), o.r * mote(.006f, .034f))
                }
                Kind.BLUE -> { // born far away, falls in along a spiral
                    val d = o.r * r(2.2f, 4.6f); val v = o.r * r(2.5f, 4.5f)
                    add(1, o.x + c * d, o.y + s * d, -s * v - c * v * .3f, c * v - s * v * .3f, r(.7f, 1.3f), o.r * mote(.005f, .028f))
                }
                Kind.PURPLE -> {
                    val inward = rnd.nextInt(3) != 0
                    val d = o.r * (if (inward) r(1.8f, 3.6f) else r(1.0f, 1.3f)); val v = o.r * r(3.5f, 6.5f)
                    add(2, o.x + c * d, o.y + s * d, -s * v * .8f, c * v * .8f, r(.5f, 1.1f), o.r * mote(.005f, .024f))
                }
            }
        }
    }

    fun burst(k: Kind, px: Float, py: Float, rad: Float, n: Int, power: Float) {
        repeat(n) {
            val a = ang(); val q = rnd.nextFloat(); val v = rad * power * rnd.nextFloat().let { it * it * .9f + .1f }
            add(k.ordinal, px + cos(a) * rad * .5f * q, py + sin(a) * rad * .5f * q, cos(a) * v, sin(a) * v, r(.35f, 1.1f), rad * mote(.005f, .026f))
        }
    }

    /** Blast: hot sparks plus dark rubble that falls. */
    fun explode(k: Kind, px: Float, py: Float, rad: Float, n: Int) {
        burst(k, px, py, rad, n, 5.5f)
        repeat(n / 7) {
            val a = ang(); val v = rad * r(1.2f, 4.2f)
            add(3, px + cos(a) * rad * .3f, py + sin(a) * rad * .3f, cos(a) * v, sin(a) * v - rad * 1.6f, r(.6f, 1.25f), rad * mote(.006f, .030f))
        }
    }

    private var sinkX = 0f; private var sinkY = 0f

    /** Light and dust falling into the point that is about to go off. */
    fun implode(px: Float, py: Float, rad: Float, n: Int) {
        sinkX = px; sinkY = py
        repeat(n) { val a = ang(); val d = rad * r(.5f, 1.5f); add(5, px + cos(a) * d, py + sin(a) * d, -cos(a) * d * 3f, -sin(a) * d * 3f, r(.15f, .3f), rad * mote(.002f, .009f)) }
    }

    /** What keeps glowing and drifting after a detonation. */
    fun embers(px: Float, py: Float, rad: Float, n: Int) = repeat(n) {
        val a = ang(); val d = rad * r(.2f, 1.1f)
        add(2, px + cos(a) * d, py + sin(a) * d, cos(a) * rad * r(.0f, .5f), sin(a) * rad * r(0f, .4f) - rad * r(0f, .3f), r(.6f, 1.6f), rad * mote(.0015f, .009f))
    }

    /** Glowing bits carried up by the heat. */
    fun sparks(px: Float, py: Float, rad: Float, n: Int) = repeat(n) {
        add(6, px + r(-.8f, .8f) * rad, py + r(-.8f, .5f) * rad, r(-.10f, .10f), r(-.55f, -.15f), r(.5f, 1.5f), rad * mote(.004f, .020f))
    }

    /** Pale dust from the cut in space. */
    fun mote(px: Float, py: Float, ux: Float, uy: Float, l: Float, s: Float) = add(4, px, py, ux, uy, l, s)
    fun line(ax: Float, ay: Float, bx: Float, by: Float, w: Float, r: Float, g: Float, b: Float) = cap(ax, ay, bx, by, w, r, g, b)
    fun solid(ax: Float, ay: Float, bx: Float, by: Float, w: Float, r: Float, g: Float, b: Float, a: Float) = cap(ax, ay, bx, by, w, r, g, b, a)

    /** Tracked bones, for checking. */
    fun bones(p: HandPose, palm: Float) {
        val i = p.img
        fun l(a: Int, b: Int) = cap(i[a * 2], i[a * 2 + 1], i[b * 2], i[b * 2 + 1], palm * .012f, .5f, 1.4f, .7f)
        for (f in 0..4) { l(0, f * 4 + 1); for (j in 1..3) l(f * 4 + j, f * 4 + j + 1) }
    }

    /** Wake behind a flying orb. */
    fun trail(o: Orb, n: Int) = repeat(n) {
        val a = ang(); val d = o.r * r(0f, .8f); val t = rnd.nextFloat()
        add(o.kind.ordinal, o.x + cos(a) * d - o.vx * t * .016f, o.y + sin(a) * d - o.vy * t * .016f,
            o.vx * .12f + cos(a) * o.r * 1.6f, o.vy * .12f + sin(a) * o.r * 1.6f, r(.25f, .7f), o.r * mote(.006f, .03f))
    }

    fun update(dt: Float, orbs: Array<Orb>) {
        var i = 0
        while (i < count) {
            age[i] += dt
            if (age[i] >= life[i]) { drop(i); continue }
            val o = orbs[min(kind[i], 2)]
            if (kind[i] == 5) { // being swallowed by a detonation
                val dx = sinkX - x[i]; val dy = sinkY - y[i]; val d = max(hypot(dx, dy), 1e-3f)
                if (d < .012f) { drop(i); continue }
                vx[i] += dx / d * 26f * dt; vy[i] += dy / d * 26f * dt
            }
            var drag = 2.2f
            if (kind[i] == 3) { vy[i] += .9f * dt; drag = .7f }
            else if (kind[i] == 6) { vx[i] += sin(age[i] * 9f + i) * .5f * dt; vy[i] -= .18f * dt; drag = .9f }
            else if (kind[i] >= 4) drag = if (kind[i] == 4) .8f else .2f
            else if (o.active && kind[i] != 0) {
                val dx = o.x - x[i]; val dy = o.y - y[i]; val d = max(hypot(dx, dy), o.r * .3f)
                if (kind[i] == 1 && d < o.r * .75f) { drop(i); continue }
                val pull = o.r * o.r * (if (kind[i] == 1) 34f else 40f) * o.form / d
                vx[i] += dx / d * pull * dt; vy[i] += dy / d * pull * dt
                drag = if (kind[i] == 1) .5f else 1.1f
            } else if (kind[i] == 0) vy[i] += .10f * dt // embers feel a little gravity
            val f = exp(-drag * dt)
            vx[i] *= f; vy[i] *= f
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
            i++
        }
        for (set in arcs) for (a in set) a.age += dt
    }

    private fun drop(i: Int) {
        val j = --count
        x[i] = x[j]; y[i] = y[j]; vx[i] = vx[j]; vy[i] = vy[j]; age[i] = age[j]; life[i] = life[j]; size[i] = size[j]; kind[i] = kind[j]
    }

    fun begin() { capCount = 0 }

    private fun cap(ax: Float, ay: Float, bx: Float, by: Float, w: Float, r: Float, g: Float, b: Float, a: Float = 0f) {
        if (capCount >= MAX_CAPS) return
        val o = capCount++ * STRIDE
        caps[o] = ax; caps[o + 1] = ay; caps[o + 2] = bx; caps[o + 3] = by; caps[o + 4] = w; caps[o + 5] = r; caps[o + 6] = g; caps[o + 7] = b; caps[o + 8] = a
    }

    fun write(gain: Float) {
        for (i in 0 until count) {
            val t = age[i] / life[i]
            val f = gain * min(1f, t * 8f) * (1 - t) * (1 - t)
            val sx = vx[i] * .022f; val sy = vy[i] * .022f // exposure-time streak
            when (kind[i]) { // cools down like something hot, not a flat tint
                0 -> cap(x[i], y[i], x[i] - sx, y[i] - sy, size[i], 5f * f, (2.6f * (1 - t) * (1 - t) + .25f) * f, (1.4f * (1 - t) * (1 - t) * (1 - t) + .12f) * f)
                1 -> cap(x[i], y[i], x[i] - sx, y[i] - sy, size[i], .5f * f, 1.9f * f, 4.2f * f)
                3 -> { val c = age[i] * 9f + i; val l = size[i] * .8f; val q = min(1f, (1 - t) * 3f)
                    cap(x[i], y[i], x[i] + cos(c) * l, y[i] + sin(c) * l, size[i], .02f, .016f, .022f, q) }
                6 -> cap(x[i], y[i], x[i] - sx * .7f, y[i] - sy * .7f, size[i], 4.6f * f, 1.7f * f, .35f * f)
                4 -> cap(x[i], y[i], x[i] - sx, y[i] - sy, size[i], 1.5f * f, 2.6f * f, 3.0f * f)
                else -> cap(x[i], y[i], x[i] - sx, y[i] - sy, size[i], 2.9f * f, 1.3f * f, 4.4f * f)
            }
        }
    }

    /** Short-lived electric filaments attached to the orb. Re-struck at random, never looping. */
    fun filaments(o: Orb, dt: Float, n: Int, gain: Float) {
        val set = arcs[o.kind.ordinal]
        for (q in 0 until min(n, set.size)) {
            val a = set[q]
            if (a.age >= a.life) { if (rnd.nextFloat() < dt * 7f) strike(a, o.kind) else continue }
            val t = a.age / a.life
            val f = gain * a.gain * o.form * (1 - t) * (if (rnd.nextInt(5) == 0) .45f else 1f)
            path(a, o.x, o.y, o.r, f, o.kind)
        }
    }

    private fun strike(a: Arc, k: Kind) {
        a.age = 0f; a.life = r(.09f, .26f); a.n = PTS; a.gain = r(.5f, 1f)
        val t0 = ang(); var h = t0 + r(-.5f, .5f)
        var px = cos(t0) * .92f; var py = sin(t0) * .92f
        val bendy = r(-.28f, .28f)
        val step = (if (k == Kind.RED) r(.10f, .24f) else r(.08f, .15f))
        for (j in 0 until PTS) {
            a.px[j] = px; a.py[j] = py
            h += bendy + r(-.75f, .75f)
            px += cos(h) * step; py += sin(h) * step
        }
    }

    private fun path(a: Arc, ox: Float, oy: Float, s: Float, f: Float, k: Kind) {
        val cr: Float; val cg: Float; val cb: Float
        if (k == Kind.RED) { cr = 3.6f; cg = 1.35f; cb = 1.25f } else if (k == Kind.BLUE) { cr = .9f; cg = 2.4f; cb = 4f } else { cr = 2.9f; cg = 1.7f; cb = 4f }
        for (j in 1 until a.n) {
            val e = f * (1 - j / a.n.toFloat() * .8f)
            cap(ox + a.px[j - 1] * s, oy + a.py[j - 1] * s, ox + a.px[j] * s, oy + a.py[j] * s, s * .018f * (1.3f - j / a.n.toFloat()), cr * e, cg * e, cb * e)
        }
    }

    /** Discharge between the two orbs while they merge. */
    fun bridge(a: Orb, b: Orb, n: Int, f: Float) = repeat(n) {
        val dx = b.x - a.x; val dy = b.y - a.y; val len = max(hypot(dx, dy), 1e-4f)
        var px = a.x; var py = a.y; val sway = r(-.35f, .35f)
        for (j in 1..9) {
            val t = j / 9f; val w = sin(t * PI.toFloat())
            val off = (sway + r(-.16f, .16f)) * w * len
            val nx = a.x + dx * t - dy / len * off; val ny = a.y + dy * t + dx / len * off
            cap(px, py, nx, ny, a.r * .02f, lerp(3.4f, 1f, t) * f, 1.6f * f, lerp(1.5f, 4f, t) * f)
            px = nx; py = ny
        }
    }
}
