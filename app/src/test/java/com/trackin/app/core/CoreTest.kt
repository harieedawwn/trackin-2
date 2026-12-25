package com.trackin.app.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class CoreTest {
    private val dt = 1f / 60
    private fun pose(p: HandPoses.Pose?, x: Float = .28f, y: Float = .75f) = HandPose().apply {
        if (p != null) { HandPoses.world(p).copyInto(world); HandPoses.image(world, x, y, 1.6f).copyInto(img); present = true }
    }
    private fun Engine.run(p: HandPoses.Pose?, sec: Float) = repeat((sec / dt).toInt()) { update(dt, pose(p), .5f) }
    private fun Engine.toPurple() { run(HandPoses.ONE, 1f); run(HandPoses.TWO_OPEN, 1f); run(HandPoses.TWO_CLOSED, 1.6f) }

    @Test fun fullComboFires() {
        val e = Engine(FxParams())
        e.run(HandPoses.ONE, 1f); assertTrue(e.orbs[0].form > .95f); assertFalse(e.orbs[1].active)
        e.run(HandPoses.TWO_OPEN, 1f); assertTrue(e.orbs[1].form > .95f)
        assertEquals(Engine.State.CHARGE, e.state)
        e.run(HandPoses.TWO_CLOSED, 1.6f); assertEquals(Engine.State.HELD, e.state); assertEquals(1, e.merges)
        e.run(HandPoses.PINCH, .3f); assertEquals(0, e.shots)
        e.run(HandPoses.FLICK, .1f); assertEquals(1, e.shots)
        e.run(HandPoses.FLICK, 3f); assertEquals(1, e.shots); assertFalse(e.orbs[2].active)
    }

    @Test fun flickSurvivesMotionBlurDropout() {
        val e = Engine(FxParams()); e.toPurple(); e.run(HandPoses.PINCH, .3f); e.run(null, .15f); e.run(HandPoses.FLICK, .05f)
        assertEquals(1, e.shots)
    }

    @Test fun slowReleaseDoesNotFire() {
        val e = Engine(FxParams()); e.toPurple(); e.run(HandPoses.PINCH, .3f)
        for (i in 0..90) e.update(dt, pose(HandPoses.mix(HandPoses.PINCH, HandPoses.TWO_CLOSED, i / 90f)), .5f)
        assertEquals(0, e.shots); assertEquals(Engine.State.HELD, e.state)
    }

    @Test fun openingFingersCancelsMerge() {
        val e = Engine(FxParams()); e.run(HandPoses.TWO_OPEN, 1f); e.run(HandPoses.TWO_CLOSED, .5f); assertEquals(Engine.State.MERGE, e.state)
        e.run(HandPoses.TWO_OPEN, .8f); assertEquals(Engine.State.CHARGE, e.state); assertEquals(0, e.merges)
    }

    /** Natural finger motion instead of jumps: raising the second finger must not count as a flick. */
    @Test fun smoothTransitionsDoNotMisfire() {
        val e = Engine(FxParams()); val seq = listOf(HandPoses.FIST, HandPoses.ONE, HandPoses.ONE, HandPoses.TWO_OPEN, HandPoses.TWO_OPEN, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED, HandPoses.TWO_CLOSED)
        for ((a, b) in seq.zipWithNext()) for (i in 1..15) e.update(dt, pose(HandPoses.mix(a, b, i / 15f)), .5f)
        for (i in 1..60) e.update(dt, pose(HandPoses.TWO_CLOSED), .5f)
        assertEquals(0, e.shots); assertEquals(1, e.merges)
        for (i in 1..12) e.update(dt, pose(HandPoses.mix(HandPoses.TWO_CLOSED, HandPoses.PINCH, i / 12f)), .5f)
        e.run(HandPoses.PINCH, .2f); for (i in 1..5) e.update(dt, pose(HandPoses.mix(HandPoses.PINCH, HandPoses.FLICK, i / 5f)), .5f)
        assertEquals(1, e.shots)
    }

    /** Owner's report: "I only just made the flick pose and it already fired". */
    @Test fun gettingIntoPositionNeverFires() {
        for (ease in listOf(.2f, .5f, .8f)) for (n in 4..24 step 4) {
            val e = Engine(FxParams().apply { flick = ease }); e.toPurple()
            // Thumb comes in, brushes the index, slides on to the middle finger, wobbles there.
            val seq = listOf(HandPoses.TWO_CLOSED, HandPoses.PINCH_INDEX, HandPoses.PINCH, HandPoses.PINCH_INDEX, HandPoses.PINCH)
            for ((a, b) in seq.zipWithNext()) for (i in 1..n) e.update(dt, pose(HandPoses.mix(a, b, i / n.toFloat())), .5f)
            val r = Random(n)
            repeat(60) { val h = pose(HandPoses.PINCH); for (k in h.world.indices) h.world[k] += (r.nextFloat() - .5f) * .012f; e.update(dt, h, .5f) }
            assertEquals("ease $ease, $n frames", 0, e.shots); assertEquals(Engine.State.HELD, e.state)
            for (i in 1..5) e.update(dt, pose(HandPoses.mix(HandPoses.PINCH, HandPoses.FLICK, i / 5f)), .5f)
            e.run(HandPoses.FLICK, .1f); assertEquals("then a real flick, ease $ease", 1, e.shots)
        }
    }

    /** Values measured by the hand model on real hands: straight fingers 0.75-0.9, folded below 0. */
    @Test fun realFingersCountAsRaised() {
        val e = Engine(FxParams()); val bent = HandPoses.Pose(floatArrayOf(.32f, 1f, 1f, 1f), .05f, 0f)
        e.run(bent, 1.2f); assertTrue("straight=${e.metrics.straight[0]}", e.metrics.straight[0] in .65f..0.93f); assertTrue(e.orbs[0].form > .95f)
    }

    private fun Engine.swing(p: HandPoses.Pose, palmsPerSec: Float) {
        var x = .15f; var tt = 100f
        for (i in 0..11) { x += palmsPerSec * .15f * dt * (if (i < 8) 1f else .2f); tt += dt; update(dt, pose(p, x), .5f, tt) }
    }
    @Test fun hardSwingThrowsSoftOneDoesNot() {
        val e = Engine(FxParams()); e.run(HandPoses.ONE, 1f); e.swing(HandPoses.ONE, 4f); assertEquals(0, e.shots)
        e.run(HandPoses.ONE, .5f); e.swing(HandPoses.ONE, 24f); assertEquals(1, e.shots); assertTrue(e.flights[0].on)
        val b = Engine(FxParams()); b.run(HandPoses.TWO_OPEN, 1f); b.swing(HandPoses.TWO_OPEN, 24f); assertEquals(2, b.shots)
        b.run(null, 3f); assertEquals(2, b.booms)
    }

    /** Palm to the lens: at the camera. Back of the hand: into the scene. */
    @Test fun directionFollowsThePalm() {
        for (right in listOf(true, false)) {
            val e = Engine(FxParams())
            fun go(p: HandPoses.Pose, s: Float) = repeat((s / dt).toInt()) { e.update(dt, pose(p).also { it.right = right }, .5f) }
            go(HandPoses.ONE, 1f); go(HandPoses.PINCH_INDEX, .3f); go(HandPoses.FLICK, .1f)
            assertEquals(1, e.shots); assertEquals("palm ${e.metrics.palmSeen}", e.metrics.palmSeen, e.flights[0].dz < 0)
        }
    }

    // ---- rift ----
    private fun Engine.cut(v: View3D) {
        for (i in 0..20) update(dt, pose(HandPoses.OK, .12f, .6f), .5f, view = v)
        for (i in 0..40) update(dt, pose(HandPoses.OK, .12f + i * .006f, .6f - i * .002f), .5f, view = v)
        for (i in 0..60) update(dt, pose(HandPoses.FLICK, .36f, .5f), .5f, view = v)
    }
    @Test fun riftOpensStaysInTheRoomAndTears() {
        val e = Engine(FxParams()); e.mode = Mode.RIFT; val v = View3D().apply { aspect = .5f }
        e.cut(v); assertEquals(Rift.State.OPEN, e.rift.state); assertTrue("open ${e.rift.open}", e.rift.open > .85f)
        val cam = FloatArray(3); v.toCam(e.rift.a, cam); val x0 = v.viewX(cam); val y0 = v.viewY(cam)
        // Phone turns 10 degrees: the cut moves on the screen, not in the room.
        val c = kotlin.math.cos(.17f); val s = sin(.17f)
        floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c).copyInto(v.r)
        v.toCam(e.rift.a, cam); assertTrue(abs(v.viewX(cam) - x0) > .08f); assertTrue(abs(v.viewY(cam) - y0) < .03f)
        floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f).copyInto(v.r)
        for (i in 0..120) e.update(dt, pose(HandPoses.FLICK, .25f, .6f), .5f, view = v)
        assertEquals("a resting hand must not close it", Rift.State.OPEN, e.rift.state)
        var strokes = 0
        while (e.rift.state == Rift.State.OPEN && strokes < 20) { strokes++; for (i in 0..14) { val k = if (strokes % 2 == 0) i else 14 - i; e.update(dt, pose(HandPoses.FLICK, .08f + k * .024f, .75f), .5f, view = v) } }
        println("rift torn after $strokes strokes"); assertTrue("$strokes", strokes in 3..8)
        e.run(null, 1.5f); assertFalse(e.rift.visible)
    }
    @Test fun ordinaryHandsDoNotCut() { val e = Engine(FxParams()); e.mode = Mode.RIFT; for (p in listOf(HandPoses.ONE, HandPoses.TWO_OPEN, HandPoses.FIST, HandPoses.FLICK)) e.run(p, .6f); assertFalse(e.rift.visible) }

    /** A textured wall seen by a phone that sways and turns; error of a point on the wall after 3 s. */
    @Test fun anchorFollowsWalkingPhone() {
        val w = 144; val h = 256; val r = Random(5); val tex = FloatArray(512 * 512) { r.nextFloat() * 255 }
        repeat(2) { for (y in 1..510) for (x in 1..510) { val o = y * 512 + x; tex[o] = (tex[o] * 2 + tex[o - 1] + tex[o + 1] + tex[o - 512] + tex[o + 512]) / 6 } }
        fun wall(x: Float, y: Float): Float { val u = x * 330 + 256; val v = y * 330 + 256; val xi = u.toInt().coerceIn(0, 510); val yi = v.toInt().coerceIn(0, 510); val fx = u - xi; val fy = v - yi; val o = yi * 512 + xi
            return (tex[o] * (1 - fx) + tex[o + 1] * fx) * (1 - fy) + (tex[o + 512] * (1 - fx) + tex[o + 513] * fx) * fy }
        val an = SceneAnchor().apply { depth = .5f }; val gyro = View3D().apply { aspect = w / h.toFloat() }; val truth = View3D().apply { aspect = gyro.aspect }
        val img = FloatArray(w * h); val p = FloatArray(3); val spot = floatArrayOf(.03f, .02f, -.5f); val cam = FloatArray(3); var worst = 0f; var without = 0f
        for (f in 0..90) {
            val t = f / 30f; val yaw = .10f * sin(t * 2f); val c = kotlin.math.cos(yaw); val s = sin(yaw)
            floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c).let { it.copyInto(gyro.r); it.copyInto(truth.r) }
            truth.c[0] = .07f * sin(t * 1.3f); truth.c[1] = .03f * sin(t * 2.1f); truth.c[2] = -.05f * sin(t * .9f)
            for (y in 0 until h) for (x in 0 until w) { truth.dirToWorld((x / h.toFloat() - truth.aspect / 2) * 2 * truth.tan, (y / h.toFloat() - .5f) * 2 * truth.tan, 1f, p); val k = (-.5f - truth.c[2]) / p[2]; img[y * w + x] = wall(truth.c[0] + p[0] * k, truth.c[1] + p[1] * k) }
            an.process(img, w, h, f * 33_000_000L + 1, gyro, floatArrayOf(.0f, .7f, .4f, 1f))
            truth.toCam(spot, cam); val x0 = truth.viewX(cam); val y0 = truth.viewY(cam)
            gyro.c.fill(0f); gyro.toCam(spot, cam); without = maxOf(without, abs(gyro.viewX(cam) - x0))
            an.at(f * 33_000_000L + 1, gyro.c); gyro.toCam(spot, cam); worst = maxOf(worst, hypot(gyro.viewX(cam) - x0, gyro.viewY(cam) - y0))
        }
        println("anchor error ${"%.4f".format(worst)} of picture height, gyro alone ${"%.4f".format(without)}, points ${an.used}")
        assertTrue("$worst", worst < .02f)
    }

    /** Plain walls and straight edges, sensor noise, a phone held almost still: the effect must not wander off. */
    @Test fun anchorIsCalmInAPlainRoom() {
        val w = 144; val h = 256; val r = Random(9); val an = SceneAnchor().apply { depth = .4f }; val v = View3D().apply { aspect = w / h.toFloat() }
        val img = FloatArray(w * h); val spot = floatArrayOf(.05f, .02f, -.4f); val cam = FloatArray(3); val c = FloatArray(3); var worst = 0f; var fwd = 0f
        for (f in 0..240) {
            val sx = 4f * sin(f * .11f); val sy = 3f * sin(f * .07f)
            for (y in 0 until h) for (x in 0 until w) {
                val u = x + sx; val q = y + sy
                val base = when { q < 60 -> 225f; q < 92 && u > 30 -> 150f; q < 180 && u > 45 -> 95f; q < 180 -> 200f; else -> 170f }
                img[y * w + x] = base + (r.nextFloat() - .5f) * 7f
            }
            an.process(img, w, h, f * 33_000_000L + 1, v, null); an.at(f * 33_000_000L + 1, c)
            v.c.fill(0f); v.toCam(spot, cam); val x0 = v.viewX(cam) - sx / h; val y0 = v.viewY(cam) - sy / h
            c.copyInto(v.c); v.toCam(spot, cam); v.c.fill(0f)
            worst = maxOf(worst, hypot(v.viewX(cam) - x0, v.viewY(cam) - y0)); fwd = maxOf(fwd, abs(c[2]))
        }
        println("plain room: worst ${"%.3f".format(worst)} of height, false forward motion ${"%.3f".format(fwd)} m, points ${an.used}")
        assertTrue("$worst", worst < .035f); assertTrue("$fwd", fwd < .04f)
    }

    /** Sensor delivers nothing, then its real attitude, then settles by 25 degrees, then restarts: the heading never jumps. */
    @Test fun headingStaysContinuous() {
        val g = Heading(); val o = FloatArray(4); val prev = floatArrayOf(1f, 0f, 0f, 0f)
        fun q(deg: Float) = floatArrayOf(kotlin.math.cos(Math.toRadians(deg / 2.0)).toFloat(), sin(Math.toRadians(deg / 2.0)).toFloat(), 0f, 0f)
        var worst = 1f
        for (i in 0..400) {
            if (i == 300) g.pause()
            val raw = 85f + i * .1f + (if (i > 100) 25f else 0f) + (if (i >= 300) -60f else 0f)
            g.next(q(raw), i * 5_000_000L, o)
            var d = 0f; for (k in 0..3) d += o[k] * prev[k]; worst = minOf(worst, abs(d)); o.copyInto(prev)
        }
        assertTrue("$worst", worst > .99999f)
        val turned = 2 * Math.toDegrees(kotlin.math.acos(o[0].coerceIn(-1f, 1f)).toDouble()); assertTrue("real turning is kept: $turned", turned in 39.0..40.5)
    }

    /** Same room, but the picture jerks by up to 5% at once and few corners exist (this is what the emulator's camera does). */
    @Test fun anchorSurvivesJerks() {
        val w = 144; val h = 256; val r = Random(4); val an = SceneAnchor().apply { depth = .4f }; val v = View3D().apply { aspect = w / h.toFloat() }
        val img = FloatArray(w * h); val spot = floatArrayOf(.05f, .02f, -.4f); val cam = FloatArray(3); val c = FloatArray(3); var worst = 0f; var fwd = 0f; var sx = 0f; var sy = 0f
        for (f in 0..400) {
            if (f % 6 == 5) { sx = (r.nextFloat() - .5f) * 24f; sy = (r.nextFloat() - .5f) * 16f }
            for (y in 0 until h) for (x in 0 until w) {
                val u = x + sx; val q = y + sy
                img[y * w + x] = when { q < 80 -> 225f; q < 112 && u > 30 -> 190f; q < 150 && u > 30 -> 90f; q < 230 && u > 45 -> if (q > 175 && q < 197 && (u > 58 && u < 84 || u > 128)) 5f else if (q > 176 && u > 92 && u < 110) 70f else 130f; q < 205 -> 215f; else -> 100f }
            }
            an.process(img, w, h, f * 33_000_000L + 1, v, null); an.at(f * 33_000_000L + 1, c)
            v.c.fill(0f); v.toCam(spot, cam); val x0 = v.viewX(cam) - sx / h; val y0 = v.viewY(cam) - sy / h
            c.copyInto(v.c); v.toCam(spot, cam); v.c.fill(0f)
            val e = hypot(v.viewX(cam) - x0, v.viewY(cam) - y0); worst = maxOf(worst, if (e.isFinite()) e else 9f); fwd = maxOf(fwd, abs(c[2]))
        }
        println("jerky room: worst ${"%.3f".format(worst)} of height, false forward motion ${"%.3f".format(fwd)} m, points ${an.used}")
        assertTrue("$worst", worst < .05f); assertTrue("$fwd", fwd < .04f)
    }

    @Test fun aNewCutReplacesOneThatIsOutOfReach() {
        val e = Engine(FxParams()); e.mode = Mode.RIFT; val v = View3D().apply { aspect = .5f }; e.cut(v); val s = e.rift.seed
        e.cut(v); assertEquals(Rift.State.OPEN, e.rift.state); assertTrue(e.rift.seed != s)
    }

    /** Owner's screenshot: index up, thumb resting on the folded middle finger, orb had slid off the fingertip. */
    @Test fun orbStaysOnTheFingertipWhileTheThumbRests() {
        val rest = HandPoses.Pose(floatArrayOf(.12f, 1f, 1f, 1f), .05f, 1f)
        for (m in listOf(Mode.RED, Mode.BLUE, Mode.COMBO)) {
            val e = Engine(FxParams()); e.mode = m; e.run(rest, 2.5f); val p = pose(rest); val o = e.orbs[if (m == Mode.BLUE) 1 else 0]
            assertTrue("$m pinch ${e.metrics.pinch[1]}", e.metrics.pinch[1] < .3f && o.active)
            val d = hypot(o.x - p.img[16], o.y - p.img[17]) / e.metrics.palm
            assertTrue("$m: $d palms from the tip", d < .45f); assertTrue(o.y < p.img[17]); assertEquals(0, e.shots)
        }
    }

    @Test fun fireFollowsTheHand() {
        val open = HandPoses.Pose(floatArrayOf(0f, 0f, 0f, 0f), .1f, 0f)
        val e = Engine(FxParams()); e.mode = Mode.FIRE
        e.run(HandPoses.ONE, .5f); assertTrue(e.fire.count == 1); e.run(open, .8f); assertTrue(e.fire.count >= 8 && e.fire.glow > .8f)
        e.run(HandPoses.FIST, 1.8f); assertTrue("${e.fire.charge}", e.fire.charge > .95f); assertEquals(0, e.booms)
        e.run(open, .3f); assertEquals(1, e.booms); e.run(open, 1f); assertEquals(1, e.booms)
        e.swing(open, 16f); assertEquals(1, e.shots); assertTrue(e.fire.ball.on); e.run(null, 2f); assertEquals(2, e.booms)
        e.run(null, 4f); assertFalse(e.fire.alive); assertEquals(0, e.orbs.count { it.active })
        val f = Engine(FxParams()); f.mode = Mode.FIRE; f.run(HandPoses.FIST, 2f); assertFalse(f.fire.alive) // cold fist
    }

    @Test fun losingHandFadesOut() { val e = Engine(FxParams()); e.toPurple(); e.run(null, 3f); assertEquals(Engine.State.CHARGE, e.state); assertFalse(e.orbs[2].active) }
    @Test fun fistHoldsAndOpeningItDoesNotFire() {
        val e = Engine(FxParams()); e.toPurple(); e.run(HandPoses.FIST, 1.6f); assertEquals(Engine.State.HELD, e.state)
        e.run(HandPoses.FLICK, .5f); assertEquals(0, e.shots); e.run(HandPoses.PINCH, .3f); e.run(HandPoses.FLICK, .1f); assertEquals(1, e.shots)
    }
    @Test fun comboCanFlickRedAlone() {
        val e = Engine(FxParams()); e.run(HandPoses.ONE, 1f); e.run(HandPoses.PINCH_INDEX, .25f); e.run(HandPoses.FLICK, .1f)
        assertEquals(1, e.shots); assertTrue(e.orbs[0].active); assertFalse(e.orbs[2].active)
        e.run(null, 1.6f); assertEquals(1, e.booms); assertFalse(e.orbs[0].active)
    }
    @Test fun fistStartsNothing() { val e = Engine(FxParams()); e.run(HandPoses.FIST, 2f); assertFalse(e.orbs.any { it.active }) }

    @Test fun singleModesFire() {
        for (m in listOf(Mode.RED, Mode.BLUE, Mode.PURPLE)) {
            val e = Engine(FxParams()); e.mode = m
            e.run(if (m == Mode.PURPLE) HandPoses.TWO_CLOSED else HandPoses.ONE, 1.4f); assertEquals("$m", Engine.State.HELD, e.state)
            e.run(HandPoses.PINCH_INDEX, .3f); e.run(HandPoses.FLICK, .1f); assertEquals("$m", 1, e.shots)
        }
    }

    @Test fun orbNeverTeleportsAndNumbersStayFinite() {
        val r = Random(3); val e = Engine(FxParams()); val all = listOf(HandPoses.ONE, HandPoses.TWO_OPEN, HandPoses.TWO_CLOSED, HandPoses.PINCH, HandPoses.FLICK, HandPoses.FIST, null)
        repeat(400) {
            val p = all[r.nextInt(all.size)]
            repeat(r.nextInt(1, 40)) { e.update(r.nextFloat() * .05f, pose(p, .25f + r.nextFloat() * .01f), .5f) }
            for (o in e.orbs) assertTrue(o.x.isFinite() && o.y.isFinite() && o.r.isFinite() && o.form in 0f..1.001f)
            for (i in 0 until e.particles.capCount * Particles.STRIDE) assertTrue(e.particles.caps[i].isFinite())
        }
    }

    /** Camera 30 fps, tracker slower than the camera: error between drawn hand and hand on the shown frame. */
    private fun stickiness(trackMs: Long, sticky: Boolean): Pair<Float, Int> {
        fun truth(t: Long) = .5f + .25f * sin(t / 1e9f * 6f) // about 1.5 frame-heights/s at peak
        val tl = TrackTimeline(); val pd = PlayoutDelay(); pd.sticky = sticky; val f = HandFilter()
        val ms = 1_000_000L; val out = HandPose()
        var busyTill = 0L; var job = 0L; var prev = 0L; var worst = 0f; var shown = 0; var lastShown = 0L; var newest = 0L
        val frames = ArrayList<Long>()
        for (tick in 0..4000L) {
            val now = tick * ms
            if (tick % 33 == 20L) { val ts = now - 20 * ms; frames += ts; newest = ts; pd.onFrame(ts, now) }
            if (job > 0 && now >= busyTill) {
                tl.add(f.apply(HandSample(job, true, FloatArray(42) { if (it % 2 == 0) truth(job) + it * .002f else .5f + it * .003f }, FloatArray(63))))
                pd.onResult(job, prev, now); prev = job; job = 0
            }
            if (job == 0L && newest > prev) { job = newest; busyTill = now + trackMs * ms }
            if (tick % 16 == 0L) {
                val want = pd.displayTime(now, .016f)
                val fr = frames.lastOrNull { it <= want } ?: continue
                if (tick > 1500) {
                    if (fr != lastShown) shown++
                    tl.sample(fr, out); if (out.present) worst = maxOf(worst, abs(out.img[0] - truth(fr)))
                }
                lastShown = fr
            }
        }
        return worst to shown
    }

    @Test fun effectSticksEvenWithSlowTracker() {
        for (t in listOf(12L, 25L, 45L, 70L)) {
            val (err, shown) = stickiness(t, true); val (fast, _) = stickiness(t, false)
            println("track ${t}ms  sticky err=${"%.4f".format(err)}  fast err=${"%.4f".format(fast)}  shown=$shown/76")
            assertTrue("err $err at $t ms", err < .02f)
            assertTrue("video must stay at camera rate, got $shown", shown >= 72)
        }
    }

    @Test fun filterCalmsJitter() {
        val r = Random(1); val f = HandFilter(); var raw = 0f; var fil = 0f; var pr = 0f; var pf = 0f
        val base = HandPoses.image(HandPoses.world(HandPoses.ONE), .3f, .7f, 1.6f)
        for (i in 1..200) {
            val s = HandSample(i * 33_000_000L, true, FloatArray(42) { base[it] + (r.nextFloat() - .5f) * .004f }, FloatArray(63))
            val o = f.apply(s); if (i > 1) { raw += abs(s.img[16] - pr); fil += abs(o.img[16] - pf) }; pr = s.img[16]; pf = o.img[16]
        }
        println("jitter raw=$raw filtered=$fil"); assertTrue(fil < raw * .75f)
    }
}
