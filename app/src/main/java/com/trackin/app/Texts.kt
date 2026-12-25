package com.trackin.app

import com.trackin.app.core.HandPoses
import com.trackin.app.core.Mode

/** All on-screen text outside the settings sheet. */
object Texts {
    class Effect(val mode: Mode, val name: String, val image: Int)
    val effects = listOf(
        Effect(Mode.COMBO, "Combo", R.drawable.fx_combo),
        Effect(Mode.RED, "Đỏ", R.drawable.fx_red),
        Effect(Mode.BLUE, "Xanh", R.drawable.fx_blue),
        Effect(Mode.PURPLE, "Tím", R.drawable.fx_purple),
        Effect(Mode.FIRE, "Lửa", R.drawable.fx_fire),
        Effect(Mode.RIFT, "Khe nứt", R.drawable.fx_rift),
    )

    class Step(val title: String, val body: String, val from: HandPoses.Pose, val to: HandPoses.Pose, val art: String)
    val orbs = listOf(
        Step("Cầu đỏ và xanh", "Giơ ngón trỏ để ra cầu đỏ. Giơ thêm ngón giữa để ra cầu xanh.", HandPoses.ONE, HandPoses.TWO_OPEN, "rb"),
        Step("Hợp nhất", "Khép hai ngón lại và giữ khoảng một giây để ra cầu tím.", HandPoses.TWO_OPEN, HandPoses.TWO_CLOSED, "p"),
        Step("Búng", "Ngón cái giữ một đầu ngón tay khoảng nửa giây, rồi bật thật nhanh. Lòng bàn tay hướng đâu, cầu bay về đó.", HandPoses.PINCH, HandPoses.FLICK, "f"),
        Step("Hất", "Hất mạnh cả bàn tay, cầu sẽ văng đi theo hướng hất.", HandPoses.TWO_OPEN, HandPoses.TWO_OPEN, "t"),
    )
    val fire = listOf(
        Step("Châm lửa", "Giơ ngón nào, lửa cháy trên đầu ngón đó. Xòe cả bàn tay để lửa bùng lên trong lòng tay.", HandPoses.ONE, HandPoses.PALM, "a"),
        Step("Điều khiển", "Quơ tay để kéo lửa thành vệt. Lửa cuộn và bay theo chuyển động của tay.", HandPoses.PALM, HandPoses.PALM, "m"),
        Step("Nén rồi bung", "Đang có lửa thì nắm tay lại và giữ hơn một giây, lửa chuyển xanh. Mở bật tay ra để nổ.", HandPoses.FIST, HandPoses.PALM, "z"),
        Step("Ném", "Vung mạnh cả bàn tay để ném cầu lửa.", HandPoses.PALM, HandPoses.PALM, "n"),
    )
    fun guide(m: Mode) = when (m) { Mode.RIFT -> rift; Mode.FIRE -> fire; else -> orbs }
    /** Effects that share a guide share a key; it is shown once. */
    fun guideKey(m: Mode) = when (m) { Mode.RIFT -> "guideRift"; Mode.FIRE -> "guideFire"; else -> "guideSeen" }

    val rift = listOf(
        Step("Rạch", "Chụm ngón cái và ngón trỏ, các ngón còn lại mở. Kéo tay để rạch một đường nứt.", HandPoses.OK, HandPoses.OK, "c"),
        Step("Mở", "Thả hai ngón ra, đường nứt bung thành khe không gian. Khe đứng yên tại chỗ khi bạn di chuyển máy.", HandPoses.OK, HandPoses.FLICK, "o"),
        Step("Xóa", "Quơ tay thật mạnh qua khe vài lần để xé tan nó.", HandPoses.FLICK, HandPoses.FLICK, "w"),
    )
}
