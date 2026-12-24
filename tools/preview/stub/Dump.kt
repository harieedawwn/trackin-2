import com.trackin.app.core.*
import java.io.File
import kotlin.math.*

/** Plays scripted hands through the real engine and writes the moments listed in run(...) for preview.html. */
fun main(a: Array<String>) {
  val asp = .5625f; val dt = 1f/60; val sb = StringBuilder("[")
  class Play(val e: Engine) { var t = 0f; val v = View3D().apply { aspect = asp }; var pose = HandPose()
    fun snap(n: String) {
      val orbs = e.orbs.filter{it.active}.joinToString(",") { "{\"k\":${it.kind.ordinal},\"x\":${it.x},\"y\":${it.y},\"r\":${it.r},\"f\":${it.form},\"e\":${it.energy},\"s\":${it.spin}}" }
      val sh = e.shocks.joinToString(",") { "[${it.x},${it.y},${max(it.age,0f)},${it.life},${it.size}]" }
      val bl = e.blasts.filter{it.on}.joinToString(",") { "[${it.kind.ordinal},${it.x},${it.y},${it.radius},${it.t},${if (it.charging) 1 else 0},${it.light}]" }
      val r = e.rift; var rf = "null"
      if (r.visible) { val f = FloatArray(13); r.frame(v, f); val c = FloatArray(3); v.toCam(r.a, c); val l1 = "${v.viewX(c)},${v.viewY(c)}"; v.toCam(r.b, c)
        rf = "{\"fr\":${f.toList()},\"w\":${r.width},\"tan\":${v.tan},\"form\":${r.form.coerceIn(0f,1f)},\"dmg\":${r.damage},\"seed\":${r.seed},\"open\":${r.open},\"line\":[$l1,${v.viewX(c)},${v.viewY(c)}],\"skin\":[${(pose.img[0]+pose.img[18])/2},${(pose.img[1]+pose.img[19])/2}],\"mask\":${r.mask.take(r.maskCount*Particles.STRIDE)}}" }
      if (sb.length > 1) sb.append(",\n")
      sb.append("{\"n\":\"$n\",\"t\":$t,\"orbs\":[$orbs],\"sh\":[$sh],\"dim\":${e.dim},\"flash\":${e.flash},\"shake\":[${e.shakeX},${e.shakeY}],\"rc\":${e.riftCaps},\"rift\":$rf,\"blasts\":[$bl],\"caps\":[${e.particles.caps.take(e.particles.capCount*Particles.STRIDE).joinToString(","){"%.4f".format(it)}}]}")
    }
    fun run(p: HandPoses.Pose?, sec: Float, vararg at: Pair<Float,String>, x: (Float) -> Float = {.466f}, y: (Float) -> Float = {.683f}) { val m = at.toMutableList(); var s = 0f
      while (s < sec) { val h = HandPose(); if (p != null) { HandPoses.world(p).copyInto(h.world); HandPoses.image(h.world, x(s/sec), y(s/sec), 1.85f).copyInto(h.img); h.present = true }; pose = h
        e.update(dt, h, asp, view = v); s += dt; t += dt; if (m.isNotEmpty() && s >= m[0].first) snap(m.removeAt(0).second) } } }
  fun turn(v: View3D, yaw: Float, pitch: Float) { val c = cos(yaw); val s = sin(yaw); val d = cos(pitch); val q = sin(pitch); floatArrayOf(c, s*q, s*d, 0f, d, -q, -s, c*q, c*d).copyInto(v.r) }

  val p = Play(Engine(FxParams()))
  p.run(HandPoses.ONE, 1.6f, 1.5f to "a1_red"); p.run(HandPoses.TWO_OPEN, 1.5f, 1.4f to "a2_red_blue")
  p.run(HandPoses.TWO_CLOSED, 2.6f, .95f to "a3_merge", 2.5f to "a4_purple"); p.run(HandPoses.PINCH, .4f)
  p.run(HandPoses.FLICK, 4.6f, .3f to "b1_fly", .8f to "b2_fly", 1.2f to "c0", 1.3f to "c1", 1.38f to "c2", 1.45f to "c3", 1.55f to "c4", 1.7f to "c5", 1.95f to "c6", 2.4f to "c7", 3f to "c8", 3.8f to "c9")
  val r = Play(Engine(FxParams().apply { size = 1f }, 5)); r.e.mode = Mode.RIFT
  val x0 = .22f; r.run(HandPoses.OK, .4f, x = {x0}, y = {.62f})
  r.run(HandPoses.OK, 1f, .5f to "d1_crack", .98f to "d2_crack", x = {x0 + .30f*it}, y = {.62f + .06f*it})
  r.run(HandPoses.TWO_OPEN, 2f, .22f to "d3_open", .5f to "d4_open", 1.9f to "d5_rift", x = {.75f}, y = {1.0f})
  turn(r.v, .16f, -.08f); r.v.c[0] = .10f; r.run(null, .05f, .02f to "d6_moved")
  turn(r.v, 0f, 0f); r.v.c.fill(0f)
  r.run(HandPoses.TWO_OPEN, .3f, .1f to "d7_hand", x = {.466f}, y = {.683f})
  for (k in 0..9) r.run(HandPoses.FLICK, .25f, *(if (k == 3) arrayOf(.1f to "d8_torn") else if (r.e.rift.state == Rift.State.CLOSE) arrayOf(.2f to "d9_close$k") else emptyArray()), x = {(if (k%2==0) it else 1-it)*.45f + .05f}, y = {.7f})
  File(a[0]).writeText(sb.append("]").toString())
}
