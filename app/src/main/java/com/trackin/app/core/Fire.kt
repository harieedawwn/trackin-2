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

/**
 * The hand as a source of fire. This only decides where heat and push enter; the flame itself is a fluid simulated on the GPU
 * (gl/Fluid), so it lags, curls and gets fanned by the hand without any animation here.
 * Raised finger: a flame on its tip. Open palm: a fire in the hand. Fist: it is squeezed and turns blue. Opening a loaded fist:
 * a burst. A hard swing: a fireball.
 */
class Fire(private val rnd: Random) {
    /** ax ay bx by width vx vy heat power, view units; same stride as [Particles.caps]. */
    val emit = FloatArray(48 * Particles.STRIDE)
    var count = 0; private set
    /** 0..1, how much fire the hand carries, for light and dimming. */
    var glow = 0f; private set
    var charge = 0f; private set
    var x = 0f; private set
    var y = 0f; private set
    val ball = Flight()
    var ballR = 0f; private set
    var ballX = 0f; private set
    var ballY = 0f; private set
    private var ballPower = 0f
    /** Radial push after a burst: x, y, radius, strength (0 = none), power. */
    val push = FloatArray(5)
    private var pushAge = 9f; private var pushSize = 0f
    /** Seconds since fire last entered; the simulation rests when it has died down. */
    var idle = 99f; private set
    val alive get() = idle < 3.2f
    /** Set for one update when something went off: 1 burst from the hand, 2 fireball impact. */
    var bang = 0; private set

    private val tips = FloatArray(5); private var open = 0f; private var fist = 0f; private var lit = 0f
    private val prev = FloatArray(42); private val vel = FloatArray(42); private var pt = -1f; private var clock = 0f

    fun reset() { tips.fill(0f); open = 0f; fist = 0f; charge = 0f; glow = 0f; lit = 0f }

    fun update(dt: Float, t: Float, p: HandPose, m: HandMetrics, seen: Boolean, palm: Float, on: Boolean, size: Float) {
        clock += dt; count = 0; bang = 0; idle += dt; pushAge += dt
        val i = p.img
        if (seen && t != pt) {
            val d = t - pt
            if (pt >= 0 && d in .004f..0.2f) for (k in 0 until 42) vel[k] = lerp(vel[k], (i[k] - prev[k]) / d, .7f) else vel.fill(0f)
            i.copyInto(prev); pt = t
        }
        val act = seen && on
        var ups = 0; var down = 0
        for (f in 0..3) { if (m.straight[f] > .55f) ups++; if (m.straight[f] < .30f) down++ }
        val isOpen = act && ups == 4; val isFist = act && down == 4 && lit > .05f
        fun ramp(v: Float, up: Boolean, a: Float, b: Float) = (v + if (up) dt / a else -dt / b).coerceIn(0f, 1f)
        for (f in 0..3) tips[f + 1] = ramp(tips[f + 1], act && m.straight[f] > .55f, .22f, .16f)
        tips[0] = ramp(tips[0], isOpen, .3f, .16f)
        open = ramp(open, isOpen, .35f, .22f); fist = ramp(fist, isFist, .15f, .2f)
        lit = if (act && (ups > 0 || isFist)) min(1f, lit + dt * 3f) else max(0f, lit - dt * .9f)
        if (isFist) charge = min(1f, charge + dt / 1.5f)
        else if (charge > 0f) {
            if (isOpen && charge > .3f) burst(charge, palm, size)
            if (!isFist && ups >= 2 || !act) charge = max(0f, charge - dt * (if (isOpen) 9f else 1.5f))
        }
        if (seen) { x = (i[0] + i[10] + i[34] + 2 * i[18]) / 5; y = (i[1] + i[11] + i[35] + 2 * i[19]) / 5 }
        val flick = 1f + .22f * sin(clock * 23f) * sin(clock * 9.1f + 1f)
        if (act) {
            // Flames on the tips, leaning with the finger, pushed along by part of the finger's own speed.
            for (f in 0..4) if (tips[f] > .02f) {
                val a = 4 + f * 4; val b = a - 1; var dx = i[a * 2] - i[b * 2]; var dy = i[a * 2 + 1] - i[b * 2 + 1]
                val n = max(hypot(dx, dy), 1e-4f); dx /= n; dy /= n
                val s = tips[f] * (1f - .35f * open)
                add(i[b * 2], i[b * 2 + 1], i[a * 2] + dx * palm * .05f, i[a * 2 + 1] + dy * palm * .05f, palm * .085f * size * (.6f + .4f * s),
                    vel[a * 2] * .35f + dx * .30f, vel[a * 2 + 1] * .35f + dy * .30f - .25f, s * (.92f + .1f * flick), charge * .6f)
            }
            if (open > .02f) { // the fire in the hand
                val r = palm * .30f * size
                for (k in 0..2) { val q = clock * (2.1f + k) + k * 2.1f
                    add(x + cos(q) * r * .55f, y + sin(q * 1.3f) * r * .35f, x - cos(q) * r * .3f, y - r * .35f, r * (.75f + .15f * sin(q * 2)), vel[18] * .35f + cos(q * 1.7f) * .25f, vel[19] * .35f - .75f, open * flick * 1.02f, 0f) }
            }
            if (fist > .02f) for (f in 0..3) { // wraps the knuckles
                val a = 5 + f * 4; val h = clock * 3f + f
                add(i[a * 2], i[a * 2 + 1], i[a * 2 + 2], i[a * 2 + 3], palm * (.15f + .06f * charge) * size, vel[a * 2] * .5f + sin(h * 2.3f) * .35f, vel[a * 2 + 1] * .5f - .35f - .35f * charge, fist * (1f + .25f * charge) * flick, charge)
            }
            if (fist > .02f) add(i[0], i[1], i[18], i[19], palm * .20f * size, vel[18] * .5f, vel[19] * .5f - .3f, fist * .85f, charge)
        }
        glow = max(if (act) max(max(open, fist), tips.max() * .5f) * (1f + .5f * charge) else 0f, glow - dt * 1.4f)
        push[3] = if (pushAge < .16f) 1f - pushAge / .16f else 0f
        if (push[3] > 0f) { push[2] = pushSize * (.35f + pushAge / .16f * .65f); idle = 0f }
        fly(dt, size)
        if (count > 0) idle = 0f
    }

    private fun burst(power: Float, palm: Float, size: Float) { boom(x, y, palm * (1.1f + 1.3f * power) * size, power); bang = 1; charge = 0f }

    private fun boom(px: Float, py: Float, r: Float, power: Float) {
        push[0] = px; push[1] = py; pushSize = r; push[4] = power; pushAge = 0f
        for (k in 0..9) { val a = k / 10f * 2 * PI.toFloat() + rnd.nextFloat() * .5f; val c = cos(a); val s = sin(a); val q = r * (.2f + .25f * rnd.nextFloat()); val v = r * (7f + 6f * rnd.nextFloat())
            add(px + c * q * .3f, py + s * q * .3f, px + c * q, py + s * q, r * .22f, c * v, s * v, 1.25f, power) }
    }

    /** Lets go of a fireball. The direction is a unit vector, z away from the camera. */
    fun throwBall(dx: Float, dy: Float, dz: Float, palm: Float, size: Float) {
        ball.start(x, y, dx, dy, dz, palm * (.34f + .2f * charge) * size); ballPower = charge; charge = 0f
        tips.fill(0f); open = 0f; fist = 0f; lit = 0f
    }

    private var aspect = .5f
    fun frame(a: Float) { aspect = a }

    private fun fly(dt: Float, size: Float) {
        if (!ball.on) return
        val ox = ballX; val oy = ballY; val first = ball.t == 0f
        val end = ball.step(dt, aspect)
        ballX = ball.x; ballY = ball.y; ballR = ball.r
        var vx = if (first) 0f else (ballX - ox) / dt; var vy = if (first) 0f else (ballY - oy) / dt
        val n = hypot(vx, vy); if (n > 4f) { vx *= 4f / n; vy *= 4f / n }
        for (k in 0..3) { val a = clock * 11f + k * 1.57f
            add(ballX + cos(a) * ballR * .35f, ballY + sin(a) * ballR * .35f, if (first) ballX else lerp(ballX, ox, .8f), if (first) ballY else lerp(ballY, oy, .8f), ballR * .55f, vx * .45f - sin(a) * .5f, vy * .45f + cos(a) * .5f, 1.2f, ballPower) }
        glow = max(glow, .9f)
        if (end) { ball.on = false; boom(ballX.coerceIn(0f, aspect), ballY.coerceIn(.02f, .98f), (.17f + .12f * ballPower) * size.coerceIn(.6f, 1.5f) * (if (ball.dz < 0) 1.4f else 1f), .25f + .75f * ballPower); bang = 2 }
    }

    private fun add(ax: Float, ay: Float, bx: Float, by: Float, w: Float, vx: Float, vy: Float, heat: Float, power: Float) {
        if (count >= 48) return
        val o = count++ * Particles.STRIDE
        emit[o] = ax; emit[o + 1] = ay; emit[o + 2] = bx; emit[o + 3] = by; emit[o + 4] = w; emit[o + 5] = vx; emit[o + 6] = vy; emit[o + 7] = heat; emit[o + 8] = power
    }
}
