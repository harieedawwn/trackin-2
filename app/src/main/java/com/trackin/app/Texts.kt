package com.trackin.app

import com.trackin.app.core.Hint
import com.trackin.app.core.HandPoses
import com.trackin.app.core.Mode

/** All on-screen text. */
object Texts {
    val modes = mapOf(Mode.COMBO to "Combo", Mode.RED to "Đỏ", Mode.BLUE to "Xanh", Mode.PURPLE to "Tím")
    val hints = mapOf(
        Hint.SHOW_HAND to "Đưa một bàn tay vào khung hình",
        Hint.RAISE_INDEX to "Giơ ngón trỏ để tạo cầu đỏ",
        Hint.RAISE_FINGER to "Giơ một ngón tay",
        Hint.RAISE_MIDDLE to "Giơ thêm ngón giữa để tạo cầu xanh",
        Hint.CLOSE_FINGERS to "Khép hai ngón lại để hợp nhất",
        Hint.KEEP_CLOSED to "Giữ hai ngón khép, xoay nhẹ cổ tay",
        Hint.HOLD to "Giữ yên một chút",
        Hint.PINCH to "Lấy ngón cái giữ đầu ngón giữa",
        Hint.FLICK to "Búng!",
    )

    class Step(val title: String, val body: String, val from: HandPoses.Pose, val to: HandPoses.Pose, val orbs: String)
    val guide = listOf(
        Step("Cầu đỏ", "Giơ ngón trỏ. Cầu đỏ tụ lại ngay trên đầu ngón.", HandPoses.FIST, HandPoses.ONE, "r"),
        Step("Cầu xanh", "Giơ thêm ngón giữa, xòe hai ngón như chữ V.", HandPoses.ONE, HandPoses.TWO_OPEN, "rb"),
        Step("Hợp nhất", "Khép hai ngón lại và giữ khoảng một giây. Xoay nhẹ cổ tay thì nhanh hơn.", HandPoses.TWO_OPEN, HandPoses.TWO_CLOSED, "p"),
        Step("Búng", "Ngón cái giữ đầu ngón giữa, rồi bật thật nhanh. Cầu bay theo hướng ngón tay.", HandPoses.PINCH, HandPoses.FLICK, "f"),
        Step("Mẹo", "Cầu đỏ cũng búng được: giữ đầu ngón trỏ rồi bật. Để tay cách máy 30 đến 60 cm, nơi đủ sáng. Nắm tay là giữ cầu, đưa tay ra khỏi khung là hủy.", HandPoses.PINCH_INDEX, HandPoses.FLICK, "x"),
    )
}
