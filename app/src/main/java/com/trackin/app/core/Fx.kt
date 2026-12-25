package com.trackin.app.core

enum class Kind { RED, BLUE, PURPLE }

/** What the user picked in the effect row. */
enum class Mode { COMBO, RED, BLUE, PURPLE, RIFT, FIRE }

/** User-facing knobs, 1 = as designed. Written by the UI, read by the render thread. */
class FxParams {
    @Volatile var size = 1f
    @Volatile var brightness = 1f
    @Volatile var bloom = 1f
    @Volatile var density = 1f
    @Volatile var warp = 1f
    @Volatile var dim = 1f
    /** 0 needs a firm, deliberate flick; 1 fires on the lightest one. */
    @Volatile var flick = .5f
    /** 0 needs a violent swing to throw; 1 lets go early. */
    @Volatile var fling = .5f
    @Volatile var shake = 1f
    /** Where shots go: 0 follows the hand, -1 at the camera, 1 away from it. */
    @Volatile var aim = 0
}

class Orb(val kind: Kind) {
    var active = false
    var x = 0f; var y = 0f
    /** Radius in view heights. */
    var r = 0f
    /** 0..1 how much of the body exists. */
    var form = 0f
    var energy = 0f
    var spin = 0f
    var vx = 0f; var vy = 0f
}

/** A released orb on its way. Depth 1 is the hand's distance, below 1 is closer to the lens. */
class Flight {
    var on = false; var t = 0f; var ox = 0f; var oy = 0f; var dx = 0f; var dy = 0f; var dz = 0f; var r0 = 0f; var depth = 1f
    var x = 0f; var y = 0f; var r = 0f

    /** Any direction vector; it always goes clearly towards or away from the camera. */
    fun start(x: Float, y: Float, dx: Float, dy: Float, dz: Float, r: Float) {
        val n = maxOf(kotlin.math.sqrt(dx * dx + dy * dy + dz * dz), 1e-4f)
        on = true; t = 0f; ox = x; oy = y; this.dx = dx / n; this.dy = dy / n; depth = 1f; r0 = r; this.x = x; this.y = y; this.r = r
        this.dz = (dz / n).let { if (it < 0) minOf(it, -.35f) else maxOf(it, .35f) }
    }

    /** Moves on; true when it is time to go off. */
    fun step(dt: Float, aspect: Float): Boolean {
        t += dt
        val s = .35f * t + 2.3f * t * t; val cx = aspect / 2; val cy = .42f; val end: Boolean
        if (dz < 0) { // at the lens: swells until it fills the view
            depth = 1f + dz * s * 1.25f
            val u = smooth(0f, 1f, 1 - depth); val side = .22f * (1 - u)
            x = lerp(ox, cx, u * .8f) + dx * s * side; y = lerp(oy, cy, u * .8f) + dy * s * side
            r = minOf(r0 / maxOf(depth, .05f), .55f); end = depth < .13f
        } else { // true perspective: going away converges on the vanishing point
            depth = 1f + dz * s * 3.4f
            x = cx + (ox + dx * s * .9f - cx) / depth; y = cy + (oy + dy * s * .9f - cy) / depth
            r = r0 / depth; end = depth > 9f || t > 1.35f
        }
        // A swing often ends at the edge of the picture: give the shot time to come back into view.
        val m = if (t < .35f) .5f else .04f
        return end || x < -m || x > aspect + m || y < -m || y > 1 + m
    }
}

/** A detonation. Purple first swallows the light for [CHARGE] seconds, then lets go. */
class Blast {
    var kind = Kind.PURPLE; var x = 0f; var y = 0f; var r = 0f; var age = 99f; var life = 1.1f; var stage = 0
    val on get() = age < life
    val lead get() = if (kind == Kind.PURPLE) CHARGE else .03f
    /** 0..1 after the release. */
    val t get() = ((age - lead) / (life - lead)).coerceIn(0f, 1f)
    val charging get() = age < lead
    /** Light thrown on the room. */
    val light: Float get() = if (charging) .5f else { val a = age - lead; (if (kind == Kind.PURPLE) 3.4f else 2.1f) * kotlin.math.exp(-a * (if (kind == Kind.PURPLE) 2.6f else 4.5f)) }
    val radius: Float get() = if (charging) r * .10f * (1.2f - age / lead) else r * (1 - kotlin.math.exp(-(age - lead) * (if (kind == Kind.PURPLE) 6.5f else 8f))) + r * .1f * t
    companion object { const val CHARGE = .16f }
}

class Shock { var x = 0f; var y = 0f; var age = 9f; var life = 0.6f; var size = 1f; val on get() = age in 0f..life }
