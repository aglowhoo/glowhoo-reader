package com.glowhoo.glowhooreader.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Collator
import java.util.Locale

/**
 * 名前の並べ方。端末の ICU の代わりに Java の日本語の並び順を使うので、文字どうしの細かい順は端末と少し違うことがある。
 * ここでは、記号・数字・文字の分け方と、その順番を確かめる（本の名前は架空のもの）
 */
class NaturalOrderTest {
    private val order = NaturalComparator(
        Collator.getInstance(Locale.JAPANESE).apply { strength = Collator.SECONDARY }.let { c -> Comparator<String> { a, b -> c.compare(a, b) } },
    )

    private fun check(vararg expected: String) {
        assertEquals(expected.toList(), expected.reversed().sortedWith(order))
        assertEquals(expected.toList(), expected.toList().shuffled(java.util.Random(1)).sortedWith(order))
    }

    @Test fun `数字のない1巻が、数字の付いた巻より前`() = check(
        "白砂のアトラス -序章-",
        "白砂のアトラス2 -夏の灯台-",
        "白砂のアトラス3 -霧の港町-",
        "白砂のアトラス10 -番外-",
    )

    @Test fun `名前だけの本が、数字の付いた本より前`() = check("aaa", "aaa2", "aaa10")

    @Test fun `拡張子が付いていても同じ`() = check("aaa.epub", "aaa2.epub", "aaa10.epub")

    @Test fun `数字は数として比べる。全角の数字も同じ`() = check("巻1", "巻２", "巻10", "巻１１")

    @Test fun `記号は数字より前、数字は文字より前`() = check("本 上", "本(下)", "本2", "本あ")

    @Test fun `短いほうが前`() = check("abc", "abc x", "abcd")

    @Test fun `記号のあとの空白は、記号のあとの数字より前`() = check(
        "ハミングバード！ DLC",
        "ハミングバード！ DLC2",
        "ハミングバード！ DLC3",
        "ハミングバード！ 小鳥遊ミオと春休みの約束",
        "ハミングバード！2 天野ユキと週末の約束",
        "ハミングバード！10 天野ユキと週末の大掃除",
    )

    @Test fun `ハイフンは無いものとして比べる`() = check("ab", "a-b", "abcd", "abc-x")

    @Test fun `ハイフンをはさんだ数字は、別の数字として比べる`() = check("巻1-2", "巻1-10", "巻2", "巻12")

    @Test fun `先頭の0は、同じ数なら多いほうが前`() = check("巻01", "巻1", "巻2")
}
