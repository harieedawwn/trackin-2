package com.trackin.app

import android.content.Context
import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.trackin.app.core.HandSample
import com.trackin.app.core.Lm
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * The hand model: slow and exact. [HandFollower] carries its answers to every frame, so this may run far below the camera
 * rate. AUTO measures on real hand frames of this phone: the full model, the light one if that is slow, then the GPU, and
 * remembers the fastest. A phone whose GPU driver crashes the app starts without it next time.
 */
class HandTracker(private val ctx: Context, private val settings: Settings, private val follower: HandFollower) {
    class Frame { var bmp: Bitmap? = null; var tNs = 0L; var aspect = 1f; var epoch = 0 }
    enum class Kind(val label: String) { FULL("CPU kỹ"), LITE("CPU nhẹ"), GPU("GPU") }

    private val sp = ctx.getSharedPreferences("tracker2", Context.MODE_PRIVATE)
    private val lock = Object()
    private val free = ArrayDeque(listOf(Frame(), Frame(), Frame()))
    private var waiting: Frame? = null
    @Volatile private var running = false
    private var worker: Thread? = null
    private var epoch = 0
    @Volatile private var began = 0L
    @Volatile private var busy = false
    @Volatile private var seenLast = false
    @Volatile var ms = 0f; private set
    @Volatile var kind = Kind.FULL; private set
    @Volatile var error: String? = null; private set
    @Volatile var fps = 0f; private set

    /**
     * Whether a frame taken now would be used. Copying one costs time on both processors, so frames that would only wait or
     * be replaced are not made. While the hand is followed well, about 20 answers a second are plenty.
     */
    fun wants(now: Long): Boolean {
        if (!running || waiting != null) return false
        val gap = if (seenLast && follower.quality > .45f) 42_000_000L else if (seenLast) 0L else 55_000_000L
        return if (busy) now - began > (ms * 1e6f).toLong() - 22_000_000L && now - began > gap - 20_000_000L else now - began >= gap
    }

    fun obtain(w: Int, h: Int): Frame? {
        val f = synchronized(lock) { free.removeFirstOrNull() } ?: return null
        val b = f.bmp
        if (b == null || b.width != w || b.height != h) f.bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return f
    }

    fun submit(f: Frame) = synchronized(lock) {
        waiting?.let { free.addLast(it) }
        f.epoch = epoch; waiting = f; lock.notifyAll()
    }

    /** Camera changed: results still in flight belong to the old picture. */
    fun invalidate() = synchronized(lock) { epoch++; waiting?.let { free.addLast(it) }; waiting = null }

    fun start() { if (!running) { running = true; worker = thread(name = "hand-model") { loop() } } }

    fun stop() { running = false; synchronized(lock) { lock.notifyAll() }; worker?.join(1500); worker = null }

    private fun create(k: Kind): HandLandmarker {
        val base = BaseOptions.builder().setModelAssetPath(if (k == Kind.LITE) "hand_lite.task" else "hand_landmarker.task")
            .setDelegate(if (k == Kind.GPU) Delegate.GPU else Delegate.CPU).build()
        return HandLandmarker.createFromOptions(ctx, HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.VIDEO).setNumHands(1)
            .setMinHandDetectionConfidence(.4f).setMinHandPresenceConfidence(.4f).setMinTrackingConfidence(.4f).build())
    }

    private var trying: Boolean
        get() = sp.getBoolean("gpuTrying", false)
        set(v) { sp.edit().putBoolean("gpuTrying", v).commit() } // commit: must survive a native crash
    private var gpuBad: Boolean
        get() = sp.getBoolean("gpuBad", false)
        set(v) { sp.edit().putBoolean("gpuBad", v).commit() }
    private var pick: Kind?
        get() = Kind.entries.firstOrNull { it.name == sp.getString("pick", null) }
        set(v) = sp.edit().putString("pick", v?.name).apply()

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val hint = PerfHint(20_000_000L)
        if (trying) { gpuBad = true; trying = false; if (pick == Kind.GPU) pick = null }
        val auto = settings.tracker == TrackerChoice.AUTO
        var lm: HandLandmarker? = null
        val built = AtomicReference<HandLandmarker?>()
        var building: Thread? = null
        var measuring = auto && pick == null
        val cost = HashMap<Kind, Float>(); val times = ArrayList<Float>()
        var guard = 0; var blind = 0; var lastMs = 0L; var lastDone = 0L

        fun use(k: Kind, ready: HandLandmarker? = null) {
            val next = ready ?: create(k)
            runCatching { lm?.close() }
            lm = next; kind = k; ms = 0f; times.clear(); blind = 0
        }

        try {
            val first = when (settings.tracker) { TrackerChoice.AUTO -> pick ?: Kind.FULL; TrackerChoice.LITE -> Kind.LITE; TrackerChoice.FULL -> Kind.FULL; TrackerChoice.GPU -> if (gpuBad) Kind.LITE else Kind.GPU }
            if (first == Kind.GPU) {
                trying = true; guard = 30
                runCatching { use(Kind.GPU) }.onFailure { Log.w(TAG, "GPU open failed", it); gpuBad = true; trying = false; guard = 0; if (auto) { pick = null; measuring = true }; use(Kind.LITE) }
            } else use(first)

            while (running) {
                val f = synchronized(lock) {
                    while (running && waiting == null) lock.wait(500)
                    waiting.also { waiting = null; if (it != null) { busy = true; began = System.nanoTime() } }
                } ?: continue
                val stamp = maxOf(f.tNs / 1_000_000L, lastMs + 1); lastMs = stamp
                val t0 = System.nanoTime()
                val res = try {
                    lm!!.detectForVideo(BitmapImageBuilder(f.bmp!!).build(), stamp)
                } catch (e: Exception) {
                    Log.w(TAG, "detect failed on $kind", e)
                    if (kind != Kind.GPU) throw e
                    gpuBad = true; trying = false; guard = 0; if (auto) pick = null; use(Kind.LITE); null
                }
                val now = System.nanoTime(); val took = (now - t0) / 1e6f
                busy = false
                ms += (took - ms) * if (ms == 0f) 1f else .1f
                if (lastDone > 0) fps += (1e9f / (now - lastDone) - fps) * .1f
                lastDone = now; hint.report(now - t0)
                if (guard > 0 && --guard == 0) trying = false

                val seen = res != null && res.landmarks().isNotEmpty() && res.worldLandmarks().isNotEmpty()
                seenLast = seen
                val sample = if (seen) {
                    val a = res!!.landmarks()[0]; val w = res.worldLandmarks()[0]
                    HandSample(f.tNs, true, FloatArray(Lm.COUNT * 2) { if (it % 2 == 0) a[it / 2].x() * f.aspect else a[it / 2].y() },
                        FloatArray(Lm.COUNT * 3) { val p = w[it / 3]; when (it % 3) { 0 -> p.x(); 1 -> p.y(); else -> p.z() } },
                        res.handedness().firstOrNull()?.firstOrNull()?.categoryName() != "Left")
                } else HandSample(f.tNs, false, FloatArray(Lm.COUNT * 2), FloatArray(Lm.COUNT * 3))
                synchronized(lock) { if (f.epoch == epoch) follower.onModel(sample); free.addLast(f) }

                if (!measuring) continue
                if (seen) { times += took; blind = 0 } else blind++
                val need = if (kind == Kind.GPU) 45 else 30
                if (kind == Kind.GPU && blind > 25) { // lost the hand right after switching: cannot tell, go back and settle
                    trying = false; guard = 0; val best = cost.minBy { it.value }.key; use(best); pick = best; measuring = false; continue
                }
                if (times.size < need) { built.getAndSet(null)?.let { guard = 0; use(Kind.GPU, it) }; continue }
                cost[kind] = times.drop(8).sorted().let { it[it.size / 2] }
                Log.i(TAG, "measured $kind ${cost[kind]} ms")
                when {
                    kind == Kind.FULL && cost[Kind.FULL]!! > 14f && Kind.LITE !in cost -> use(Kind.LITE)
                    kind != Kind.GPU && cost.values.min() > 9f && !gpuBad && building == null -> { // keep working while it opens
                        trying = true; times.clear()
                        building = thread(name = "gpu-open") {
                            runCatching { create(Kind.GPU) }.onSuccess { built.set(it) }.onFailure { Log.w(TAG, "GPU open failed", it); gpuBad = true; trying = false }
                        }
                    }
                    kind != Kind.GPU && building != null && !gpuBad && built.get() == null && building!!.isAlive -> times.clear()
                    built.get() != null -> use(Kind.GPU, built.getAndSet(null))
                    else -> {
                        trying = false
                        val cpu = cost.filterKeys { it != Kind.GPU }.minBy { it.value }
                        val best = if ((cost[Kind.GPU] ?: 1e9f) < cpu.value * .9f) Kind.GPU else cpu.key
                        if (best != kind) use(best)
                        pick = best; measuring = false
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "tracker stopped", e); error = e.message ?: e.javaClass.simpleName
        } finally {
            building?.join(3000)
            trying = false
            for (x in listOf(lm, built.get())) runCatching { x?.close() }
            synchronized(lock) { waiting?.let { free.addLast(it) }; waiting = null; while (free.size < 3) free.addLast(Frame()) }
            busy = false; seenLast = false; ms = 0f; fps = 0f; hint.close()
        }
    }

    fun forgetVerdict() = sp.edit().clear().apply()

    private companion object { const val TAG = "HandTracker" }
}
