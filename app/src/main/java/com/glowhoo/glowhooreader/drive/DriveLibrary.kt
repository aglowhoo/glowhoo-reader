package com.glowhoo.glowhooreader.drive

import com.glowhoo.glowhooreader.ui.Notice
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.NaturalOrder
import com.glowhoo.glowhooreader.data.UNSORTED
import com.glowhoo.glowhooreader.epub.BookImporter
import com.glowhoo.glowhooreader.ui.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock

/**
 * ドライブの本を本棚に並べる。
 * - 「ドライブの本」の画面で選んだ EPUB を、本棚の「未分類」に加えてダウンロードする
 * - ほかの端末で加えた本は、同期で灰色の本（まだダウンロードしていない本）として届く。
 *   表紙と題名は、EPUB の必要な部分だけを範囲指定で受け取って取り出す
 * - 灰色の本は、開くときにダウンロードする。ダウンロード中の進み具合は downloads（0〜1）
 * 本の id は "d-<ファイル id>" にして、どの端末でも同じ本だと分かるようにする
 */
object DriveLibrary {
    private const val TAG = "DriveLibrary"
    /** 表紙の取り出しを試す回数と、やり直すまでの待ち時間（2回目は 1.5 秒、3回目は 3 秒） */
    private const val COVER_TRIES = 3
    private const val PARALLEL_DOWNLOADS = 3
    private const val COVER_RETRY_MS = 1_500L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val coverLock = Mutex()
    /**
     * 同時に受け取る本の数。1冊ずつだと、本ごとの「ドライブが送り始めるまでの待ち」と読み直しが積み重なって遅いので、
     * 3冊まで並べて受け取る。別々に始めたダウンロードも、この3つの枠を分け合う
     */
    private val downloadGate = Semaphore(PARALLEL_DOWNLOADS)

    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads

    private val downloadCounter = BatchCounter()
    /** ダウンロードのまとまりの進み具合（本棚の上のバーに「2/5」と出す）。何もしていなければ null */
    val downloadBatch: StateFlow<Batch?> = downloadCounter.state

    /** この起動のあいだに表紙を取り出したか、取り出している本（coverLock の中だけで触る） */
    private val coverTried = HashSet<String>()

    fun init(context: Context) {
        app = context.applicationContext
        scope.launch { _downloads.collect { downloadCounter.update(it.keys) } }
    }

    private fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post { Notice.show(app, msg, long = true) }
    }

    // ---------------------------------------------------------------- 追加

    /**
     * 選んだドライブのファイルを本棚の「未分類」に加え、すぐにダウンロードを始める。
     * まだ順番を待っている本の表紙は、そのあいだに取り出して灰色の表紙を並べる。
     * すでに本棚にあるファイルは飛ばす。加えた冊数を返す
     */
    fun addFiles(files: List<DriveFile>): Int {
        val have = Library.state.value.books.filter { it.isDrive }.map { it.driveId }.toSet()
        // ドライブの画面と同じ並び（名前の順）で、未分類の先頭から置く
        val picked = files.filter { it.isEpub && it.id !in have }.distinctBy { it.id }
            .sortedWith(compareBy(NaturalOrder) { it.name.substringBeforeLast('.') })
        if (picked.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val books = picked.map { newBook(it, now) }
        books.forEach { Library.bookDir(it.id).mkdirs() }
        Library.addBooks(books)
        val ids = books.map { it.id }
        // 並んでいるあいだも「ダウンロード待ち」と分かるように、0 で入れておく
        _downloads.update { it + ids.associateWith { 0f } }
        // 表紙を全部取り終えるのを待たずに、ダウンロードを始める（待つと、そのあいだ経過の数が動かない）。
        // 表紙集めは、同期のあとの表紙集めと同時に走らないように、同じ鍵をかける。済んだ本は fetchCover が飛ばす
        scope.launch { coverLock.withLock { ids.forEach { id -> Library.book(id)?.let { fetchCover(it) } } } }
        scope.launch { downloadEach(ids) }
        return picked.size
    }

    /**
     * 灰色の本を何冊かまとめてダウンロードする（済んでも開かない）。
     * ダウンロード中・待ちの本と、ダウンロード済みの本は飛ばす。ダウンロードを始めた冊数を返す
     */
    fun downloadBooks(bookIds: Collection<String>): Int {
        val ids = bookIds.filter { id ->
            val b = Library.book(id)
            b != null && b.isDrive && !b.downloaded && b.driveId.isNotEmpty() && !_downloads.value.containsKey(id)
        }
        if (ids.isEmpty()) return 0
        _downloads.update { it + ids.associateWith { 0f } }
        scope.launch { downloadEach(ids) }
        return ids.size
    }

    /** 並べてダウンロードし（同時に3冊まで、並びの順に始める）、済んだら冊数と大きさを知らせる。失敗した本は灰色のまま残す */
    private suspend fun downloadEach(ids: List<String>) {
        val errors = coroutineScope {
            ids.map { id ->
                async {
                    try {
                        downloadNow(id)
                        null
                    } catch (e: Exception) {
                        Log.w(TAG, "download failed: ${e.javaClass.simpleName}: ${e.message}", e)
                        _downloads.update { it - id }
                        Library.epubFile(id).delete()
                        e.message ?: ""
                    }
                }
            }.awaitAll()
        }
        val failed = errors.count { it != null }
        val lastError = errors.lastOrNull { it != null }.orEmpty()
        val okIds = ids.filterIndexed { i, _ -> errors[i] == null }
        val ok = okIds.size
        val size = formatSize(okIds.sumOf { Library.book(it)?.fileSize ?: 0L })
        toast(
            when {
                failed == 0 && ok == 1 -> "「${Library.book(ids[0])?.title.orEmpty()}」をダウンロードしました"
                failed == 0 -> "${ok}冊の本（$size）をダウンロードしました"
                ok == 0 -> lastError.ifEmpty { "ダウンロードできませんでした" }
                else -> "${ok}冊の本（$size）をダウンロードしました。${failed}冊はダウンロードできませんでした（灰色のまま残ります）"
            },
        )
    }

    private fun newBook(f: DriveFile, now: Long) = Book(
        id = "d-${f.id}",
        title = f.name.substringBeforeLast('.'),
        author = "",
        publisher = "",
        language = "",
        fileName = f.name,
        fileSize = f.size,
        rowId = UNSORTED,
        source = "drive",
        addedAt = now,
        lastReadAt = 0,
        progress = 0f,
        location = null,
        direction = "auto",
        detectedVertical = true,
        hasCover = false,
        coverVersion = 0,
        bookmarks = emptyList(),
        driveId = f.id,
        downloaded = false,
    )

    // ---------------------------------------------------------------- 表紙

    /** 表紙をまだ持っていない灰色の本（ほかの端末から届いた本など）の、表紙と題名を裏で取り出す */
    fun fetchMissingCoversInBackground() {
        if (!DriveStore.state.value.linked) return
        scope.launch {
            coverLock.withLock {
                val todo = Library.state.value.books.filter { it.isDrive && !it.downloaded && !it.hasCover && it.id !in coverTried }
                todo.forEach { fetchCover(it) }
            }
        }
    }

    /**
     * EPUB の必要な部分だけを受け取って、表紙と題名を取り出す。coverLock をかけて呼ぶ。
     * 通信が一時的に失敗したときは、少し待って3回まで試す。それでもだめなら、次の同期のときにもう一度試す
     */
    private suspend fun fetchCover(b: Book) {
        val now = Library.book(b.id) ?: return
        if (now.hasCover || now.downloaded || b.id in coverTried) return
        coverTried += b.id
        var temporary = false
        for (attempt in 1..COVER_TRIES) {
            try {
                val token = DriveAuth.token(app)
                val (pkg, cover) = RemoteEpub(token, b.driveId, b.fileSize).readInfo()
                // 受け取っているあいだに本ごとダウンロードが済んでいたら、そちらの表紙と題名を残す
                if (Library.book(b.id)?.downloaded != false) return
                var hasCover = false
                if (cover != null && cover.isNotEmpty()) {
                    Library.bookDir(b.id).mkdirs()
                    Library.coverFile(b.id).writeBytes(cover)
                    hasCover = true
                }
                Library.updateBook(b.id) {
                    if (it.downloaded) it
                    else it.copy(
                        title = pkg.title.ifBlank { it.title },
                        author = pkg.creators.joinToString("、"),
                        publisher = pkg.publisher,
                        language = pkg.language,
                        detectedVertical = if (pkg.pageProgression == "ltr") false else it.detectedVertical,
                        hasCover = hasCover,
                        coverVersion = it.coverVersion + 1,
                    )
                }
                return
            } catch (e: Exception) {
                // Android は、ネットにつながらないときの失敗では詳しい記録を省くので、種類と文をここに書いておく
                Log.w(TAG, "cover failed ($attempt/$COVER_TRIES): ${b.fileName}: ${e.javaClass.simpleName}: ${e.message}", e)
                temporary = isTemporary(e)
                if (!temporary || attempt == COVER_TRIES) break
                delay(COVER_RETRY_MS * attempt)
            }
        }
        // 通信の失敗なら、次の同期（アプリを開いたときなど）でもう一度試す。
        // 本が読めないなどの失敗は、この起動のあいだは試し直さない
        if (temporary) coverTried -= b.id
    }

    /** やり直せば通りそうな失敗か（通信の切れ・時間切れ・ドライブの混み合い） */
    private fun isTemporary(e: Exception): Boolean = when (e) {
        is DriveException -> e.code == 429 || e.code >= 500
        is java.net.UnknownHostException, is java.net.SocketException,
        is java.io.InterruptedIOException, is javax.net.ssl.SSLException -> true
        else -> false
    }

    // ---------------------------------------------------------------- ダウンロード

    /** 1冊ダウンロードして、題名・表紙・向きを読み直す。同時に受け取るのは PARALLEL_DOWNLOADS 冊まで */
    private suspend fun downloadNow(bookId: String) = downloadGate.withPermit {
        val book = Library.book(bookId) ?: run {
            _downloads.update { it - bookId }
            return@withPermit
        }
        val token = DriveAuth.token(app)
        Library.bookDir(bookId).mkdirs()
        val total = book.fileSize.coerceAtLeast(1)
        DriveApi.download(token, book.driveId, Library.epubFile(bookId)) { done ->
            _downloads.update { it + (bookId to (done.toFloat() / total).coerceIn(0f, 1f)) }
        }
        val inspected = BookImporter.inspectDownloaded(Library.book(bookId) ?: book)
        Library.updateBook(bookId) {
            it.copy(
                title = inspected.title,
                author = inspected.author,
                publisher = inspected.publisher,
                language = inspected.language,
                fileSize = inspected.fileSize,
                detectedVertical = inspected.detectedVertical,
                hasCover = inspected.hasCover,
                coverVersion = inspected.coverVersion,
                downloaded = true,
            )
        }
        _downloads.update { it - bookId }
    }

    /** ダウンロードした本のファイルを消す（本棚には灰色の本として残り、読書位置・しおり・マークも残る） */
    fun removeDownload(bookId: String) {
        Library.epubFile(bookId).delete()
        Library.updateBook(bookId) { it.copy(downloaded = false) }
    }

    /** ドライブとのつながりをやめたとき：まだダウンロードしていないドライブの本を本棚から外す（ほかの端末からは消さない） */
    fun forgetUndownloaded() {
        Library.applySync { s -> s.copy(books = s.books.filter { !it.isDrive || it.downloaded }) }
    }
}
