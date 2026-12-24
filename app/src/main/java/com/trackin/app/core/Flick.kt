package com.trackin.app.core

/**
 * Tells a real flick from fingers just getting into position. The thumb has to hold ONE finger for a moment, then that same
 * finger has to spring open quickly and stay open. Sliding from finger to finger, or opening slowly, never counts.
 */
class Flick {
    private val hold = FloatArray(2)
    private val since = FloatArray(2) { 9f }
    private val open = FloatArray(2)
    private val bent = FloatArray(2)

    fun reset() { hold.fill(0f); since.fill(9f); open.fill(0f) }

    private fun need(ease: Float) = lerp(.30f, .09f, ease)
    /** Finger held long enough to be a flick in the making. */
    fun loaded(f: Int, ease: Float) = hold[f] >= need(ease) && since[f] < .3f
    /** Finger currently under the thumb. */
    fun held(f: Int) = hold[f] > .05f && since[f] == 0f

    /** Returns the finger that was just flicked (0 index, 1 middle) or -1. */
    fun update(dt: Float, m: HandMetrics, seen: Boolean, ease: Float): Int {
        for (f in 0..1) {
            if (!seen) { since[f] += dt * .5f; continue } // fast fingers blur and drop out for a frame or two
            var free = -1f
            for (i in 0..3) if (i != f) free = maxOf(free, m.straight[i])
            val other = m.pinch[1 - f]
            if (m.pinch[f] < .31f && m.pinch[f] < other && m.straight[f] < .82f && free > -.1f) {
                bent[f] = if (since[f] > 0f) m.straight[f] else bent[f] + (m.straight[f] - bent[f]) * .2f
                hold[f] += dt; since[f] = 0f; open[f] = 0f
                continue
            }
            since[f] += dt
            val sprung = m.pinch[f] > .58f && (m.straight[f] > .68f || m.straight[f] - bent[f] > .3f)
            if (loaded(f, ease) && since[f] < lerp(.15f, .29f, ease) + open[f] && sprung && other > .36f) {
                open[f] += dt
                if (open[f] >= .034f) { reset(); return f }
            } else open[f] = 0f
            if (since[f] > .34f) hold[f] = 0f
        }
        return -1
    }
}

/** Notices when the hand swings hard and then brakes: that is where a held thing would leave it. */
class Fling {
    private var px = 0f; private var py = 0f; private var pPalm = 0f; private var pt = -1f
    private var peak = 0f; private var age = 9f
    var speed = 0f; private set
    /** Velocity at the peak, palms per second. [vz] > 0 is away from the camera. */
    var vx = 0f; private set
    var vy = 0f; private set
    var vz = 0f; private set

    fun reset() { peak = 0f; age = 9f; pt = -1f; speed = 0f }

    /** [t]: time of the shown camera frame, so the speed is that of the hand and not of the display. */
    fun update(dt: Float, t: Float, seen: Boolean, x: Float, y: Float, palm: Float, ease: Float): Boolean {
        age += dt
        val need = lerp(16f, 5f, ease)
        if (seen && t != pt) {
            val d = t - pt
            if (pt >= 0f && d in .004f..0.2f) {
                val ux = (x - px) / d / palm; val uy = (y - py) / d / palm
                val s = kotlin.math.hypot(ux, uy); speed = s
                if (s > peak || age > .3f) { peak = s; age = 0f; vx = ux; vy = uy; vz = -(palm - pPalm) / d / palm * 5f }
            } else speed = 0f
            px = x; py = y; pPalm = palm; pt = t
        }
        if (!seen) speed *= .8f
        if (peak > need && age < .25f && (speed < peak * .62f || age > .13f || !seen)) { peak = 0f; age = 9f; return true }
        return false
    }
}
