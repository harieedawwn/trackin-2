package com.trackin.app

import android.os.Process
import com.trackin.app.core.HandFusion
import com.trackin.app.core.HandSample
import com.trackin.app.core.PlayoutDelay
import com.trackin.app.core.SceneAnchor
import com.trackin.app.core.TrackTimeline
import com.trackin.app.core.View3D
import kotlin.concurrent.thread

/** Thread that follows the hand (and, for things placed in the room, the background) in every camera frame. */
class HandFollower(private val settings: Settings, private val timeline: TrackTimeline, private val delay: PlayoutDelay) {
    class Grey { var data = ByteArray(0); var w = 0; var h = 0; var t = 0L; var epoch = 0 }

    /** Follows the background while [anchorOn]; [viewAt] fills in rotation and field of view for a frame. */
    val anchor = SceneAnchor()
    @Volatile var anchorOn = false
    var viewAt: (Long, View3D) -> Unit = { _, _ -> }
    private var anchoring = false
    private val view = View3D()

    private val lock = Object()
    private val free = ArrayDeque(List(4) { Grey() })
    private val queue = ArrayDeque<Grey>()
    @Volatile private var running = false
    private var worker: Thread? = null
    private var epoch = 0
    @Volatile private var fusion: HandFusion? = null
    @Volatile var ms = 0f; private set
    /** How surely the hand is being followed right now, 0..1. */
    val quality get() = fusion?.quality ?: 0f

    fun obtain(size: Int): Grey? = synchronized(lock) { free.removeFirstOrNull() }?.also { if (it.data.size != size) it.data = ByteArray(size) }

    fun submit(g: Grey) = synchronized(lock) {
        g.epoch = epoch; queue.addLast(g)
        while (queue.size > 2) free.addLast(queue.removeFirst()) // behind: skip to the newest, the follower copes with a bigger step
        lock.notifyAll()
    }

    /** Answer of the hand model about an older frame. */
    fun onModel(s: HandSample) { fusion?.onModel(s) }

    fun invalidate() = synchronized(lock) { epoch++; while (queue.isNotEmpty()) free.addLast(queue.removeFirst()); timeline.clear() }

    fun start() { if (!running) { running = true; worker = thread(name = "hand-flow") { loop() } } }

    fun stop() { running = false; synchronized(lock) { lock.notifyAll() }; worker?.join(800); worker = null }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        val hint = PerfHint(33_000_000L / 4)
        var at = -1; var prev = 0L; var last: HandSample? = null
        while (running) {
            val g = synchronized(lock) { while (running && queue.isEmpty()) lock.wait(500); queue.removeFirstOrNull() } ?: continue
            val t0 = System.nanoTime()
            var f = fusion
            if (f == null || at != g.epoch || size != g.w * 10000 + g.h) {
                at = g.epoch; prev = 0L; size = g.w * 10000 + g.h
                f = HandFusion(g.w, g.h) { last = it }; fusion = f
            }
            f.steadiness = settings.steadiness
            val pic = f.next(); val d = pic.g[0]; val b = g.data
            for (i in d.indices) d[i] = (b[i].toInt() and 255).toFloat()
            f.push(g.t)
            follow(d, g, last)
            synchronized(lock) {
                if (g.epoch == epoch) { last?.let { timeline.add(it) }; delay.onResult(g.t, prev, System.nanoTime()); prev = g.t }
                free.addLast(g)
            }
            val cost = System.nanoTime() - t0
            ms += (cost / 1e6f - ms) * .1f; hint.report(cost)
        }
        hint.close()
    }
    private var size = 0

    private fun follow(luma: FloatArray, g: Grey, s: HandSample?) {
        if (!anchorOn) { if (anchoring) { anchor.clear(); anchoring = false }; return }
        if (!anchoring) { anchor.clear(); anchoring = true }
        var box: FloatArray? = null
        if (s != null && s.present) {
            box = floatArrayOf(1f, 1f, 0f, 0f); val a = g.w.toFloat() / g.h
            for (i in 0 until 21) { val x = s.img[i * 2] / a; val y = s.img[i * 2 + 1]; box[0] = minOf(box[0], x - .07f); box[1] = minOf(box[1], y - .05f); box[2] = maxOf(box[2], x + .07f); box[3] = maxOf(box[3], y + .05f) }
        }
        viewAt(g.t, view); view.aspect = g.w.toFloat() / g.h
        anchor.process(luma, g.w, g.h, g.t, view, box)
    }
}
