package com.trackin.app.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

const val INK = 0xFFF1F2F5.toInt()
const val MUTED = 0xFFA9ADB8.toInt()
const val PANEL = 0xEE14161B.toInt()
const val CHIP = 0xB3181A20.toInt()

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

fun box(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

fun Context.label(text: String, size: Float = 14f, color: Int = INK) = TextView(this).apply { this.text = text; textSize = size; setTextColor(color) }

fun Context.button(text: String, desc: String? = null, onClick: () -> Unit) = label(text, 15f).apply {
    gravity = Gravity.CENTER; minWidth = dp(48); minHeight = dp(48); setPadding(dp(16), 0, dp(16), 0)
    background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(CHIP, dp(24).toFloat()), null)
    desc?.let { contentDescription = it }
    isClickable = true; isFocusable = true
    setOnClickListener { onClick() }
}

/** Row of choices where exactly one is on. */
class Choice<T>(ctx: Context, private val items: List<Pair<T, String>>, selected: T, private val onPick: (T) -> Unit) : LinearLayout(ctx) {
    private val views = items.map { (v, name) -> ctx.button(name) { select(v); onPick(v) } }
    init {
        background = box(CHIP, ctx.dp(26).toFloat()); setPadding(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3))
        views.forEach { it.setPadding(ctx.dp(4), 0, ctx.dp(4), 0); addView(it, LayoutParams(0, ctx.dp(46), 1f)) }
        select(selected)
    }
    fun select(v: T) {
        for ((i, item) in items.withIndex()) mark(views[i], item.first == v)
    }
    private fun mark(b: TextView, on: Boolean) {
        b.isSelected = on
        b.setTextColor(if (on) 0xFF111318.toInt() else INK)
        b.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(if (on) INK else 0, context.dp(23).toFloat()), null)
    }
}

/** Settings sheet: covers the lower half only, so changes are visible live above it. */
class Sheet(ctx: Context, title: String, onClose: () -> Unit) : LinearLayout(ctx) {
    val body = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dp(20), 0, ctx.dp(20), ctx.dp(16)) }
    init {
        orientation = VERTICAL; isClickable = true
        background = GradientDrawable().apply { setColor(PANEL); val r = ctx.dp(20).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        val head = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(8), 0) }
        head.addView(ctx.label(title, 18f), LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(ctx.button("Xong", onClick = onClose))
        addView(head)
        addView(ScrollView(ctx).apply { addView(body) }, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    fun section(t: String) = body.addView(context.label(t, 13f, MUTED).apply { setPadding(0, context.dp(18), 0, context.dp(6)) })
    fun row(v: View) = body.addView(v, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    fun note(t: String) = body.addView(context.label(t, 13f, MUTED).apply { setPadding(0, context.dp(6), 0, 0) })

    fun toggle(name: String, on: Boolean, set: (Boolean) -> Unit) {
        @Suppress("DEPRECATION")
        val s = Switch(context).apply { text = name; textSize = 15f; setTextColor(INK); minHeight = context.dp(48); isChecked = on; setOnCheckedChangeListener { _, v -> set(v) } }
        row(s)
    }

    fun slider(name: String, min: Float, max: Float, value: Float, set: (Float) -> Unit) {
        val head = LinearLayout(context).apply { setPadding(0, context.dp(8), 0, 0) }
        val num = context.label("", 14f, MUTED)
        fun show(v: Float) { num.text = "${(v * 100).roundToInt()}%" }
        head.addView(context.label(name, 15f), LayoutParams(0, WRAP_CONTENT, 1f)); head.addView(num)
        row(head); show(value)
        row(SeekBar(context).apply {
            this.max = 100; progress = ((value - min) / (max - min) * 100).roundToInt(); minimumHeight = context.dp(40); contentDescription = name
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { if (user) { val v = min + (max - min) * p / 100f; show(v); set(v) } }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        })
    }
}
