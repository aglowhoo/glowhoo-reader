package com.glowhoo.glowhooreader.epub

import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ハイライトの書き出し（18）の文の形。本の名前・文はすべて架空のもの */
class HighlightExportTest {

    private fun mark(spine: Int, offset: Int, text: String, note: String = "") =
        Mark("m$spine-$offset", Location(spine, offset), Location(spine, offset + text.length), "marker", "yellow", text, note, 0L, 0L)

    private val chapters = listOf(
        TocPoint("第一章 灯台", Location(1, 0)),
        TocPoint("第二章 霧の港町", Location(2, 0)),
    )

    @Test
    fun formatsLikeTheSample() {
        val marks = listOf(
            mark(2, 10, "地図にない道ばかりを選んだ。"),
            mark(1, 40, "灯りは一度も消えなかった。"),
            mark(1, 5, "波の音は、夜になると少しだけ近くなる。", "冒頭の場面と対になっている"),
        )
        val expected = """
            『白砂のアトラス』
            著者名

            【第一章 灯台】

            「波の音は、夜になると少しだけ近くなる。」
            　メモ：冒頭の場面と対になっている

            「灯りは一度も消えなかった。」

            【第二章 霧の港町】

            「地図にない道ばかりを選んだ。」
        """.trimIndent()
        assertEquals(expected, HighlightExport.format("白砂のアトラス", "著者名", marks, chapters))
    }

    @Test
    fun marksBeforeTheFirstChapterHaveNoHeading() {
        val text = HighlightExport.format("白砂のアトラス", "", listOf(mark(0, 3, "まえがきの一文。"), mark(1, 0, "本文の一文。")), chapters)
        assertEquals("『白砂のアトラス』\n\n「まえがきの一文。」\n\n【第一章 灯台】\n\n「本文の一文。」", text)
    }

    @Test
    fun noTocMeansNoHeadings() {
        val text = HighlightExport.format("白砂のアトラス", "著者名", listOf(mark(1, 0, "一文。", "一行目\n二行目")), emptyList())
        assertEquals("『白砂のアトラス』\n著者名\n\n「一文。」\n　メモ：一行目\n　二行目", text)
    }

    @Test
    fun nearestEntryOfAnyDepthWins() {
        val nested = listOf(
            TocPoint("第一部", Location(1, 0)),
            TocPoint("第一章", Location(1, 0)),
            TocPoint("1", Location(1, 120)),
        )
        assertEquals(1, HighlightExport.chapterIndex(Location(1, 50), nested))
        assertEquals(2, HighlightExport.chapterIndex(Location(1, 120), nested))
        assertEquals(2, HighlightExport.chapterIndex(Location(3, 0), nested))
        assertNull(HighlightExport.chapterIndex(Location(0, 999), nested))
    }
}
