package com.trackin.app.core

import kotlin.math.abs
import kotlin.math.acos

/**
 * Keeps the phone's heading continuous. Rotation sensors start late, settle with a jump, and restart after a pause; without
 * this, a point placed before the jump ends up behind the viewer. Only the change since then matters, not true north or down.
 * Quaternions are w,x,y,z.
 */
class Heading {
    private val base = floatArrayOf(1f, 0f, 0f, 0f)
    private val last = floatArrayOf(1f, 0f, 0f, 0f)
    private val tmp = FloatArray(4)
    private var live = false; private var lastT = 0L
    /** Size of the last correction in degrees, 0 when none was needed for this sample. */
    var jump = 0f; private set

    /** The sensor stopped: join on to the last heading when it comes back. */
    fun pause() { live = false }

    /** Raw sensor quaternion at [tNs] in, continuous one out. */
    fun next(q: FloatArray, tNs: Long, out: FloatArray) {
        mul(base, q, out)
        var dot = 0f; for (i in 0..3) dot += out[i] * last[i]
        val deg = 2 * Math.toDegrees(acos(abs(dot).coerceAtMost(1f)).toDouble()).toFloat()
        val dt = ((tNs - lastT) / 1e9f).coerceIn(.004f, .1f)
        jump = 0f
        if (!live || deg > 6f + 1500f * dt) { // no hand turns a phone this fast
            jump = deg
            tmp[0] = q[0]; tmp[1] = -q[1]; tmp[2] = -q[2]; tmp[3] = -q[3]
            mul(last, tmp, base); mul(base, q, out)
            live = true
        }
        out.copyInto(last); lastT = tNs
    }

    private fun mul(a: FloatArray, b: FloatArray, o: FloatArray) {
        val w = a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3]
        val x = a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2]
        val y = a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1]
        val z = a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]
        val n = 1f / kotlin.math.sqrt(w * w + x * x + y * y + z * z).coerceAtLeast(1e-6f)
        o[0] = w * n; o[1] = x * n; o[2] = y * n; o[3] = z * n
    }
}
