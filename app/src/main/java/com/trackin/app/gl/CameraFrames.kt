package com.trackin.app.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.os.Handler
import android.view.Surface
import com.trackin.app.HandFollower
import com.trackin.app.HandTracker
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/** One camera session's output. */
class CameraInput(w: Int, h: Int, handler: Handler, val context: Int) {
    val tex = oesTexture()
    val texture = SurfaceTexture(tex)
    val surface: Surface
    val pending = AtomicInteger()

    init {
        texture.setDefaultBufferSize(w, h)
        texture.setOnFrameAvailableListener({ pending.incrementAndGet() }, handler)
        surface = Surface(texture)
    }

    /** [current]: id of the living GL context; names from a lost one must not be deleted in the new one. */
    fun release(current: Int) { surface.release(); texture.release(); if (context == current) glDeleteTextures(1, intArrayOf(tex), 0) }
}

/**
 * Keeps the last few camera frames on the GPU. Every frame also leaves as a tiny grey copy for [HandFollower]; a larger colour
 * copy goes to the hand model only when it is ready for one. All of them show the same pixels, so nothing has to be aligned.
 */
class CameraFrames(private val camera: Program, private val copy: Program, private val gray: Program, private val tracker: HandTracker, private val follower: HandFollower) {
    private class Slot(val t: Target) { var ts = 0L }
    private class Read(val pbo: Int, val grey: Boolean) { var fence = 0L; var ts = 0L }

    private var slots: List<Slot> = emptyList()
    private var small: Target? = null
    private var tiny: Target? = null
    private var reads: List<Read> = emptyList()
    private val m = FloatArray(16)
    private var shown: Slot? = null
    var aspect = 9f / 16; private set
    var newest = 0L; private set

    fun configure(w: Int, h: Int, trackEdge: Int) {
        release()
        slots = List(COUNT) { Slot(Target(w, h, GL_RGBA8)) }
        val k = trackEdge.toFloat() / maxOf(w, h)
        val s = Target((w * k).toInt() / 8 * 8, (h * k).toInt() / 8 * 8, GL_RGBA8)
        small = s; aspect = w.toFloat() / h
        val gh = if (h >= w) 256 else (256f * h / w / 4).toInt() * 4; val gw = Math.round(gh * aspect / 4)
        val g = Target(gw, gh, GL_RGBA8); tiny = g
        val ids = IntArray(5); glGenBuffers(5, ids, 0)
        reads = ids.mapIndexed { i, b -> Read(b, i >= 2) }
        for (r in reads) { glBindBuffer(GL_PIXEL_PACK_BUFFER, r.pbo); glBufferData(GL_PIXEL_PACK_BUFFER, if (r.grey) g.w * g.h * 4 else s.w * s.h * 4, null, GL_STREAM_READ) }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
    }

    fun release() {
        slots.forEach { it.t.delete() }; small?.delete(); tiny?.delete()
        for (r in reads) { if (r.fence != 0L) glDeleteSync(r.fence); glDeleteBuffers(1, intArrayOf(r.pbo), 0) }
        slots = emptyList(); reads = emptyList(); small = null; tiny = null; shown = null; newest = 0L
    }

    /** Pulls the newest camera image, if any. Returns its timestamp or 0. */
    fun pull(input: CameraInput, rot: Int): Long {
        val n = input.pending.getAndSet(0)
        if (n == 0 || slots.isEmpty()) return 0
        repeat(n) { input.texture.updateTexImage() }
        val ts = input.texture.timestamp
        if (ts <= newest) return 0
        input.texture.getTransformMatrix(m)
        val slot = slots.filter { it !== shown }.minBy { it.ts }
        slot.t.begin()
        camera.use(); camera.tex("uTex", 0, input.tex, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        glUniformMatrix4fv(camera.u("uM"), 1, false, m, 0); camera.i("uRot", rot)
        fullScreen()
        slot.ts = ts; newest = ts

        val g = reads.firstOrNull { it.grey && it.fence == 0L } ?: return ts
        val s = small!!; val t = tiny!!
        s.begin()
        copy.use(); copy.tex("uTex", 0, slot.t.tex); copy.f("uStep", .25f / s.w, .25f / s.h)
        fullScreen()
        if (tracker.wants(System.nanoTime())) reads.firstOrNull { !it.grey && it.fence == 0L }?.let { read(it, s, ts) }
        t.begin()
        gray.use(); gray.tex("uTex", 0, s.tex); gray.f("uW", t.w * 4f)
        fullScreen()
        read(g, t, ts)
        glFlush()
        return ts
    }

    private fun read(r: Read, t: Target, ts: Long) {
        glBindBuffer(GL_PIXEL_PACK_BUFFER, r.pbo)
        glPixelStorei(GL_PACK_ALIGNMENT, 4)
        glReadPixels(0, 0, t.w, t.h, GL_RGBA, GL_UNSIGNED_BYTE, 0) // into the buffer: returns at once
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        r.fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0); r.ts = ts
    }

    /** Hands out finished copies; waits at most [waitNs] for one that is about to finish. */
    fun collect(waitNs: Long) {
        val s = small ?: return; val t = tiny ?: return
        for (r in reads.filter { it.fence != 0L }.sortedBy { it.ts }) {
            val st = glClientWaitSync(r.fence, 0, waitNs)
            if (st != GL_ALREADY_SIGNALED && st != GL_CONDITION_SATISFIED) continue
            glDeleteSync(r.fence); r.fence = 0L
            val bytes = if (r.grey) t.w * t.h * 4 else s.w * s.h * 4
            val g = if (r.grey) follower.obtain(bytes) else null
            val f = if (r.grey) null else tracker.obtain(s.w, s.h)
            if (g == null && f == null) continue
            glBindBuffer(GL_PIXEL_PACK_BUFFER, r.pbo)
            val buf = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, bytes, GL_MAP_READ_BIT) as? ByteBuffer
            if (buf != null) { if (g != null) buf.get(g.data) else f!!.bmp!!.copyPixelsFromBuffer(buf) }
            glUnmapBuffer(GL_PIXEL_PACK_BUFFER); glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            if (g != null) { g.w = t.w * 4; g.h = t.h; g.t = r.ts; follower.submit(g) } else { f!!.tNs = r.ts; f.aspect = aspect; tracker.submit(f) }
        }
    }

    /** Frame to show for [ts]; never steps back in time. Returns its texture, 0 when there is none. */
    fun show(ts: Long): Int {
        val best = slots.filter { it.ts in 1..ts }.maxByOrNull { it.ts } ?: slots.filter { it.ts > 0 }.minByOrNull { it.ts }
        val cur = shown
        if (best != null && (cur == null || best.ts > cur.ts)) shown = best
        return shown?.t?.tex ?: 0
    }

    val shownTs get() = shown?.ts ?: 0L

    private companion object { const val COUNT = 7 }
}
