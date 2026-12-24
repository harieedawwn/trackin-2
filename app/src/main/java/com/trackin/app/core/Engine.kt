package com.trackin.app.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Hand pose in, things to draw out. View space: y 0 (top)..1 (bottom), x 0..aspect. No Android classes.
 * CHARGE -> (combo) MERGE -> HELD -> thumb holds a finger, finger snaps out -> FLY -> blast (COOL).
 * A closed fist only holds the orb; opening it never fires.
 */
class Engine(val params: FxParams, seed: Int = 11) {
    enum class State { CHARGE, MERGE, HELD, FLY, COOL }

    var mode = Mode.COMBO
        set(v) { if (field != v) { field = v; reset() } }
    var state = State.CHARGE; private set
    var hint = Hint.SHOW_HAND; private set
    val orbs = Array(3) { Orb(Kind.entries[it]) }
    val shocks = Array(2) { Shock() }
    val blast = Blast()
    /** Pushes shots into the scene; set for the back camera, 0 for selfies. */
    var awayBias = .75f
    val particles = Particles(Random(seed))
    /** 0..1 white-out, kept short and low. */
    var flash = 0f; private set
    /** 0..1 how much the room darkens, like a camera exposing for a bright source. */
    var dim = 0f; private set
    /** Particle multiplier from the quality level. */
    var quality = 1f
    /** Fired orbs so far; the UI uses changes for haptics. */
    var shots = 0; private set
    var merges = 0; private set
    val metrics = HandMetrics()

    private val charge = FloatArray(2)
    private val miss = FloatArray(2)
    private val up = BooleanArray(4)
    private var merge = 0f; private var orbit = 0f; private var sep = 0f
    private var held = Kind.PURPLE; private var heldAge = 0f
    private var sincePinch = 9f; private var pinched = 0f; private var pinchBlend = 0f
    private var flicker = 1
    private var lost = 9f; private var cool = 0f
    private var palm = 0.15f
    private var tx = 0f; private var ty = 0f; private var tipSpeed = 0f
    private var fx = 0f; private var fy = 0f; private var fz = 0f; private var ox = 0f; private var oy = 0f; private var or0 = 0f; private var ft = 0f

    val anyActive get() = orbs.any { it.active } || particles.count > 0 || shocks.any { it.on } || blast.on || flash > .003f || dim > .004f

    fun reset() {
        state = State.CHARGE; charge.fill(0f); merge = 0f; pinched = 0f; sincePinch = 9f; pinchBlend = 0f
        for (o in orbs) { o.active = false; o.form = 0f }
    }

    fun update(dtRaw: Float, pose: HandPose, aspect: Float) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        val seen = pose.present
        if (seen) { metrics.update(pose); readHand(dt, pose) } else { lost += dt; tipSpeed = 0f }
        for (s in shocks) s.age += dt
        blast.age += dt
        flash *= exp(-dt * 9f)

        when (state) {
            State.CHARGE -> doCharge(dt, pose, seen)
            State.MERGE -> doMerge(dt, pose, seen)
            State.HELD -> doHeld(dt, pose, seen)
            State.FLY -> doFly(dt, aspect)
            State.COOL -> { cool -= dt; if (cool <= 0f) reset() }
        }
        val glow = orbs.maxOf { if (it.active) it.form * it.energy * (if (it.kind == Kind.PURPLE) 1f else .5f) else 0f }
        dim += (min(.42f, glow * .36f + (if (blast.on) (1 - blast.t) * .25f else 0f)) * params.dim - dim) * (1 - exp(-dt * 5f))

        particles.update(dt, orbs)
        particles.begin()
        val gain = params.brightness
        for (o in orbs) if (o.active) {
            o.spin += dt * (if (o.kind == Kind.BLUE) 1.5f else 1f) * (.8f + o.energy)
            val rate = when (o.kind) { Kind.RED -> 170f; Kind.BLUE -> 330f; Kind.PURPLE -> 420f }
            particles.emit(o, dt, rate * params.density * quality)
            if (o.kind != Kind.BLUE) particles.filaments(o, dt, if (o.kind == Kind.RED) 5 else 4, gain)
        }
        if (state == State.MERGE) particles.bridge(orbs[0], orbs[1], 2, gain * merge)
        particles.write(gain)
        hint = nextHint(seen)
    }

    private fun readHand(dt: Float, p: HandPose) {
        val back = lost > .15f
        lost = 0f
        palm = if (back) metrics.palm else palm + (metrics.palm - palm) * (1 - exp(-dt * 14f))
        for (i in 0..3) up[i] = metrics.straight[i] > if (up[i]) .62f else .80f
        val nx = (p.img[16] + p.img[24]) / 2; val ny = (p.img[17] + p.img[25]) / 2
        val v = if (back) 0f else hypot(nx - tx, ny - ty) / dt / palm
        tipSpeed += (v - tipSpeed) * (1 - exp(-dt * 12f)); tx = nx; ty = ny
        // A fist also puts the thumb on the fingers: loading a flick needs some other finger to be relaxed or open.
        var free = -1f
        for (i in 0..3) if (i != metrics.pinchFinger) free = max(free, metrics.straight[i])
        if (metrics.pinch < .30f && free > .4f) { flicker = metrics.pinchFinger; pinched += dt; sincePinch = 0f } else { sincePinch += dt; if (sincePinch > .45f) pinched = 0f }
        pinchBlend += ((if (metrics.pinch < .42f) 1f else 0f) - pinchBlend) * (1 - exp(-dt * 16f))
    }

    /** Point just past a fingertip, along the finger. */
    private fun tip(p: HandPose, tip: Int, mcp: Int, gap: Float, o: Orb, dt: Float) {
        val i = p.img
        var dx = i[tip * 2] - i[mcp * 2] + .5f * (i[mcp * 2] - i[0]); var dy = i[tip * 2 + 1] - i[mcp * 2 + 1] + .5f * (i[mcp * 2 + 1] - i[1])
        val n = max(hypot(dx, dy), 1e-4f); dx /= n; dy /= n
        place(o, i[tip * 2] + dx * gap, i[tip * 2 + 1] + dy * gap, dt)
    }

    private fun place(o: Orb, x: Float, y: Float, dt: Float) {
        if (o.active && o.form > .02f) { o.vx = (x - o.x) / dt; o.vy = (y - o.y) / dt } else { o.vx = 0f; o.vy = 0f }
        o.x = x; o.y = y
    }

    private fun radius(k: Kind) = palm * params.size * (if (k == Kind.PURPLE) .40f else .25f)

    private fun doCharge(dt: Float, p: HandPose, seen: Boolean) {
        val folded = !(up[2] && up[3]) // an open palm should not start anything
        val want0: Boolean; val want1: Boolean
        when (mode) {
            Mode.COMBO -> { want0 = up[0]; want1 = up[1] }
            Mode.RED -> { want0 = up[0] || up[1]; want1 = false }
            Mode.BLUE -> { want0 = false; want1 = up[0] || up[1] }
            Mode.PURPLE -> { want0 = false; want1 = false }
        }
        for (k in 0..1) {
            val want = seen && (if (k == 0) want0 else want1) && (folded || charge[k] > .3f)
            miss[k] = if (want) 0f else miss[k] + dt
            // Short dropouts do not eat the charge.
            charge[k] = (charge[k] + if (want) dt / .75f else if (miss[k] > .22f) -dt / .45f else 0f).coerceIn(0f, 1f)
            val o = orbs[k]
            o.active = charge[k] > .01f
            o.form = smooth(0f, 1f, charge[k]); o.energy = .55f + .45f * charge[k]
            o.r = radius(o.kind) * (.35f + .65f * o.form)
            if (seen && o.active) {
                val finger = if (mode == Mode.COMBO) k else if (up[0]) 0 else 1
                tip(p, if (finger == 0) 8 else 12, if (finger == 0) 5 else 9, o.r * 1.25f, o, dt)
            }
        }
        // Red or blue can be flicked straight away, without making purple. A thumb resting on the folded middle finger
        // while the index points up is the normal "one" sign, not a flick.
        if (seen && pinched > .07f && sincePinch == 0f && mode != Mode.PURPLE && (flicker == 0 || !up[0])) {
            val k = when { charge[0] > .55f && charge[1] > .55f -> flicker; charge[0] > .55f -> 0; charge[1] > .55f -> 1; else -> -1 }
            if (k >= 0) {
                orbs[1 - k].let { if (it.active) particles.burst(it.kind, it.x, it.y, it.r, 30, 3f); it.active = false; it.form = 0f }
                charge.fill(0f); enterHeld(orbs[k].kind, true); return
            }
        }
        if (mode == Mode.COMBO && orbs[0].active && orbs[1].active) apart(orbs[0], orbs[1])
        if (mode == Mode.PURPLE) {
            val o = orbs[2]
            val want = seen && up[0] && up[1] && metrics.tipGap < .42f && (folded || o.form > .3f)
            heldAge = (heldAge + if (want) dt / .9f else -dt / .5f).coerceIn(0f, 1f)
            o.active = heldAge > .01f; o.form = smooth(0f, 1f, heldAge) * .999f; o.energy = .5f + .5f * heldAge; o.r = radius(o.kind) * (.3f + .7f * o.form)
            if (seen && o.active) hold(o, p, dt)
            if (heldAge >= 1f) enterHeld(Kind.PURPLE)
        } else if (mode != Mode.COMBO) {
            val k = if (mode == Mode.RED) 0 else 1
            if (charge[k] >= 1f) enterHeld(orbs[k].kind)
        } else if (seen && charge[0] > .85f && charge[1] > .85f && metrics.tipGap < .30f) {
            state = State.MERGE; merge = 0f
            orbit = kotlin.math.atan2(orbs[0].y - orbs[1].y, orbs[0].x - orbs[1].x)
            sep = hypot(orbs[0].x - orbs[1].x, orbs[0].y - orbs[1].y) / 2
        }
    }

    /** Two bodies side by side never overlap; they visibly resist until the fingers really close. */
    private fun apart(a: Orb, b: Orb) {
        val dx = b.x - a.x; val dy = b.y - a.y; val d = max(hypot(dx, dy), 1e-4f)
        val lack = (a.r + b.r) * 1.08f - d
        if (lack > 0) { val k = lack / 2 / d; a.x -= dx * k; a.y -= dy * k; b.x += dx * k; b.y += dy * k }
    }

    private fun doMerge(dt: Float, p: HandPose, seen: Boolean) {
        // Swirling the hand speeds it up; opening the fingers or losing the hand backs out.
        val closed = seen && metrics.tipGap < .42f
        merge += if (closed) dt / 1.25f * (1f + min(1.2f, tipSpeed * .16f)) else if (lost > .25f || seen) -dt / .5f else 0f
        if (merge < 0f) { state = State.CHARGE; return }
        val a = orbs[0]; val b = orbs[1]
        val m = merge.coerceAtMost(1f)
        orbit += dt * (3f + 24f * m * m)
        val r = radius(Kind.RED)
        val dist = max(sep, r) * (1f - smooth(.15f, 1f, m)) + r * .10f
        var cx = (a.x + b.x) / 2; var cy = (a.y + b.y) / 2
        if (seen) { hold(orbs[2], p, dt); cx = orbs[2].x; cy = orbs[2].y }
        val squash = .8f // slight tilt so the orbit reads as depth
        for (o in arrayOf(a, b)) {
            val s = if (o === a) 1f else -1f
            o.r = r * (1f - .35f * m); o.energy = 1f + .5f * m; o.form = 1f; o.active = true
            place(o, cx + cos(orbit) * dist * s, cy + sin(orbit) * dist * s * squash, dt)
        }
        if (merge >= 1f) {
            a.active = false; b.active = false; charge.fill(0f); merges++
            orbs[2].x = cx; orbs[2].y = cy
            particles.burst(Kind.PURPLE, cx, cy, radius(Kind.PURPLE), (150 * params.density * quality).toInt(), 9f)
            shock(cx, cy, 1f, .55f); flash = .45f
            enterHeld(Kind.PURPLE)
        }
    }

    private fun enterHeld(k: Kind, flick: Boolean = false) { state = State.HELD; held = k; heldAge = if (flick) 1f else 0f; if (!flick) pinched = 0f; sincePinch = if (flick) 0f else 9f; lost = min(lost, .1f) }

    /** Anchor for a held orb: past the fingertips, sliding over to the thumb-finger pinch when loading the flick. */
    private fun hold(o: Orb, p: HandPose, dt: Float) {
        val i = p.img
        val single = o.kind != Kind.PURPLE
        val t = if (single && up[0]) 8 else 12
        val mx = if (single) i[t * 2] else (i[16] + i[24]) / 2; val my = if (single) i[t * 2 + 1] else (i[17] + i[25]) / 2
        val px = (i[8] + mx) / 2; val py = (i[9] + my) / 2
        var dx = mx - i[18] + .5f * (i[18] - i[0]); var dy = my - i[19] + .5f * (i[19] - i[1])
        val n = max(hypot(dx, dy), 1e-4f); dx /= n; dy /= n
        val bx = lerp(mx, px, pinchBlend * .5f); val by = lerp(my, py, pinchBlend * .5f)
        val gap = max(o.r, palm * .1f) * 1.15f
        place(o, bx + dx * gap, by + dy * gap, dt)
    }

    private fun doHeld(dt: Float, p: HandPose, seen: Boolean) {
        val o = orbs[held.ordinal]
        heldAge += dt
        val loaded = pinched > .06f && sincePinch < .3f
        val pop = 1f + .22f * exp(-heldAge * 5f) * sin(heldAge * 16f) // settles like a real mass, once
        val r = radius(held) * pop * (1f - .22f * pinchBlend)
        o.active = true; o.energy = 1f + .35f * pinchBlend
        o.form = if (lost > .5f) o.form - dt / .8f else min(1f, max(o.form, .6f) + dt * 5f)
        o.r += (r - o.r) * (1 - exp(-dt * 22f))
        if (o.form <= 0f) { reset(); return }
        if (!seen) return
        hold(o, p, dt)
        if (loaded && metrics.pinch > .55f && metrics.straight[flicker] > .5f) fire(o, p)
    }

    private fun fire(o: Orb, p: HandPose) {
        val w = p.world
        // Direction of the finger that did the flick, in 3D, so it can also fly at the camera.
        val k = if (flicker == 1) 9 else 5
        fx = w[(k + 3) * 3] - w[k * 3]; fy = w[(k + 3) * 3 + 1] - w[k * 3 + 1]; fz = w[(k + 3) * 3 + 2] - w[k * 3 + 2]
        // The finger's direction on the image is more accurate than the world estimate: use it for x,y.
        val ix = p.img[(k + 3) * 2] - p.img[k * 2]; val iy = p.img[(k + 3) * 2 + 1] - p.img[k * 2 + 1]
        val wl = hypot(fx, fy); val il = max(hypot(ix, iy), 1e-4f)
        fx = ix / il * wl; fy = iy / il * wl
        val n = max(sqrt(fx * fx + fy * fy + fz * fz), 1e-5f)
        fx /= n; fy /= n; fz = (fz / n * .9f).let { if (abs(it) < .25f) it * .4f else it } + awayBias
        ox = o.x; oy = o.y; or0 = max(o.r, radius(held) * .9f); ft = 0f
        state = State.FLY; shots++
        shock(o.x, o.y, if (held == Kind.PURPLE) .9f else .6f, .4f); flash = max(flash, .22f)
        particles.burst(held, o.x, o.y, or0, (120 * params.density * quality).toInt(), 10f)
    }

    private fun doFly(dt: Float, aspect: Float) {
        val o = orbs[held.ordinal]
        ft += dt
        val s = .30f * ft + 1.9f * ft * ft
        val depth = max(.16f, 1f + fz * s * 1.9f)
        o.active = true; o.form = 1f; o.energy = 1.35f
        o.r = or0 / depth
        // True perspective: going away converges on the vanishing point, coming closer spreads from it.
        val cx = aspect / 2; val cy = .40f
        place(o, cx + (ox + fx * s * .42f - cx) / depth, cy + (oy + fy * s * .42f - cy) / depth, dt)
        o.vx = o.vx.coerceIn(-6f, 6f); o.vy = o.vy.coerceIn(-6f, 6f)
        if (held == Kind.PURPLE) particles.trail(o, (9 * params.density * quality).toInt())
        val out = o.x < 0f || o.x > aspect || o.y < 0f || o.y > 1f
        val near = depth <= .165f
        if (out || near || depth > 4.6f || ft > 1.15f) detonate(o, aspect, near)
    }

    private fun detonate(o: Orb, aspect: Float, near: Boolean) {
        val big = if (held == Kind.PURPLE) 1f else .6f
        blast.kind = held; blast.age = 0f; blast.life = .75f + .55f * big
        blast.x = o.x.coerceIn(0f, aspect); blast.y = o.y.coerceIn(0f, 1f)
        blast.r = (.13f + .12f * big) * params.size.coerceIn(.6f, 1.6f)
        flash = if (near) .55f else .20f + .28f * big
        shock(blast.x, blast.y, 1.1f + 1.2f * big, .8f)
        particles.explode(held, blast.x, blast.y, blast.r * .6f, (420 * big * params.density * quality).toInt())
        o.active = false; o.form = 0f; cool = .7f; state = State.COOL
    }

    private fun shock(x: Float, y: Float, size: Float, life: Float) {
        val s = shocks.maxBy { it.age / it.life }
        s.x = x; s.y = y; s.size = size; s.life = life; s.age = 0f
    }

    private fun nextHint(seen: Boolean) = when (state) {
        State.CHARGE -> when {
            !seen -> Hint.SHOW_HAND
            mode == Mode.PURPLE -> if (up[0] && up[1]) (if (metrics.tipGap < .42f) Hint.HOLD else Hint.CLOSE_FINGERS) else Hint.CLOSE_FINGERS
            mode != Mode.COMBO -> if (up[0] || up[1]) Hint.HOLD else Hint.RAISE_FINGER
            !up[0] && !(sincePinch < .3f && charge[0] > .55f) -> Hint.RAISE_INDEX
            sincePinch < .3f && !up[0] && charge[0] > .55f -> Hint.FLICK
            charge[0] < .85f && !up[1] -> Hint.HOLD
            !up[1] -> Hint.RAISE_MIDDLE
            charge[1] < .85f || charge[0] < .85f -> Hint.HOLD
            else -> Hint.CLOSE_FINGERS
        }
        State.MERGE -> Hint.KEEP_CLOSED
        State.HELD -> if (!seen) Hint.SHOW_HAND else if (sincePinch < .3f) Hint.FLICK else Hint.PINCH
        else -> Hint.NONE
    }
}
