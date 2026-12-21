package com.glowhoo.glowhooreader.data

import android.icu.lang.UScript
import android.icu.text.Collator
import android.icu.util.ULocale

/**
 * パソコン（Windows のエクスプローラー）に近い名前の並べ方。
 * 名前の中の数字は数として比べ（「巻2」は「巻10」より前）、全角の数字も同じに扱う。
 * 名前を「記号（空白を含む）」「数字」「文字」の続きに分け、前から順に比べる。種類が違うときは 記号 → 数字 → 文字 の順
 * （「白砂のアトラス -序章-」は、空白が数字より前なので「白砂のアトラス2 -夏の灯台-」より前）。
 * 記号は1文字ずつ比べる（「ハミングバード！ DLC」は、「！」の次の空白が数字より前なので「ハミングバード！2」より前）。
 * ハイフンの仲間は、Windows と同じく無いものとして比べる。
 * 文字どうしは、英字 → かな → 漢字 の順。英字の大文字・小文字は区別しない。
 * 漢字は日本語の並び順（JIS の順で、おおむね音読みの五十音順）
 */
object NaturalOrder : Comparator<String> by NaturalComparator(
    Collator.getInstance(ULocale.JAPANESE).apply {
        strength = Collator.SECONDARY
        // 日本語の並び順のままだと、かなと漢字が英字より前に来るので、英字を先にする
        setReorderCodes(UScript.LATIN, UScript.KATAKANA, UScript.HAN)
    }.let { c -> Comparator<String> { a, b -> c.compare(a, b) } },
)

/** NaturalOrder の中身。文字どうしの比べ方を外から渡せるようにして、端末なしでもテストできるようにしてある */
class NaturalComparator(private val text: Comparator<String>) : Comparator<String> {

    override fun compare(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until minOf(pa.size, pb.size)) {
            val x = pa[i]
            val y = pb[i]
            val c = when {
                x.kind != y.kind -> x.kind - y.kind // 記号 → 数字 → 文字
                x.kind == NUMBER -> compareNumbers(x.text, y.text)
                else -> text.compare(x.text, y.text)
            }
            if (c != 0) return c
        }
        if (pa.size != pb.size) return pa.size - pb.size
        // 見た目では同じ並びになるときは、短いほう（ハイフンのないほう）を先に。それも同じなら、大文字・小文字なども含めて比べる
        if (a.length != b.length) return a.length - b.length
        return a.compareTo(b)
    }

    private class Part(val text: String, val kind: Int)

    /** 名前を「記号（1文字ずつ）」「数字の続き」「文字の続き」に分ける。全角の数字は半角にそろえる */
    private fun parts(s: String): List<Part> {
        val out = ArrayList<Part>()
        val sb = StringBuilder()
        var kind = -1
        for (ch in s) {
            if (ch in IGNORED) {
                // 「1-2」が「12」にならないよう、数字の続きはここで切る
                if (kind == NUMBER && sb.isNotEmpty()) {
                    out += Part(sb.toString(), kind)
                    sb.setLength(0)
                }
                continue
            }
            val d = digit(ch)
            val k = when {
                d != null -> NUMBER
                isText(ch) -> TEXT
                else -> SYMBOL
            }
            if (sb.isNotEmpty() && (k != kind || k == SYMBOL)) {
                out += Part(sb.toString(), kind)
                sb.setLength(0)
            }
            kind = k
            sb.append(d ?: ch)
        }
        if (sb.isNotEmpty()) out += Part(sb.toString(), kind)
        return out
    }

    /** 文字（英字・かな・漢字・長音の「ー」・濁点など）か。それ以外（空白・記号・かっこ）は記号として扱う */
    private fun isText(ch: Char): Boolean = Character.isLetter(ch) || when (Character.getType(ch).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    private fun digit(ch: Char): Char? = when (ch) {
        in '0'..'9' -> ch
        in '０'..'９' -> '0' + (ch - '０')
        else -> null
    }

    /** 数字の続きを数として比べる（桁がどれだけ多くても比べられるように、文字のまま比べる） */
    private fun compareNumbers(x: String, y: String): Int {
        val a = x.trimStart('0')
        val b = y.trimStart('0')
        if (a.length != b.length) return a.length - b.length
        val c = a.compareTo(b)
        if (c != 0) return c
        // 同じ数なら、先頭の 0 が多いほうを先に（Windows と同じ「01」「1」の順）
        return y.length - x.length
    }

    private companion object {
        /** Windows が名前を比べるときに飛ばす文字：ハイフン（半角・全角・U+2010）、マイナス、波ダッシュ、アポストロフィ */
        const val IGNORED = "-\uFF0D\u2010\u2212\u301C'"

        const val SYMBOL = 0
        const val NUMBER = 1
        const val TEXT = 2
    }
}
