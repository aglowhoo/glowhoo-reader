package com.glowhoo.glowhooreader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** アプリで使うアイコン（線で描いたシンプルなもの） */
object GhIcons {
    private fun icon(name: String, stroke: String, fill: String? = null): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (fill != null) addPath(addPathNodes(fill), fill = SolidColor(Color.Black))
            if (stroke.isNotEmpty()) {
                addPath(
                    addPathNodes(stroke),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Menu = icon("menu", "M4,6.5h16M4,12h16M4,17.5h16")
    val Close = icon("close", "M6,6L18,18M18,6L6,18")
    val Search = icon("search", "M10.5,4a6.5,6.5 0 1,1 0,13a6.5,6.5 0 1,1 0,-13zM15.3,15.3L20,20")
    val MoreVert = icon(
        "more", "",
        "M12,3.6a1.9,1.9 0 1,1 0,3.8a1.9,1.9 0 1,1 0,-3.8zM12,10.1a1.9,1.9 0 1,1 0,3.8a1.9,1.9 0 1,1 0,-3.8zM12,16.6a1.9,1.9 0 1,1 0,3.8a1.9,1.9 0 1,1 0,-3.8z",
    )
    val ArrowBack = icon("back", "M19,12H5M11,6L5,12L11,18")
    val Toc = icon("toc", "M4,6h10M4,11h10M4,16h7M17,5v14l2.5,-2l2.5,2v-14z")
    val Brightness = icon(
        "brightness",
        "M12,8.5a3.5,3.5 0 1,1 0,7a3.5,3.5 0 1,1 0,-7zM12,2.5v2.2M12,19.3v2.2M2.5,12h2.2M19.3,12h2.2M5.3,5.3l1.6,1.6M17.1,17.1l1.6,1.6M5.3,18.7l1.6,-1.6M17.1,6.9l1.6,-1.6",
    )
    val PageTurn = icon("pageturn", "M5,4h11l3,3v13H5zM9,13h6M12.5,10l2.5,3l-2.5,3")
    val Tune = icon("tune", "M4,7h9M17,7h3M15,5v4M4,17h3M11,17h9M9,15v4")
    val Grid = icon("grid", "M4.5,4.5h6v6h-6zM13.5,4.5h6v6h-6zM4.5,13.5h6v6h-6zM13.5,13.5h6v6h-6z")
    val Bookmark = icon("bookmark", "M7,3.5h10v17l-5,-4l-5,4z")
    val BookmarkFilled = icon("bookmark_filled", "M7,3.5h10v17l-5,-4l-5,4z", "M7,3.5h10v17l-5,-4l-5,4z")
    val Undo = icon("undo", "M9,6L4,11L9,16M4,11h10a5,5 0 0,1 0,10h-3")
    val Redo = icon("redo", "M15,6L20,11L15,16M20,11H10a5,5 0 0,0 0,10h3")
    val Share = icon(
        "share",
        "M18,3.5a2.5,2.5 0 1,1 0,5a2.5,2.5 0 1,1 0,-5zM6,9.5a2.5,2.5 0 1,1 0,5a2.5,2.5 0 1,1 0,-5zM18,15.5a2.5,2.5 0 1,1 0,5a2.5,2.5 0 1,1 0,-5zM8.2,10.8L15.8,6.9M8.2,13.2L15.8,17.1",
    )
    val Edit = icon("edit", "M4,20h4L19,9L15,5L4,16zM13,7L17,11")
    val Play = icon("play", "", "M8,5v14l11,-7z")
    val FromStart = icon("from_start", "M5.5,5v14", "M9,5v14l11,-7z")
    val Delete = icon("delete", "M5,7h14M10,4h4M7,7l1,13h8l1,-13M10,11v6M14,11v6")
    /** 書き出す（箱から上へ出る矢印） */
    val Export = icon("export", "M12,15V4M8,8l4,-4l4,4M5,12v7.5h14V12")
    val Folder = icon("folder", "M3.5,18.5v-12h6l2,2.5h9v9.5z")
    val Add = icon("add", "M12,5v14M5,12h14")
    /** 置き場所を変える（段から段へ移す） */
    val Move = icon("move", "M4,19h16M7,5v10M11,5v10M14,10h6M17.5,7.5l2.5,2.5l-2.5,2.5")
    /** ダウンロードを消す（雲に斜線） */
    val CloudOff = icon("cloud_off", "M7,18h10a4,4 0 0,0 0.6,-7.95A6,6 0 0,0 6.3,9.1A4.5,4.5 0 0,0 7,18zM4,4L20,20")
    /** 同期中・作業中（2本の回る矢印） */
    val Sync = icon("sync", "M19,12a7,7 0 0,1 -12.2,4.7M5,12a7,7 0 0,1 12.2,-4.7M17.5,3.5v4h-4M6.5,20.5v-4h4")
    /** ダウンロード（雲に下向きの矢印） */
    val Download = icon(
        "download",
        "M7,18h10a4,4 0 0,0 0.6,-7.95A6,6 0 0,0 6.3,9.1A4.5,4.5 0 0,0 7,18zM12,10v5.5M9.6,13.2L12,15.6L14.4,13.2",
    )
    /** 未読にする（表紙に巻いた帯） */
    val Unread = icon("unread", "M6,3.5h12v17H6zM6,13.5h12M6,17h12")
    val Info = icon("info", "M12,3a9,9 0 1,1 0,18a9,9 0 1,1 0,-18zM12,11v6M12,7.6v0.2")
    val ChevronRight = icon("chevron_right", "M9,6L15,12L9,18")
    val ExpandMore = icon("expand_more", "M6,9L12,15L18,9")
    val ExpandLess = icon("expand_less", "M6,15L12,9L18,15")
    val Shelf = icon("shelf", "M4,20h16M6,6v14M10,6v14M14.5,7.5l4,12")
    val Settings = icon("settings", "M12,9.3a2.7,2.7 0 1,1 0,5.4a2.7,2.7 0 1,1 0,-5.4z" + gearOutline())

    /** 歯車の外形（8枚の歯）。歯の先は半径 9.5、根もとは半径 7.2 */
    private fun gearOutline(): String {
        val sb = StringBuilder()
        val steps = 8 * 4
        for (i in 0 until steps) {
            val a = i * (Math.PI * 2 / steps) - Math.PI / 2
            val r = if (i % 4 == 1 || i % 4 == 2) 9.5 else 7.2
            val x = 12 + r * Math.cos(a)
            val y = 12 + r * Math.sin(a)
            sb.append(if (i == 0) "M" else "L").append(String.format(java.util.Locale.US, "%.2f,%.2f", x, y))
        }
        return sb.append("z").toString()
    }
}
