package com.glowhoo.glowhooreader.epub

import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.Mark

/** 目次の1項目と、それが本の中のどこにあるか（章＋何文字目） */
data class TocPoint(val label: String, val location: Location)

/**
 * ハイライトとメモの書き出し（機能の候補 18）。
 * 記号を使わないふつうの文で、題名・著者、章の名前、ハイライトの文、メモを並べる。
 * ページ番号は入れない（文字の大きさで変わり、本棚からは出せないため）
 */
object HighlightExport {

    /** 本の中の前後。章の頭（offset が -1）は、その章の1文字目より前 */
    private fun compare(a: Location, b: Location): Int =
        if (a.spine != b.spine) a.spine.compareTo(b.spine) else a.offset.compareTo(b.offset)

    /**
     * その位置が入っている章：位置より前にある、いちばん近い目次の項目（深さは問わない）。
     * 同じ場所に項目が重なっているときは、目次で後ろにあるほう（深いほう）。最初の項目より前なら null
     */
    fun chapterIndex(loc: Location, chapters: List<TocPoint>): Int? {
        var best: Int? = null
        chapters.forEachIndexed { i, p ->
            if (compare(p.location, loc) <= 0 && (best == null || compare(p.location, chapters[best!!].location) >= 0)) best = i
        }
        return best
    }

    /** 書き出す文。ハイライトは本の中の順に並べ直す。章が変わるところに【章の名前】を挟む */
    fun format(title: String, author: String, marks: List<Mark>, chapters: List<TocPoint>): String {
        val sb = StringBuilder()
        sb.append('『').append(title.trim()).append("』\n")
        if (author.isNotBlank()) sb.append(author.trim()).append('\n')
        var current: Int? = null
        marks.sortedWith(compareBy({ it.start.spine }, { it.start.offset })).forEach { m ->
            val ch = chapterIndex(m.start, chapters)
            if (ch != null && ch != current) {
                sb.append("\n【").append(chapters[ch].label).append("】\n")
                current = ch
            }
            sb.append("\n「").append(m.text.trim()).append("」\n")
            if (m.note.isNotBlank()) {
                // メモが何行かあるときは、2行目からも1字下げてそろえる
                sb.append("\u3000メモ：").append(m.note.trim().replace("\n", "\n\u3000")).append('\n')
            }
        }
        return sb.toString().trimEnd()
    }
}
