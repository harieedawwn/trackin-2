package com.trackin.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.trackin.app.Texts
import com.trackin.app.core.Mode
import kotlin.math.abs

/** Filter-style picker: swipe or tap, the effect inside the ring is the one in use. */
class Carousel(ctx: Context, private val items: List<Texts.Effect>, selected: Mode, private val onPick: (Mode) -> Unit) : FrameLayout(ctx) {
    private val cell = ctx.dp(76); private val pic = ctx.dp(56)
    private var current = items.indexOfFirst { it.mode == selected }.coerceAtLeast(0)
    private val row = LinearLayout(ctx)
    private val names = ArrayList<TextView>(); private val pics = ArrayList<View>()
    private var lastX = -1

    private val scroll: HorizontalScrollView = @SuppressLint("ClickableViewAccessibility") object : HorizontalScrollView(ctx) {
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val r = super.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { lastX = -1; post(settle) }
            return r
        }
        override fun fling(v: Int) = super.fling(v / 3)
        override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) { super.onScrollChanged(l, t, ol, ot); shade() }
    }

    /** Waits for the swipe to stop, then lands on the nearest effect. */
    private val settle: Runnable = object : Runnable {
        override fun run() {
            if (scroll.scrollX != lastX) { lastX = scroll.scrollX; postDelayed(this, 60); return }
            go(((scroll.scrollX + cell / 2) / cell).coerceIn(0, items.size - 1))
        }
    }

    init {
        for ((i, it) in items.withIndex()) {
            val img = ImageView(ctx).apply {
                setImageResource(it.image); scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height) }
            }
            val name = ctx.label(it.name, 12f).apply { gravity = Gravity.CENTER; setShadowLayer(4f, 0f, 1f, 0xCC000000.toInt()) }
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; contentDescription = it.name
                setPadding(0, ctx.dp(10), 0, 0)
                addView(img, LinearLayout.LayoutParams(pic, pic)); addView(name, LinearLayout.LayoutParams(cell, WRAP_CONTENT).apply { topMargin = ctx.dp(9) })
                setOnClickListener { go(i) }
            }
            pics += img; names += name; row.addView(box, LinearLayout.LayoutParams(cell, WRAP_CONTENT))
        }
        scroll.isHorizontalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER; scroll.clipToPadding = false
        scroll.addView(row)
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, WRAP_CONTENT))
        val ring = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(ctx.dp(3), INK) } }
        addView(ring, LayoutParams(ctx.dp(68), ctx.dp(68), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ctx.dp(4) })
    }

    /** Side padding lets the first and last effect reach the ring; it has to be known before the row is measured. */
    override fun onMeasure(ws: Int, hs: Int) {
        val side = ((MeasureSpec.getSize(ws) - cell) / 2).coerceAtLeast(0)
        if (row.paddingLeft != side) { row.setPadding(side, 0, side, 0); post { scroll.scrollTo(current * cell, 0); shade() } }
        super.onMeasure(ws, hs)
    }

    private fun shade() {
        for (i in items.indices) {
            val d = (abs(i * cell - scroll.scrollX) / cell.toFloat()).coerceAtMost(1f)
            pics[i].scaleX = 1f - .16f * d; pics[i].scaleY = 1f - .16f * d; pics[i].alpha = 1f - .25f * d; names[i].alpha = 1f - .3f * d
        }
    }

    private fun go(i: Int) {
        scroll.smoothScrollTo(i * cell, 0)
        if (i != current) { current = i; onPick(items[i].mode) }
    }
}
