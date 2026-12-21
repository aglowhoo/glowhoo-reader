package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * ドライブの本（隠しフォルダの EPUB）を、フォルダ分けのまま端末のフォルダへ書き出す。
 * - 選んだフォルダの中に「Glowhoo Reader」を作り、その中に入れる。「Glowhoo Reader」そのものを選んだときは、その中に入れる
 * - 1冊ごとに md5 を確かめる。保存先にあるファイルは上書きしない（同じ名前で中身が違えば「(2)」を付ける）
 * - 同じ中身のファイルがもうあれば飛ばすので、止まっても、同じ保存先を選べば残りだけを書き出す
 */
object DriveExport {
    private const val TAG = "DriveExport"
    private const val FOLDER = "Glowhoo Reader"
    private const val PARALLEL = 4
    private const val PART = ".part"
    /** スマホの空きをこれより減らさない */
    private const val KEEP_FREE = 500L * 1024 * 1024
    /** ファイル名の長さの上限（バイト）。Android の上限は 255 で、「 (2)」や「.part」を付ける分をあけておく */
    private const val NAME_BYTES = 235
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private var job: Job? = null

    data class State(
        val running: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val bytes: Long = 0,
        val totalBytes: Long = 0,
        val message: String = "",
        val ok: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private class StopException(message: String) : IOException(message)

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** files（フォルダは中身ごと。null なら全部）に入っている本 */
    fun books(tree: BoxTree, files: List<DriveFile>?): List<DriveFile> =
        (files?.flatMap { tree.under(it) } ?: tree.files).filter { !it.isFolder }.distinctBy { it.id }

    /** 終わった（止まった）結果の表示をやめる */
    fun reset() {
        if (!_state.value.running) _state.value = State()
    }

    fun cancel() {
        job?.cancel()
    }

    /** to：ファイル選択画面で選んだ保存先のフォルダ */
    fun start(tree: BoxTree, books: List<DriveFile>, to: Uri) {
        if (_state.value.running || books.isEmpty()) return
        _state.value = State(running = true, total = books.size, totalBytes = books.sumOf { it.size })
        job = scope.launch {
            val end = try {
                val failed = run(tree, books, Target(to))
                if (failed == 0) "${books.size}冊を書き出しました。どの本も、中身がもとと同じことを確かめました" to true
                else "${books.size - failed}冊を書き出しました。${failed}冊は書き出せませんでした。$AGAIN" to false
            } catch (e: CancellationException) {
                "途中でやめました。$AGAIN" to false
            } catch (e: Exception) {
                Log.w(TAG, "export stopped: ${e.javaClass.simpleName}: ${e.message}")
                val why = if (e is StopException || e is DriveException || e is NeedsSignInException) e.message else "保存先に書き込めませんでした"
                "途中で止まりました：$why。$AGAIN" to false
            }
            _state.update { it.copy(running = false, message = end.first, ok = end.second) }
        }
    }

    private const val AGAIN = "もう一度、同じ保存先を選ぶと、残りだけを書き出します"

    /** 書き出せなかった本の数を返す */
    private suspend fun run(tree: BoxTree, books: List<DriveFile>, target: Target): Int {
        // 前に途中で止まったときの、受け取りかけのファイル
        app.cacheDir.listFiles { f -> f.name.startsWith("export-") }?.forEach { it.delete() }
        var failed = 0
        val gate = Semaphore(PARALLEL)
        coroutineScope {
            books.forEach { f ->
                launch {
                    gate.withPermit {
                        val ok = try {
                            exportOne(f, tree.path(f.parent).map { cleanName(it.name) }, target)
                            true
                        } catch (e: DriveException) {
                            // この本だけの失敗（ドライブで見つからないなど）は飛ばして続ける
                            if (e.code == 401) throw e
                            Log.w(TAG, "not exported: ${e.code}")
                            false
                        }
                        synchronized(this@DriveExport) { if (!ok) failed++ }
                        _state.update { it.copy(done = it.done + 1, bytes = it.bytes + f.size) }
                    }
                }
            }
        }
        return failed
    }

    private suspend fun exportOne(f: DriveFile, path: List<String>, target: Target) {
        val (dir, name) = target.claim(path, cleanName(f.name), f) ?: return // もう書き出してある
        val tmp = File(app.cacheDir, "export-" + UUID.randomUUID())
        try {
            try {
                retryDrive {
                    DriveApi.download(DriveAuth.token(app), f.id, tmp) {}
                    if (tmp.inputStream().use(::md5) != f.md5) throw IOException("md5 differs")
                }
            } catch (e: IOException) {
                if (e is DriveException) throw e
                if (isFull(e)) throw StopException("スマホの空き容量が足りません")
                // 通信が切れたら、残りも同じなので止める
                throw StopException("通信が切れました")
            }
            target.write(dir, name, tmp)
        } finally {
            tmp.delete()
            File(tmp.path + PART).delete()
        }
    }

    private fun isFull(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC || it.message.orEmpty().contains("ENOSPC") }

    private fun md5(input: InputStream): String {
        val d = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            d.update(buf, 0, n)
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /** ファイル名に使えない文字を「_」にし、長すぎる名前は拡張子を残して縮める */
    internal fun cleanName(name: String): String {
        val s = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f\\x7f]"), "_").trim().let { if (it.isEmpty() || it.all { c -> c == '.' }) "_" else it }
        if (s.toByteArray().size <= NAME_BYTES) return s
        val ext = s.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8) "" else ".$it" }
        val out = StringBuilder()
        var bytes = ext.toByteArray().size
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i)
            val ch = String(Character.toChars(c))
            bytes += ch.toByteArray().size
            if (bytes > NAME_BYTES) break
            out.append(ch)
            i += ch.length
        }
        return out.toString().trimEnd() + ext
    }

    /** 保存先。フォルダの中身は、最初に見たときに読んで覚えておく */
    private class Target(private val tree: Uri) {
        private class Doc(val uri: Uri, val isDir: Boolean, val size: Long)
        private class Dir(val uri: Uri, val children: HashMap<String, Doc>, val taken: HashSet<String> = HashSet())

        private val resolver = app.contentResolver
        private val lock = Mutex()
        private val dirs = HashMap<List<String>, Dir>()

        /** 端末の中の空き。SD カードなどでは分からないので null */
        private fun freeSpace(): Long? =
            if (DocumentsContract.getTreeDocumentId(tree).startsWith("primary:")) StatFs(Environment.getDataDirectory().path).availableBytes else null

        // 大文字と小文字だけが違う名前は、端末では同じファイルになる
        private fun key(name: String) = name.lowercase()

        private fun list(uri: Uri): HashMap<String, Doc> {
            val out = HashMap<String, Doc>()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(uri))
            val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
            val cursor = resolver.query(children, cols, null, null, null) ?: throw IOException("cannot list")
            cursor.use { c ->
                while (c.moveToNext()) {
                    out[key(c.getString(1) ?: continue)] = Doc(
                        DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                        c.getString(2) == Document.MIME_TYPE_DIR,
                        if (c.isNull(3)) -1 else c.getLong(3),
                    )
                }
            }
            return out
        }

        private fun nameOf(uri: Uri): String? =
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

        private fun dir(path: List<String>): Dir = dirs.getOrPut(path.map(::key)) {
            if (path.isEmpty()) {
                val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                if (nameOf(top).equals(FOLDER, ignoreCase = true)) Dir(top, list(top))
                else child(Dir(top, list(top)), FOLDER)
            } else {
                child(dir(path.dropLast(1)), path.last())
            }
        }

        /** parent の中のフォルダ。なければ作る */
        private fun child(parent: Dir, name: String): Dir {
            var n = name
            var i = 2
            // 同じ名前のファイルがあれば、別の名前のフォルダにする
            while (parent.children[key(n)]?.isDir == false) n = "$name (${i++})"
            parent.children[key(n)]?.let { return Dir(it.uri, list(it.uri)) }
            val uri = DocumentsContract.createDocument(resolver, parent.uri, Document.MIME_TYPE_DIR, n) ?: throw IOException("cannot create folder")
            parent.children[key(n)] = Doc(uri, true, 0)
            return Dir(uri, HashMap())
        }

        /** 書き出す先のフォルダと名前を決める。同じ中身のファイルがもうあれば null */
        suspend fun claim(path: List<String>, name: String, f: DriveFile): Pair<Uri, String>? {
            val d = lock.withLock { dir(path) }
            val base = name.substringBeforeLast('.')
            val ext = name.substring(base.length)
            var i = 1
            while (true) {
                val n = if (i == 1) name else "$base ($i)$ext"
                i++
                val have = lock.withLock { if (d.taken.add(key(n))) d.children[key(n)] to true else null to false }
                if (!have.second) continue // この書き出しで、別の本が使っている名前
                // 前に途中で止まったときの、書きかけのファイル
                lock.withLock { d.children.remove(key(n + PART)) }?.let { runCatching { DocumentsContract.deleteDocument(resolver, it.uri) } }
                val doc = have.first ?: return d.uri to n
                if (!doc.isDir && doc.size == f.size && resolver.openInputStream(doc.uri)?.use(::md5) == f.md5) return null
            }
        }

        /** 途中の名前で書き、書き終えてから本当の名前にする（途中で止まったファイルが本に見えないように） */
        fun write(dir: Uri, name: String, from: File) {
            freeSpace()?.let { if (it - from.length() < KEEP_FREE) throw StopException("スマホの空き容量が残り少なくなりました") }
            var uri = DocumentsContract.createDocument(resolver, dir, "application/octet-stream", name + PART) ?: throw IOException("cannot create file")
            try {
                (resolver.openOutputStream(uri, "w") ?: throw IOException("cannot write")).use { out -> from.inputStream().use { it.copyTo(out) } }
                uri = DocumentsContract.renameDocument(resolver, uri, name) ?: uri
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                if (isFull(e)) throw StopException("保存先の空き容量が足りません")
                throw e
            }
        }
    }
}
