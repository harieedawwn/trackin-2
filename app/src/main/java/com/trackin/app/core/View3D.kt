package com.trackin.app.core

/**
 * Where the camera is, in metres. Lets an effect keep a place in the room instead of a place on the screen.
 * View space is the usual one (y 0..1 down, x 0..aspect). Camera space: x right, y down, z into the scene.
 */
class View3D {
    /** Device-to-world rotation, row major (Android sensor convention: device x right, y up, z out of the screen). */
    val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    /** Camera position in the world. */
    val c = FloatArray(3)
    /** Tangent of half the vertical field of view of the visible picture. */
    var tan = .66f
    var aspect = .5f
    /** Selfie camera: looks along +z of the device; its mirrored picture keeps left and right. */
    var front = false

    /** View point at [depth] metres to world. */
    fun lift(x: Float, y: Float, depth: Float, out: FloatArray) {
        val cx = (x - aspect / 2) * 2 * tan * depth; val cy = (y - .5f) * 2 * tan * depth
        dirToWorld(cx, cy, depth, out)
        for (i in 0..2) out[i] += c[i]
    }

    fun dirToWorld(x: Float, y: Float, z: Float, out: FloatArray) {
        val dy = -y; val dz = if (front) z else -z
        for (i in 0..2) out[i] = r[i * 3] * x + r[i * 3 + 1] * dy + r[i * 3 + 2] * dz
    }

    /** World point to camera space. */
    fun toCam(p: FloatArray, out: FloatArray) = dirToCam(p[0] - c[0], p[1] - c[1], p[2] - c[2], out)

    fun dirToCam(x: Float, y: Float, z: Float, out: FloatArray) {
        val dx = r[0] * x + r[3] * y + r[6] * z; val dy = r[1] * x + r[4] * y + r[7] * z; val dz = r[2] * x + r[5] * y + r[8] * z
        out[0] = dx; out[1] = -dy; out[2] = if (front) dz else -dz
    }

    fun viewX(cam: FloatArray) = cam[0] / cam[2] / (2 * tan) + aspect / 2
    fun viewY(cam: FloatArray) = cam[1] / cam[2] / (2 * tan) + .5f

    fun set(o: View3D) { o.r.copyInto(r); o.c.copyInto(c); tan = o.tan; aspect = o.aspect; front = o.front }
}
