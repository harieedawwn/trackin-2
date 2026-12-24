package com.trackin.app.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One Euro filter over all landmarks, with speed measured in palms/second so near and far hands feel the same.
 * Speed is shared by the whole hand: fingers never separate from the palm because of different lag.
 */
class HandFilter {
    /** 0 = raw, 1 = steadiest. */
    @Volatile var steadiness = 0.4f
    private var last: HandSample? = null
    private var speed = 0f

    fun apply(s: HandSample): HandSample {
        val p = last
        if (!s.present) { last = null; speed = 0f; return s }
        if (p == null || s.tNs - p.tNs > 250_000_000L) { last = s; speed = 0f; return s }
        val dt = max(1e-3f, (s.tNs - p.tNs) / 1e9f)
        val palm = max(HandMetrics.d2(s.img, 0, 9), 1.25f * HandMetrics.d2(s.img, 5, 17)).coerceAtLeast(0.02f)
        var move = 0f
        for (i in s.img.indices) move += abs(s.img[i] - p.img[i])
        move /= Lm.COUNT * palm * dt
        speed += (move - speed) * alpha(6f, dt)
        val v = max(speed, move)
        val cut = lerp(12f, 1.6f, steadiness) + 14f * v
        val a = alpha(cut, dt)
        // World landmarks drive poses, not positions: a little steadier is better there.
        val aw = alpha(cut * 0.7f, dt)
        val img = FloatArray(s.img.size) { p.img[it] + (s.img[it] - p.img[it]) * a }
        val w = FloatArray(s.world.size) { p.world[it] + (s.world[it] - p.world[it]) * aw }
        return HandSample(s.tNs, true, img, w, s.right).also { last = it }
    }

    private fun alpha(cut: Float, dt: Float): Float { val r = (2 * PI * cut * dt).toFloat(); return r / (r + 1f) }
}

/** Recent tracker results, sampled at the exact timestamp of the frame on screen. Thread-safe. */
class TrackTimeline {
    private val buf = ArrayDeque<HandSample>()

    @Synchronized fun clear() = buf.clear()

    @Synchronized fun add(s: HandSample) {
        if (buf.isNotEmpty() && s.tNs <= buf.last().tNs) return
        buf.addLast(s)
        while (buf.size > 24) buf.removeFirst()
    }

    @Synchronized fun sample(tNs: Long, out: HandPose, maxPredictNs: Long = 70_000_000L) {
        out.present = false
        if (buf.isEmpty()) return
        var k = buf.size - 1
        while (k >= 0 && buf[k].tNs > tNs) k--
        if (k < 0) return
        val a = buf[k]
        val b = buf.getOrNull(k + 1)
        if (b != null) {
            val f = ((tNs - a.tNs).toDouble() / (b.tNs - a.tNs)).toFloat()
            when {
                a.present && b.present && !jumped(a, b) -> mix(a, b, f, out)
                (if (f < 0.5f) a else b).present -> (if (f < 0.5f) a else b).let { mix(it, it, 0f, out) }
            }
            return
        }
        if (!a.present || tNs - a.tNs > 220_000_000L) return
        val p = buf.getOrNull(k - 1)
        val ahead = min(tNs - a.tNs, maxPredictNs)
        if (p == null || !p.present || a.tNs - p.tNs > 120_000_000L || jumped(p, a)) { mix(a, a, 0f, out); return }
        // Prediction is damped: full extrapolation overshoots when the hand stops.
        mix(p, a, 1f + 0.8f * ahead / (a.tNs - p.tNs).toFloat(), out)
        a.world.copyInto(out.world)
    }

    private fun jumped(a: HandSample, b: HandSample) =
        abs(a.img[18] - b.img[18]) + abs(a.img[19] - b.img[19]) > 0.45f

    private fun mix(a: HandSample, b: HandSample, f: Float, out: HandPose) {
        for (i in out.img.indices) out.img[i] = a.img[i] + (b.img[i] - a.img[i]) * f
        for (i in out.world.indices) out.world[i] = a.world[i] + (b.world[i] - a.world[i]) * f
        out.present = true; out.right = b.right
    }
}

/**
 * Decides how far behind the camera the picture is shown so every displayed frame already has a tracked hand.
 * This is what makes effects stick: hand and effect always come from the same instant.
 */
class PlayoutDelay(private val maxNs: Long = 140_000_000L) {
    @Volatile var sticky = true
    private var target = 45_000_000.0
    private var current = 45_000_000.0
    private var offset = Long.MAX_VALUE
    private var lastTs = 0L
    var frameNs = 33_333_333L; private set

    /** Call for every camera frame with its sensor timestamp. */
    @Synchronized fun onFrame(ts: Long, now: Long) {
        val o = now - ts
        // Running minimum with slow release: removes delivery jitter, follows clock drift.
        offset = if (offset == Long.MAX_VALUE || abs(o - offset) > 1_000_000_000L) o else min(o, offset + 40_000L)
        if (lastTs in 1 until ts) { val d = ts - lastTs; if (d < 200_000_000L) frameNs += (d - frameNs) / 12 }
        lastTs = ts
    }

    /** Call when the result for frame [ts] is ready; [prevTs] is the previously tracked frame. */
    @Synchronized fun onResult(ts: Long, prevTs: Long, now: Long) {
        if (offset == Long.MAX_VALUE || prevTs <= 0 || ts - prevTs > 400_000_000L) return
        val need = (now - offset - (prevTs + frameNs)).toDouble() + 4_000_000.0
        target = max(min(need, maxNs.toDouble()), target - 350_000.0).coerceIn(0.0, maxNs.toDouble())
    }

    /** Timestamp that should be on screen at [now]. */
    @Synchronized fun displayTime(now: Long, dt: Float): Long {
        if (offset == Long.MAX_VALUE) return Long.MIN_VALUE
        val goal = if (sticky) target else 0.0
        val step = dt * 1e9 * 0.2 // slew at most 20% speed change: never a visible jump
        current += (goal - current).coerceIn(-step, step)
        return now - offset - current.toLong()
    }

    val delayMs: Float get() = (current / 1e6).toFloat()
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
