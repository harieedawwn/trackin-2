package com.trackin.app

import android.content.Context
import com.trackin.app.core.FxParams
import com.trackin.app.core.Mode

/** Everything that differs between the three graphics levels. */
enum class Quality(
    val camW: Int, val camH: Int, val trackEdge: Int, val surfaceW: Int, val fxScale: Float,
    val steps: Int, val octaves: Int, val particles: Int, val density: Float, val chroma: Boolean,
) {
    LOW(960, 540, 416, 720, .50f, 7, 2, 500, .4f, false),
    MEDIUM(1280, 720, 512, 900, .62f, 11, 3, 1200, .7f, false),
    HIGH(1920, 1080, 640, 1080, .85f, 18, 4, 2400, 1f, true),
}

enum class TrackerChoice { AUTO, LITE, FULL, GPU }

/** User choices. UI writes, render and tracker threads read. */
class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val fx = FxParams()

    @Volatile var quality = pick("quality", guess(ctx))
    @Volatile var autoDrop = sp.getBoolean("autoDrop", true)
    @Volatile var mode = pick("mode", Mode.COMBO)
    @Volatile var sticky = sp.getBoolean("sticky", true)
    @Volatile var steadiness = sp.getFloat("steadiness", .4f)
    @Volatile var tracker = pick("tracker", TrackerChoice.AUTO)
    @Volatile var fps60 = sp.getBoolean("fps60", false)
    @Volatile var front = sp.getBoolean("front", false)
    @Volatile var rotate = sp.getInt("rotate", 0)
    @Volatile var handFocus = sp.getBoolean("handFocus", true)
    @Volatile var stats = sp.getBoolean("stats", false)
    /** Each group of effects has its own guide, shown once. */
    fun guideSeen(key: String) = sp.getBoolean(key, false)
    fun guideDone(key: String) = sp.edit().putBoolean(key, true).apply()

    /** Starting level for this phone; the renderer still adapts. */
    private fun guess(ctx: Context): Quality {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem / 1e9
        if (android.os.Build.VERSION.SDK_INT >= 31 && android.os.Build.VERSION.MEDIA_PERFORMANCE_CLASS >= 31) return Quality.HIGH
        return if (am.isLowRamDevice || mem < 5.0 || Runtime.getRuntime().availableProcessors() < 8) Quality.LOW else Quality.MEDIUM
    }

    init { loadFx() }

    private inline fun <reified T : Enum<T>> pick(key: String, def: T): T =
        enumValues<T>().firstOrNull { it.name == sp.getString(key, null) } ?: def

    private fun loadFx() {
        fx.size = sp.getFloat("size", 1f); fx.brightness = sp.getFloat("brightness", 1f); fx.bloom = sp.getFloat("bloom", 1f)
        fx.density = sp.getFloat("density", 1f); fx.warp = sp.getFloat("warp", 1f); fx.dim = sp.getFloat("dim", 1f)
        fx.flick = sp.getFloat("flick", .5f); fx.fling = sp.getFloat("fling", .5f); fx.shake = sp.getFloat("shake", 1f); fx.aim = sp.getInt("aim", 0)
    }

    fun save() = sp.edit()
        .putString("quality", quality.name).putBoolean("autoDrop", autoDrop).putString("mode", mode.name)
        .putBoolean("sticky", sticky).putFloat("steadiness", steadiness).putString("tracker", tracker.name)
        .putBoolean("fps60", fps60).putBoolean("front", front).putInt("rotate", rotate).putBoolean("stats", stats).putBoolean("handFocus", handFocus)
        .putFloat("size", fx.size).putFloat("brightness", fx.brightness).putFloat("bloom", fx.bloom)
        .putFloat("density", fx.density).putFloat("warp", fx.warp).putFloat("dim", fx.dim)
        .putFloat("flick", fx.flick).putFloat("fling", fx.fling).putFloat("shake", fx.shake).putInt("aim", fx.aim).apply()

    fun resetFx() {
        fx.size = 1f; fx.brightness = 1f; fx.bloom = 1f; fx.density = 1f; fx.warp = 1f; fx.dim = 1f; fx.flick = .5f; fx.fling = .5f; fx.shake = 1f; fx.aim = 0; steadiness = .4f; sticky = true
        save()
    }
}
