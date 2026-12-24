package com.trackin.app

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.trackin.app.core.HandFilter
import com.trackin.app.core.HandSample
import com.trackin.app.core.Lm
import com.trackin.app.core.PlayoutDelay
import com.trackin.app.core.TrackTimeline
import kotlin.concurrent.thread

/**
 * One hand, always the newest frame, never a queue. Runs MediaPipe synchronously on its own thread.
 * AUTO starts on the CPU, tries the GPU once a hand has been seen for a while, keeps whichever is faster on this phone and
 * remembers it. A phone whose GPU driver crashes the app is put back on the CPU at the next launch.
 */
class HandTracker(private val ctx: Context, private val settings: Settings, val timeline: TrackTimeline, val delay: PlayoutDelay) {
    class Frame { var bmp: Bitmap? = null; var tNs = 0L; var aspect = 1f; var epoch = 0 }

    private val sp = ctx.getSharedPreferences("tracker", Context.MODE_PRIVATE)
    private val lock = Object()
    private val free = ArrayDeque(listOf(Frame(), Frame(), Frame()))
    private var waiting: Frame? = null
    @Volatile private var running = false
    private var worker: Thread? = null
    private val filter = HandFilter()
    private var epoch = 0
    @Volatile var ms = 0f; private set
    @Volatile var usingGpu = false; private set
    @Volatile var error: String? = null; private set
    @Volatile var fps = 0f; private set

    /** Buffer to fill on the render thread, or null when all are busy. */
    fun obtain(w: Int, h: Int): Frame? {
        val f = synchronized(lock) { free.removeFirstOrNull() } ?: return null
        val b = f.bmp
        if (b == null || b.width != w || b.height != h) f.bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return f
    }

    fun submit(f: Frame) = synchronized(lock) {
        waiting?.let { free.addLast(it) } // an older frame that never started: drop it
        f.epoch = epoch
        waiting = f
        lock.notifyAll()
    }

    /** Camera changed: results still in flight belong to the old picture. */
    fun invalidate() = synchronized(lock) { epoch++; waiting?.let { free.addLast(it) }; waiting = null; timeline.clear() }

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "hand-tracker", priority = Thread.MAX_PRIORITY) { loop() }
    }

    fun stop() {
        running = false
        synchronized(lock) { lock.notifyAll() }
        worker?.join(1500); worker = null
    }

    private fun create(gpu: Boolean): HandLandmarker {
        val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task").setDelegate(if (gpu) Delegate.GPU else Delegate.CPU).build()
        return HandLandmarker.createFromOptions(ctx, HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.VIDEO).setNumHands(1)
            .setMinHandDetectionConfidence(.5f).setMinHandPresenceConfidence(.4f).setMinTrackingConfidence(.4f).build())
    }

    private var trying: Boolean
        get() = sp.getBoolean("gpuTrying", false)
        set(v) { sp.edit().putBoolean("gpuTrying", v).commit() } // commit: must survive a native crash

    private var verdict: String
        get() = sp.getString("gpu", "?") ?: "?"
        set(v) { sp.edit().putString("gpu", v).commit() }

    private fun loop() {
        if (trying) { verdict = "bad"; trying = false }
        val choice = settings.tracker
        var lm: HandLandmarker? = null
        var candidate: HandLandmarker? = null
        var building: Thread? = null
        val built = java.util.concurrent.atomic.AtomicReference<HandLandmarker?>()
        var guard = 0 // GPU frames left until the crash flag may be cleared
        val times = ArrayList<Float>()
        var cpuMedian = 0f
        var blind = 0
        var prevTs = 0L
        var lastMs = 0L
        var lastDone = 0L

        fun toCpu(old: HandLandmarker?) { runCatching { old?.close() }; lm = create(false); usingGpu = false; trying = false; guard = 0 }

        try {
            val gpuFirst = choice == TrackerChoice.GPU && verdict != "bad" || choice == TrackerChoice.AUTO && verdict == "good"
            if (gpuFirst) {
                trying = true
                lm = runCatching { create(true) }.onFailure { Log.w(TAG, "GPU open failed", it) }.getOrNull()
                if (lm != null) { usingGpu = true; guard = 30 } else { verdict = "bad"; trying = false }
            }
            if (lm == null) lm = create(false)

            while (running) {
                val f = synchronized(lock) {
                    while (running && waiting == null) lock.wait(500)
                    waiting.also { waiting = null }
                } ?: continue
                val stamp = maxOf(f.tNs / 1_000_000L, lastMs + 1); lastMs = stamp
                val t0 = System.nanoTime()
                val res = try {
                    lm!!.detectForVideo(BitmapImageBuilder(f.bmp!!).build(), stamp)
                } catch (e: Exception) {
                    Log.w(TAG, "detect failed", e)
                    if (!usingGpu) throw e
                    verdict = "bad"; toCpu(lm); null
                }
                val now = System.nanoTime()
                val cost = (now - t0) / 1e6f
                ms += (cost - ms) * if (ms == 0f) 1f else .1f
                if (lastDone > 0) fps += (1e9f / (now - lastDone) - fps) * .1f
                lastDone = now
                if (guard > 0 && --guard == 0) trying = false

                val seen = res != null && res.landmarks().isNotEmpty() && res.worldLandmarks().isNotEmpty()
                val sample = if (seen) {
                    val a = res!!.landmarks()[0]; val w = res.worldLandmarks()[0]
                    HandSample(f.tNs, true, FloatArray(Lm.COUNT * 2) { if (it % 2 == 0) a[it / 2].x() * f.aspect else a[it / 2].y() },
                        FloatArray(Lm.COUNT * 3) { val p = w[it / 3]; when (it % 3) { 0 -> p.x(); 1 -> p.y(); else -> p.z() } })
                } else HandSample(f.tNs, false, FloatArray(Lm.COUNT * 2), FloatArray(Lm.COUNT * 3))
                val ts = f.tNs
                synchronized(lock) {
                    if (f.epoch == epoch) {
                        filter.steadiness = settings.steadiness
                        timeline.add(filter.apply(sample)); delay.onResult(ts, prevTs, System.nanoTime()); prevTs = ts
                    } else prevTs = 0L
                    free.addLast(f)
                }

                // CPU against GPU, measured on real hand frames of this phone.
                if (choice == TrackerChoice.AUTO && verdict == "?") {
                    if (seen) { times += cost; blind = 0 } else blind++
                    if (!usingGpu) {
                        if (times.size >= 60 && building == null) {
                            cpuMedian = times.sorted()[times.size / 2]; trying = true
                            building = thread(name = "gpu-open") {
                                runCatching { create(true) }.onSuccess { built.set(it) }.onFailure { Log.w(TAG, "GPU open failed", it); verdict = "bad"; trying = false }
                            }
                        }
                        built.getAndSet(null)?.let { g -> candidate = lm; lm = g; usingGpu = true; times.clear(); blind = 0 }
                    } else if (times.size >= 60 || blind > 20) {
                        val gpu = if (times.size >= 60) times.drop(15).sorted().let { it[it.size / 2] } else Float.MAX_VALUE
                        // Lost the hand right after switching: ambiguous, so do not store a verdict, just go back.
                        val win = gpu < cpuMedian * .9f
                        Log.i(TAG, "cpu=$cpuMedian ms gpu=$gpu ms")
                        if (times.size >= 60) verdict = if (win) "good" else "bad"
                        if (win) { runCatching { candidate?.close() } } else { runCatching { lm?.close() }; lm = candidate; usingGpu = false }
                        candidate = null; trying = false; times.clear(); if (verdict == "?") building = null
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "tracker stopped", e); error = e.message ?: e.javaClass.simpleName
        } finally {
            building?.join(3000)
            trying = false
            for (x in listOf(lm, candidate, built.get())) runCatching { x?.close() }
            synchronized(lock) { waiting?.let { free.addLast(it) }; waiting = null; while (free.size < 3) free.addLast(Frame()) }
            usingGpu = false; ms = 0f; fps = 0f
        }
    }

    fun forgetVerdict() = sp.edit().clear().apply()

    private companion object { const val TAG = "HandTracker" }
}
