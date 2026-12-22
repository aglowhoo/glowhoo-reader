package com.glowhoo.glowhooreader.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 「未分類」の本棚と、その中のただ1つの段に使う固定のID。
 * ドライブから加えた本と、置き場所の段が消えた本の受け皿（3.7 から、段は加えられない）
 */
const val UNSORTED = "unsorted"

/** 未分類の段。いつもこの1つだけ */
val UNSORTED_ROWS = listOf(ShelfRow(UNSORTED, "未分類"))

data class ShelfRow(val id: String, val name: String)

/** 本棚の奥の壁の木目の種類の数（shelf/Wood.kt の WALLS と同じ数） */
const val WOOD_COUNT = 10

/**
 * 本棚。wood は奥の壁の木目の番号（0〜WOOD_COUNT-1）。本棚を作ったときに決め、あとは変えない。
 * 番号を持っていない古い本棚は、id から決まった番号を使う（開くたびに変わらないように）
 */
data class Shelf(val id: String, val name: String, val rows: List<ShelfRow>, val wood: Int = -1) {
    val woodIndex: Int get() = if (wood in 0 until WOOD_COUNT) wood else Math.floorMod(id.hashCode(), WOOD_COUNT)
}

/**
 * 本の中の位置。spine は章（spineの順番）、offset はその章の本文の何文字目か。
 * offset が -1 のときは章の先頭（表紙や挿絵だけのページなど）。
 * -2 以下のときは章の中の絵で、-(2 + 章の中で何番目の絵か)（章の途中の、絵だけで文字のないページ。3.17）。
 * 3.16 までの版では、-2 以下も章の先頭として扱われる。
 */
data class Location(val spine: Int, val offset: Int)

data class Bookmark(
    val id: String,
    val location: Location,
    val snippet: String,
    val createdAt: Long,
)

/**
 * マーカー・下線とメモ。start〜end は選んだ文字の範囲（end は最後の文字の次）。
 * 文字サイズを変えても同じ場所に付くように、ページではなく「章＋何文字目」で持つ。
 * updatedAt は第3段階の同期で、2台の変更を合わせるときに使う。
 */
data class Mark(
    val id: String,
    val start: Location,
    val end: Location,
    /** "marker"（塗り）/ "underline"（下線） */
    val style: String,
    /** "yellow" / "pink" / "blue" / "green" */
    val color: String,
    val text: String,
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * 本ごとに覚える読書の見た目。null の項目は共通の設定を使う。
 * 設定画面の「本ごとに覚える設定」でチェックした項目だけが使われる
 */
data class BookLook(
    val fontScale: Int? = null,
    val lineSpacing: Int? = null,
    val marginV: Int? = null,
    val marginH: Int? = null,
    val fontId: String? = null,
    val theme: String? = null,
) {
    val isEmpty: Boolean get() = this == BookLook()
}

data class Book(
    val id: String,
    val title: String,
    val author: String,
    val publisher: String,
    val language: String,
    val fileName: String,
    val fileSize: Long,
    /** 置いている段のID。どの段にもなければ UNSORTED */
    val rowId: String,
    /** "local"（端末内から取り込み）。第3段階で "drive" を追加する */
    val source: String,
    val addedAt: Long,
    val lastReadAt: Long,
    val progress: Float,
    val location: Location?,
    /** "auto" / "horizontal" / "vertical" */
    val direction: String,
    val detectedVertical: Boolean,
    val hasCover: Boolean,
    val coverVersion: Int,
    val bookmarks: List<Bookmark>,
    val marks: List<Mark> = emptyList(),
    /** この本だけの読書の見た目 */
    val look: BookLook = BookLook(),
    /** ドライブの本のファイル id（source = "drive" のとき） */
    val driveId: String = "",
    /** 本のファイルが端末にあるか。端末から取り込んだ本はいつも true。ドライブの本はダウンロードしたら true */
    val downloaded: Boolean = true,
    /**
     * 段の中の並び（小さいほど左）。2.0 から。値どうしの間に入れられるよう小数で持つ。
     * NaN はまだ並びが決まっていない本（加えたばかりの本、古い版のデータ）で、Library が左端か題名の順に置く
     */
    val pos: Double = Double.NaN,
) {
    val isDrive: Boolean get() = source == "drive"
    val isUnread: Boolean get() = location == null
    /**
     * 読了：最後のページまで進んでいる（機能の候補 20）。読書位置から決めるので、前のページに戻ったり
     * 「未読にする」で読書位置を消したりすると外れる。読書位置と一緒に同期でほかの端末にも届く
     */
    val isFinished: Boolean get() = !isUnread && progress >= 1f
    val isVertical: Boolean
        get() = when (direction) {
            "vertical" -> true
            "horizontal" -> false
            else -> detectedVertical
        }
}

data class LibraryState(
    val shelves: List<Shelf>,
    val books: List<Book>,
    val currentShelfId: String,
    /** 本棚・段の構成（名前・並び・木目を含む）か、ドライブの本の置き場所・並びを最後に変えた時刻。同期で、どちらの端末に合わせるかを決める */
    val layoutUpdatedAt: Long = 0,
    /**
     * 消したしおり・マーク、本棚から外したドライブの本の記録（"b:<id>" / "m:<id>" / "k:<id>" → 消した時刻）。
     * 同期で、ほかの端末から消したものが戻ってこないようにする。しおり・マークの記録は 60 日で捨てる
     */
    val tombstones: Map<String, Long> = emptyMap(),
)

// ---- JSON ----

internal fun Location.toJson(): JSONObject = JSONObject().put("spine", spine).put("offset", offset)

internal fun JSONObject.toLocation(): Location = Location(optInt("spine", 0), optInt("offset", -1))

internal fun LibraryState.toJson(): JSONObject = JSONObject().apply {
    put("version", 1)
    put("currentShelfId", currentShelfId)
    put("layoutUpdatedAt", layoutUpdatedAt)
    put("tombstones", JSONObject().apply { tombstones.forEach { (k, v) -> put(k, v) } })
    put("shelves", JSONArray().apply {
        shelves.forEach { sh ->
            put(JSONObject().apply {
                put("id", sh.id)
                put("name", sh.name)
                if (sh.wood >= 0) put("wood", sh.wood)
                put("rows", JSONArray().apply {
                    sh.rows.forEach { r -> put(JSONObject().put("id", r.id).put("name", r.name)) }
                })
            })
        }
    })
    put("books", JSONArray().apply { books.forEach { put(it.toJson()) } })
}

/** 3.7 より前のデータの、未分類の段の id（上から順）。未分類に段を加えられたころのもの */
internal fun JSONObject.oldUnsortedRowIds(): List<String> = optJSONArray("unsortedRows").objects().map { it.getString("id") }

/** 未分類に段がいくつかあったデータの本を、1つの並びにまとめる。段の順、その中では前の並びの順に、左から並べる */
internal fun List<Book>.joinUnsorted(oldRowIds: List<String>): List<Book> {
    if (none { it.rowId != UNSORTED && it.rowId in oldRowIds }) return this
    val order = filter { it.rowId == UNSORTED || it.rowId in oldRowIds }
        .sortedWith(compareBy({ oldRowIds.indexOf(it.rowId) }, { it.pos }))
        .withIndex().associate { (i, b) -> b.id to i.toDouble() }
    return map { b -> order[b.id]?.let { b.copy(rowId = UNSORTED, pos = it) } ?: b }
}

private fun Book.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("author", author)
    put("publisher", publisher)
    put("language", language)
    put("fileName", fileName)
    put("fileSize", fileSize)
    put("rowId", rowId)
    put("source", source)
    put("addedAt", addedAt)
    put("lastReadAt", lastReadAt)
    put("progress", progress.toDouble())
    put("location", location?.toJson() ?: JSONObject.NULL)
    put("direction", direction)
    put("detectedVertical", detectedVertical)
    put("hasCover", hasCover)
    put("coverVersion", coverVersion)
    if (driveId.isNotEmpty()) put("driveId", driveId)
    put("downloaded", downloaded)
    if (!pos.isNaN()) put("pos", pos)
    if (!look.isEmpty) {
        put("look", JSONObject().apply {
            look.fontScale?.let { put("fontScale", it) }
            look.lineSpacing?.let { put("lineSpacing", it) }
            look.marginV?.let { put("marginV", it) }
            look.marginH?.let { put("marginH", it) }
            look.fontId?.let { put("fontId", it) }
            look.theme?.let { put("theme", it) }
        })
    }
    put("bookmarks", JSONArray().apply {
        bookmarks.forEach { b ->
            put(JSONObject().apply {
                put("id", b.id)
                put("location", b.location.toJson())
                put("snippet", b.snippet)
                put("createdAt", b.createdAt)
            })
        }
    })
    put("marks", JSONArray().apply {
        marks.forEach { m ->
            put(JSONObject().apply {
                put("id", m.id)
                put("start", m.start.toJson())
                put("end", m.end.toJson())
                put("style", m.style)
                put("color", m.color)
                put("text", m.text)
                put("note", m.note)
                put("createdAt", m.createdAt)
                put("updatedAt", m.updatedAt)
            })
        }
    })
}

internal fun JSONObject.toLibraryState(): LibraryState {
    val shelves = optJSONArray("shelves").objects().map { sh ->
        Shelf(
            id = sh.getString("id"),
            name = sh.optString("name"),
            rows = sh.optJSONArray("rows").objects().map { ShelfRow(it.getString("id"), it.optString("name")) },
            wood = sh.optInt("wood", -1),
        )
    }
    val books = optJSONArray("books").objects().map { it.toBook() }.joinUnsorted(oldUnsortedRowIds())
    val current = optString("currentShelfId", UNSORTED)
    return LibraryState(
        shelves = shelves,
        books = books,
        currentShelfId = if (shelves.any { it.id == current }) current else UNSORTED,
        layoutUpdatedAt = optLong("layoutUpdatedAt", 0),
        tombstones = optJSONObject("tombstones")?.let { t -> t.keys().asSequence().associateWith { t.optLong(it) } } ?: emptyMap(),
    )
}

private fun JSONObject.toBook(): Book = Book(
    id = getString("id"),
    title = optString("title"),
    author = optString("author"),
    publisher = optString("publisher"),
    language = optString("language"),
    fileName = optString("fileName"),
    fileSize = optLong("fileSize"),
    rowId = optString("rowId", UNSORTED),
    source = optString("source", "local"),
    addedAt = optLong("addedAt"),
    lastReadAt = optLong("lastReadAt"),
    progress = optDouble("progress", 0.0).toFloat(),
    location = optJSONObject("location")?.toLocation(),
    direction = optString("direction", "auto"),
    detectedVertical = optBoolean("detectedVertical", true),
    hasCover = optBoolean("hasCover", false),
    coverVersion = optInt("coverVersion", 0),
    driveId = optString("driveId", ""),
    downloaded = optBoolean("downloaded", true),
    pos = optDouble("pos", Double.NaN),
    bookmarks = optJSONArray("bookmarks").objects().map { b ->
        Bookmark(
            id = b.getString("id"),
            location = b.optJSONObject("location")?.toLocation() ?: Location(0, -1),
            snippet = b.optString("snippet"),
            createdAt = b.optLong("createdAt"),
        )
    },
    marks = optJSONArray("marks").objects().mapNotNull { m ->
        val start = m.optJSONObject("start")?.toLocation() ?: return@mapNotNull null
        val end = m.optJSONObject("end")?.toLocation() ?: return@mapNotNull null
        Mark(
            id = m.getString("id"),
            start = start,
            end = end,
            style = m.optString("style", "marker"),
            color = m.optString("color", "yellow"),
            text = m.optString("text"),
            note = m.optString("note"),
            createdAt = m.optLong("createdAt"),
            updatedAt = m.optLong("updatedAt", m.optLong("createdAt")),
        )
    },
    look = optJSONObject("look")?.let { l ->
        fun int(k: String) = if (l.has(k)) l.optInt(k) else null
        fun str(k: String) = if (l.has(k)) l.optString(k) else null
        BookLook(int("fontScale"), int("lineSpacing"), int("marginV"), int("marginH"), str("fontId"), str("theme"))
    } ?: BookLook(),
)

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
