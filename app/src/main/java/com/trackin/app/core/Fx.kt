package com.trackin.app.core

enum class Kind { RED, BLUE, PURPLE }

/** What the user picked in the effect row. */
enum class Mode { COMBO, RED, BLUE, PURPLE }

/** Next thing to do, shown as one short line on screen. */
enum class Hint { SHOW_HAND, RAISE_INDEX, RAISE_FINGER, RAISE_MIDDLE, CLOSE_FINGERS, KEEP_CLOSED, HOLD, PINCH, FLICK, NONE }

/** User-facing knobs, 1 = as designed. Written by the UI, read by the render thread. */
class FxParams {
    @Volatile var size = 1f
    @Volatile var brightness = 1f
    @Volatile var bloom = 1f
    @Volatile var density = 1f
    @Volatile var warp = 1f
    @Volatile var dim = 1f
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

/** The detonation at the end of a flight. */
class Blast { var kind = Kind.PURPLE; var x = 0f; var y = 0f; var r = 0f; var age = 9f; var life = 1.1f; val on get() = age < life; val t get() = age / life }

class Shock { var x = 0f; var y = 0f; var age = 9f; var life = 0.6f; var size = 1f; val on get() = age < life }
