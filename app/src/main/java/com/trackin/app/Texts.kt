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
        Effect(Mode.RIFT, "Khe nứt", R.drawable.fx_rift),
    )

    class Step(val title: String, val body: String, val from: HandPoses.Pose, val to: HandPoses.Pose, val art: String)
    val orbs = listOf(
        Step("Cầu đỏ và xanh", "Giơ ngón trỏ để ra cầu đỏ. Giơ thêm ngón giữa để ra cầu xanh.", HandPoses.ONE, HandPoses.TWO_OPEN, "rb"),
        Step("Hợp nhất", "Khép hai ngón lại và giữ khoảng một giây để ra cầu tím.", HandPoses.TWO_OPEN, HandPoses.TWO_CLOSED, "p"),
        Step("Búng", "Ngón cái giữ một đầu ngón tay khoảng nửa giây, rồi bật thật nhanh. Lòng bàn tay hướng đâu, cầu bay về đó.", HandPoses.PINCH, HandPoses.FLICK, "f"),
        Step("Hất", "Hất mạnh cả bàn tay, cầu sẽ văng đi theo hướng hất.", HandPoses.TWO_OPEN, HandPoses.TWO_OPEN, "t"),
    )
    val rift = listOf(
        Step("Rạch", "Chụm ngón cái và ngón trỏ, các ngón còn lại mở. Kéo tay để rạch một đường nứt.", HandPoses.OK, HandPoses.OK, "c"),
        Step("Mở", "Thả hai ngón ra, đường nứt bung thành khe không gian. Khe đứng yên tại chỗ khi bạn di chuyển máy.", HandPoses.OK, HandPoses.FLICK, "o"),
        Step("Xóa", "Quơ tay thật mạnh qua khe vài lần để xé tan nó.", HandPoses.FLICK, HandPoses.FLICK, "w"),
    )
}
