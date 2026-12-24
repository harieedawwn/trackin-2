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
        e.run(HandPoses.ONE, 1f); assertEquals(Hint.RAISE_MIDDLE, e.hint); assertTrue(e.orbs[0].form > .95f); assertFalse(e.orbs[1].active)
        e.run(HandPoses.TWO_OPEN, 1f); assertTrue(e.orbs[1].form > .95f); assertEquals(Hint.CLOSE_FINGERS, e.hint)
        assertEquals(Engine.State.CHARGE, e.state)
        e.run(HandPoses.TWO_CLOSED, 1.6f); assertEquals(Engine.State.HELD, e.state); assertEquals(1, e.merges)
        e.run(HandPoses.PINCH, .3f); assertEquals(0, e.shots); assertEquals(Hint.FLICK, e.hint)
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

    @Test fun losingHandFadesOut() { val e = Engine(FxParams()); e.toPurple(); e.run(null, 3f); assertEquals(Engine.State.CHARGE, e.state); assertFalse(e.orbs[2].active) }
    @Test fun fistHoldsAndOpeningItDoesNotFire() {
        val e = Engine(FxParams()); e.toPurple(); e.run(HandPoses.FIST, 1.6f); assertEquals(Engine.State.HELD, e.state)
        e.run(HandPoses.FLICK, .5f); assertEquals(0, e.shots); e.run(HandPoses.PINCH, .3f); e.run(HandPoses.FLICK, .1f); assertEquals(1, e.shots)
    }
    @Test fun comboCanFlickRedAlone() {
        val e = Engine(FxParams()); e.run(HandPoses.ONE, 1f); e.run(HandPoses.PINCH_INDEX, .25f); e.run(HandPoses.FLICK, .1f)
        assertEquals(1, e.shots); assertTrue(e.orbs[0].active); assertFalse(e.orbs[2].active)
        e.run(null, 1.2f); assertEquals(Kind.RED, e.blast.kind); assertTrue(e.blast.on)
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
