package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.util.Log
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Bookmark
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.Mark
import com.glowhoo.glowhooreader.data.Shelf
import com.glowhoo.glowhooreader.data.ShelfRow
import com.glowhoo.glowhooreader.data.UNSORTED
import com.glowhoo.glowhooreader.data.joinUnsorted
import com.glowhoo.glowhooreader.data.oldUnsortedRowIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 端末どうしの同期。ドライブの中のアプリ専用の隠しフォルダ（appDataFolder）に、
 * glowhoo-sync.json を1つ置いて、それと手元の本棚を合わせる。
 *
 * 同期するもの：本棚・段の構成、ドライブの本（どの本を本棚に置いたか）と、その置き場所・読書位置・しおり・マークとメモ。
 * 端末から取り込んだ本は同期しない（その端末にしかファイルがないため）。
 * ほかの端末で加えたドライブの本は、灰色の本（まだダウンロードしていない本）として同じ段に並ぶ。
 *
 * 合わせ方：
 * - 本棚・段の構成と、本の置き場所・段の中の並びは、最後に変えた端末（layoutUpdatedAt）にすべて合わせる
 * - 合わせた先にない、片方の端末にだけあるドライブの本は「未分類」に置く
 * - 初めてつないだ端末では、ドライブの本棚を残し、その端末で作ってあった本棚を後ろに足す
 * - 読書位置は、本ごとに lastReadAt が新しいほう
 * - しおりは両方を合わせる。マークは同じものなら updatedAt が新しいほう
 * - 消したしおり・マーク、本棚から外したドライブの本は tombstones（消した時刻）で、ほかの端末からも消す
 * 合わせるところは SyncMerge
 */
object SyncManager {
    private const val TAG = "SyncManager"
    private const val FILE_NAME = "glowhoo-sync.json"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var app: Context

    /** 最後に送ったときの Library.edits */
    private var sentEdits = 0L

    data class Status(val running: Boolean = false, val message: String = "")

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    @OptIn(FlowPreview::class)
    fun init(context: Context) {
        app = context.applicationContext
        // 本棚やしおりを変えたら、少し待ってから送る（ページをめくるたびに送らないように）
        scope.launch {
            Library.edits.drop(1).debounce(20_000).collect { syncInBackground() }
        }
    }

    /** つながっていれば、裏で同期する（アプリを開いたとき・読書画面を閉じたときなど） */
    fun syncInBackground() {
        if (!DriveStore.state.value.linked) return
        scope.launch { runCatching { syncNow() } }
    }

    /** まだ送っていない変更があれば同期する（本棚を離れるとき） */
    fun syncIfEdited() {
        if (Library.edits.value != sentEdits) syncInBackground()
    }

    /** 同期ファイルを読む。ファイルがないか壊れていれば null。通信が切れたときは、上書きしないように例外のまま投げる */
    private fun read(token: String, fileId: String): JSONObject? = try {
        JSONObject(DriveApi.readText(token, fileId))
    } catch (e: DriveException) {
        if (e.code == 404) null else throw e
    } catch (e: JSONException) {
        Log.w(TAG, "sync file is broken", e)
        null
    }

    /** 今すぐ同期する。結果の文を返す */
    suspend fun syncNow(): String = lock.withLock {
        if (!DriveStore.state.value.linked) return "Google ドライブとつながっていません"
        _status.value = Status(running = true, message = "同期しています…")
        val msg = try {
            val token = DriveAuth.token(app)
            var fileId = DriveStore.state.value.syncFileId
            val firstTime = fileId.isEmpty()
            var remote = if (fileId.isEmpty()) null else read(token, fileId)
            if (remote == null) {
                fileId = DriveApi.findAppFile(token, FILE_NAME)?.id.orEmpty()
                if (fileId.isNotEmpty()) remote = read(token, fileId)
            }
            val remoteState = remote?.let { fromJson(it) }
            val before = Library.state.value.books.filter { it.isDrive }
            if (remoteState != null) {
                // 同じ本なのにつながり先のファイルが違うときだけ、隠しフォルダの中を見て決める
                val ids = remoteState.books.associate { it.id to it.driveId }
                if (before.any { ids[it.id] != null && ids[it.id] != it.driveId }) DriveBox.refresh()
                val hidden = DriveBox.tree.value?.files.orEmpty().map { it.id }.toSet()
                Library.applySync { SyncMerge.merge(it, remoteState, firstTime, hidden, System.currentTimeMillis()) }
            }
            // ほかの端末で本棚から外された本は、この端末のファイルも消す
            val after = Library.state.value.books.map { it.id }.toSet()
            before.filter { it.id !in after }.forEach { Library.bookDir(it.id).deleteRecursively() }
            // ほかの端末から届いた灰色の本の入れ物
            Library.state.value.books.filter { !it.downloaded }.forEach { Library.bookDir(it.id).mkdirs() }
            // ほかの端末から届いた灰色の本の表紙を取り出す
            DriveLibrary.fetchMissingCoversInBackground()
            val edits = Library.edits.value
            val out = toJson(Library.state.value).toString()
            if (fileId.isEmpty()) fileId = DriveApi.createAppFile(token, FILE_NAME, out)
            else DriveApi.updateFile(token, fileId, out)
            sentEdits = edits
            DriveStore.update { it.copy(syncFileId = fileId, lastSyncAt = System.currentTimeMillis()) }
            "同期しました"
        } catch (e: NeedsSignInException) {
            e.message ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "sync failed", e)
            e.message ?: "同期できませんでした"
        }
        _status.value = Status(message = msg)
        msg
    }

    // ---------------------------------------------------------------- JSON

    private fun Location.json() = JSONObject().put("spine", spine).put("offset", offset)
    private fun JSONObject.location() = Location(optInt("spine", 0), optInt("offset", -1))

    private fun toJson(s: LibraryState): JSONObject = JSONObject().apply {
        put("version", 3)
        put("layoutUpdatedAt", s.layoutUpdatedAt)
        put("shelves", JSONArray().apply {
            s.shelves.forEach { sh ->
                put(JSONObject().apply {
                    put("id", sh.id)
                    put("name", sh.name)
                    put("wood", sh.wood)
                    put("rows", JSONArray().apply { sh.rows.forEach { r -> put(JSONObject().put("id", r.id).put("name", r.name)) } })
                })
            }
        })
        put("books", JSONArray().apply {
            s.books.filter { it.isDrive }.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("driveId", b.driveId)
                    put("fileName", b.fileName)
                    put("fileSize", b.fileSize)
                    put("title", b.title)
                    put("author", b.author)
                    put("rowId", b.rowId)
                    if (!b.pos.isNaN()) put("pos", b.pos)
                    put("addedAt", b.addedAt)
                    put("lastReadAt", b.lastReadAt)
                    put("progress", b.progress.toDouble())
                    b.location?.let { put("location", it.json()) }
                    put("direction", b.direction)
                    put("detectedVertical", b.detectedVertical)
                    put("bookmarks", JSONArray().apply {
                        b.bookmarks.forEach { m ->
                            put(JSONObject().put("id", m.id).put("location", m.location.json()).put("snippet", m.snippet).put("createdAt", m.createdAt))
                        }
                    })
                    put("marks", JSONArray().apply {
                        b.marks.forEach { m ->
                            put(JSONObject().apply {
                                put("id", m.id)
                                put("start", m.start.json())
                                put("end", m.end.json())
                                put("style", m.style)
                                put("color", m.color)
                                put("text", m.text)
                                put("note", m.note)
                                put("createdAt", m.createdAt)
                                put("updatedAt", m.updatedAt)
                            })
                        }
                    })
                })
            }
        })
        put("tombstones", JSONObject().apply { s.tombstones.forEach { (k, v) -> put(k, v) } })
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun fromJson(o: JSONObject): Remote {
        val shelves = o.optJSONArray("shelves").objects().map { sh ->
            Shelf(
                id = sh.getString("id"),
                name = sh.optString("name"),
                rows = sh.optJSONArray("rows").objects().map { ShelfRow(it.getString("id"), it.optString("name")) },
                wood = sh.optInt("wood", -1),
            )
        }
        val books = o.optJSONArray("books").objects().map { b ->
            Book(
                id = b.getString("id"),
                title = b.optString("title"),
                author = b.optString("author"),
                publisher = "",
                language = "",
                fileName = b.optString("fileName"),
                fileSize = b.optLong("fileSize"),
                rowId = b.optString("rowId", UNSORTED),
                source = "drive",
                addedAt = b.optLong("addedAt"),
                lastReadAt = b.optLong("lastReadAt"),
                progress = b.optDouble("progress", 0.0).toFloat(),
                location = b.optJSONObject("location")?.location(),
                direction = b.optString("direction", "auto"),
                detectedVertical = b.optBoolean("detectedVertical", true),
                hasCover = false,
                coverVersion = 0,
                bookmarks = b.optJSONArray("bookmarks").objects().map { m ->
                    Bookmark(m.getString("id"), m.optJSONObject("location")?.location() ?: Location(0, -1), m.optString("snippet"), m.optLong("createdAt"))
                },
                marks = b.optJSONArray("marks").objects().mapNotNull { m ->
                    val start = m.optJSONObject("start")?.location() ?: return@mapNotNull null
                    val end = m.optJSONObject("end")?.location() ?: return@mapNotNull null
                    Mark(
                        m.getString("id"), start, end, m.optString("style", "marker"), m.optString("color", "yellow"),
                        m.optString("text"), m.optString("note"), m.optLong("createdAt"), m.optLong("updatedAt"),
                    )
                },
                driveId = b.optString("driveId"),
                downloaded = false,
                pos = b.optDouble("pos", Double.NaN),
            )
        }
        val tomb = o.optJSONObject("tombstones")?.let { t -> t.keys().asSequence().associateWith { t.optLong(it) } } ?: emptyMap()
        // 3.6 までの端末は、未分類に加えた段も送ってくる
        return Remote(o.optLong("layoutUpdatedAt"), shelves, books.joinUnsorted(o.oldUnsortedRowIds()), tomb)
    }
}
