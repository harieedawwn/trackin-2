package com.trackin.app.core

import kotlin.math.cos
import kotlin.math.sin

/** Synthetic hands: used by the on-screen guide, the tests and the desktop preview. */
object HandPoses {
    /** [curl]: index, middle, ring, pinky (0 straight, 1 fist). [spread]: index/middle separation. [pinch]: thumb meets the middle tip, or the index tip with [onIndex]. */
    class Pose(val curl: FloatArray, val spread: Float, val pinch: Float, val onIndex: Boolean = false)

    val ONE = Pose(floatArrayOf(0f, 1f, 1f, 1f), 0.05f, 0f)
    val TWO_OPEN = Pose(floatArrayOf(0f, 0f, 1f, 1f), 0.3f, 0f)
    val TWO_CLOSED = Pose(floatArrayOf(0f, 0f, 1f, 1f), -0.035f, 0f)
    val PINCH = Pose(floatArrayOf(0.25f, 0.5f, 0.75f, 0.85f), 0.03f, 1f)
    val PINCH_INDEX = Pose(floatArrayOf(0.5f, 0.3f, 0.5f, 0.6f), 0.03f, 1f, true)
    /** Thumb and index closed, the rest open: starts a cut in space. */
    val OK = Pose(floatArrayOf(0.5f, 0.05f, 0.02f, 0f), 0.05f, 1f, true)
    val PALM = Pose(floatArrayOf(0f, .04f, .04f, .04f), .16f, 0f)
    val FLICK = Pose(floatArrayOf(0f, 0f, 0.45f, 0.6f), 0.08f, 0f)
    val FIST = Pose(floatArrayOf(1f, 1f, 1f, 1f), 0f, 0f)

    fun mix(a: Pose, b: Pose, t: Float) = Pose(FloatArray(4) { lerp(a.curl[it], b.curl[it], t) }, lerp(a.spread, b.spread, t), lerp(a.pinch, b.pinch, t), if (b.pinch > 0f) b.onIndex else a.onIndex)

    private val mcp = floatArrayOf(-0.028f, -0.088f, -0.006f, -0.092f, 0.015f, -0.086f, 0.034f, -0.075f)
    private val bones = arrayOf(floatArrayOf(.045f, .026f, .021f), floatArrayOf(.050f, .030f, .023f), floatArrayOf(.046f, .028f, .022f), floatArrayOf(.036f, .021f, .019f))

    /** World landmarks in metres, wrist at the origin, fingers up, palm towards the camera. */
    fun world(p: Pose): FloatArray {
        val w = FloatArray(63)
        fun put(i: Int, x: Float, y: Float, z: Float) { w[i * 3] = x; w[i * 3 + 1] = y; w[i * 3 + 2] = z }
        for (f in 0..3) {
            val side = when (f) { 0 -> -p.spread; 1 -> p.spread * 0.45f; 2 -> 0.08f; else -> 0.16f }
            var x = mcp[f * 2]; var y = mcp[f * 2 + 1]; var z = 0f
            put(5 + f * 4, x, y, z)
            var ang = 0f
            val c = p.curl[f]
            for (b in 0..2) {
                ang += c * floatArrayOf(1.35f, 1.75f, 1.1f)[b]
                val l = bones[f][b]
                x += l * sin(side) * cos(ang); y -= l * cos(side) * cos(ang); z -= l * sin(ang)
                put(6 + f * 4 + b, x, y, z)
            }
        }
        val rest = floatArrayOf(-0.024f, -0.018f, -0.008f, -0.045f, -0.042f, -0.018f, -0.040f, -0.064f, -0.034f, -0.018f, -0.070f, -0.044f)
        val t = (if (p.onIndex) 8 else 12) * 3
        for (j in 0..3) {
            val k = (j + 1) / 4f
            val rx = rest[j * 3]; val ry = rest[j * 3 + 1]; val rz = rest[j * 3 + 2]
            val px = lerp(-0.02f, w[t] - 0.006f, k); val py = lerp(-0.02f, w[t + 1] + 0.010f, k); val pz = lerp(-0.006f, w[t + 2], k)
            put(1 + j, lerp(rx, px, p.pinch), lerp(ry, py, p.pinch), lerp(rz, pz, p.pinch))
        }
        return w
    }

    /** Orthographic projection to image space; [scale] = image heights per metre. */
    fun image(world: FloatArray, cx: Float, cy: Float, scale: Float, roll: Float = 0f): FloatArray {
        val c = cos(roll); val s = sin(roll)
        return FloatArray(42) {
            val i = it / 2
            val x = world[i * 3]; val y = world[i * 3 + 1]
            if (it % 2 == 0) cx + scale * (x * c - y * s) else cy + scale * (x * s + y * c)
        }
    }
}
