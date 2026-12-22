package com.glowhoo.glowhooreader.drive

import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.UNSORTED
import com.glowhoo.glowhooreader.data.joinUnsorted
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * スマホ版だけのデータの直し（古い版のデータ）。
 * 端末どうしの同期の合わせ方は、パソコン版と共通の筋書き（SyncScenarioTest）で確かめる
 */
class SyncMergeTest {
    private fun book(id: String) = Book(
        id = id, title = id, author = "", publisher = "", language = "", fileName = "$id.epub", fileSize = 1, rowId = UNSORTED,
        source = "drive", addedAt = 0, lastReadAt = 0, progress = 0f, location = null, direction = "auto",
        detectedVertical = true, hasCover = false, coverVersion = 0, bookmarks = emptyList(), driveId = "f-$id",
    )

    @Test
    fun `未分類に段があった古いデータは、段の順と本の順のまま1つにまとまる`() {
        fun b(id: String, row: String, pos: Double) = book(id).copy(rowId = row, pos = pos)
        val old = listOf(b("c", "r2", 0.0), b("b", UNSORTED, 5.0), b("a", UNSORTED, -1.0), b("d", "r2", 3.0), b("z", "other", 7.0))
        val joined = old.joinUnsorted(listOf(UNSORTED, "r2"))
        assertEquals(listOf("a", "b", "c", "d"), joined.filter { it.rowId == UNSORTED }.sortedBy { it.pos }.map { it.id })
        assertEquals(old.last(), joined.last())
        // 段が1つだけなら、何も変えない
        assertEquals(listOf(old[1]), listOf(old[1]).joinUnsorted(listOf(UNSORTED)))
    }
}
