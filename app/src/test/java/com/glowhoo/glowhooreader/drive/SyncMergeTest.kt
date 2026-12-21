package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.content.ContextWrapper
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Bookmark
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.UNSORTED
import com.glowhoo.glowhooreader.data.joinUnsorted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 端末2〜3台が1つの同期ファイルを読み書きしたときに、本棚がどう合うか。
 * 本棚を変えるところは本物の Library を使い、端末ごとに中身を入れ替えて動かす
 */
class SyncMergeTest {
    /** ドライブの同期ファイル */
    private var file: LibraryState? = null
    private var hidden = emptySet<String>()

    private inner class Device {
        var state = LibraryState(emptyList(), emptyList(), UNSORTED)
        private var synced = false

        fun edit(f: Library.() -> Unit) {
            Thread.sleep(2) // 変えた時刻が同じにならないように
            Library.applySync { state }
            Library.f()
            state = Library.state.value
        }

        fun sync() {
            Library.applySync { state }
            file?.let { r ->
                val remote = Remote(r.layoutUpdatedAt, r.shelves, r.books.filter { it.isDrive }, r.tombstones)
                Library.applySync { SyncMerge.merge(it, remote, !synced, hidden, System.currentTimeMillis()) }
            }
            state = Library.state.value
            file = state
            synced = true
        }

        fun shelf(name: String) {
            edit { addShelf(name) }
        }

        /** 本棚に段を加えて、その id を返す */
        fun row(shelf: String, name: String): String {
            var id = ""
            edit { id = addRow(state.value.shelves.first { it.name == shelf }.id, name) }
            return id
        }

        fun add(vararg ids: String, source: String = "drive") = edit { addBooks(ids.map { book(it, source) }) }

        /** 段に並んでいる本（左から） */
        fun row(id: String) = state.books.filter { it.rowId == id }.sortedWith(Library.shelfOrder).map { it.id }
        fun book(id: String) = state.books.first { it.id == id }
        val shelves get() = state.shelves.map { it.name }
    }

    private fun book(id: String, source: String) = Book(
        id = id, title = id, author = "", publisher = "", language = "", fileName = "$id.epub", fileSize = 1, rowId = UNSORTED,
        source = source, addedAt = System.currentTimeMillis(), lastReadAt = 0, progress = 0f, location = null, direction = "auto",
        detectedVertical = true, hasCover = false, coverVersion = 0, bookmarks = emptyList(), driveId = if (source == "drive") "f-$id" else "",
    )

    @Before
    fun setUp() {
        val dir = Files.createTempDirectory("glowhoo").toFile()
        Library.init(object : ContextWrapper(null as Context?) {
            override fun getFilesDir(): File = dir
        })
    }

    /** 同じ本棚（棚A の段1 に a b c）を持つ2台 */
    private fun pair(): Triple<Device, Device, String> {
        val p = Device()
        val t = Device()
        p.shelf("棚A")
        val r = p.row("棚A", "段1")
        p.add("a", "b", "c")
        p.edit { moveBooks(listOf("a", "b", "c"), r) }
        p.sync()
        t.sync()
        return Triple(p, t, r)
    }

    private fun same(a: Device, b: Device) {
        assertEquals(a.state.shelves, b.state.shelves)
        fun places(d: Device) = d.state.books.filter { it.isDrive }.associate { it.id to (it.rowId to it.pos) }
        assertEquals(places(a), places(b))
    }

    @Test
    fun `新しい端末に、本棚がそのまま届く`() {
        val (p, t, r) = pair()
        same(p, t)
        assertEquals(listOf("a", "b", "c"), t.row(r))
        assertTrue(t.state.books.none { it.downloaded })
    }

    @Test
    fun `構成も置き場所も並びも、最後に変えた端末に合う`() {
        val (p, t, r) = pair()
        p.edit { placeBook("a", r, null) } // b c a
        p.shelf("棚P")
        t.edit { placeBook("c", r, "a") } // c a b（後から）
        p.sync()
        t.sync()
        p.sync()
        same(p, t)
        assertEquals(listOf("c", "a", "b"), p.row(r))
        assertEquals(listOf("棚A"), p.shelves)
    }

    @Test
    fun `先に変えた端末が後から同期しても、最後に変えたほうに合う`() {
        val (p, t, r) = pair()
        p.edit { placeBook("a", r, null) }
        t.edit { placeBook("c", r, "a") }
        t.sync()
        p.sync()
        t.sync()
        same(p, t)
        assertEquals(listOf("c", "a", "b"), p.row(r))
    }

    @Test
    fun `片方にしかない本は未分類に入る`() {
        val (p, t, r) = pair()
        p.add("x")
        p.edit { moveBooks(listOf("x"), r) }
        t.edit { placeBook("c", r, "a") } // 後から
        p.sync()
        t.sync()
        p.sync()
        same(p, t)
        assertEquals(listOf("x"), p.row(UNSORTED))
        assertEquals(listOf("c", "a", "b"), p.row(r))
    }

    @Test
    fun `本を加えただけでは、ほかの端末の並べ替えを消さない`() {
        val (p, t, r) = pair()
        p.edit { placeBook("a", r, null) }
        t.add("y", "z") // 並べ替えより後
        p.sync()
        t.sync()
        p.sync()
        same(p, t)
        assertEquals(listOf("b", "c", "a"), t.row(r))
        assertEquals(listOf("y", "z"), p.row(UNSORTED))
    }

    @Test
    fun `外した本は、ほかの端末で後から動かしても戻らない`() {
        val (p, t, r) = pair()
        p.edit { deleteBooks(listOf("a")) }
        t.edit { placeBook("a", r, null) }
        t.sync()
        p.sync()
        t.sync()
        same(p, t)
        assertEquals(listOf("b", "c"), t.row(r))
    }

    @Test
    fun `外してから加え直した本は、消えない`() {
        val (p, t, _) = pair()
        p.edit { deleteBooks(listOf("a")) }
        p.sync()
        p.add("a")
        p.edit { updateBook("a") { it.copy(location = Location(7, 0), lastReadAt = 100) } }
        p.sync()
        p.sync()
        t.sync()
        same(p, t)
        assertEquals(listOf("a"), p.row(UNSORTED))
        assertEquals(Location(7, 0), p.book("a").location)
        assertEquals(Location(7, 0), t.book("a").location)
    }

    @Test
    fun `ほかの端末が外したことを知る前に加え直しても、消えない`() {
        val (p, t, _) = pair()
        p.edit { deleteBooks(listOf("a")) }
        p.add("a")
        p.sync()
        t.sync()
        p.sync()
        same(p, t)
        assertEquals(listOf("a"), t.row(UNSORTED))
    }

    @Test
    fun `同じ本を2台で別々に加えても、1冊になり同じ所に並ぶ`() {
        val (p, t, _) = pair()
        p.add("x")
        p.add("y")
        t.add("y")
        t.add("x")
        p.sync()
        t.sync()
        p.sync()
        same(p, t)
        assertEquals(setOf("x", "y"), p.row(UNSORTED).toSet())
        assertEquals(p.row(UNSORTED), t.row(UNSORTED))
    }

    @Test
    fun `初めてつなぐ端末で先に本棚を作っていても、ドライブの本棚は消えない`() {
        val (p, _, r) = pair()
        val n = Device()
        n.shelf("新しい棚")
        val own = n.row("新しい棚", "段")
        n.add("local1", source = "local")
        n.edit { moveBooks(listOf("local1"), own) }
        n.sync()
        p.sync()
        same(p, n)
        assertEquals(listOf("棚A", "新しい棚"), p.shelves)
        assertEquals(listOf("a", "b", "c"), n.row(r))
        assertEquals(listOf("local1"), n.row(own))
        assertTrue(p.state.books.none { it.id == "local1" })
    }

    @Test
    fun `端末から取り込んだ本は、動かしてもほかの端末に影響せず、段がなくなれば未分類へ`() {
        val (p, t, r) = pair()
        t.add("local1", source = "local")
        t.edit { moveBooks(listOf("local1"), r) }
        val at = t.state.layoutUpdatedAt
        assertEquals(p.state.layoutUpdatedAt, at)
        p.edit { deleteRow(r) }
        p.sync()
        t.sync()
        same(p, t)
        assertEquals(UNSORTED, t.book("local1").rowId)
    }

    @Test
    fun `読書位置は新しいほう、しおりは両方、消したしおりは戻らない`() {
        val (p, t, _) = pair()
        fun mark(id: String) = Bookmark(id, Location(0, 0), "", System.currentTimeMillis())
        p.edit { updateBook("a") { it.copy(bookmarks = listOf(mark("m1"), mark("m2"))) } }
        p.sync()
        t.sync()
        p.edit { updateBook("a") { b -> b.copy(location = Location(1, 1), lastReadAt = 100, bookmarks = b.bookmarks.filter { it.id != "m1" }) } }
        t.edit { updateBook("a") { b -> b.copy(location = Location(2, 2), lastReadAt = 200, bookmarks = b.bookmarks + mark("m3")) } }
        t.sync()
        p.sync()
        t.sync()
        for (d in listOf(p, t)) {
            assertEquals(Location(2, 2), d.book("a").location)
            assertEquals(setOf("m2", "m3"), d.book("a").bookmarks.map { it.id }.toSet())
        }
    }

    @Test
    fun `隠しフォルダへ移し替えたつながりは、古いつながりに戻らない`() {
        val (p, t, _) = pair()
        p.edit { updateBook("a") { it.copy(driveId = "hidden-a") } }
        hidden = setOf("hidden-a")
        t.sync()
        p.sync()
        t.sync()
        assertEquals("hidden-a", p.book("a").driveId)
        assertEquals("hidden-a", t.book("a").driveId)
    }

    @Test
    fun `未分類に段があった古いデータは、段の順と本の順のまま1つにまとまる`() {
        fun b(id: String, row: String, pos: Double) = book(id, "drive").copy(rowId = row, pos = pos)
        val old = listOf(b("c", "r2", 0.0), b("b", UNSORTED, 5.0), b("a", UNSORTED, -1.0), b("d", "r2", 3.0), b("z", "other", 7.0))
        val joined = old.joinUnsorted(listOf(UNSORTED, "r2"))
        assertEquals(listOf("a", "b", "c", "d"), joined.filter { it.rowId == UNSORTED }.sortedBy { it.pos }.map { it.id })
        assertEquals(old.last(), joined.last())
        // 段が1つだけなら、何も変えない
        assertEquals(listOf(old[1]), listOf(old[1]).joinUnsorted(listOf(UNSORTED)))
    }

    @Test
    fun `3台がばらばらに変えても、何度か同期すればそろう`() {
        val (p, t, r) = pair()
        val u = Device()
        u.sync()
        p.add("x")
        t.add("y")
        u.edit { renameShelf(state.value.shelves[0].id, "棚Z") }
        p.edit { moveBooks(listOf("b"), UNSORTED) }
        t.edit { deleteBooks(listOf("c")) }
        repeat(3) { listOf(t, u, p).forEach { it.sync() } }
        same(p, t)
        same(p, u)
        assertEquals(setOf("a", "b", "x", "y"), p.state.books.map { it.id }.toSet())
        assertEquals(listOf("a"), p.row(r))
        val before = p.state
        p.sync()
        assertEquals(before, p.state)
    }
}
