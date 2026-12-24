package com.trackin.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.SystemClock
import com.trackin.app.core.Heading
import kotlin.math.abs
import kotlin.math.sqrt

/** How strong a buzz the phone gives. */
enum class Buzz { LIGHT, FIRM, HUGE }

/** Phone rotation at any recent moment, so a camera frame can be paired with how the phone was held when it was taken. */
class Motion(ctx: Context, private val handler: Handler) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val t = LongArray(N); private val q = Array(N) { FloatArray(4) }
    private var head = 0; private var size = 0
    private val v = FloatArray(4)
    private val heading = Heading()
    private val rest = floatArrayOf(1f, 0f, 0f, 0f)

    fun start() { sensor?.let { sm.registerListener(this, it, 5000, handler) } }
    fun stop() { sm.unregisterListener(this); synchronized(this) { if (size > 0) q[(head - 1 + N) % N].copyInto(rest); size = 0; heading.pause() } }

    /** Cameras and sensors stamp with one of two clocks, depending on the phone; bring both to one. */
    private fun clock(ts: Long): Long {
        val mono = System.nanoTime(); val boot = SystemClock.elapsedRealtimeNanos()
        return if (abs(boot - ts) < abs(mono - ts)) ts - (boot - mono) else ts
    }

    override fun onSensorChanged(e: SensorEvent) = synchronized(this) {
        SensorManager.getQuaternionFromVector(v, e.values) // w x y z
        t[head] = clock(e.timestamp)
        val r = q[head]
        heading.next(v, t[head], r)
        if (heading.jump > 1f) android.util.Log.i("Motion", "heading joined over a ${heading.jump} degree jump")
        head = (head + 1) % N; if (size < N) size++
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    /** Writes the device-to-world rotation for a camera timestamp. */
    fun at(ts: Long, out: FloatArray) {
        val x = clock(ts); val r = FloatArray(4)
        synchronized(this) {
            if (size == 0) { rest.copyInto(r); matrix(r, out); return }
            var k = 1
            while (k < size && t[(head - k + N) % N] > x) k++
            val a = (head - k + N) % N; val b = if (k > 1) (a + 1) % N else a
            val f = if (a == b || t[b] == t[a]) 0f else ((x - t[a]).toDouble() / (t[b] - t[a])).toFloat().coerceIn(0f, 1f)
            var dot = 0f; for (i in 0..3) dot += q[a][i] * q[b][i]
            val s = if (dot < 0) -1f else 1f; var n = 0f
            for (i in 0..3) { r[i] = q[a][i] * (1 - f) + q[b][i] * f * s; n += r[i] * r[i] }
            n = sqrt(n); for (i in 0..3) r[i] /= n
        }
        matrix(r, out)
    }

    private fun matrix(r: FloatArray, out: FloatArray) {
        val w = r[0]; val i = r[1]; val j = r[2]; val k = r[3]
        out[0] = 1 - 2 * (j * j + k * k); out[1] = 2 * (i * j - k * w); out[2] = 2 * (i * k + j * w)
        out[3] = 2 * (i * j + k * w); out[4] = 1 - 2 * (i * i + k * k); out[5] = 2 * (j * k - i * w)
        out[6] = 2 * (i * k - j * w); out[7] = 2 * (j * k + i * w); out[8] = 1 - 2 * (i * i + j * j)
    }

    private companion object { const val N = 128 }
}
