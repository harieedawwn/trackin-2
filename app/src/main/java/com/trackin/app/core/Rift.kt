package com.trackin.app.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A cut in space. Thumb and index pinch (other fingers open), pull a cracked line, let go: it opens into a long lens with two
 * sharp ends. It stays where it was made in the room. Waving hard through it several times tears it apart.
 */
class Rift(private val rnd: Random) {
    enum class State { NONE, DRAW, OPEN, CLOSE }

    var state = State.NONE; private set
    val a = FloatArray(3); val b = FloatArray(3)
    /** Unit normal in the world, towards the side it was made from. */
    val n = floatArrayOf(0f, 0f, 1f)
    /** 0 a crack, 1 fully open; overshoots a little. */
    var open = 0f; private set
    private var openV = 0f
    /** 0 whole, 1 torn apart. */
    var damage = 0f; private set
    /** 0..1 how present it is (fades when dissolving). */
    var form = 0f; private set
    var age = 0f; private set
    var seed = 0f; private set
    /** Half the opening's width as a share of half its length. */
    val width get() = WIDTH * open.coerceAtLeast(0f) * (1f - .55f * damage)
    val visible get() = state != State.NONE
    val presence get() = if (visible) form * min(1f, .25f + open) else 0f
    /** Counts openings and collapses, for haptics. */
    var events = 0; private set

    private var hold = 0f; private var gone = 0f; private var depth = .4f; private var wx = 0f; private var wy = 0f

    // Crack: jag offsets along the line, and branches, in metres in the plane of the rift.
    private val jag = FloatArray(200); private val jagZ = FloatArray(200)
    private class Branch { val at = FloatArray(1); val px = FloatArray(6); val py = FloatArray(6); val pz = FloatArray(6); var n = 0; var side = 1f }
    private val branches = List(34) { Branch() }

    /** Hand bones as capsules, for hiding what is behind the hand. Same layout as [Particles.caps]. */
    val mask = FloatArray(40 * Particles.STRIDE)
    var maskCount = 0; private set

    val length: Float get() { val x = b[0] - a[0]; val y = b[1] - a[1]; val z = b[2] - a[2]; return sqrt(x * x + y * y + z * z) }

    fun close() { if (state == State.DRAW || state == State.OPEN) { state = State.CLOSE; damage = max(damage, .5f) } }

    /** Keeps finishing its exit after another effect was picked. */
    fun fade(dt: Float, v: View3D, ps: Particles) { maskCount = 0; if (state == State.CLOSE) closing(dt, v, ps) }

    fun update(dt: Float, p: HandPose, m: HandMetrics, seen: Boolean, speed: Float, aspect: Float, v: View3D, ps: Particles, fx: FxParams) {
        age += dt
        val i = p.img
        val x = (i[8] + i[16]) / 2; val y = (i[9] + i[17]) / 2
        if (seen) {
            // Distance from the size of the palm: 9 cm looks smaller further away.
            val d = (m.worldPalm.coerceIn(.075f, .115f) / (m.palm * 2 * v.tan)).coerceIn(.14f, 1.6f)
            depth += (d - depth) * (if (state == State.DRAW) 1 - exp(-dt * 5f) else 1f)
        }
        val others = max(m.straight[1], max(m.straight[2], m.straight[3]))
        val pinch = seen && m.pinch[0] < (if (state == State.DRAW) .46f else .29f)
        when (state) {
            State.NONE -> {
                hold = if (pinch && others > .5f) hold + dt else 0f
                if (hold > .13f) {
                    hold = 0f; gone = 0f; state = State.DRAW; open = 0f; openV = 0f; damage = 0f; form = 0f; age = 0f; seed = rnd.nextFloat() * 50
                    v.lift(x, y, depth, a); a.copyInto(b); crack()
                }
            }
            State.DRAW -> {
                form = min(1f, form + dt * 6f)
                if (pinch) { gone = 0f; v.lift(x, y, depth, b); sparks(ps, v, 40f * dt * fx.density) } else gone += dt
                if (gone > .10f) {
                    if (length > .055f) { face(v); state = State.OPEN; age = 0f; openV = 1.5f; events++ } else { state = State.CLOSE; damage = .8f }
                }
            }
            State.OPEN -> {
                openV += (52f * (1 - open) - 8.5f * openV) * dt; open += openV * dt
                damage = max(0f, damage - dt * .10f)
                if (seen && age > .5f && speed > 4f && (near(i[18], i[19], v) || near(i[24], i[25], v))) {
                    damage += speed * dt * .12f; wx = i[18]; wy = i[19]
                    sparks(ps, v, 160f * dt * fx.density)
                }
                // Pinching again, held still, starts a new cut: the old one may be out of reach or behind the viewer.
                hold = if (pinch && others > .5f && speed < 3f && age > .8f) hold + dt else 0f
                if (hold > .4f) { state = State.NONE; form = 0f; open = 0f; events++; return }
                if (damage >= 1f) { state = State.CLOSE; events++ }
                sparks(ps, v, 26f * dt * fx.density)
            }
            State.CLOSE -> closing(dt, v, ps)
        }
        hand(p, seen && depth < centreDepth(v) * 1.2f, m.palm)
    }

    private fun closing(dt: Float, v: View3D, ps: Particles) {
        form -= dt / .85f; damage = min(1.6f, damage + dt * 1.2f)
        open += (0f - open) * (1 - exp(-dt * 3.5f))
        sparks(ps, v, 260f * dt * max(form, 0f))
        if (form <= 0f) { state = State.NONE; form = 0f; open = 0f; hold = 0f }
    }

    private val tmp = FloatArray(3); private val cam = FloatArray(3); private val ca = FloatArray(3); private val cb = FloatArray(3)

    fun distance(v: View3D) = centreDepth(v).coerceIn(.12f, 2f)

    private fun centreDepth(v: View3D): Float { for (k in 0..2) tmp[k] = (a[k] + b[k]) / 2; v.toCam(tmp, cam); return cam[2] }

    /** Turn the opening to the camera around its own axis, once, when it opens. */
    private fun face(v: View3D) {
        val l = max(length, 1e-4f)
        val ax = (b[0] - a[0]) / l; val ay = (b[1] - a[1]) / l; val az = (b[2] - a[2]) / l
        var x = v.c[0] - (a[0] + b[0]) / 2; var y = v.c[1] - (a[1] + b[1]) / 2; var z = v.c[2] - (a[2] + b[2]) / 2
        val d = x * ax + y * ay + z * az; x -= d * ax; y -= d * ay; z -= d * az
        val q = max(sqrt(x * x + y * y + z * z), 1e-5f); n[0] = x / q; n[1] = y / q; n[2] = z / q
    }

    private fun near(x: Float, y: Float, v: View3D): Boolean {
        v.toCam(a, ca); v.toCam(b, cb)
        if (ca[2] < .03f || cb[2] < .03f) return false
        val ax = v.viewX(ca); val ay = v.viewY(ca); val dx = v.viewX(cb) - ax; val dy = v.viewY(cb) - ay
        val l2 = max(dx * dx + dy * dy, 1e-5f)
        val s = ((x - ax) * dx + (y - ay) * dy) / l2; val side = abs((x - ax) * dy - (y - ay) * dx) / l2
        return s in -.25f..1.25f && side < .55f
    }

    private fun crack() {
        var c = 0f; var z = 0f
        for (k in jag.indices) { c = c * .62f + (rnd.nextFloat() - .5f) * .0060f; z = z * .7f + (rnd.nextFloat() - .5f) * .010f; jag[k] = c; jagZ[k] = z }
        for ((k, br) in branches.withIndex()) {
            br.at[0] = (k + rnd.nextFloat()) * .0145f; br.side = if (rnd.nextBoolean()) 1f else -1f; br.n = 3 + rnd.nextInt(4)
            var px = 0f; var py = 0f; var pz = 0f; var h = br.side * (.6f + rnd.nextFloat() * .7f)
            val step = .004f + rnd.nextFloat().let { it * it } * .013f
            for (j in 0 until br.n) {
                br.px[j] = px; br.py[j] = py; br.pz[j] = pz
                px += kotlin.math.cos(h) * step * (if (k % 2 == 0) 1 else -1); py += kotlin.math.sin(h) * step
                pz += (rnd.nextFloat() - .5f) * step * 1.2f; h += (rnd.nextFloat() - .5f) * 1.3f
            }
        }
    }

    private fun hand(p: HandPose, on: Boolean, palm: Float) {
        maskCount = 0
        if (!on || !visible) return
        val i = p.img
        fun bone(f: Int, t: Int, w: Float) {
            val o = maskCount++ * Particles.STRIDE
            mask[o] = i[f * 2]; mask[o + 1] = i[f * 2 + 1]; mask[o + 2] = i[t * 2]; mask[o + 3] = i[t * 2 + 1]; mask[o + 4] = w * palm
            mask[o + 5] = 1f; mask[o + 6] = 1f; mask[o + 7] = 1f; mask[o + 8] = 0f
        }
        for (f in 0..4) for (j in 1..3) bone(f * 4 + j, f * 4 + j + 1, if (f == 0) .13f else .105f)
        for (k in intArrayOf(1, 5, 9, 13, 17)) bone(0, k, .19f)
        bone(5, 9, .16f); bone(9, 13, .16f); bone(13, 17, .16f)
    }

    private fun sparks(ps: Particles, v: View3D, count: Float) {
        var k = count.toInt() + if (rnd.nextFloat() < count % 1f) 1 else 0
        while (k-- > 0) {
            val s = rnd.nextFloat(); val e = if (rnd.nextBoolean()) 1f else -1f
            point(s, e * edge(s), 0f, v) ?: continue
            val u = 1f / (2 * v.tan * cam[2])
            ps.mote(v.viewX(cam), v.viewY(cam), (rnd.nextFloat() - .5f) * .05f * u, (rnd.nextFloat() - .6f) * .05f * u, .5f + rnd.nextFloat() * 1.1f, u * (.0004f + .0012f * rnd.nextFloat().let { it * it * it }))
        }
    }

    /** Half-width of the opening in metres at [s] (0..1 along the cut). */
    private fun edge(s: Float) = width * length / 2 * (1 - (2 * s - 1) * (2 * s - 1))

    private var bx = 0f; private var by = 0f; private var bz = 0f

    /** Rift coordinates to camera space ([cam]); null when behind the camera. */
    private fun point(s: Float, c: Float, z: Float, v: View3D): FloatArray? {
        for (k in 0..2) tmp[k] = a[k] + (b[k] - a[k]) * s + (if (k == 0) bx else if (k == 1) by else bz) * c + n[k] * z
        v.toCam(tmp, cam)
        return if (cam[2] > .03f) cam else null
    }

    /** Emits the glowing crack lines as capsules. Call every frame after [update]; also refreshes the plane's axes. */
    fun write(ps: Particles, v: View3D, gain: Float) {
        if (!visible) return
        if (state == State.DRAW) face(v)
        val l = max(length, 1e-4f)
        val ax = (b[0] - a[0]) / l; val ay = (b[1] - a[1]) / l; val az = (b[2] - a[2]) / l
        bx = n[1] * az - n[2] * ay; by = n[2] * ax - n[0] * az; bz = n[0] * ay - n[1] * ax
        val g = gain * form.coerceAtLeast(0f) * (1f - .84f * smooth(0f, .7f, open))
        val cells = (l / .0062f).toInt().coerceIn(2, 150)
        for (side in 0..1) {
            val sg = if (side == 0) 1f else -1f
            if (open < .02f && side == 1) break
            var ox = 0f; var oy = 0f; var ok = false
            for (k in 0..cells) {
                val s = k / cells.toFloat(); val taper = min(1f, min(s, 1 - s) * 9f)
                val q = point(s, sg * edge(s) + jag[k] * taper, jagZ[k] * taper * .5f, v)
                if (q == null) { ok = false; continue }
                val x = v.viewX(q); val y = v.viewY(q); val u = 1f / (2 * v.tan * q[2])
                if (ok) {
                    val w = u * (.00035f + .0007f * taper) * (.55f + 90f * abs(jagZ[k]))
                    if (open < .5f) ps.solid(ox + w * 1.6f, oy + w * 1.6f, x + w * 1.6f, y + w * 1.6f, w * 1.3f, .01f, .012f, .02f, .75f * g)
                    ps.line(ox, oy, x, y, w, 2.2f * g, 3.1f * g, 3.6f * g)
                }
                ox = x; oy = y; ok = true
            }
        }
        for (br in branches) {
            val s = br.at[0] / l
            if (s > 1f) continue
            val base = br.side * edge(s); var ox = 0f; var oy = 0f; var ok = false
            val grow = smooth(0f, .02f, l - br.at[0]) * (1 - damage * .5f)
            for (j in 0 until br.n) {
                val q = point(s + br.px[j] * grow / l, base + br.py[j] * grow, br.pz[j] * grow, v) ?: break
                val x = v.viewX(q); val y = v.viewY(q); val u = 1f / (2 * v.tan * q[2])
                if (ok) { val f = g * (1 - j / br.n.toFloat()) * .75f; ps.line(ox, oy, x, y, u * .00034f, 1.5f * f, 2.3f * f, 2.8f * f) }
                ox = x; oy = y; ok = true
            }
        }
    }

    /** Camera-space frame for the shader: centre, axis, side, normal (3 floats each), then half length. */
    fun frame(v: View3D, out: FloatArray) {
        for (k in 0..2) tmp[k] = (a[k] + b[k]) / 2
        v.toCam(tmp, cam); cam.copyInto(out, 0)
        val l = max(length, 1e-4f)
        v.dirToCam((b[0] - a[0]) / l, (b[1] - a[1]) / l, (b[2] - a[2]) / l, cam); cam.copyInto(out, 3)
        v.dirToCam(bx, by, bz, cam); cam.copyInto(out, 6)
        v.dirToCam(n[0], n[1], n[2], cam); cam.copyInto(out, 9)
        out[12] = l / 2
    }

    companion object { const val WIDTH = .46f }
}
