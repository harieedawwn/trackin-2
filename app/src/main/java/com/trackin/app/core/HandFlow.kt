package com.trackin.app.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Grey picture and its two half-size copies. */
class Pyramid(val w: Int, val h: Int) {
    val lw = intArrayOf(w, w / 2, w / 4); val lh = intArrayOf(h, h / 2, h / 4)
    val g = Array(3) { FloatArray(lw[it] * lh[it]) }
    var t = 0L

    fun build() {
        for (l in 1..2) {
            val a = g[l - 1]; val b = g[l]; val aw = lw[l - 1]; val bw = lw[l]
            for (y in 0 until lh[l]) { var o = y * 2 * aw; var p = y * bw; for (x in 0 until bw) { b[p++] = (a[o] + a[o + 1] + a[o + aw] + a[o + aw + 1]) * .25f; o += 2 } }
        }
    }
}

/** How the hand moved between two frames: one rigid motion for the hand plus small local differences. Pixels of the full level. */
class HandMotion {
    var a = 1f; var b = 0f; var tx = 0f; var ty = 0f
    var n = 0; var palm = 1f
    /** Share of points that agree; below about 0.25 the motion is a guess. */
    var quality = 0f
    val px = FloatArray(HandFlow.POINTS); val py = FloatArray(HandFlow.POINTS); val rx = FloatArray(HandFlow.POINTS); val ry = FloatArray(HandFlow.POINTS)

    fun guess(vx: Float, vy: Float) { a = 1f; b = 0f; tx = vx; ty = vy; n = 0; quality = 0f }

    /** Moves landmarks (x,y pairs) in place. Works for any estimate of the same hand, so late corrections reuse old motions. */
    fun apply(p: FloatArray) {
        val k = 1f / (.16f * palm * .16f * palm)
        for (i in 0 until p.size / 2) {
            val x = p[i * 2]; val y = p[i * 2 + 1]
            var sw = .6f; var sx = 0f; var sy = 0f
            for (j in 0 until n) {
                val dx = px[j] - x; val dy = py[j] - y; val d = (dx * dx + dy * dy) * k
                if (d > 9f) continue
                val w = exp(-d); sw += w; sx += w * rx[j]; sy += w * ry[j]
            }
            p[i * 2] = a * x - b * y + tx + sx / sw; p[i * 2 + 1] = b * x + a * y + ty + sy / sw
        }
    }
}

/** Follows the skin and outline of a known hand from one frame to the next. A few milliseconds, every camera frame. */
class HandFlow {
    companion object {
        private val BONES = intArrayOf(1, 2, 2, 3, 3, 4, 5, 6, 6, 7, 7, 8, 9, 10, 10, 11, 11, 12, 13, 14, 14, 15, 15, 16, 17, 18, 18, 19, 19, 20, 0, 5, 0, 9, 0, 17, 5, 9, 9, 13, 13, 17)
        const val POINTS = 21 + 42
        private const val R = 5; private const val N = (2 * R + 1) * (2 * R + 1)
    }

    private val qx = FloatArray(POINTS); private val qy = FloatArray(POINTS); private val nx = FloatArray(POINTS); private val ny = FloatArray(POINTS)
    private val good = BooleanArray(POINTS)
    private val patch = FloatArray(N); private val gx = FloatArray(N); private val gy = FloatArray(N)
    private var ox = 0f; private var oy = 0f; private var err = 0f

    /** [p]: landmarks in [from]; [vx],[vy]: expected movement. Result goes to [m]. */
    fun track(from: Pyramid, to: Pyramid, p: FloatArray, vx: Float, vy: Float, m: HandMotion) {
        var n = 0
        for (i in 0 until 21) { qx[n] = p[i * 2]; qy[n] = p[i * 2 + 1]; n++ }
        for (k in 0 until BONES.size / 2) { val a = BONES[k * 2]; val b = BONES[k * 2 + 1]
            for (q in 1..2) { val t = q / 3f; qx[n] = lerp(p[a * 2], p[b * 2], t); qy[n] = lerp(p[a * 2 + 1], p[b * 2 + 1], t); n++ } }
        val palm = max(max(hypot(p[0] - p[18], p[1] - p[19]), 1.25f * hypot(p[10] - p[34], p[11] - p[35])), 6f)
        m.palm = palm; m.guess(vx, vy)
        var c = 0
        for (i in 0 until n) {
            good[i] = false
            var dx = vx; var dy = vy; var ok = false
            for (l in 2 downTo 0) {
                val s = 1f / (1 shl l)
                if (lk(from, to, l, qx[i] * s, qy[i] * s, (qx[i] + dx) * s, (qy[i] + dy) * s)) { dx = ox / s - qx[i]; dy = oy / s - qy[i]; ok = true } else if (l == 0) ok = false
            }
            if (ok && err < 13f) { nx[i] = qx[i] + dx; ny[i] = qy[i] + dy; good[i] = true; c++ }
        }
        if (c < 8) return
        fit(n, palm, m)
    }

    /** Best single motion by consensus: background points caught at the outline are outvoted. */
    private fun fit(n: Int, palm: Float, m: HandMotion) {
        val r = Random(5); val tol = max(1.3f, palm * .035f); var best = 0
        val idx = IntArray(n); var c = 0; for (i in 0 until n) if (good[i]) idx[c++] = i
        var ba = 1f; var bb = 0f; var bx = 0f; var by = 0f
        for (it in 0 until 70) {
            val i = idx[r.nextInt(c)]; val j = idx[r.nextInt(c)]
            val dx = qx[j] - qx[i]; val dy = qy[j] - qy[i]; val d = dx * dx + dy * dy
            if (d < palm * palm * .09f) continue
            val ex = nx[j] - nx[i]; val ey = ny[j] - ny[i]
            val a = (dx * ex + dy * ey) / d; val b = (dx * ey - dy * ex) / d; val s = a * a + b * b
            if (s < .72f || s > 1.38f) continue
            val tx = nx[i] - (a * qx[i] - b * qy[i]); val ty = ny[i] - (b * qx[i] + a * qy[i])
            var k = 0
            for (q in 0 until c) { val u = idx[q]; if (abs(a * qx[u] - b * qy[u] + tx - nx[u]) + abs(b * qx[u] + a * qy[u] + ty - ny[u]) < tol) k++ }
            if (k > best) { best = k; ba = a; bb = b; bx = tx; by = ty }
        }
        if (best < 7) return
        for (pass in 0..1) { // least squares on the points that agree
            var k = 0; var mx = 0f; var my = 0f; var ux = 0f; var uy = 0f
            for (q in 0 until c) { val u = idx[q]; if (near(u, ba, bb, bx, by, tol)) { k++; mx += qx[u]; my += qy[u]; ux += nx[u]; uy += ny[u] } }
            if (k < 6) break
            mx /= k; my /= k; ux /= k; uy /= k
            var d = 1e-3f; var sa = 0f; var sb = 0f
            for (q in 0 until c) { val u = idx[q]; if (near(u, ba, bb, bx, by, tol)) { val x = qx[u] - mx; val y = qy[u] - my; val X = nx[u] - ux; val Y = ny[u] - uy; d += x * x + y * y; sa += x * X + y * Y; sb += x * Y - y * X } }
            ba = sa / d; bb = sb / d; bx = ux - (ba * mx - bb * my); by = uy - (bb * mx + ba * my); best = k
        }
        m.a = ba; m.b = bb; m.tx = bx; m.ty = by; m.quality = best / n.toFloat()
        var k = 0; val lim = palm * .12f
        for (q in 0 until c) { val u = idx[q]; val x = nx[u] - (ba * qx[u] - bb * qy[u] + bx); val y = ny[u] - (bb * qx[u] + ba * qy[u] + by)
            if (abs(x) + abs(y) < lim) { m.px[k] = qx[u]; m.py[k] = qy[u]; m.rx[k] = x; m.ry[k] = y; k++ } }
        m.n = k
    }

    private fun near(u: Int, a: Float, b: Float, tx: Float, ty: Float, tol: Float) =
        abs(a * qx[u] - b * qy[u] + tx - nx[u]) + abs(b * qx[u] + a * qy[u] + ty - ny[u]) < tol

    /** One patch, one level. Whole patch shares the sub-pixel offset, so each step is a plain weighted sum. */
    private fun lk(fa: Pyramid, fb: Pyramid, l: Int, x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val w = fa.lw[l]; val h = fa.lh[l]; val a = fa.g[l]; val b = fb.g[l]
        val lo = R + 1f; val hx = w - R - 3f; val hy = h - R - 3f
        if (x0 < lo || y0 < lo || x0 > hx || y0 > hy) return false
        var ix = x0.toInt(); var iy = y0.toInt(); var fx = x0 - ix; var fy = y0 - iy
        var w00 = (1 - fx) * (1 - fy); var w10 = fx * (1 - fy); var w01 = (1 - fx) * fy; var w11 = fx * fy
        var sxx = 0f; var sxy = 0f; var syy = 0f; var mean = 0f; var k = 0
        for (j in -R..R) { var o = (iy + j) * w + ix - R
            for (i in -R..R) {
                val v = a[o] * w00 + a[o + 1] * w10 + a[o + w] * w01 + a[o + w + 1] * w11
                val dx = ((a[o + 1] - a[o - 1]) * w00 + (a[o + 2] - a[o]) * w10 + (a[o + w + 1] - a[o + w - 1]) * w01 + (a[o + w + 2] - a[o + w]) * w11) * .5f
                val dy = ((a[o + w] - a[o - w]) * w00 + (a[o + w + 1] - a[o - w + 1]) * w10 + (a[o + 2 * w] - a[o]) * w01 + (a[o + 2 * w + 1] - a[o + 1]) * w11) * .5f
                patch[k] = v; gx[k] = dx; gy[k] = dy; mean += v; sxx += dx * dx; sxy += dx * dy; syy += dy * dy; k++; o++
            } }
        mean /= N
        val det = sxx * syy - sxy * sxy
        if (det < 40f || sxx + syy < 60f) return false
        val inv = 1f / det
        var x = x1; var y = y1
        for (it in 0 until 7) {
            if (!(x >= lo && y >= lo && x <= hx && y <= hy)) return false
            ix = x.toInt(); iy = y.toInt(); fx = x - ix; fy = y - iy
            w00 = (1 - fx) * (1 - fy); w10 = fx * (1 - fy); w01 = (1 - fx) * fy; w11 = fx * fy
            var ex = 0f; var ey = 0f; var sg = 0f; var sh = 0f; var s = 0f; var e = 0f; k = 0
            for (j in -R..R) { var o = (iy + j) * w + ix - R
                for (i in -R..R) {
                    val d = patch[k] - (b[o] * w00 + b[o + 1] * w10 + b[o + w] * w01 + b[o + w + 1] * w11)
                    ex += d * gx[k]; ey += d * gy[k]; sg += gx[k]; sh += gy[k]; s += d; e += abs(d); k++; o++
                } }
            s /= N; ex -= s * sg; ey -= s * sh // brightness change is not motion
            val ux = (syy * ex - sxy * ey) * inv; val uy = (sxx * ey - sxy * ex) * inv
            x += ux; y += uy; err = max(0f, e / N - abs(s) * .5f)
            if (abs(ux) + abs(uy) < .03f) break
        }
        if (!(x >= lo && y >= lo && x <= hx && y <= hy)) return false
        ox = x; oy = y
        return true
    }
}

/**
 * Joins the slow hand model with the fast flow. Every camera frame gets landmarks for exactly that frame; a model answer about
 * an older frame is carried forward along the stored motions and blended in, so neither its delay nor its jitter shows.
 * Call everything from one thread, except [onModel].
 */
class HandFusion(private val w: Int, private val h: Int, private val out: (HandSample) -> Unit) {
    private class Entry(val pic: Pyramid) { val m = HandMotion(); var has = false }

    private val flow = HandFlow()
    private val old = ArrayDeque<Entry>()
    private val pool = ArrayList<Entry>()
    private var cur: FloatArray? = null
    private var world = FloatArray(63); private var right = true
    private var vx = 0f; private var vy = 0f
    private var missing = 0; private var poor = 0; private var lastModel = 0L
    private val answer = java.util.concurrent.atomic.AtomicReference<HandSample?>()
    /** 0 follows the model closely, 1 is calmest. */
    @Volatile var steadiness = .4f
    @Volatile var quality = 0f; private set

    /** Any thread. A newer answer replaces one not used yet. */
    fun onModel(s: HandSample) = answer.set(s)

    fun reset() { answer.set(null); cur = null; pool += old; old.clear(); vx = 0f; vy = 0f }

    /** Buffer to fill with grey values (0..255) for the next frame. */
    fun next(): Pyramid = (pool.removeLastOrNull() ?: Entry(Pyramid(w, h))).also { it.has = false; spare = it }.pic
    private var spare: Entry? = null

    /** The buffer from [next] is filled and belongs to frame [t]. */
    fun push(t: Long) {
        val e = spare ?: return; spare = null
        e.pic.t = t; e.pic.build()
        val prev = old.lastOrNull(); old.addLast(e)
        if (old.size > 12) pool += old.removeFirst()
        val p = cur
        if (p != null && prev != null) {
            val x = p[18]; val y = p[19]
            flow.track(prev.pic, e.pic, p, vx, vy, e.m); e.has = true
            e.m.apply(p); quality = e.m.quality
            // A guessed step may not run away.
            val k = if (e.m.quality > .2f) { poor = 0; 1f } else { poor++; .6f }
            vx = (p[18] - x) * k; vy = (p[19] - y) * k
        }
        answer.getAndSet(null)?.let { absorb(it) }
        val q = cur
        if (q != null && (t - lastModel > 700_000_000L || poor > 9)) cur = null
        out(if (cur == null || q == null) HandSample(t, false, FloatArray(42), FloatArray(63)) else HandSample(t, true, FloatArray(42) { q[it] / h }, world, right))
    }

    private fun absorb(s: HandSample) {
        val i = old.indexOfLast { it.pic.t <= s.tNs + 2_000_000L }
        if (i < 0) return
        if (!s.present) { // one blurred frame is not a lost hand while the skin is still being followed
            missing++
            if (missing > (if (quality > .35f) 3 else 1)) cur = null
            return
        }
        missing = 0; lastModel = old.last().pic.t
        val p = FloatArray(42) { s.img[it] * h }
        val c = cur
        for (j in i + 1 until old.size) {
            val e = old[j]
            if (!e.has || c == null) { flow.track(old[j - 1].pic, e.pic, p, vx, vy, e.m); e.has = true; val x = p[18]; val y = p[19]; e.m.apply(p); vx = p[18] - x; vy = p[19] - y } else e.m.apply(p)
        }
        right = s.right
        val a = lerp(.95f, .55f, steadiness)
        world = if (c == null) s.world else FloatArray(63) { world[it] + (s.world[it] - world[it]) * a }
        if (c == null) { cur = p; return }
        val palm = max(max(hypot(p[0] - p[18], p[1] - p[19]), 1.25f * hypot(p[10] - p[34], p[11] - p[35])), 6f)
        val low = lerp(.75f, .14f, steadiness)
        for (k in 0 until 21) {
            val dx = p[k * 2] - c[k * 2]; val dy = p[k * 2 + 1] - c[k * 2 + 1]
            val g = lerp(low, 1f, smooth(.05f, .20f, hypot(dx, dy) / palm)) // small: noise. Large: we were wrong.
            c[k * 2] += dx * g; c[k * 2 + 1] += dy * g
        }
    }
}
