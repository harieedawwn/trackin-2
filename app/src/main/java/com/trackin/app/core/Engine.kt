package com.trackin.app.core

import kotlin.math.atan2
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
 * Hand: CHARGE -> (combo) MERGE -> HELD. A flick or a hard swing lets go; released orbs fly and detonate on their own.
 */
class Engine(val params: FxParams, seed: Int = 11) {
    enum class State { CHARGE, MERGE, HELD }

    var mode = Mode.COMBO
        set(v) { if (field != v) { field = v; reset() } }
    var state = State.CHARGE; private set
    val orbs = Array(3) { Orb(Kind.entries[it]) }
    val flights = Array(3) { Flight() }
    val blasts = Array(3) { Blast() }
    val shocks = Array(4) { Shock() }
    val particles = Particles(Random(seed))
    val rift = Rift(Random(seed + 1))
    val fire = Fire(Random(seed + 2))
    /** 0..1 white-out. */
    var flash = 0f; private set
    /** 0..1 how much the room darkens, like a camera exposing for a bright source. */
    var dim = 0f; private set
    /** Picture offset in view heights while something heavy goes off. */
    var shakeX = 0f; private set
    var shakeY = 0f; private set
    private var shake = 0f; private var clock = 0f
    /** Particle multiplier from the quality level. */
    var quality = 1f
    /** Selfie camera: things fly at the lens unless the hand clearly says otherwise. */
    var selfie = false
    /** Draw the tracked bones, for checking what the camera sees. */
    var skeleton = false
    /** Counters the UI compares for haptics. */
    var shots = 0; private set
    var merges = 0; private set
    var booms = 0; private set
    val metrics = HandMetrics()
    /** The first capsules of [particles] belong to the rift. */
    var riftCaps = 0; private set

    private val flick = Flick()
    private val fling = Fling()
    private val charge = FloatArray(2)
    private val miss = FloatArray(2)
    private val up = BooleanArray(4)
    private var merge = 0f; private var orbit = 0f; private var sep = 0f; private var parted = 0f
    private var held = Kind.PURPLE; private var heldAge = 0f; private var pinchBlend = 0f
    private var lost = 9f
    private var rest = 0f
    /** Where between index (0) and middle (1) the held orb sits; negative when nothing is held. */
    private var carrier = -1f
    private var palm = 0.15f

    val anyActive get() = orbs.any { it.active } || particles.count > 0 || shocks.any { it.on } || blasts.any { it.on } || rift.visible || fire.alive ||
        flash > .003f || dim > .004f || skeleton

    /** Forget what the hand was doing. Things already released carry on. */
    fun reset() {
        state = State.CHARGE; charge.fill(0f); merge = 0f; pinchBlend = 0f; heldAge = 0f; carrier = -1f
        flick.reset(); fling.reset()
        for (o in orbs) if (!flights[o.kind.ordinal].on) { o.active = false; o.form = 0f }
        if (mode != Mode.RIFT) rift.close()
        if (mode != Mode.FIRE) fire.reset()
    }

    /** [t]: time of the shown camera frame in seconds; [view]: where the camera is, for things that stay in the room. */
    fun update(dtRaw: Float, pose: HandPose, aspect: Float, t: Float = clock + dtRaw, view: View3D? = null) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        clock += dt
        val seen = pose.present
        if (seen) { metrics.update(pose); readHand(dt) } else lost += dt
        val i = pose.img
        val fired = flick.update(dt, metrics, seen, params.flick)
        val flung = fling.update(dt, t, seen, (i[10] + i[18] + i[26] + i[34]) / 4, (i[11] + i[19] + i[27] + i[35]) / 4, palm, params.fling * (if (mode == Mode.FIRE) .5f else 1f)) // knuckles: folding a finger is not a swing. Fire is meant to be fanned, so it takes a harder one

        if (mode == Mode.RIFT) rift.update(dt, pose, metrics, seen, fling.speed, aspect, view ?: FLAT.also { it.aspect = aspect }, particles, params)
        else {
            rift.fade(dt, view ?: FLAT.also { it.aspect = aspect }, particles)
            if (mode != Mode.FIRE) when (state) {
                State.CHARGE -> doCharge(dt, pose, seen, fired, flung)
                State.MERGE -> doMerge(dt, pose, seen)
                State.HELD -> doHeld(dt, pose, seen, fired, flung)
            }
        }
        fire.frame(aspect)
        fire.update(dt, t, pose, metrics, seen, palm, mode == Mode.FIRE, params.size)
        if (mode == Mode.FIRE) {
            if (flung && fire.glow > .3f && !fire.ball.on) {
                val n = max(hypot(fling.vx, fling.vy), 1e-3f)
                fire.throwBall(fling.vx / n, fling.vy / n, depthOfSwing(n), palm, params.size); shots++
            }
            if (fire.glow > .2f && seen) particles.sparks(fire.x, fire.y - palm * .3f, palm, (46 * fire.glow * params.density * quality * dt + rndf()).toInt())
        }
        if (fire.bang != 0) {
            val big = fire.push[4]; booms++
            flash = max(flash, .10f + .16f * big); shake = max(shake, .25f + .6f * big)
            shock(fire.push[0], fire.push[1], .9f + 1.1f * big, .6f)
            particles.burst(Kind.RED, fire.push[0], fire.push[1], palm * .5f, ((90 + 160 * big) * params.density * quality).toInt(), 9f)
        }
        for (k in 0..2) if (flights[k].on) fly(k, dt, aspect)
        for (b in blasts) if (b.on) boom(b, dt)
        for (s in shocks) s.age += dt
        flash *= exp(-dt * 8f)
        shake *= exp(-dt * 3.2f)
        val a = shake * params.shake * .030f
        shakeX = a * (sin(clock * 71f) + .6f * sin(clock * 113f + 1f)); shakeY = a * (sin(clock * 83f + 2f) + .6f * sin(clock * 127f))

        var want = 0f
        for (o in orbs) if (o.active) want = max(want, o.form * o.energy * (if (o.kind == Kind.PURPLE) .36f else .18f))
        want = min(want, .42f)
        for (b in blasts) if (b.on) want = max(want, if (b.kind == Kind.PURPLE) (if (b.charging) .85f else .62f * (1 - b.t)) else .3f * (1 - b.t))
        want = max(want, rift.presence * .22f)
        want = max(want, min(fire.glow, 1f) * .26f)
        val speed = if (blasts.any { it.on && it.charging && it.kind == Kind.PURPLE }) 22f else 5f
        dim += ((want * params.dim).coerceAtMost(.92f) - dim) * (1 - exp(-dt * speed))

        particles.update(dt, orbs)
        particles.begin()
        val gain = params.brightness
        rift.write(particles, view ?: FLAT, gain) // first, so it can be drawn apart, behind the hand
        riftCaps = particles.capCount
        for (o in orbs) if (o.active) {
            o.spin += dt * (if (o.kind == Kind.BLUE) 1.5f else 1f) * (.8f + o.energy)
            val rate = when (o.kind) { Kind.RED -> 170f; Kind.BLUE -> 330f; Kind.PURPLE -> 420f }
            particles.emit(o, dt, rate * params.density * quality)
            if (o.kind != Kind.BLUE) particles.filaments(o, dt, if (o.kind == Kind.RED) 5 else 4, gain)
        }
        if (state == State.MERGE) particles.bridge(orbs[0], orbs[1], 2, gain * merge)
        particles.write(gain)
        if (skeleton && seen) particles.bones(pose, palm)
    }

    private fun readHand(dt: Float) {
        val back = lost > .15f
        lost = 0f
        palm = if (back) metrics.palm else palm + (metrics.palm - palm) * (1 - exp(-dt * 14f))
        // Real raised fingers measure 0.75-0.95, folded ones below 0: a wide gap between the two limits stops flicker.
        for (i in 0..3) up[i] = metrics.straight[i] > if (up[i]) .38f else .64f
        val p = min(metrics.pinch[0], metrics.pinch[1])
        pinchBlend += ((if (p < .42f) 1f else 0f) - pinchBlend) * (1 - exp(-dt * 16f))
    }

    /** Point just past a fingertip, along the finger. */
    private fun tip(p: HandPose, tip: Int, mcp: Int, gap: Float, o: Orb, dt: Float) {
        val i = p.img
        var dx = i[tip * 2] - i[mcp * 2] + .5f * (i[mcp * 2] - i[0]); var dy = i[tip * 2 + 1] - i[mcp * 2 + 1] + .5f * (i[mcp * 2 + 1] - i[1])
        val n = max(hypot(dx, dy), 1e-4f); dx /= n; dy /= n
        place(o, i[tip * 2] + dx * gap, i[tip * 2 + 1] + dy * gap, dt)
    }

    private fun place(o: Orb, x: Float, y: Float, dt: Float) {
        if (o.active && o.form > .02f) { o.vx = ((x - o.x) / dt).coerceIn(-6f, 6f); o.vy = ((y - o.y) / dt).coerceIn(-6f, 6f) } else { o.vx = 0f; o.vy = 0f }
        o.x = x; o.y = y
    }

    private fun radius(k: Kind) = palm * params.size * (if (k == Kind.PURPLE) .40f else .25f)

    // ---- hand ----

    private fun doCharge(dt: Float, p: HandPose, seen: Boolean, fired: Int, flung: Boolean) {
        val folded = !(up[2] && up[3]) // an open palm should not start anything
        val want0: Boolean; val want1: Boolean
        when (mode) {
            Mode.COMBO -> { want0 = up[0]; want1 = up[1] }
            Mode.RED -> { want0 = up[0] || up[1]; want1 = false }
            Mode.BLUE -> { want0 = false; want1 = up[0] || up[1] }
            else -> { want0 = false; want1 = false }
        }
        // After letting go the hand rests a moment, so the shot has the stage.
        if (rest > 0f) { rest -= dt; charge.fill(0f); heldAge = 0f; for (k in 0..2) if (!flights[k].on) orbs[k].active = false; return }
        for (k in 0..1) {
            if (flights[k].on) { charge[k] = 0f; continue }
            // A finger under the thumb is being loaded, not lowered.
            val keep = seen && charge[k] > .5f && flick.held(k)
            val want = seen && (if (k == 0) want0 else want1) && (folded || charge[k] > .3f) || keep
            miss[k] = if (want) 0f else miss[k] + dt
            charge[k] = (charge[k] + if (want) dt / .7f else if (miss[k] > .3f) -dt / .45f else 0f).coerceIn(0f, 1f)
            val o = orbs[k]
            o.active = charge[k] > .01f
            o.form = smooth(0f, 1f, charge[k]); o.energy = .55f + .45f * charge[k]
            o.r = radius(o.kind) * (.35f + .65f * o.form)
            if (seen && o.active) {
                val finger = if (mode == Mode.COMBO) k else if (up[0]) 0 else 1
                tip(p, if (finger == 0) 8 else 12, if (finger == 0) 5 else 9, o.r * 1.25f, o, dt)
            }
        }
        if (mode == Mode.PURPLE && !flights[2].on) {
            val o = orbs[2]
            val want = seen && up[0] && up[1] && metrics.tipGap < .42f && (folded || o.form > .3f)
            heldAge = (heldAge + if (want) dt / .9f else -dt / .5f).coerceIn(0f, 1f)
            o.active = heldAge > .01f; o.form = smooth(0f, 1f, heldAge) * .999f; o.energy = .5f + .5f * heldAge; o.r = radius(o.kind) * (.3f + .7f * o.form)
            if (seen && o.active) hold(o, p, dt)
            if (heldAge >= 1f) enterHeld(Kind.PURPLE)
            return
        }
        if (flung && (charge[0] > .6f || charge[1] > .6f)) {
            for (k in 0..1) if (charge[k] > .6f) throwOrb(k) else if (orbs[k].active && !flights[k].on) orbs[k].active = false
            charge.fill(0f); flick.reset(); return
        }
        // Red or blue can be flicked straight away, without making purple. A thumb resting on the folded middle finger
        // while the index points up is the normal "one" sign, not a flick.
        val f = when { flick.loaded(0, params.flick) -> 0; flick.loaded(1, params.flick) && !up[0] -> 1; else -> fired.takeIf { it == 0 } ?: -1 }
        if (f >= 0) {
            val k = when { charge[0] > .5f && charge[1] > .5f -> f; charge[0] > .5f -> 0; charge[1] > .5f -> 1; else -> -1 }
            if (k >= 0) {
                orbs[1 - k].let { if (it.active && !flights[1 - k].on) { particles.burst(it.kind, it.x, it.y, it.r, 30, 3f); it.active = false; it.form = 0f } }
                charge.fill(0f); enterHeld(orbs[k].kind); heldAge = 1f
                if (fired >= 0) release(orbs[k], p, fired)
                return
            }
        }
        val a = orbs[0]; val b = orbs[1]
        if (mode == Mode.COMBO && a.active && b.active && !flights[0].on && !flights[1].on) apart(a, b)
        if (mode == Mode.COMBO) {
            if (seen && charge[0] > .85f && charge[1] > .85f && metrics.tipGap < .30f && !flights[2].on) {
                state = State.MERGE; merge = 0f; parted = 0f; carrier = .5f
                orbit = atan2(a.y - b.y, a.x - b.x); sep = hypot(a.x - b.x, a.y - b.y) / 2
            }
        } else {
            val k = if (mode == Mode.RED) 0 else 1
            if (charge[k] >= 1f) enterHeld(orbs[k].kind)
        }
    }

    /** Two bodies side by side never overlap; they visibly resist until the fingers really close. */
    private fun apart(a: Orb, b: Orb) {
        val dx = b.x - a.x; val dy = b.y - a.y; val d = max(hypot(dx, dy), 1e-4f)
        val lack = (a.r + b.r) * 1.08f - d
        if (lack > 0) { val k = lack / 2 / d; a.x -= dx * k; a.y -= dy * k; b.x += dx * k; b.y += dy * k }
    }

    private fun doMerge(dt: Float, p: HandPose, seen: Boolean) {
        // Swirling the hand speeds it up; opening the fingers or losing the hand backs out. Two closed fingers are sometimes
        // read as one for a few frames, so backing out needs a moment.
        val closed = seen && metrics.tipGap < .42f
        parted = if (closed) 0f else parted + dt
        merge += if (closed) dt / 1.15f * (1f + min(1.2f, fling.speed * .16f)) else if (parted > .3f) -dt / .5f else 0f
        if (merge < 0f) { state = State.CHARGE; return }
        val a = orbs[0]; val b = orbs[1]
        val m = merge.coerceAtMost(1f)
        orbit += dt * (3f + 24f * m * m)
        val r = radius(Kind.RED)
        val dist = max(sep, r) * (1f - smooth(.15f, 1f, m)) + r * .10f
        var cx = (a.x + b.x) / 2; var cy = (a.y + b.y) / 2
        if (seen) { hold(orbs[2], p, dt); cx = orbs[2].x; cy = orbs[2].y }
        for (o in arrayOf(a, b)) {
            val s = if (o === a) 1f else -1f
            o.r = r * (1f - .35f * m); o.energy = 1f + .5f * m; o.form = 1f; o.active = true
            place(o, cx + cos(orbit) * dist * s, cy + sin(orbit) * dist * s * .8f, dt) // slight tilt reads as depth
        }
        if (merge >= 1f) {
            a.active = false; b.active = false; charge.fill(0f); merges++
            orbs[2].x = cx; orbs[2].y = cy
            particles.burst(Kind.PURPLE, cx, cy, radius(Kind.PURPLE), (150 * params.density * quality).toInt(), 9f)
            shock(cx, cy, 1f, .55f); flash = max(flash, .4f)
            enterHeld(Kind.PURPLE)
        }
    }

    private fun enterHeld(k: Kind) { if (k != Kind.PURPLE) carrier = -1f; state = State.HELD; held = k; heldAge = 0f; lost = min(lost, .1f) }

    /**
     * Anchor for a held orb: just past the fingertip that carries it. Raised fingers carry; the thumb resting on a folded
     * finger changes nothing. With no finger raised, the one under the thumb does.
     */
    private fun hold(o: Orb, p: HandPose, dt: Float) {
        val i = p.img
        var a = .04f + smooth(.35f, .72f, metrics.straight[0]); var b = .04f + smooth(.35f, .72f, metrics.straight[1])
        if (flick.held(0)) a += .5f
        if (flick.held(1)) b += .5f
        if (o.kind != Kind.PURPLE) { // one finger, and it does not change its mind for a flicker
            val lead = if (carrier < 0f) 0f else .35f
            val want = if (a + (if (carrier < .5f) lead else 0f) >= b + (if (carrier >= .5f) lead else 0f)) 0f else 1f
            carrier = if (carrier < 0f || heldAge < .05f) want else carrier + (want - carrier) * (1 - exp(-dt * 14f))
        } else { val want = b / (a + b); carrier = if (carrier < 0f) want else carrier + (want - carrier) * (1 - exp(-dt * 14f)) }
        val k = carrier
        val x = lerp(i[16], i[24], k); val y = lerp(i[17], i[25], k); val bx = lerp(i[10], i[18], k); val by = lerp(i[11], i[19], k)
        var dx = x - bx + .5f * (bx - i[0]); var dy = y - by + .5f * (by - i[1])
        val n = max(hypot(dx, dy), 1e-4f); dx /= n; dy /= n
        val gap = max(o.r, palm * .1f) * 1.15f
        place(o, x + dx * gap, y + dy * gap, dt)
    }

    private fun doHeld(dt: Float, p: HandPose, seen: Boolean, fired: Int, flung: Boolean) {
        val o = orbs[held.ordinal]
        heldAge += dt
        val pop = 1f + .22f * exp(-heldAge * 5f) * sin(heldAge * 16f) // settles like a real mass, once
        val r = radius(held) * pop * (1f - .22f * pinchBlend)
        o.active = true; o.energy = 1f + .35f * pinchBlend
        o.form = if (lost > .5f) o.form - dt / .8f else min(1f, max(o.form, .6f) + dt * 5f)
        o.r += (r - o.r) * (1 - exp(-dt * 22f))
        if (o.form <= 0f) { reset(); return }
        if (flung && heldAge > .25f) { throwOrb(held.ordinal); reset(); return }
        if (!seen) return
        hold(o, p, dt)
        if (fired >= 0) release(o, p, fired)
    }

    // ---- release ----

    /** Which way "forward" is in depth: out of the palm. Seeing the palm means towards the lens. */
    private fun facing() = if (metrics.palmSeen) -1f else 1f

    private fun release(o: Orb, p: HandPose, finger: Int) {
        val w = p.world; val k = if (finger == 1) 9 else 5
        var x = p.img[(k + 3) * 2] - p.img[k * 2]; var y = p.img[(k + 3) * 2 + 1] - p.img[k * 2 + 1]
        val flat = hypot(w[(k + 3) * 3] - w[k * 3], w[(k + 3) * 3 + 1] - w[k * 3 + 1]); val deep = w[(k + 3) * 3 + 2] - w[k * 3 + 2]
        val n = max(hypot(x, y), 1e-4f); x = x / n * flat; y = y / n * flat
        val l = max(sqrt(flat * flat + deep * deep), 1e-4f)
        launch(o, x / l, y / l, if (params.aim != 0) params.aim * .9f else deep / l * .7f + facing() * .8f)
        reset()
    }

    private fun rndf() = ((clock * 7919f) % 1f)

    private fun depthOfSwing(n: Float) = if (params.aim != 0) params.aim * .6f else (fling.vz / n).coerceIn(-1.2f, 1.2f) + (if (selfie) -.35f else facing() * .35f)

    private fun throwOrb(k: Int) {
        val n = max(hypot(fling.vx, fling.vy), 1e-3f)
        // Swinging towards the lens makes the hand grow; otherwise it leaves the way the hand faces.
        launch(orbs[k], fling.vx / n, fling.vy / n, depthOfSwing(n))
    }

    private fun launch(o: Orb, dx: Float, dy: Float, dz: Float) {
        val f = flights[o.kind.ordinal]
        f.start(o.x, o.y, dx, dy, dz, max(o.r, radius(o.kind) * .9f))
        rest = if (o.kind == Kind.PURPLE) 2.2f else .45f
        o.active = true; o.form = 1f; shots++
        shock(o.x, o.y, if (o.kind == Kind.PURPLE) .9f else .6f, .4f); flash = max(flash, .16f)
        particles.burst(o.kind, o.x, o.y, f.r0, (120 * params.density * quality).toInt(), 10f)
    }

    private fun fly(k: Int, dt: Float, aspect: Float) {
        val f = flights[k]; val o = orbs[k]
        val end = f.step(dt, aspect)
        o.active = true; o.form = 1f; o.energy = 1.35f; o.r = f.r
        place(o, f.x, f.y, dt)
        particles.trail(o, ((if (o.kind == Kind.PURPLE) 9 else 5) * params.density * quality).toInt())
        if (end) {
            f.on = false; o.active = false; o.form = 0f
            val b = blasts[k]; val near = f.dz < 0
            b.kind = o.kind; b.age = 0f; b.stage = 0
            b.life = when (o.kind) { Kind.PURPLE -> 3.0f; Kind.RED -> 1.3f; Kind.BLUE -> 1.2f }
            b.x = o.x.coerceIn(aspect * .08f, aspect * .92f); b.y = o.y.coerceIn(.08f, .92f)
            b.r = (when (o.kind) { Kind.PURPLE -> .37f; Kind.RED -> .24f; Kind.BLUE -> .20f }) * (if (near) 1.35f else 1f) * params.size.coerceIn(.6f, 1.5f)
        }
    }

    private fun boom(b: Blast, dt: Float) {
        b.age += dt
        val n = params.density * quality
        if (b.kind != Kind.PURPLE) {
            if (b.stage == 0 && !b.charging) {
                b.stage = 9; booms++
                flash = max(flash, .3f); shake = max(shake, .45f); shock(b.x, b.y, 1.7f, .7f)
                particles.explode(b.kind, b.x, b.y, b.r * .6f, (300 * n).toInt())
            }
            return
        }
        // Everything is drawn in, silence, then it lets go in three waves.
        if (b.stage == 0) particles.implode(b.x, b.y, b.r, (900 * n * dt).toInt() + 1)
        if (b.stage == 0 && !b.charging) {
            b.stage = 1; booms++
            flash = .85f; shake = 1.25f
            shock(b.x, b.y, 3.0f, .95f)
            particles.explode(Kind.PURPLE, b.x, b.y, b.r * .75f, (800 * n).toInt())
        }
        if (b.stage == 1 && b.age > .32f) { b.stage = 2; shock(b.x, b.y, 2.4f, 1.1f); shake = max(shake, .8f); particles.explode(Kind.PURPLE, b.x, b.y, b.r * .95f, (320 * n).toInt()) }
        if (b.stage == 2 && b.age > .62f) { b.stage = 3; shock(b.x, b.y, 1.8f, 1.2f) }
        if (b.age in .3f..1.9f) particles.embers(b.x, b.y, b.r, (170 * n * dt + .5f).toInt())
    }

    private fun shock(x: Float, y: Float, size: Float, life: Float) {
        val s = shocks.maxBy { it.age / it.life }
        s.x = x; s.y = y; s.size = size; s.life = life; s.age = 0f
    }

    private companion object { val FLAT = View3D() }
}
