package com.trackin.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.trackin.app.core.Hint
import com.trackin.app.core.PlayoutDelay
import com.trackin.app.core.TrackTimeline
import com.trackin.app.gl.StageRenderer
import com.trackin.app.ui.Choice
import com.trackin.app.ui.HandView
import com.trackin.app.ui.MUTED
import com.trackin.app.ui.PANEL
import com.trackin.app.ui.CHIP
import com.trackin.app.ui.Sheet
import com.trackin.app.ui.box
import com.trackin.app.ui.button
import com.trackin.app.ui.dp
import com.trackin.app.ui.label

class MainActivity : ComponentActivity(), Choreographer.FrameCallback {
    private lateinit var settings: Settings
    private lateinit var tracker: HandTracker
    private lateinit var renderer: StageRenderer
    private lateinit var camera: CameraFeed
    private lateinit var gl: GLSurfaceView
    private lateinit var root: FrameLayout
    private lateinit var chrome: FrameLayout
    private lateinit var hint: TextView
    private lateinit var stats: TextView
    private var overlay: View? = null
    private val main = Handler(Looper.getMainLooper())
    private val signals = HandlerThread("camera-signal").apply { start() }
    private var glReady = false
    private var resumed = false
    private var tick = 0
    private var divisor = 1
    private var fatal: String? = null
    private var shownHint: Hint? = null
    private var pendingHint: Hint? = null
    private var hintSince = 0L
    private var thermal: Any? = null

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) onAllowed() else showDenied() }
    private val back = object : OnBackPressedCallback(false) { override fun handleOnBackPressed() = closeOverlay() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = Settings(this)
        tracker = HandTracker(applicationContext, settings, TrackTimeline(), PlayoutDelay())
        renderer = StageRenderer(assets, settings, tracker, Handler(signals.looper),
            onReady = { main.post { glReady = true; if (allowed()) camera.bind() } },
            onEvent = { shot -> main.post { gl.performHapticFeedback(if (shot) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY) } },
            onFail = { m -> main.post { fatal = "Máy không chạy được phần đồ họa: $m" } })
        renderer.demo = intent.getBooleanExtra("demo", false)
        if (renderer.demo) { settings.guideSeen = true; settings.stats = true }
        gl = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3); setEGLConfigChooser(8, 8, 8, 0, 0, 0)
            preserveEGLContextOnPause = true
            setRenderer(renderer); renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
        camera = CameraFeed(this, settings, renderer) { gl.queueEvent(it) }
        camera.onError = { fatal = "Không mở được camera: $it" }
        build()
        onBackPressedDispatcher.addCallback(this, back)
        watchHeat()
        if (allowed()) onAllowed() else ask.launch(Manifest.permission.CAMERA)
    }

    private fun allowed() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun onAllowed() {
        closeOverlay()
        if (resumed) tracker.start()
        if (glReady) camera.bind()
        if (!settings.guideSeen) showGuide()
    }

    // ---- screen ----

    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        root.addView(gl, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> fitSurface(r - l, b - t) }
        chrome = FrameLayout(this)
        if (Build.VERSION.SDK_INT >= 30) gl.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { runCatching { h.surface.setFrameRate(60f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) } }
            override fun surfaceDestroyed(h: SurfaceHolder) {}
        })
        val m = dp(12)
        val top = LinearLayout(this)
        top.addView(button("Hướng dẫn") { showGuide() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(button("Đổi camera") { settings.front = !settings.front; settings.save(); camera.bind() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        top.addView(button("Cài đặt") { showSettings() })
        chrome.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { setMargins(m, m, m, 0) })
        stats = label("", 12f).apply { setPadding(dp(10), dp(6), dp(10), dp(6)); background = box(CHIP, dp(10).toFloat()); visibility = View.GONE }
        chrome.addView(stats, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { setMargins(m, dp(72), 0, 0) })
        val low = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        hint = label("", 16f).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(9), dp(16), dp(9)); background = box(CHIP, dp(20).toFloat()); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        low.addView(hint, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        low.addView(Choice(this, Texts.modes.toList(), settings.mode) { settings.mode = it; settings.save() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        chrome.addView(low, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(m, 0, m, m) })
        root.addView(chrome, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, i ->
            val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            chrome.setPadding(s.left, s.top, s.right, s.bottom); overlay?.setPadding(0, 0, 0, s.bottom); inset = s.bottom; i
        }
        setContentView(root)
    }

    private var inset = 0
    private var guideOpen = false

    /** Render below panel resolution; the display hardware upscales for free. */
    private fun fitSurface(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val rw = minOf(w, settings.quality.surfaceW); val rh = (h.toLong() * rw / w).toInt()
        val f = gl.holder.surfaceFrame
        if (f.width() != rw || f.height() != rh) main.post { gl.holder.setFixedSize(rw, rh) }
    }

    private fun open(v: View, lp: FrameLayout.LayoutParams) {
        overlay?.let { root.removeView(it) }
        overlay = v; v.setPadding(0, 0, 0, inset); root.addView(v, lp); back.isEnabled = true
    }

    private fun closeOverlay() {
        // Seen means finished or skipped; if the activity is rebuilt while it is open, it comes back.
        if (guideOpen) { guideOpen = false; settings.guideSeen = true }
        overlay?.let { root.removeView(it) }; overlay = null; back.isEnabled = false; chrome.visibility = View.VISIBLE
        settings.save()
    }

    private fun showSettings() {
        val s = Sheet(this, "Cài đặt") { closeOverlay() }
        val fx = settings.fx
        s.section("Đồ họa")
        s.row(Choice(this, listOf(Quality.LOW to "Thấp", Quality.MEDIUM to "Vừa", Quality.HIGH to "Cao"), settings.quality) {
            settings.quality = it; settings.save(); fitSurface(root.width, root.height); camera.bind()
        })
        s.toggle("Tự giảm hiệu ứng khi máy nóng hoặc chậm", settings.autoDrop) { settings.autoDrop = it }
        s.section("Hiệu ứng")
        s.slider("Kích thước", .5f, 1.8f, fx.size) { fx.size = it }
        s.slider("Độ sáng", .4f, 1.6f, fx.brightness) { fx.brightness = it }
        s.slider("Quầng sáng", 0f, 2f, fx.bloom) { fx.bloom = it }
        s.slider("Lượng hạt", 0f, 2f, fx.density) { fx.density = it }
        s.slider("Bẻ cong không khí", 0f, 2f, fx.warp) { fx.warp = it }
        s.slider("Làm tối xung quanh", 0f, 2f, fx.dim) { fx.dim = it }
        s.section("Bám tay")
        s.row(Choice(this, listOf(true to "Dính nhất", false to "Phản hồi nhanh"), settings.sticky) { settings.sticky = it })
        s.note("Dính nhất: hình hiện trễ một chút để hiệu ứng khớp với tay. Phản hồi nhanh: hình gần như tức thì, hiệu ứng có thể trượt khi vung tay mạnh.")
        s.slider("Chống rung", 0f, 1f, settings.steadiness) { settings.steadiness = it }
        s.section("Bộ xử lý tay")
        s.row(Choice(this, listOf(TrackerChoice.AUTO to "Tự chọn", TrackerChoice.CPU to "CPU", TrackerChoice.GPU to "GPU"), settings.tracker) {
            settings.tracker = it; settings.save(); tracker.stop(); if (it != TrackerChoice.CPU) tracker.forgetVerdict(); if (resumed) tracker.start()
        })
        s.section("Khác")
        if (camera.supports60) s.toggle("Camera 60 khung hình/giây", settings.fps60) { settings.fps60 = it; settings.save(); camera.bind() }
        s.toggle("Hiện thông số", settings.stats) { settings.stats = it }
        s.row(button("Xoay hình camera 90°") { settings.rotate = (settings.rotate + 1) % 4; settings.save(); camera.bind() })
        s.row(button("Đặt lại hiệu ứng") { settings.resetFx(); showSettings() }.also { it.translationY = dp(8).toFloat() })
        s.note(" ")
        chrome.visibility = View.INVISIBLE
        open(s, FrameLayout.LayoutParams(MATCH_PARENT, (root.height * .5f).toInt(), Gravity.BOTTOM))
    }

    private fun showGuide() {
        guideOpen = true
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(PANEL); isClickable = true; gravity = Gravity.CENTER }
        val pad = dp(24)
        val hand = HandView(this)
        val count = label("", 13f, MUTED); val title = label("", 24f); val body = label("", 16f).apply { setLineSpacing(0f, 1.25f); minLines = 5 }
        val next = button("") {}
        var i = 0
        fun show() {
            val s = Texts.guide[i]
            hand.step = s; count.text = "Bước ${i + 1} trên ${Texts.guide.size}"; title.text = s.title; body.text = s.body
            next.text = if (i == Texts.guide.size - 1) "Bắt đầu" else "Tiếp"
        }
        next.setOnClickListener { if (i < Texts.guide.size - 1) { i++; show() } else closeOverlay() }
        box.addView(hand, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(48) })
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(12), pad, pad) }
        text.addView(count); text.addView(title); text.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        val row = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        row.addView(button("Bỏ qua") { closeOverlay() }); row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); row.addView(next)
        text.addView(row); box.addView(text)
        show(); chrome.visibility = View.INVISIBLE
        open(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun showDenied() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(PANEL); isClickable = true }
        box.addView(label("Cần quyền camera để theo dõi bàn tay.\nHình chỉ xử lý trên máy, không gửi đi đâu.", 17f).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), dp(20)) })
        box.addView(button("Cấp quyền") {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ask.launch(Manifest.permission.CAMERA)
            else startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        denied = true
        open(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)); back.isEnabled = false
    }

    private var denied = false

    // ---- running ----

    override fun onResume() {
        super.onResume(); resumed = true
        gl.onResume()
        pace()
        if (allowed()) { if (denied) { denied = false; onAllowed() } else tracker.start() }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        resumed = false
        Choreographer.getInstance().removeFrameCallback(this)
        gl.onPause(); tracker.stop(); settings.save()
        super.onPause()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 29) (thermal as? PowerManager.OnThermalStatusChangedListener)?.let { getSystemService(PowerManager::class.java).removeThermalStatusListener(it) }
        signals.quitSafely()
        super.onDestroy()
    }

    /** Draw at about 60 fps on any panel: more would only cost heat, the camera is slower anyway. */
    private fun pace() {
        @Suppress("DEPRECATION") val rate = windowManager.defaultDisplay.refreshRate.coerceIn(30f, 240f)
        divisor = maxOf(1, (rate / 60f + .2f).toInt())
        renderer.targetMs = 1000f / rate * divisor
    }

    override fun doFrame(now: Long) {
        if (!resumed) return
        Choreographer.getInstance().postFrameCallback(this)
        tick++
        if (tick % divisor == 0) gl.requestRender()
        if (tick % (12 * divisor) == 0) refreshText()
        if (tick % (120 * divisor) == 0) {
            @Suppress("DEPRECATION") val rate = windowManager.defaultDisplay.refreshRate.coerceIn(30f, 240f)
            divisor = maxOf(1, (rate / 60f + .2f).toInt()); renderer.targetMs = 1000f / rate * divisor
        }
    }

    private fun refreshText() {
        val err = fatal ?: tracker.error?.let { "Lỗi theo dõi tay: $it" }
        val h = renderer.engine.hint
        val t = System.nanoTime()
        if (h != pendingHint) { pendingHint = h; hintSince = t }
        if (err != null) { hint.text = err; hint.visibility = View.VISIBLE; shownHint = null }
        else if (h != shownHint && t - hintSince > 250_000_000L) { // no flicker between states
            shownHint = h; val s = Texts.hints[h]
            hint.text = s ?: ""; hint.visibility = if (s == null) View.INVISIBLE else View.VISIBLE
        }
        stats.visibility = if (settings.stats) View.VISIBLE else View.GONE
        if (settings.stats) stats.text = "Hình %.0f fps · mức %d/3\nTay %.0f ms · %.0f lần/giây · %s\nTrễ hiển thị %.0f ms".format(
            renderer.fps, renderer.level, tracker.ms, tracker.fps, if (tracker.usingGpu) "GPU" else "CPU", tracker.delay.delayMs)
    }

    private fun watchHeat() {
        if (Build.VERSION.SDK_INT < 29) return
        val l = PowerManager.OnThermalStatusChangedListener { s ->
            renderer.thermalFloor = if (s >= PowerManager.THERMAL_STATUS_SEVERE) 3 else if (s >= PowerManager.THERMAL_STATUS_MODERATE) 1 else 0
        }
        thermal = l; (getSystemService(Context.POWER_SERVICE) as PowerManager).addThermalStatusListener(mainExecutor, l)
    }
}
