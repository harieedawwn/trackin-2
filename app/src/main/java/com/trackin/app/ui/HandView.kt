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
        val quick = s.art == "f" || s.art == "o" || s.art == "z"
        val k = if (quick) smooth(.45f, .50f, t) else smooth(.12f, .38f, t)
        val w = HandPoses.world(HandPoses.mix(s.from, s.to, k))
        val u = height * 3.5f
        val pull = smooth(.12f, .78f, t); val wave = kotlin.math.sin(t * 25f)
        val cx = width / 2f + when (s.art) { "c" -> (pull - .5f) * width * .42f; "o" -> width * .21f; "w" -> wave * width * .2f; "m" -> wave * width * .16f; "t", "n" -> smooth(.40f, .52f, t) * width * .22f; else -> 0f }
        val p = HandPoses.image(w, cx, height * .86f, u)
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
        when (s.art) {
            "rb" -> { orb(c, x(8), y(8) - up, u * .020f, RED); orb(c, x(12), y(12) - up, u * .020f * on, BLUE) }
            "p" -> if (t < .62f) { val q = 1 - smooth(.4f, .62f, t); orb(c, mx + (x(8) - mx) * q, my, u * .02f, RED); orb(c, mx + (x(12) - mx) * q, my, u * .02f, BLUE) } else orb(c, mx, my, u * .032f, PURPLE)
            "f" -> { val fly = smooth(.47f, .8f, t); orb(c, x(12) + fly * width * .18f, y(12) - up * 1.4f - fly * height * .45f, u * .03f * (1 - .75f * fly), PURPLE) }
            "t" -> { val fly = smooth(.48f, .8f, t); orb(c, x(8) + fly * width * .5f, y(8) - up - fly * height * .1f, u * .021f * (1 - .6f * fly), RED) }
            "a", "m", "z", "n" -> {
                val big = when (s.art) { "a" -> on; "z" -> if (t < .47f) .35f + t else 1.5f - t * .6f; else -> 1f }; val blue = s.art == "z" && t in .22f..0.6f
                val px = (x(9) + x(0)) / 2; val py = y(9) * .7f + y(0) * .3f; val fly = if (s.art == "n") smooth(.48f, .85f, t) else 0f
                flame(c, px + fly * width * .5f, py - fly * height * .12f, u * .055f * big * (1 - .6f * fly), t, blue)
                if (s.art == "a") { flame(c, x(8), y(8), u * .022f, t + .3f, false); for (i in intArrayOf(4, 12, 16, 20)) flame(c, x(i), y(i), u * .020f * on, t + i * .1f, false) }
            }
            else -> cut(c, s.art, pull, t, if (s.art == "c") x(8) else width * .71f, height * .86f - u * .105f, u)
        }
        postInvalidateOnAnimation()
    }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFBFEFFF.toInt(); strokeJoin = Paint.Join.ROUND }
    private val inside = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A2A38.toInt() }
    private val shape = Path()

    private fun cut(c: Canvas, art: String, pull: Float, t: Float, x1: Float, y: Float, u: Float) {
        val x0 = width * .29f; val open = when (art) { "o" -> smooth(.47f, .62f, t); "w" -> 1f - smooth(.55f, .9f, t); else -> 0f }
        line.strokeWidth = u * .0035f; line.alpha = if (art == "w") (255 * (1 - smooth(.8f, .97f, t))).toInt() else 255
        if (x1 - x0 < u * .01f) return
        val h = (x1 - x0) * .42f * open
        shape.rewind(); shape.moveTo(x0, y)
        if (open < .02f) for (k in 1..12) shape.lineTo(x0 + (x1 - x0) * k / 12, y + (if (k % 2 == 0) 1 else -1) * u * .003f * (k % 3 + 1) * (if (k == 12) 0 else 1))
        else { shape.quadTo((x0 + x1) / 2, y - h, x1, y); shape.quadTo((x0 + x1) / 2, y + h, x0, y); c.drawPath(shape, inside) }
        c.drawPath(shape, line)
    }

    private fun flame(c: Canvas, x: Float, y: Float, r: Float, t: Float, blue: Boolean) {
        if (r < 2f) return
        for (k in 0..1) {
            val q = r * (if (k == 0) 1f else .52f); val sway = kotlin.math.sin(t * 40f + k) * q * .25f; val top = q * (2.1f + .25f * kotlin.math.sin(t * 57f))
            shape.rewind(); shape.moveTo(x + sway, y - top)
            shape.cubicTo(x + q * .35f, y - q * 1.2f, x + q * 1.05f, y - q * .5f, x + q * .7f, y + q * .25f)
            shape.cubicTo(x + q * .4f, y + q * .75f, x - q * .4f, y + q * .75f, x - q * .7f, y + q * .25f)
            shape.cubicTo(x - q * 1.05f, y - q * .5f, x - q * .2f, y - q * 1.0f, x + sway, y - top); shape.close()
            inside.color = if (blue) (if (k == 0) 0xFF3E8EF0.toInt() else 0xFFD6EBFF.toInt()) else if (k == 0) 0xFFF07A2A.toInt() else 0xFFFFE08A.toInt()
            c.drawPath(shape, inside)
        }
        inside.color = 0xFF0A2A38.toInt()
    }

    private fun orb(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        if (r < 1f) return
        glow.shader = RadialGradient(x, y, r * 1.8f, intArrayOf(0xFFFFFFFF.toInt(), col, col and 0xFFFFFF or 0x55000000, col and 0xFFFFFF), floatArrayOf(0f, .28f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 1.8f, glow)
    }

    private companion object { const val RED = 0xFFE2473A.toInt(); const val BLUE = 0xFF3E8EF0.toInt(); const val PURPLE = 0xFF9A5BF0.toInt() }
}
