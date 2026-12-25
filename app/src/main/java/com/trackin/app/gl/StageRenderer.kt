package com.trackin.app.gl

import android.content.res.AssetManager
import android.opengl.GLSurfaceView
import android.os.Handler
import com.trackin.app.Buzz
import com.trackin.app.HandFollower
import com.trackin.app.HandTracker
import com.trackin.app.PerfHint
import com.trackin.app.Motion
import com.trackin.app.Quality
import com.trackin.app.Settings
import com.trackin.app.core.Engine
import com.trackin.app.core.HandPose
import com.trackin.app.core.HandPoses
import com.trackin.app.core.Kind
import com.trackin.app.core.Mode
import com.trackin.app.core.PlayoutDelay
import com.trackin.app.core.TrackTimeline
import com.trackin.app.core.View3D
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Frame loop: newest camera image in, tracked image out, effect glued to it. Keeps the frame rate by shedding effect cost. */
class StageRenderer(
    private val assets: AssetManager, private val settings: Settings, private val tracker: HandTracker, private val follower: HandFollower,
    private val timeline: TrackTimeline, private val delay: PlayoutDelay, private val signals: Handler,
    private val motion: Motion,
    private val onReady: () -> Unit, private val onEvent: (Buzz) -> Unit, private val onFail: (String) -> Unit,
) : GLSurfaceView.Renderer {
    val engine = Engine(settings.fx)
    private var fx: FxRenderer? = null
    private var frames: CameraFrames? = null
    private var input: CameraInput? = null
    private var context = 0
    private var hint: PerfHint? = null
    /** Middle of the hand in the full camera picture (0..1), its size and speed; for focusing on it. */
    @Volatile var handU = .5f; private set
    @Volatile var handV = .5f; private set
    @Volatile var handSize = 0f; private set
    @Volatile var handSpeed = 0f; private set
    private var w = 1; private var h = 1
    private var last = 0L; private var time = 0f
    private val raw = HandPose(); private val pose = HandPose(); private val map = FloatArray(4)
    private var shots = 0; private var merges = 0; private var booms = 0; private var cuts = 0
    private val view = View3D()
    /** Tangent of half the camera's vertical view angle, full picture. */
    @Volatile var camTan = .66f
    @Volatile var handSeen = false; private set

    init { follower.viewAt = { ts, v -> motion.at(ts, v.r); v.tan = camTan; v.front = view.front } }

    /** Expected time between draws, set by the activity from the display rate. */
    @Volatile var targetMs = 16.7f
    /** 0 normal, 1 warm, 3 hot. */
    @Volatile var thermalFloor = 0
    @Volatile var fps = 0f; private set
    @Volatile var level = 0; private set
    private var avgMs = 16.7f; private var slow = 0; private var fast = 0; private var patience = 360

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        context++
        input = null // a new context owns nothing from the old one
        try {
            fx = FxRenderer(assets)
            frames = CameraFrames(Program(assets, "quad.vert", "camera.frag"), Program(assets, "quad.vert", "copy.frag"), Program(assets, "quad.vert", "gray.frag"), tracker, follower)
            hint?.close(); hint = PerfHint(11_000_000L); android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            onReady()
        } catch (e: Exception) { fx = null; onFail(e.message ?: "OpenGL") }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }

    /** GL thread. [w]x[h] is the upright picture size. */
    fun open(bufW: Int, bufH: Int, uprightW: Int, uprightH: Int, q: Quality, front: Boolean): CameraInput {
        tracker.invalidate(); follower.invalidate()
        frames!!.configure(uprightW, uprightH, q.trackEdge)
        engine.selfie = front; view.front = front
        engine.reset()
        return CameraInput(bufW, bufH, signals, context).also { input = it }
    }

    /** GL thread. */
    fun close(c: CameraInput) { if (input === c) input = null; c.release(context) }

    override fun onDrawFrame(gl: GL10?) {
        val fx = fx ?: return
        val fr = frames ?: return
        val now = System.nanoTime()
        val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceIn(.001f, .1f)
        last = now; time = (time + dt) % 3600f

        input?.let { val ts = fr.pull(it, settings.rotate); if (ts > 0) delay.onFrame(ts, System.nanoTime()) }
        fr.collect(0)
        delay.sticky = settings.sticky
        val tex = fr.show(delay.displayTime(System.nanoTime(), dt))
        if (tex == 0) { android.opengl.GLES30.glClearColor(0f, 0f, 0f, 1f); android.opengl.GLES30.glClear(android.opengl.GLES30.GL_COLOR_BUFFER_BIT); return }

        timeline.sample(fr.shownTs, raw)
        toView(fr.aspect)
        if (demo) fakeHand()
        val q = settings.quality
        val load = LOADS[level]
        engine.mode = settings.mode
        engine.quality = q.density * load
        engine.particles.limit = (q.particles * load).toInt()
        engine.skeleton = settings.stats
        handSeen = pose.present
        // Where the phone was when the shown frame was taken.
        val rift = engine.rift
        motion.at(fr.shownTs, view.r)
        view.tan = camTan * map[1]; view.aspect = w.toFloat() / h
        if (rift.visible) follower.anchor.at(fr.shownTs, view.c) else view.c.fill(0f)
        engine.update(dt, pose, w.toFloat() / h, (fr.shownTs - t0(fr.shownTs)) / 1e9f, view)
        if (rift.visible) follower.anchor.depth = rift.distance(view)
        follower.anchorOn = rift.visible
        if (raw.present) {
            val u = (raw.img[16] + raw.img[18]) / 2 / fr.aspect; val v = (raw.img[17] + raw.img[19]) / 2
            handSpeed += (kotlin.math.hypot(u - handU, v - handV) / dt - handSpeed) * .15f
            handU = u; handV = v; handSize = kotlin.math.hypot(raw.img[0] - raw.img[18], raw.img[1] - raw.img[19])
        }
        fx.draw(engine, dt, view, pose, tex, map, w, h, q, load, time)
        fr.collect(2_500_000)
        hint?.report(System.nanoTime() - now)

        if (engine.shots != shots) { shots = engine.shots; onEvent(Buzz.LIGHT) }
        if (engine.merges != merges) { merges = engine.merges; onEvent(Buzz.LIGHT) }
        if (engine.booms != booms) { booms = engine.booms; onEvent(if (engine.blasts[Kind.PURPLE.ordinal].let { it.on && it.age < .4f }) Buzz.HUGE else Buzz.FIRM) }
        if (rift.events != cuts) { cuts = rift.events; onEvent(Buzz.FIRM) }
        govern(dt * 1000)
    }

    /** Smoke test only (`--ez demo true`): a synthetic hand plays the whole combo. */
    @Volatile var demo = false
    private var base = 0L
    private fun t0(ts: Long): Long { if (base == 0L) base = ts; return base }
    private fun fakeHand() {
        if (settings.mode == Mode.RIFT) {
            val t = time % 9f
            val p = if (t < 2.2f) HandPoses.OK else HandPoses.FLICK
            val x = if (t < 2.2f) .12f + .11f * ((t - .4f).coerceIn(0f, 1.6f)) else if (t < 6f) .3f else .2f + .16f * kotlin.math.sin(t * 16f)
            HandPoses.world(p).copyInto(pose.world); HandPoses.image(pose.world, x, if (t < 2.2f) .72f else .80f, 1.6f).copyInto(pose.img); pose.present = true; pose.right = true
            return
        }
        if (settings.mode == Mode.FIRE) {
            val t = time % 7f; val open = HandPoses.PALM
            val p = if (t < 1f) HandPoses.ONE else if (t < 3.6f) open else if (t < 5.4f) HandPoses.FIST else open
            val x = if (t in 2f..3.6f) .26f + .09f * kotlin.math.sin((t - 2f) * 7.85f) else .26f
            HandPoses.world(p).copyInto(pose.world); HandPoses.image(pose.world, x, .72f, 1.6f).copyInto(pose.img); pose.present = true; pose.right = true
            return
        }
        val t = time % 7f
        val p = when { t < 1.6f -> HandPoses.ONE; t < 3f -> HandPoses.TWO_OPEN; t < 5f -> HandPoses.TWO_CLOSED; t < 5.4f -> HandPoses.PINCH; else -> HandPoses.FLICK }
        HandPoses.world(p).copyInto(pose.world)
        HandPoses.image(pose.world, w * .5f / h, .72f, 1.6f).copyInto(pose.img); pose.present = true
    }

    /** A point of the screen (0..1) as a point of the full camera picture (0..1). */
    fun toPicture(x: Float, y: Float) = floatArrayOf(x * map[0] + map[2], y * map[1] + map[3])

    /** Centre-crop, the same transform for picture and landmarks. */
    private fun toView(ca: Float) {
        val va = w.toFloat() / h
        val sx = if (ca > va) va / ca else 1f; val sy = if (ca > va) 1f else ca / va
        map[0] = sx; map[1] = sy; map[2] = (1 - sx) / 2; map[3] = (1 - sy) / 2
        pose.present = raw.present
        if (!raw.present) return
        for (i in 0 until 21) {
            pose.img[i * 2] = (raw.img[i * 2] / ca - map[2]) / sx * va
            pose.img[i * 2 + 1] = (raw.img[i * 2 + 1] - map[3]) / sy
        }
        raw.world.copyInto(pose.world); pose.right = raw.right
    }

    private fun govern(ms: Float) {
        avgMs += (ms - avgMs) * .06f; fps = 1000f / avgMs
        val floor = if (settings.autoDrop) thermalFloor.coerceIn(0, LOADS.size - 1) else 0
        if (!settings.autoDrop) { level = 0; return }
        if (level < floor) level = floor
        if (!engine.anyActive) return // only effect frames say anything about effect cost
        if (avgMs > targetMs * 1.3f) { fast = 0; if (++slow > 30 && level < LOADS.size - 1) { level++; slow = 0; patience = (patience * 2).coerceAtMost(7200) } }
        else if (avgMs < targetMs * 1.08f) { slow = 0; if (++fast > patience && level > floor) { level--; fast = 0 } }
        else { slow = 0; fast = 0 }
    }

    private companion object { val LOADS = floatArrayOf(1f, .8f, .65f, .5f) }
}
