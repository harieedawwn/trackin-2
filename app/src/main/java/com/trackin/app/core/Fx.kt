package com.trackin.app.core

enum class Kind { RED, BLUE, PURPLE }

/** What the user picked in the effect row. */
enum class Mode { COMBO, RED, BLUE, PURPLE, RIFT }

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
class Flight { var on = false; var t = 0f; var ox = 0f; var oy = 0f; var dx = 0f; var dy = 0f; var dz = 0f; var r0 = 0f; var depth = 1f }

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
