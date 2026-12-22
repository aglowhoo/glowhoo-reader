package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.content.ContextWrapper
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Bookmark
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.UNSORTED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.nio.file.Files

/**
 * 端末2〜3台が1つの同期ファイルを読み書きしたときに、本棚がどう合うか。
 * 筋書きは shared-tests/sync/scenarios.json にあり、パソコン版も同じ筋書きを通る（書き方は同じフォルダの README.md）。
 * 本棚を変えるところは本物の Library を使い、端末ごとに中身を入れ替えて動かす
 */
@RunWith(Parameterized::class)
class SyncScenarioTest(private val name: String, private val steps: List<List<Any?>>) {
    /** ドライブの同期ファイル */
    private var file: LibraryState? = null
    private var hidden = emptySet<String>()
    private val devices = LinkedHashMap<String, Device>()
    /** row で覚えた段の id */
    private val vars = HashMap<String, String>()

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

    @Test
    fun run() {
        steps.forEachIndexed { i, step ->
            try {
                if (step[0] == "expect") check(step) else act(step)
            } catch (e: Throwable) {
                throw AssertionError("「$name」の ${i + 1} 番目の手順 $step：${e.message}", e)
            }
        }
    }

    private fun dev(name: Any?) = devices.getOrPut(name as String) { Device() }
    private fun rowId(v: Any?) = if (v == "UNSORTED") UNSORTED else vars.getValue(v as String)
    @Suppress("UNCHECKED_CAST")
    private fun strings(v: Any?) = v as List<String>
    private fun loc(v: Any?) = (v as List<*>).let { Location((it[0] as Long).toInt(), (it[1] as Long).toInt()) }

    private fun act(step: List<Any?>) {
        if (step[0] == "*") {
            when (step[1]) {
                "hidden" -> hidden = strings(step[2]).toSet()
                else -> error("知らない操作です")
            }
            return
        }
        val d = dev(step[0])
        when (step[1]) {
            "shelf" -> d.edit { addShelf(step[2] as String) }
            "row" -> {
                var id = ""
                d.edit { id = addRow(state.value.shelves.first { it.name == step[2] }.id, step[3] as String) }
                vars[step[4] as String] = id
            }
            "add" -> {
                val source = step.getOrNull(3) as String? ?: "drive"
                d.edit { addBooks(strings(step[2]).map { book(it, source) }) }
            }
            "move" -> d.edit { moveBooks(strings(step[2]), rowId(step[3])) }
            "place" -> d.edit { placeBook(step[2] as String, rowId(step[3]), step[4] as String?) }
            "delete" -> d.edit { deleteBooks(strings(step[2])) }
            "deleteRow" -> d.edit { deleteRow(rowId(step[2])) }
            "renameShelf" -> d.edit { renameShelf(state.value.shelves.first { it.name == step[2] }.id, step[3] as String) }
            "update" -> {
                val o = step[3] as Map<*, *>
                d.edit {
                    updateBook(step[2] as String) { b0 ->
                        var b = b0
                        o["location"]?.let { b = b.copy(location = loc(it)) }
                        o["lastReadAt"]?.let { b = b.copy(lastReadAt = it as Long) }
                        o["driveId"]?.let { b = b.copy(driveId = it as String) }
                        o["removeBookmarks"]?.let { ids -> b = b.copy(bookmarks = b.bookmarks.filter { it.id !in strings(ids) }) }
                        o["addBookmarks"]?.let { ids ->
                            b = b.copy(bookmarks = b.bookmarks + strings(ids).map { Bookmark(it, Location(0, 0), "", System.currentTimeMillis()) })
                        }
                        b
                    }
                }
            }
            "sync" -> d.sync()
            else -> error("知らない操作です")
        }
    }

    private fun check(step: List<Any?>) {
        when (step[1]) {
            "same" -> {
                val a = dev(step[2])
                val b = dev(step[3])
                assertEquals(a.state.shelves, b.state.shelves)
                fun places(d: Device) = d.state.books.filter { it.isDrive }.associate { it.id to (it.rowId to it.pos) }
                assertEquals(places(a), places(b))
            }
            "row" -> assertEquals(strings(step[4]), dev(step[2]).row(rowId(step[3])))
            "rowSet" -> assertEquals(strings(step[4]).toSet(), dev(step[2]).row(rowId(step[3])).toSet())
            "sameRow" -> assertEquals(dev(step[2]).row(rowId(step[4])), dev(step[3]).row(rowId(step[4])))
            "shelves" -> assertEquals(strings(step[3]), dev(step[2]).shelves)
            "books" -> assertEquals(strings(step[3]).toSet(), dev(step[2]).state.books.map { it.id }.toSet())
            "absent" -> assertTrue(dev(step[2]).state.books.none { it.id == step[3] })
            "bookRow" -> assertEquals(rowId(step[4]), dev(step[2]).book(step[3] as String).rowId)
            "location" -> assertEquals(loc(step[4]), dev(step[2]).book(step[3] as String).location)
            "bookmarks" -> assertEquals(strings(step[4]).toSet(), dev(step[2]).book(step[3] as String).bookmarks.map { it.id }.toSet())
            "driveId" -> assertEquals(step[4], dev(step[2]).book(step[3] as String).driveId)
            "noneDownloaded" -> assertTrue(dev(step[2]).state.books.none { it.downloaded })
            "sameLayoutTime" -> assertEquals(dev(step[2]).state.layoutUpdatedAt, dev(step[3]).state.layoutUpdatedAt)
            "stable" -> {
                val d = dev(step[2])
                val before = d.state
                d.sync()
                assertEquals(before, d.state)
            }
            else -> error("知らない確かめ方です")
        }
    }

    companion object {
        /** テストはモジュール（app）のフォルダで動くので、リポジトリの直下はその1つ上 */
        private val FILE = listOf("../shared-tests/sync/scenarios.json", "shared-tests/sync/scenarios.json").map(::File).first { it.exists() }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        @Suppress("UNCHECKED_CAST")
        fun scenarios(): List<Array<Any>> {
            val root = MiniJson.parse(FILE.readText()) as Map<String, Any?>
            val preludes = root["preludes"] as Map<String, List<List<Any?>>>
            return (root["scenarios"] as List<Map<String, Any?>>).map { s ->
                val before = (s["prelude"] as String?)?.let { preludes.getValue(it) } ?: emptyList()
                arrayOf(s["name"] as String, before + (s["steps"] as List<List<Any?>>))
            }
        }
    }
}
