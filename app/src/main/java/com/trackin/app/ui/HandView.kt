package com.trackin.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import com.trackin.app.Texts
import com.trackin.app.core.HandPoses
import com.trackin.app.core.smooth

/** Looping drawing of one guide step, made from the same hand model the tests use. */
class HandView(ctx: Context) : View(ctx) {
    var step: Texts.Step? = null
        set(v) { field = v; t0 = SystemClock.uptimeMillis(); invalidate() }
    private var t0 = 0L
    private val skin = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val palm = Path()

    override fun onDraw(c: Canvas) {
        val s = step ?: return
        val t = ((SystemClock.uptimeMillis() - t0) % 2600) / 2600f
        val quick = s.orbs == "f" || s.orbs == "x"
        val k = if (quick) smooth(.45f, .50f, t) else smooth(.12f, .38f, t)
        val w = HandPoses.world(HandPoses.mix(s.from, s.to, k))
        val u = height * 3.5f
        val p = HandPoses.image(w, width / 2f, height * .86f, u)
        fun x(i: Int): Float = p[i * 2]
        fun y(i: Int): Float = p[i * 2 + 1]
        for (layer in 0..1) {
            skin.color = if (layer == 0) 0xFF0E0F13.toInt() else 0xFFC9CCD6.toInt()
            val extra = if (layer == 0) u * .006f else 0f
            palm.rewind(); palm.moveTo(x(0) - u * .012f, y(0)); palm.lineTo(x(5), y(5)); palm.lineTo(x(9), y(9)); palm.lineTo(x(13), y(13)); palm.lineTo(x(17), y(17)); palm.lineTo(x(0) + u * .016f, y(0)); palm.close()
            skin.style = Paint.Style.FILL_AND_STROKE; skin.strokeWidth = u * .018f + extra; c.drawPath(palm, skin)
            skin.style = Paint.Style.STROKE
        }
        for (f in intArrayOf(4, 3, 2, 1, 0)) for (layer in 0..1) {
            skin.color = if (layer == 0) 0xFF0E0F13.toInt() else 0xFFC9CCD6.toInt()
            skin.strokeWidth = u * (if (f == 4) .015f else .0175f) + if (layer == 0) u * .006f else 0f
            val b = 1 + f * 4
            for (j in 0..2) c.drawLine(x(b + j), y(b + j), x(b + j + 1), y(b + j + 1), skin)
        }
        val up = u * .024f; val on = smooth(.25f, .5f, t); val mx = (x(8) + x(12)) / 2; val my = (y(8) + y(12)) / 2 - up * 1.2f
        when (s.orbs) {
            "r" -> orb(c, x(8), y(8) - up, u * .020f * on, RED)
            "rb" -> { orb(c, x(8), y(8) - up, u * .020f, RED); orb(c, x(12), y(12) - up, u * .020f * on, BLUE) }
            "p" -> if (t < .62f) { val q = 1 - smooth(.4f, .62f, t); orb(c, mx + (x(8) - mx) * q, my, u * .02f, RED); orb(c, mx + (x(12) - mx) * q, my, u * .02f, BLUE) } else orb(c, mx, my, u * .032f, PURPLE)
            else -> { val fly = smooth(.47f, .8f, t); val i = if (s.orbs == "x") 8 else 12
                orb(c, x(i) + fly * width * .18f, y(i) - up * 1.4f - fly * height * .45f, u * (if (i == 8) .022f else .03f) * (1 - .75f * fly), if (i == 8) RED else PURPLE) }
        }
        postInvalidateOnAnimation()
    }

    private fun orb(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        if (r < 1f) return
        glow.shader = RadialGradient(x, y, r * 1.8f, intArrayOf(0xFFFFFFFF.toInt(), col, col and 0xFFFFFF or 0x55000000, col and 0xFFFFFF), floatArrayOf(0f, .28f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 1.8f, glow)
    }

    private companion object { const val RED = 0xFFE2473A.toInt(); const val BLUE = 0xFF3E8EF0.toInt(); const val PURPLE = 0xFF9A5BF0.toInt() }
}
