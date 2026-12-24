package com.trackin.app.core

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** MediaPipe landmark indices used by the app. */
object Lm {
    const val WRIST = 0
    const val THUMB_TIP = 4
    const val INDEX_MCP = 5
    const val INDEX_TIP = 8
    const val MIDDLE_MCP = 9
    const val MIDDLE_TIP = 12
    const val PINKY_MCP = 17
    const val COUNT = 21
}

/** One tracker result. [img]: x,y pairs in frame-height units (x already multiplied by frame aspect). [world]: metres, x,y,z. */
class HandSample(val tNs: Long, val present: Boolean, val img: FloatArray, val world: FloatArray, val right: Boolean = true)

/** Reused output of the timeline: the hand exactly as it is on the frame being displayed. */
class HandPose {
    val img = FloatArray(Lm.COUNT * 2)
    val world = FloatArray(Lm.COUNT * 3)
    var present = false
    /** Label as the model gives it (it assumes a mirrored picture). */
    var right = true
}

/** Scale-free measurements the gestures are built on. */
class HandMetrics {
    var palm = 0.1f
    var worldPalm = 0.09f
    /** Straightness per finger (index, middle, ring, pinky): 1 straight, below 0.5 folded. */
    val straight = FloatArray(4)
    /** Index tip to middle tip, in palms. */
    var tipGap = 1f
    /** Thumb tip to index tip and to middle tip, in palms. */
    val pinch = FloatArray(2) { 1f }
    /** True when the camera sees the palm, false for the back of the hand. */
    var palmSeen = true

    fun update(p: HandPose) {
        val i = p.img
        palm = max(d2(i, Lm.WRIST, Lm.MIDDLE_MCP), 1.25f * d2(i, Lm.INDEX_MCP, Lm.PINKY_MCP)).coerceAtLeast(0.02f)
        val wp = max(d3(p.world, Lm.WRIST, Lm.MIDDLE_MCP), 1.25f * d3(p.world, Lm.INDEX_MCP, Lm.PINKY_MCP)).coerceAtLeast(0.02f)
        worldPalm = wp
        for (f in 0..3) straight[f] = bend(p.world, 5 + f * 4)
        fun gap(a: Int, b: Int) = 0.5f * (d2(i, a, b) / palm + d3(p.world, a, b) / wp)
        tipGap = gap(Lm.INDEX_TIP, Lm.MIDDLE_TIP)
        pinch[0] = gap(Lm.THUMB_TIP, Lm.INDEX_TIP); pinch[1] = gap(Lm.THUMB_TIP, Lm.MIDDLE_TIP)
        // Winding of wrist, index knuckle, little knuckle flips between palm and back; the model's hand label settles which is which.
        val cross = (i[10] - i[0]) * (i[35] - i[1]) - (i[11] - i[1]) * (i[34] - i[0])
        palmSeen = (cross < 0) == p.right
    }

    /** cos of the angle between the first bone and the rest of the finger; works when the finger points at the camera. */
    private fun bend(w: FloatArray, mcp: Int): Float {
        val a = mcp * 3; val b = a + 3; val c = a + 9
        val ux = w[b] - w[a]; val uy = w[b + 1] - w[a + 1]; val uz = w[b + 2] - w[a + 2]
        val vx = w[c] - w[b]; val vy = w[c + 1] - w[b + 1]; val vz = w[c + 2] - w[b + 2]
        val n = sqrt((ux * ux + uy * uy + uz * uz) * (vx * vx + vy * vy + vz * vz))
        return if (n < 1e-9f) 0f else (ux * vx + uy * vy + uz * vz) / n
    }

    companion object {
        fun d2(v: FloatArray, a: Int, b: Int) = hypot(v[a * 2] - v[b * 2], v[a * 2 + 1] - v[b * 2 + 1])
        fun d3(v: FloatArray, a: Int, b: Int): Float {
            val x = v[a * 3] - v[b * 3]; val y = v[a * 3 + 1] - v[b * 3 + 1]; val z = v[a * 3 + 2] - v[b * 3 + 2]
            return sqrt(x * x + y * y + z * z)
        }
    }
}
