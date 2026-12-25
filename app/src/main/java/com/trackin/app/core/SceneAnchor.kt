package com.trackin.app.core

import kotlin.math.abs
import kotlin.math.max

/**
 * Finds how the phone moved by following small patches of the background, on top of what the gyroscope already explains.
 * The gyroscope handles turning; this handles walking and hand sway. Distance is unknown, so the background is treated as being
 * as far away as the effect: the effect then sticks to the scenery, which is what the eye checks.
 */
class SceneAnchor {
    private class Level(val w: Int, val h: Int) { val g = FloatArray(w * h) }
    private class Fix(val t: Long, val c: FloatArray)

    private var key: Array<Level>? = null
    private var spare: Array<Level>? = null
    private val kv = View3D()
    private var pts = FloatArray(0)
    private val c = FloatArray(3)
    private val fixes = ArrayDeque<Fix>()
    /** Distance the effect sits at, metres. */
    @Volatile var depth = .5f
    var used = 0; private set

    @Synchronized fun clear() { key = null; fixes.clear(); c.fill(0f) }

    /** Camera position for the frame at [t]. */
    @Synchronized fun at(t: Long, out: FloatArray) {
        if (fixes.isEmpty()) { out.fill(0f); return }
        var k = fixes.size - 1
        while (k > 0 && fixes[k].t > t) k--
        val a = fixes[k]; val b = fixes.getOrNull(k + 1)
        if (b == null || t <= a.t) { a.c.copyInto(out); return }
        val f = ((t - a.t).toDouble() / (b.t - a.t)).toFloat()
        for (i in 0..2) out[i] = a.c[i] + (b.c[i] - a.c[i]) * f
    }

    /**
     * [luma]: w*h grey picture, row 0 on top. [view]: rotation and field of view of this frame (its position is ignored).
     * [avoid]: x0,y0,x1,y1 of the hand in 0..1 picture coordinates, or null.
     */
    fun process(luma: FloatArray, w: Int, h: Int, t: Long, view: View3D, avoid: FloatArray?) {
        val cur = levels(luma, w, h)
        val k = key
        val now = View3D().apply { set(view) }
        if (k == null || k[0].w != w || k[0].h != h) { c.fill(0f); setKey(cur, now, avoid); push(t); return }
        val n = pts.size / 2
        val rx = FloatArray(n); val ry = FloatArray(n); val qx = FloatArray(n); val qy = FloatArray(n)
        var m = 0; var far = 0f
        c.copyInto(now.c); coarse(k, cur, now)
        repeat(2) { pass -> // the second pass starts from the first answer and removes its perspective error
        m = 0; far = 0f; c.copyInto(now.c)
        val p = FloatArray(3); val cam = FloatArray(3)
        for (i in 0 until n) {
            val x0 = pts[i * 2]; val y0 = pts[i * 2 + 1]
            kv.lift(x0 / h, y0 / h, depth, p); now.toCam(p, cam)
            if (cam[2] < .02f) continue
            val gx = now.viewX(cam) * h; val gy = now.viewY(cam) * h
            if (gx < 8 || gy < 8 || gx > w - 9 || gy > h - 9) continue
            if (avoid != null && inside(gx / w, gy / h, avoid)) continue
            var dx = if (pass == 0) jx else 0f; var dy = if (pass == 0) jy else 0f; var ok = true
            for (l in 1 downTo 0) {
                val s = if (l == 1) .5f else 1f
                val r = lk(k[l], cur[l], x0 * s, y0 * s, (gx + dx) * s, (gy + dy) * s)
                if (r == null) { ok = l == 1; if (!ok) break else continue }
                dx = r[0] / s - gx; dy = r[1] / s - gy
            }
            if (!ok || abs(dx) + abs(dy) > h * .26f) continue
            rx[m] = dx; ry[m] = dy; qx[m] = gx - w / 2f; qy[m] = gy - h / 2f; m++
            far = max(far, abs(gx - x0) + abs(gy - y0))
        }
        used = m
        if (m >= 8) {
            // Robust shift and zoom: medians first, then the points that agree.
            val mx = med(rx, m); val my = med(ry, m)
            val dev = FloatArray(m) { abs(rx[it] - mx) + abs(ry[it] - my) }
            val lim = max(1.2f, med(dev, m) * 2.5f)
            var sx = 0f; var sy = 0f; var ax = 0f; var ay = 0f; var c0 = 0
            for (i in 0 until m) if (dev[i] <= lim) { sx += rx[i]; sy += ry[i]; ax += qx[i]; ay += qy[i]; c0++ }
            if (c0 >= 6) {
                sx /= c0; sy /= c0; ax /= c0; ay /= c0
                var num = 0f; var den = 1f
                for (i in 0 until m) if (dev[i] <= lim) { num += (rx[i] - sx) * (qx[i] - ax) + (ry[i] - sy) * (qy[i] - ay); den += (qx[i] - ax) * (qx[i] - ax) + (qy[i] - ay) * (qy[i] - ay) }
                val zoom = (num / den).coerceIn(-.1f, .1f)
                val px = depth * 2 * now.tan / h
                val move = FloatArray(3)
                now.dirToWorld(-(sx - zoom * ax) * px, -(sy - zoom * ay) * px, zoom * depth, move)
                synchronized(this) { for (i in 0..2) c[i] += move[i] }
            }
        }
        }
        push(t)
        // Lost for a moment (blur, something passing by): wait for the old view to come back before settling for a new one.
        blind = if (m < 8) blind + 1 else 0
        if (blind in 1..6) { spare = cur; return }
        if (m < n * .55f || m < 14 || far > h * .16f) { c.copyInto(now.c); setKey(cur, now, avoid) } else spare = cur
    }

    @Synchronized private fun push(t: Long) { fixes.addLast(Fix(t, c.copyOf())); while (fixes.size > 24) fixes.removeFirst() }

    private var blind = 0; private var jx = 0f; private var jy = 0f
    private val ta = FloatArray(4096); private val tb = FloatArray(4096)

    /** Whole-picture search at one eighth size, so a sudden jerk lands within reach of the fine search. Result in [jx],[jy]. */
    private fun coarse(k: Array<Level>, cur: Array<Level>, now: View3D) {
        val w = k[1].w / 4; val h = k[1].h / 4
        jx = 0f; jy = 0f
        if (w * h > ta.size) return
        for ((l, t) in listOf(k[1] to ta, cur[1] to tb)) for (y in 0 until h) for (x in 0 until w) { var v = 0f; for (j in 0..3) { val o = (y * 4 + j) * l.w + x * 4; v += l.g[o] + l.g[o + 1] + l.g[o + 2] + l.g[o + 3] }; t[y * w + x] = v / 16 }
        // Where turning and the position so far put the middle of the old view.
        val p = FloatArray(3); val cam = FloatArray(3); val fh = k[0].h
        kv.lift(k[0].w / 2f / fh, .5f, depth, p); now.toCam(p, cam)
        if (cam[2] < .02f) return
        val gx = (now.viewX(cam) * fh - k[0].w / 2f) / 8; val gy = (now.viewY(cam) * fh - fh / 2f) / 8
        val bx = Math.round(gx); val by = Math.round(gy)
        var best = Float.MAX_VALUE; var sx = 0; var sy = 0; var still = 0f
        for (dy in -5..5) for (dx in -5..5) {
            val ox = bx + dx; val oy = by + dy; var e = 0f; var n = 0
            for (y in maxOf(0, -oy) until minOf(h, h - oy)) { val r = y * w; val q = (y + oy) * w + ox; for (x in maxOf(0, -ox) until minOf(w, w - ox)) { e += abs(ta[r + x] - tb[q + x]); n++ } }
            if (n < w * h / 3) continue
            e = e / n + .05f * (abs(dx) + abs(dy))
            if (dx == 0 && dy == 0) still = e
            if (e < best) { best = e; sx = dx; sy = dy }
        }
        if ((sx != 0 || sy != 0) && best < still * .7f) { jx = (bx + sx - gx) * 8; jy = (by + sy - gy) * 8 }
    }

    private fun inside(x: Float, y: Float, a: FloatArray) = x > a[0] && x < a[2] && y > a[1] && y < a[3]

    private fun setKey(l: Array<Level>, v: View3D, avoid: FloatArray?) {
        spare = key; key = l; kv.set(v)
        // Best corner of each cell, spread over the picture.
        val g = l[0]; val nx = 7; val ny = max(7, 7 * g.h / g.w); val out = ArrayList<Float>()
        val cw = (g.w - 20) / nx; val ch = (g.h - 20) / ny
        for (cy in 0 until ny) for (cx in 0 until nx) {
            var best = 60f; var bx = -1; var by = -1
            var y = 10 + cy * ch + 1
            while (y < 10 + (cy + 1) * ch) {
                var x = 10 + cx * cw + 1
                while (x < 10 + (cx + 1) * cw) {
                    if (avoid == null || !inside(x / g.w.toFloat(), y / g.h.toFloat(), avoid)) { val s = corner(g, x, y); if (s > best) { best = s; bx = x; by = y } }
                    x += 3
                }
                y += 3
            }
            if (bx >= 0) { out += bx.toFloat(); out += by.toFloat() }
        }
        pts = out.toFloatArray()
    }

    private fun corner(l: Level, x: Int, y: Int): Float {
        var a = 0f; var b = 0f; var c = 0f
        for (j in -2..2) for (i in -2..2) {
            val o = (y + j) * l.w + x + i
            val gx = l.g[o + 1] - l.g[o - 1]; val gy = l.g[o + l.w] - l.g[o - l.w]
            a += gx * gx; b += gx * gy; c += gy * gy
        }
        return (a + c) / 2 - kotlin.math.sqrt((a - c) * (a - c) / 4 + b * b)
    }

    private fun levels(luma: FloatArray, w: Int, h: Int): Array<Level> {
        val s = spare?.takeIf { it[0].w == w && it[0].h == h && it !== key } ?: arrayOf(Level(w, h), Level(w / 2, h / 2)); spare = null
        luma.copyInto(s[0].g, 0, 0, w * h)
        val a = s[0].g; val b = s[1]
        for (y in 0 until b.h) for (x in 0 until b.w) { val o = y * 2 * w + x * 2; b.g[y * b.w + x] = (a[o] + a[o + 1] + a[o + w] + a[o + w + 1]) / 4 }
        return s
    }

    private fun bil(l: Level, x: Float, y: Float): Float {
        val xi = x.toInt(); val yi = y.toInt(); val fx = x - xi; val fy = y - yi; val o = yi * l.w + xi
        return (l.g[o] * (1 - fx) + l.g[o + 1] * fx) * (1 - fy) + (l.g[o + l.w] * (1 - fx) + l.g[o + l.w + 1] * fx) * fy
    }

    private val pg = FloatArray(81); private val gx = FloatArray(81); private val gy = FloatArray(81); private val res = FloatArray(2)

    /** Lucas-Kanade for one 9x9 patch; brightness offset removed so exposure changes do not matter. */
    private fun lk(a: Level, b: Level, x0: Float, y0: Float, x1: Float, y1: Float): FloatArray? {
        val m = 6f
        if (x0 < m || y0 < m || x0 > a.w - m - 1 || y0 > a.h - m - 1) return null
        var sa = 0f; var sb = 0f; var sc = 0f; var mean = 0f; var k = 0
        for (j in -4..4) for (i in -4..4) {
            val x = x0 + i; val y = y0 + j
            pg[k] = bil(a, x, y); mean += pg[k]
            gx[k] = (bil(a, x + 1, y) - bil(a, x - 1, y)) / 2; gy[k] = (bil(a, x, y + 1) - bil(a, x, y - 1)) / 2
            sa += gx[k] * gx[k]; sb += gx[k] * gy[k]; sc += gy[k] * gy[k]; k++
        }
        mean /= 81
        val det = sa * sc - sb * sb
        if (det < 1f) return null
        var x = x1; var y = y1; var err = 0f
        for (it in 0 until 8) {
            if (x < m || y < m || x > b.w - m - 1 || y > b.h - m - 1) return null
            var mb = 0f; k = 0
            val v = vb; for (j in -4..4) for (i in -4..4) { v[k] = bil(b, x + i, y + j); mb += v[k]; k++ }
            mb /= 81
            var ex = 0f; var ey = 0f; err = 0f
            for (q in 0 until 81) { val d = (pg[q] - mean) - (v[q] - mb); ex += d * gx[q]; ey += d * gy[q]; err += abs(d) }
            val ux = (sc * ex - sb * ey) / det; val uy = (sa * ey - sb * ex) / det
            x += ux; y += uy
            if (abs(ux) + abs(uy) < .02f) break
        }
        if (err / 81 > 14f || !x.isFinite() || !y.isFinite()) return null
        res[0] = x; res[1] = y; return res
    }

    private val vb = FloatArray(81)
    private fun med(v: FloatArray, n: Int): Float { val s = v.copyOf(n); s.sort(); return s[n / 2] }
}
