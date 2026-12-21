package com.glowhoo.glowhooreader.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.text.Collator
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 本棚・段・本の一覧を持ち、files/library.json に保存する。
 * 本のファイルは files/books/<id>/book.epub、表紙は files/books/<id>/cover.img。
 */
object Library {
    private const val TAG = "Library"
    private lateinit var root: File
    private lateinit var dbFile: File
    private val io = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow(LibraryState(emptyList(), emptyList(), UNSORTED))
    val state: StateFlow<LibraryState> = _state

    /** 「未分類」の本棚。段は1つだけで、画面には段を出さずに本を格子に並べる */
    val unsortedShelf = Shelf(UNSORTED, "未分類", UNSORTED_ROWS)

    /** 段の中の並び：pos の小さい順（左から）。同じ値なら題名の順 */
    val shelfOrder: Comparator<Book> = compareBy<Book> { it.pos }.then { a, b -> titleCollator.compare(a.title, b.title) }
    private val titleCollator: Collator = Collator.getInstance(Locale.JAPANESE)

    fun init(context: Context) {
        root = context.filesDir
        dbFile = File(root, "library.json")
        _state.value = load()
    }

    fun newId(): String = UUID.randomUUID().toString()
    fun bookDir(id: String) = File(File(root, "books"), id)
    fun epubFile(id: String) = File(bookDir(id), "book.epub")
    fun coverFile(id: String) = File(bookDir(id), "cover.img")

    fun allShelves(s: LibraryState = _state.value): List<Shelf> = s.shelves + unsortedShelf

    fun book(id: String): Book? = _state.value.books.firstOrNull { it.id == id }

    /** 「本棚 / 段」の表示名 */
    fun placeLabel(rowId: String, s: LibraryState = _state.value): String {
        for (sh in s.shelves) {
            val r = sh.rows.firstOrNull { it.id == rowId } ?: continue
            return "${sh.name} / ${r.name}"
        }
        return "未分類"
    }

    /** 利用者が本棚やしおりなどを変えるたびに増える。同期はこれを見て、変わったら少し待ってから送る */
    private val _edits = MutableStateFlow(0L)
    val edits: StateFlow<Long> = _edits

    /**
     * 本棚・本を変える。同期のために、変わった所の時刻を自動で記録する。
     * - 本棚・段の構成か、ドライブの本の置き場所（段）・段の中の並びが変わったら layoutUpdatedAt。
     *   本を加えたときは変えない（並べ替えていないのに、ほかの端末の並びを上書きしないように）
     * - しおり・マーク・ドライブの本が消えたら、tombstones に消した時刻
     * - 加えた本と、ほかの段へ移した本（並びを指定していないもの）は、移した先の段の左端に置く
     */
    fun update(transform: (LibraryState) -> LibraryState) = update(emptySet(), transform)

    /** placed：並びを決めて置いた本（左端へ動かさない） */
    @Synchronized
    private fun update(placed: Set<String>, transform: (LibraryState) -> LibraryState) {
        val old = _state.value
        val now = System.currentTimeMillis()
        var n = transform(old)
        if (n == old) return
        val oldBooks = old.books.associateBy { it.id }
        n = n.copy(books = placeAtLeft(n.books, oldBooks, placed))
        val layoutChanged = n.shelves != old.shelves || n.books.any { b ->
            val o = oldBooks[b.id]
            b.isDrive && o != null && (o.rowId != b.rowId || o.pos.compareTo(b.pos) != 0)
        }
        // 端末どうしの時計がずれていても、見たものより後に変えたと分かるようにする
        if (layoutChanged) n = n.copy(layoutUpdatedAt = maxOf(now, old.layoutUpdatedAt + 1))
        var tomb = n.tombstones
        n.books.forEach { b ->
            val o = oldBooks[b.id] ?: return@forEach
            if (o.bookmarks.isNotEmpty() || o.marks.isNotEmpty()) {
                val bm = b.bookmarks.map { it.id }.toSet()
                val mk = b.marks.map { it.id }.toSet()
                o.bookmarks.forEach { if (it.id !in bm) tomb = tomb + ("b:${it.id}" to now) }
                o.marks.forEach { if (it.id !in mk) tomb = tomb + ("m:${it.id}" to now) }
            }
        }
        // ドライブの本を本棚から外したら、ほかの端末からも外れるように記録する
        val newIds = n.books.map { it.id }.toSet()
        old.books.forEach { if (it.isDrive && it.id !in newIds) tomb = tomb + ("k:${it.id}" to now) }
        // 60 日より前に消したしおり・マークの記録は捨てる。外した本の記録は、長く使わなかった端末から戻らないように残す
        tomb = tomb.filter { (k, at) -> k.startsWith("k:") || now - at < 60L * 24 * 60 * 60 * 1000 }
        _state.value = n.copy(tombstones = tomb)
        _edits.value = _edits.value + 1
        io.execute { save() }
    }

    /**
     * 加えた本（old にない本）と、並びを指定せずにほかの段へ移した本を、その段の左端に置く。
     * 一度に何冊か入れたときは、加えた本は一覧の順、移した本は前の並びの順に、左から並べる
     */
    private fun placeAtLeft(books: List<Book>, old: Map<String, Book>, placed: Set<String>): List<Book> {
        fun needs(b: Book): Boolean {
            if (b.pos.isNaN()) return true
            if (b.id in placed) return false
            val o = old[b.id] ?: return false
            return o.rowId != b.rowId && o.pos.compareTo(b.pos) == 0
        }
        val moving = books.withIndex().filter { needs(it.value) }
        if (moving.isEmpty()) return books
        val newPos = HashMap<String, Double>()
        moving.groupBy { it.value.rowId }.forEach { (rowId, group) ->
            val ids = group.map { it.value.id }.toSet()
            val stay = books.filter { it.rowId == rowId && it.id !in ids && !it.pos.isNaN() }
            val left = stay.minOfOrNull { it.pos } ?: group.size.toDouble()
            val ordered = group.sortedWith(compareBy({ old[it.value.id]?.pos ?: Double.NEGATIVE_INFINITY }, { it.index }))
            ordered.forEachIndexed { i, iv -> newPos[iv.value.id] = left - (ordered.size - i) }
        }
        return books.map { b -> newPos[b.id]?.let { b.copy(pos = it) } ?: b }
    }

    /**
     * 並びの決まっていない本（古い版のデータ、古い版の端末から同期で届いた本）に並びを付ける。
     * 並びのある本がない段では題名の順に、ある段では左端に題名の順で置く
     */
    private fun withPositions(s: LibraryState): LibraryState {
        if (s.books.none { it.pos.isNaN() }) return s
        val newPos = HashMap<String, Double>()
        s.books.filter { it.pos.isNaN() }.groupBy { it.rowId }.forEach { (rowId, group) ->
            val left = s.books.filter { it.rowId == rowId && !it.pos.isNaN() }.minOfOrNull { it.pos }
            val ordered = group.sortedWith { a, b -> titleCollator.compare(a.title, b.title) }
            ordered.forEachIndexed { i, b -> newPos[b.id] = if (left == null) i.toDouble() else left - (ordered.size - i) }
        }
        return s.copy(books = s.books.map { b -> newPos[b.id]?.let { b.copy(pos = it) } ?: b })
    }

    /** 同期で合わせた結果をそのまま入れる（時刻の記録はしない。同期のやり直しにならないよう edits も増やさない） */
    @Synchronized
    fun applySync(transform: (LibraryState) -> LibraryState) {
        val n = withPositions(transform(_state.value))
        if (n == _state.value) return
        _state.value = n
        io.execute { save() }
    }

    // ---- 本棚 ----

    fun addShelf(name: String) {
        val id = newId()
        update {
            // 奥の壁の木目は、ほかの本棚でまだ使っていないものから選ぶ（全部使っていれば全体から）
            val used = (it.shelves.map { sh -> sh.woodIndex } + unsortedShelf.woodIndex).toSet()
            val wood = (0 until WOOD_COUNT).filter { i -> i !in used }.ifEmpty { (0 until WOOD_COUNT).toList() }.random()
            it.copy(shelves = it.shelves + Shelf(id, name, emptyList(), wood), currentShelfId = id)
        }
    }

    fun renameShelf(id: String, name: String) = update { s ->
        s.copy(shelves = s.shelves.map { if (it.id == id) it.copy(name = name) else it })
    }

    /** 本棚を消す。中の本は「未分類」へ移す */
    fun deleteShelf(id: String) = update { s ->
        val shelf = s.shelves.firstOrNull { it.id == id } ?: return@update s
        val rowIds = shelf.rows.map { it.id }.toSet()
        s.copy(
            shelves = s.shelves.filter { it.id != id },
            books = s.books.map { if (it.rowId in rowIds) it.copy(rowId = UNSORTED) else it },
            currentShelfId = if (s.currentShelfId == id) UNSORTED else s.currentShelfId,
        )
    }

    fun setCurrentShelf(id: String) = update { it.copy(currentShelfId = id) }

    /** 本棚の並びを1つ上（delta = -1）か下（+1）へ動かす。「未分類」はいつもいちばん下なので動かさない */
    fun moveShelf(id: String, delta: Int) = update { s ->
        val i = s.shelves.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in s.shelves.indices) s
        else s.copy(shelves = s.shelves.toMutableList().also { Collections.swap(it, i, j) })
    }

    // ---- 段 ----

    /** すべての本棚の、段の一覧を変える */
    private fun LibraryState.mapRows(f: (List<ShelfRow>) -> List<ShelfRow>): LibraryState =
        copy(shelves = shelves.map { it.copy(rows = f(it.rows)) })

    /** 段を本棚のいちばん下に加え、新しい段の id を返す */
    fun addRow(shelfId: String, name: String): String {
        val id = newId()
        update { s ->
            s.copy(shelves = s.shelves.map { if (it.id == shelfId) it.copy(rows = it.rows + ShelfRow(id, name)) else it })
        }
        return id
    }

    fun renameRow(rowId: String, name: String) = update { s ->
        s.mapRows { rows -> rows.map { if (it.id == rowId) it.copy(name = name) else it } }
    }

    /** 段を消す。中の本は未分類へ移す（左端に入る） */
    fun deleteRow(rowId: String) = update { s ->
        s.mapRows { rows -> rows.filter { it.id != rowId } }
            .copy(books = s.books.map { if (it.rowId == rowId) it.copy(rowId = UNSORTED) else it })
    }

    fun moveRow(rowId: String, delta: Int) = update { s ->
        s.mapRows { rows ->
            val i = rows.indexOfFirst { it.id == rowId }
            val j = i + delta
            if (i < 0 || j !in rows.indices) rows else rows.toMutableList().also { Collections.swap(it, i, j) }
        }
    }

    // ---- 本 ----

    fun addBook(book: Book) = update { it.copy(books = it.books + book) }

    /** 何冊かをまとめて加える。段の左端に、この一覧の順で左から並ぶ */
    fun addBooks(books: List<Book>) {
        if (books.isNotEmpty()) update { it.copy(books = it.books + books) }
    }

    /**
     * 本を段の中の好きな位置に置く（ドラッグで動かしたとき）。beforeId の本の左に置き、null なら段の右端に置く。
     * ほかの段へ動かしたときは、その段へ移す
     */
    fun placeBook(id: String, rowId: String, beforeId: String?) = update(setOf(id)) { s ->
        val row = s.books.filter { it.rowId == rowId && it.id != id }.sortedWith(shelfOrder)
        val i = if (beforeId == null) row.size else row.indexOfFirst { it.id == beforeId }.let { if (it < 0) row.size else it }
        val prev = row.getOrNull(i - 1)?.pos
        val next = row.getOrNull(i)?.pos
        var pos = when {
            prev == null && next == null -> 0.0
            prev == null -> next!! - 1
            next == null -> prev + 1
            else -> (prev + next) / 2
        }
        var books = s.books
        // 間が詰まりすぎたら、その段の並びを 0, 1, 2… に付け直す
        if (prev != null && next != null && (next - prev) < 1e-6) {
            val renum = row.toMutableList().also { it.add(i, s.books.first { b -> b.id == id }) }
            val map = renum.withIndex().associate { (k, b) -> b.id to k.toDouble() }
            pos = map.getValue(id)
            books = books.map { b -> map[b.id]?.let { p -> b.copy(pos = p) } ?: b }
        }
        s.copy(books = books.map { if (it.id == id) it.copy(rowId = rowId, pos = pos) else it })
    }

    fun updateBook(id: String, f: (Book) -> Book) = update { s ->
        s.copy(books = s.books.map { if (it.id == id) f(it) else it })
    }

    /**
     * 本を未読に戻す。読書位置と進み具合を消し、次に開くと最初から読む。しおり・マークは残す。
     * lastReadAt を今にするのは、同期でほかの端末の読書位置より新しいと分かるようにするため
     */
    fun markUnread(ids: Collection<String>) = update { s ->
        val now = System.currentTimeMillis()
        s.copy(books = s.books.map { if (it.id in ids) it.copy(location = null, progress = 0f, lastReadAt = now) else it })
    }

    /** 何冊かをまとめて同じ段へ移す */
    fun moveBooks(ids: Collection<String>, rowId: String) = update { s ->
        s.copy(books = s.books.map { if (it.id in ids) it.copy(rowId = rowId) else it })
    }

    /** 何冊かをまとめて消す（ドライブの本は本棚から外す。ドライブのファイルはそのまま） */
    fun deleteBooks(ids: Collection<String>) {
        val set = ids.toSet()
        update { s -> s.copy(books = s.books.filter { it.id !in set }) }
        io.execute { set.forEach { bookDir(it).deleteRecursively() } }
    }

    fun deleteBook(id: String) {
        update { s -> s.copy(books = s.books.filter { it.id != id }) }
        io.execute { bookDir(id).deleteRecursively() }
    }

    // ---- 保存 ----

    private fun save() {
        val json = _state.value.toJson().toString()
        val tmp = File(root, "library.json.tmp")
        try {
            tmp.writeText(json)
            if (!tmp.renameTo(dbFile)) {
                dbFile.writeText(json)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "save failed", e)
        }
    }

    private fun load(): LibraryState {
        val empty = LibraryState(emptyList(), emptyList(), UNSORTED)
        if (!dbFile.exists()) return empty
        return try {
            // 2.0 より前のデータは段の中の並びを持たないので、今の題名の順のまま並びを付ける
            withPositions(JSONObject(dbFile.readText()).toLibraryState())
        } catch (e: Exception) {
            // 壊れたファイルは上書きせずに残しておく
            Log.e(TAG, "load failed", e)
            dbFile.renameTo(File(root, "library.broken.${System.currentTimeMillis()}.json"))
            empty
        }
    }
}
