import com.trackin.app.core.*
import java.io.File
fun main(a: Array<String>) {
  val e = Engine(FxParams()); val asp = .5625f; val dt = 1f/60; var t = 0f; val sb = StringBuilder("[")
  fun snap(n: String) {
    val orbs = e.orbs.filter{it.active}.joinToString(",") { "{\"k\":${it.kind.ordinal},\"x\":${it.x},\"y\":${it.y},\"r\":${it.r},\"f\":${it.form},\"e\":${it.energy},\"s\":${it.spin}}" }
    val sh = e.shocks.joinToString(",") { "[${it.x},${it.y},${it.age},${it.life},${it.size}]" }
    val b = e.blast
    if (sb.length > 1) sb.append(",\n")
    sb.append("{\"n\":\"$n\",\"t\":$t,\"orbs\":[$orbs],\"sh\":[$sh],\"dim\":${e.dim},\"flash\":${e.flash},\"blast\":${if (b.on) "[${b.kind.ordinal},${b.x},${b.y},${b.r},${b.t}]" else "null"},\"caps\":[${e.particles.caps.take(e.particles.capCount*Particles.STRIDE).joinToString(","){"%.4f".format(it)}}]}")
  }
  fun run(p: HandPoses.Pose, sec: Float, vararg at: Pair<Float,String>) { val m = at.toMutableList(); var s = 0f
    while (s < sec) { val h = HandPose().apply { HandPoses.world(p).copyInto(world); HandPoses.image(world,.466f,.683f,1.85f).copyInto(img); present = true }
      e.update(dt, h, asp); s += dt; t += dt; if (m.isNotEmpty() && s >= m[0].first) snap(m.removeAt(0).second) } }
  run(HandPoses.ONE, 1.6f, .35f to "01_red_grow", 1.5f to "02_red")
  run(HandPoses.TWO_OPEN, 1.5f, 1.4f to "03_red_blue")
  run(HandPoses.TWO_CLOSED, 2.6f, .55f to "04_merge_a", .95f to "05_merge_b", 1.3f to "06_birth", 2.5f to "07_purple")
  run(HandPoses.PINCH, .3f)
  run(HandPoses.FLICK, 2f, .1f to "08_fire", .3f to "09_fly", .5f to "10", .7f to "11", .85f to "12",1.0f to "13",1.2f to "14",1.45f to "15")
  File(a[0]).writeText(sb.append("]").toString())
}
