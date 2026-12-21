package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.net.Uri
import android.util.Log
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.epub.BookImporter
import com.glowhoo.glowhooreader.epub.EpubParser
import com.glowhoo.glowhooreader.ui.Notice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

/** 隠しフォルダの中身。root はいちばん上の id。files は階層をまたいだ全部の本とフォルダ */
data class BoxTree(val root: String, val files: List<DriveFile>) {
    private val byId = files.associateBy { it.id }
    private val byParent = files.groupBy { it.parent }

    fun file(id: String): DriveFile? = byId[id]
    fun children(folderId: String): List<DriveFile> = byParent[folderId].orEmpty()

    /** いちばん上から folderId までのフォルダ（いちばん上は含まない） */
    fun path(folderId: String): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        var f = byId[folderId]
        while (f != null && f !in out) {
            out.add(0, f)
            f = byId[f.parent]
        }
        return out
    }

    /** f と、フォルダならその中のもの全部 */
    fun under(f: DriveFile): List<DriveFile> = listOf(f) + children(f.id).flatMap { under(it) }
}

/** 送っている（待っている）本。file は端末の中に取っておいた写し */
data class Upload(
    val id: String,
    val name: String,
    val parent: String,
    val size: Long,
    val md5: String,
    /** 途中から続けるための送り先。まだ始めていなければ空 */
    val session: String = "",
    val sent: Long = 0,
    /** うまくいかなかったわけ。空なら送っているか、順番を待っている */
    val error: String = "",
)

/**
 * ドライブの本の置き場所（アプリ専用の隠しフォルダ）。フォルダの階層を持ち、本のアップロード・移動・削除をする。
 * 本棚の構成とは関係しない。本棚に加えるのは DriveLibrary
 */
object DriveBox {
    private const val TAG = "DriveBox"
    private const val TRIES = 3
    private const val RETRY_MS = 2_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Mutex()
    private lateinit var app: Context
    private lateinit var dir: File

    private val _tree = MutableStateFlow<BoxTree?>(null)
    val tree: StateFlow<BoxTree?> = _tree

    private val _uploads = MutableStateFlow<List<Upload>>(emptyList())
    val uploads: StateFlow<List<Upload>> = _uploads

    private val uploadCounter = BatchCounter()
    /** アップロードのまとまりの進み具合（うまくいかなかった本は数えない）。何もしていなければ null */
    val uploadBatch: StateFlow<Batch?> = uploadCounter.state

    private val _finished = MutableSharedFlow<DriveFile>(extraBufferCapacity = 64)
    /** 送り終えた本 */
    val finished: SharedFlow<DriveFile> = _finished

    fun init(context: Context) {
        app = context.applicationContext
        dir = File(app.filesDir, "uploads")
        _uploads.value = loadQueue()
        scope.launch { _uploads.collect { q -> uploadCounter.update(q.filter { it.error.isEmpty() }.map { it.id }.toSet()) } }
    }

    // ---------------------------------------------------------------- 中身とフォルダ

    private suspend fun <T> io(f: (token: String) -> T): T = withContext(Dispatchers.IO) { f(DriveAuth.token(app)) }

    /** ドライブから読み直す */
    suspend fun refresh() {
        val all = io { t -> BoxTree(DriveApi.appRootId(t), DriveApi.appFiles(t)) }
        // 消したフォルダの中身が、少しのあいだ一覧に残って届くことがある。いちばん上からたどれるものだけにする
        _tree.value = BoxTree(all.root, all.children(all.root).flatMap { all.under(it) })
    }

    private fun change(f: (List<DriveFile>) -> List<DriveFile>) = _tree.update { it?.copy(files = f(it.files)) }

    internal fun put(n: DriveFile) = change { files -> files.filter { it.id != n.id } + n }

    suspend fun createFolder(name: String, parent: String): DriveFile =
        io { DriveApi.createFolder(it, name, parent) }.also { put(it) }

    suspend fun rename(f: DriveFile, name: String) = put(io { DriveApi.rename(it, f.id, name) })

    /** 何冊か・何フォルダかを同じフォルダへ移す */
    suspend fun move(files: List<DriveFile>, to: String) =
        files.filter { it.parent != to }.forEach { f -> put(io { DriveApi.move(it, f, to) }) }

    /**
     * 隠しフォルダから完全に消す。フォルダは中身ごと消す。元に戻せない。
     * 消した本は本棚からも外す（同期で、ほかの端末の本棚からも外れる）
     */
    suspend fun delete(files: List<DriveFile>) {
        for (f in files) {
            val gone = (_tree.value?.under(f) ?: listOf(f)).map { it.id }.toSet()
            io { DriveApi.delete(it, f.id) }
            change { all -> all.filter { it.id !in gone } }
            // 消したフォルダへ送ろうとしていた本は、送るのをやめる
            _uploads.value.filter { it.parent in gone }.forEach { cancelUpload(it.id) }
            val books = Library.state.value.books.filter { it.isDrive && it.driveId in gone }.map { it.id }
            if (books.isNotEmpty()) Library.deleteBooks(books)
        }
    }

    /** ドライブとのつながりをやめたとき：覚えている中身と、送っていない本を捨てる */
    fun forget() {
        _tree.value = null
        _uploads.value.forEach { cancelUpload(it.id) }
    }

    // ---------------------------------------------------------------- アップロード

    private fun uploadFile(id: String) = File(dir, "$id.epub")

    /**
     * 選んだ EPUB を、parent のフォルダへ送る。アプリが途中で止まっても続けられるよう、先に端末の中へ写しを取る
     * （ファイル選択画面で選んだファイルは、アプリを閉じると読めなくなるため）。写しは送り終えたら消す
     */
    fun enqueue(uris: List<Uri>, parent: String) {
        scope.launch {
            dir.mkdirs()
            var added = 0
            val skipped = ArrayList<String>()
            for (uri in uris) {
                val id = UUID.randomUUID().toString()
                val file = uploadFile(id)
                val name = runCatching { BookImporter.displayName(app, uri) }.getOrNull() ?: "book.epub"
                try {
                    val md = MessageDigest.getInstance("MD5")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        DigestInputStream(input, md).use { d -> file.outputStream().use { d.copyTo(it) } }
                    } ?: throw IOException("ファイルを開けません")
                    // EPUB として読めないものは送らない
                    ZipFile(file).use { EpubParser.parse(it) }
                    val md5 = md.digest().joinToString("") { "%02x".format(it) }
                    val same = _tree.value?.children(parent).orEmpty().any { it.md5 == md5 } ||
                        _uploads.value.any { it.parent == parent && it.md5 == md5 }
                    if (same) {
                        file.delete()
                        skipped += "「$name」はこのフォルダにもうあります"
                    } else {
                        val named = if (name.endsWith(".epub", ignoreCase = true)) name else "$name.epub"
                        setQueue { it + Upload(id, named, parent, file.length(), md5) }
                        added++
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "not queued: ${e.javaClass.simpleName}: ${e.message}")
                    file.delete()
                    skipped += "「$name」は EPUB として読めませんでした"
                }
            }
            when {
                skipped.size == 1 -> Notice.show(app, skipped[0], long = true)
                skipped.size > 1 -> Notice.show(app, "${skipped.size}冊は、もうあるか、EPUB として読めないため送りませんでした", long = true)
            }
            if (added > 0) resumeUploads()
        }
    }

    /** 待っている本を1冊ずつ送る。retry なら、うまくいかなかった本ももう一度送る */
    fun resumeUploads(retry: Boolean = false) {
        if (!DriveStore.state.value.linked) return
        if (retry) setQueue { q -> q.map { it.copy(error = "") } }
        scope.launch {
            sendLock.withLock {
                while (true) {
                    val u = _uploads.value.firstOrNull { it.error.isEmpty() } ?: break
                    val error = send(u.id)
                    if (error != null) setQueue { q -> q.map { if (it.id == u.id) it.copy(error = error) else it } }
                }
            }
        }
    }

    fun cancelUpload(id: String) {
        setQueue { q -> q.filter { it.id != id } }
        uploadFile(id).delete()
    }

    /** 1冊送る。通信が切れたら、届いたところから続ける。できなかったときは、そのわけを返す */
    private suspend fun send(id: String): String? {
        val file = uploadFile(id)
        for (attempt in 1..TRIES) {
            val u = _uploads.value.firstOrNull { it.id == id } ?: return null
            try {
                var from = 0L
                var done: DriveFile? = null
                var session = u.session
                if (session.isNotEmpty()) {
                    try {
                        DriveApi.uploadStatus(session, u.size).let { (n, f) -> from = n; done = f }
                    } catch (e: DriveException) {
                        // 送り先の期限が切れていたら、最初からやり直す
                        if (e.code !in 400..499) throw e
                        session = ""
                    }
                }
                if (session.isEmpty()) {
                    session = DriveApi.startUpload(DriveAuth.token(app), u.name, u.parent, u.size)
                    setQueue { q -> q.map { if (it.id == id) it.copy(session = session) else it } }
                }
                val f = done ?: DriveApi.upload(session, file, from) { sent ->
                    if (_uploads.value.none { it.id == id }) throw CancelledUpload()
                    _uploads.update { q -> q.map { if (it.id == id) it.copy(sent = sent) else it } }
                }
                put(f)
                cancelUpload(id)
                _finished.emit(f)
                return null
            } catch (e: CancelledUpload) {
                return null
            } catch (e: Exception) {
                Log.w(TAG, "upload failed ($attempt/$TRIES): ${e.javaClass.simpleName}: ${e.message}")
                val again = e is IOException && (e !is DriveException || e.code == 429 || e.code >= 500)
                if (!again || attempt == TRIES) {
                    return when (e) {
                        is DriveException, is NeedsSignInException -> e.message ?: "送れませんでした"
                        is IOException -> "通信が切れました"
                        else -> "送れませんでした"
                    }
                }
                delay(RETRY_MS * attempt)
            }
        }
        return null
    }

    private class CancelledUpload : RuntimeException()

    // ---- 待っている本の記録（アプリを開き直しても続けるため） ----

    private val queueFile get() = File(dir, "queue.json")

    @Synchronized
    private fun setQueue(f: (List<Upload>) -> List<Upload>) {
        _uploads.update(f)
        val json = JSONArray()
        _uploads.value.forEach { u ->
            json.put(
                JSONObject().put("id", u.id).put("name", u.name).put("parent", u.parent)
                    .put("size", u.size).put("md5", u.md5).put("session", u.session),
            )
        }
        dir.mkdirs()
        queueFile.writeText(json.toString())
    }

    private fun loadQueue(): List<Upload> = runCatching {
        val a = JSONArray(queueFile.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Upload(o.getString("id"), o.getString("name"), o.getString("parent"), o.getLong("size"), o.getString("md5"), o.optString("session"))
        }.filter { uploadFile(it.id).isFile }
    }.getOrDefault(emptyList())
}
