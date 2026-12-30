package com.glowhoo.glowhooreader.reader

import com.glowhoo.glowhooreader.ui.Notice
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.HapticFeedbackConstants
import android.view.ViewConfiguration
import android.webkit.WebView
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import com.glowhoo.glowhooreader.data.Bookmark
import com.glowhoo.glowhooreader.data.FontStore
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.Location
import com.glowhoo.glowhooreader.data.Mark
import com.glowhoo.glowhooreader.data.ReaderSettings
import com.glowhoo.glowhooreader.data.ReaderTheme
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.data.TapAction
import com.glowhoo.glowhooreader.epub.BookMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class TocEntry(val label: String, val level: Int, val page: Int)

/** 同期で届いた、ほかの端末で開いていた位置。page はこの端末の今のレイアウトでのページ（0 から）、at はそこを開いていた時刻 */
data class RemotePosition(val page: Int, val at: Long, val location: Location)

/** マークを付ける・直すときの下書き。id が null なら新しいマーク */
data class MarkDraft(
    val id: String?,
    val start: Location,
    val end: Location,
    val text: String,
    val style: String,
    val color: String,
    val note: String,
)

/** 本の中の検索結果の1件 */
data class SearchHit(val spine: Int, val offset: Int, val len: Int, val before: String, val match: String, val after: String, val page: Int)

/** 下のバーから出すパネル。TOC は目次・しおり・ハイライトの一覧 */
enum class Panel { TOC, TEXT, THEME, PAGING, OTHER }

/** 読書画面の状態と、JS とのやりとりをまとめる */
class ReaderController(val activity: ComponentActivity, val bookId: String, private val fromStart: Boolean = false) {
    // 前回のページの画像は、WebView を作るより先に読み始めておく（「はじめから」で開くときは使わない）
    private val shotJob = if (fromStart) null
    else activity.lifecycleScope.async(Dispatchers.IO) { ResumeShot.load(activity, bookId) }
    val server = BookServer(activity, bookId, Library.epubFile(bookId))
    val pageView = PageView(activity, server, ReaderBridge { ev, data -> onEvent(ev, data) })

    /** 本文の並び・目次のファイル・挿絵の大きさ。読み終えたら入る */
    var meta by mutableStateOf<BookMeta?>(null)
    var pageReady by mutableStateOf(false)
    var loading by mutableStateOf(true)
    /** 組み立ての進み具合（0〜1）。上の端の読み込みの線に使う */
    var loadProgress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    /** 見開き（横向きの広い画面）で出しているか。見開きでは page は見開きの最初のページで、2ページずつ送る */
    var spread by mutableStateOf(false)
    /** 1回のページ送りで進むページ数 */
    val step: Int get() = if (spread) 2 else 1
    /** 画面に見えている最後のページ（見開きでは2ページ目。本の終わりのあとなら1ページ目） */
    val lastVisible: Int get() = if (spread) minOf(page + 1, total - 1).coerceAtLeast(page) else page
    /** そのページが今の画面に見えているか */
    fun onScreen(p: Int): Boolean = p in page..lastVisible
    var toc by mutableStateOf<List<TocEntry>>(emptyList())
    var bookmarkPages by mutableStateOf<Map<String, Int>>(emptyMap())
    var menuVisible by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    /** 拡大して見ている挿絵（ZIP内パス）。null なら拡大していない */
    var imagePath by mutableStateOf<String?>(null)
    /** 拡大を始めたときの、画面の中の挿絵の位置（px） */
    var imageRect: androidx.compose.ui.geometry.Rect? = null
    /** 拡大を始めたときに、ダブルタップした所（px） */
    var imageTap: Offset? = null
    var showInfo by mutableStateOf(false)
    /** 下のバーのページ番号を押して、番号を打つ窓を出している */
    var showPageJump by mutableStateOf(false)
    var sliderPreview by mutableStateOf<Int?>(null)
    val backStack = mutableStateListOf<Int>()
    val forwardStack = mutableStateListOf<Int>()

    /** マークの id → 今のレイアウトでのページ */
    var markPages by mutableStateOf<Map<String, Int>>(emptyMap())
    var markDraft by mutableStateOf<MarkDraft?>(null)
    /** 文字を選んでいる最中か。選び始めたらメニューを隠すが、選んでいる間は選べるままにする */
    var selectionActive by mutableStateOf(false)
    /** 注の欄（注の番号を押したときに下から出す欄）を出しているか */
    var noteOpen by mutableStateOf(false)

    // ---- 本の中の検索 ----
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var searchHits by mutableStateOf<List<SearchHit>>(emptyList())
    var searchDone by mutableStateOf(false)
    /** 結果から本文に移ったあと、前後の結果へ移るバーに出している結果の番号。-1 ならバーを出さない */
    var searchIndex by mutableIntStateOf(-1)

    // ---- 前回読んでいたページの画像（組み立てが済むまで、代わりに見せる） ----
    var resumeShot by mutableStateOf<ResumeShot.Shot?>(null)
    /** 本文を描き終えたので、画像を外す */
    var resumeShotDone by mutableStateOf(false)
    /** 今読んでいるページの画像。本を閉じるときに保存する */
    private var lastShot: ResumeShot.Shot? = null
    private val main = Handler(Looper.getMainLooper())
    private val shotRunnable = Runnable { captureShot() }

    /** 目次パネルで開いているタブ（0：目次、1：しおり、2：ハイライト）。パネルを閉じても覚えておく */
    var tocTab by mutableIntStateOf(0)

    /** ほかの端末で開いていた位置に移動するかを聞いているとき */
    var remotePosition by mutableStateOf<RemotePosition?>(null)
    // この端末が最後に保存した読書位置と時刻。同期で別の位置に変わったかを見分けるのに使う
    // はじめは、開いたときに覚えていた位置と時刻
    private var savedLoc: Location? = Library.book(bookId)?.location
    private var savedAt = Library.book(bookId)?.lastReadAt ?: 0L
    private var lastLoc: JSONObject? = null
    // 「移動する」で移るページと、そこで保存する位置（届いた位置そのもの）
    private var adopt: Pair<Int, Location>? = null
    var vertical = true
    /** メニューを隠した時刻（SystemClock.uptimeMillis） */
    var menuHiddenAt = 0L
    private var started = false
    private var lastSettingsJson: String? = null

    private val openedAt = android.os.SystemClock.elapsedRealtime()
    fun logTime(stage: String) = Log.d(TAG, "N $stage ${android.os.SystemClock.elapsedRealtime() - openedAt}ms")

    init {
        pageView.onReady = {
            logTime("page-ready")
            pageReady = true
        }
        pageView.window = activity.window
        pageView.dragHost = object : DragHost {
            override fun dragTarget(fingerDir: Int): Int? {
                if (imagePath != null) return null
                // 文字を選んでいる間は、選んだ範囲の端をつまんで動かす操作とぶつかるので、ページはめくらない。
                // 表示設定などのパネルを出している間もめくらない
                if (panel != null || selectionActive || markDraft != null) return null
                // 注の欄を出しているときは、払うと欄を閉じるだけにする
                if (noteOpen) {
                    closeNote()
                    return null
                }
                if (loading) return null
                // 縦書き：指を右へ動かすと次のページ。横書き：指を左へ動かすと次のページ
                val forward = if (vertical) fingerDir > 0 else fingerDir < 0
                val target = page + if (forward) step else -step
                if (target !in 0 until total) return null
                // メニュー（上下のバー）を出しているときは、メニューを閉じてからめくる（バーが消えるのを待って写しを撮る）
                if (menuVisible) closeMenu()
                return target
            }

            override fun swipeWindowMs(): Long =
                // メニューを出しているときは長押しで文字を選べるので、長押しになる前に動かし始めたときだけめくる
                if (menuVisible) minOf(600L, ViewConfiguration.getLongPressTimeout() - 50L) else 600L

            override fun currentPage(): Int = page

            override fun snapshotDelayMs(): Long {
                // メニューのバーが消えるのに約0.09秒かかるので、閉じた直後はそれまで待ってから写しを撮る
                val since = android.os.SystemClock.uptimeMillis() - menuHiddenAt
                return (MENU_FADE_MS - since).coerceIn(0L, MENU_FADE_MS)
            }
        }
        pageView.webView.onSelectionAction = { action, finish -> onSelectionAction(action, finish) }
        // 長押し：文字を選べないとき（メニューを出していないとき）は、しおりを付け外しする。
        // パネルや注の欄を出しているときは何もしない（WebView に渡すと振動だけが起きる）
        pageView.webView.setOnLongClickListener {
            if (selectable) return@setOnLongClickListener false
            if (!menuVisible && panel == null && !noteOpen && !loading) {
                pageView.ignoreSwipe() // 長押しのあとに指が動いても、ページはめくらない
                pageView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                toggleBookmark()
            }
            true
        }
        pageView.webView.isHapticFeedbackEnabled = false
        pageView.load()
        shotJob?.let { job ->
            activity.lifecycleScope.launch {
                val shot = runCatching { job.await() }.getOrNull()
                val bounds = activity.windowManager.currentWindowMetrics.bounds
                // 読書位置と画面の大きさが撮ったときと同じなら使う（表示設定は ReaderScreen で比べる）
                if (shot != null && !resumeShotDone && Library.book(bookId)?.location == shot.location &&
                    shot.width == bounds.width() && shot.height == bounds.height()
                ) {
                    resumeShot = shot
                    logTime("resume-shot")
                }
            }
        }
    }

    // ---- 表示の開始と設定の反映 ----

    fun applySettings(json: String) {
        if (json == lastSettingsJson) return
        val p = meta ?: return
        if (!pageReady) return
        if (!started) {
            start(p, json)
            return
        }
        // 紙と字の色だけの変更は組み直さないので、読み込み中にしない
        val colorsOnly = lastSettingsJson?.let { withoutColors(it) == withoutColors(json) } == true
        lastSettingsJson = json
        if (!colorsOnly) {
            loadProgress = 0.3f
            loading = true
        }
        pageView.js("gh.update($json)")
        if (colorsOnly) scheduleShot()
    }

    private fun withoutColors(json: String): String = JSONObject(json).apply { remove("bg"); remove("fg") }.toString()

    private fun start(p: BookMeta, json: String) {
        val book = Library.book(bookId) ?: return
        started = true
        lastSettingsJson = json
        val cfg = JSONObject().apply {
            put("base", server.base)
            put("spine", JSONArray(p.spine.map { BookServer.encodePath(it) }))
            p.navPath?.let { put("nav", BookServer.encodePath(it)) }
            p.ncxPath?.let { put("ncx", BookServer.encodePath(it)) }
            put("title", book.title)
            put("lang", book.language.ifBlank { "ja" })
            put("settings", JSONObject(json))
            put("imageSizes", JSONObject().apply {
                p.imageSizes.forEach { (path, wh) -> put(path, JSONArray(listOf(wh.first, wh.second))) }
            })
            // 「はじめから」で開いたときは、前回の位置を使わず1ページ目から
            if (!fromStart) book.location?.let { put("location", locJson(it)) }
        }
        logTime("start")
        loadProgress = 0.05f
        pageView.js("gh.start($cfg)")
    }

    // ---- JS からの通知 ----

    private fun onEvent(event: String, data: String) {
        val o = runCatching { JSONObject(data) }.getOrElse { JSONObject() }
        when (event) {
            "layout" -> {
                logTime("layout")
                total = o.optInt("total", 1)
                page = o.optInt("page", 0)
                spread = o.optBoolean("spread", false)
                loading = false
                if (!resumeShotDone) finishResumeShot()
                saveAfterLayout(o.optJSONObject("loc"))
                scheduleShot()
                refreshBookmarkPages()
                refreshMarks()
                if (searchHits.isNotEmpty()) refreshSearchPages()
            }
            "progress" -> loadProgress = maxOf(loadProgress, o.optDouble("p", 0.0).toFloat())
            // 目次の各項目のページは、本文を出したあとに届く
            "toc" -> toc = parseToc(o.optJSONArray("toc"))
            "page" -> {
                total = o.optInt("total", total)
                page = o.optInt("page", page)
                spread = o.optBoolean("spread", spread)
                savePosition(o.optJSONObject("loc"), keep = adopt?.takeIf { it.first == page }?.second)
                adopt = null
                scheduleShot()
            }
            "tap" -> onTap(o.optDouble("x", 0.5).toFloat(), o.optString("mark").takeIf { it.isNotBlank() && it != "null" })
            "selection" -> {
                val active = o.optBoolean("active")
                // 文字を選び始めたら、選びやすいようにメニューを隠す
                if (active && !selectionActive && menuVisible && panel == null) menuVisible = false
                selectionActive = active
            }
            "swipe" -> onSwipe(o.optDouble("dx", 0.0).toFloat())
            "image" -> {
                val path = Uri.parse(o.optString("src")).path?.takeIf { it.startsWith(server.prefix) }?.removePrefix(server.prefix)
                if (!path.isNullOrBlank() && !menuVisible) {
                    // 画面の中の画像の位置と、ダブルタップした所（画面の座標）。その場から拡大するのに使う
                    val w = pageView.width.toFloat()
                    val h = pageView.height.toFloat()
                    imageTap = Offset(o.optDouble("x", 0.5).toFloat() * w, o.optDouble("y", 0.5).toFloat() * h)
                    imageRect = o.optJSONArray("rect")?.takeIf { it.length() == 4 }?.let { r ->
                        androidx.compose.ui.geometry.Rect(
                            offset = Offset(r.optDouble(0).toFloat() * w, r.optDouble(1).toFloat() * h),
                            size = androidx.compose.ui.geometry.Size(r.optDouble(2).toFloat() * w, r.optDouble(3).toFloat() * h),
                        )
                    }
                    imagePath = path
                }
            }
            "jump" -> recordHistory(o.optInt("from", page))
            "note" -> {
                noteOpen = o.optBoolean("open")
                // メニューの下のバーと重ならないよう、注の欄を出したらメニューを閉じる
                if (noteOpen) closeMenu()
            }
            "external" -> openExternal(o.optString("url"))
            "error" -> {
                Log.e(TAG, o.optString("msg"))
                error = "本を表示できませんでした"
                loading = false
                resumeShotDone = true
            }
            "log" -> Log.d(TAG, o.optString("msg"))
        }
    }

    /**
     * 読書位置を保存する。keep があれば、ページの先頭ではなくその位置を保存する
     * （ほかの端末から届いた位置。ページの先頭に置き換えると、文字組みの違うほかの端末では1ページ前に当たることがある）
     */
    private fun savePosition(loc: JSONObject?, keep: Location? = null) {
        if (loc == null) return
        val location = keep ?: Location(loc.optInt("spine", 0), loc.optInt("offset", -1))
        // 見開きでは、見えている最後のページまで読んだとする（最後の見開きで読了になるように）
        val progress = if (total > 0) (lastVisible + 1f) / total else 0f
        val now = System.currentTimeMillis()
        lastLoc = loc
        savedLoc = location
        savedAt = now
        Library.updateBook(bookId) {
            it.copy(location = location, progress = progress, lastReadAt = now)
        }
    }

    /** 本を開いたときや組み直したとき。覚えていた位置が今のページの中にあれば、その位置のまま保存する */
    private fun saveAfterLayout(loc: JSONObject?) {
        val stored = Library.book(bookId)?.location
        if (loc == null || stored == null) return savePosition(loc)
        pageView.js("gh.pagesOf(${JSONArray(listOf(locJson(stored)))})") { res ->
            val p = runCatching { JSONArray(res).optInt(0, -1) }.getOrDefault(-1)
            savePosition(loc, keep = stored.takeIf { p == page })
        }
    }

    /**
     * 同期で、この本の読書位置がほかの端末のもの（この端末で最後に保存したあとに開いた位置）に変わっていたら、
     * そこへ移動するかを聞く。同じページなら聞かずにそのまま
     */
    fun checkRemotePosition() {
        if (loading || remotePosition != null) return
        val b = Library.book(bookId) ?: return
        val loc = b.location ?: return
        if (b.lastReadAt <= savedAt || loc == savedLoc) return
        val at = b.lastReadAt
        pageView.js("gh.pagesOf(${JSONArray(listOf(locJson(loc)))})") { res ->
            val p = runCatching { JSONArray(res).optInt(0, -1) }.getOrDefault(-1)
            if (p < 0 || p == page) {
                savedLoc = loc
                savedAt = at
            } else {
                remotePosition = RemotePosition(p, at, loc)
            }
        }
    }

    /** 「移動する」ならその位置へ（ジャンプ前に戻るで戻れる）。「このまま」なら、この端末の今の位置を新しい位置として保存し直す */
    fun answerRemotePosition(move: Boolean) {
        val r = remotePosition ?: return
        remotePosition = null
        if (move) {
            adopt = r.page to r.location
            jumpTo(r.page)
        } else {
            savePosition(lastLoc)
        }
    }

    private fun parseToc(a: JSONArray?): List<TocEntry> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val e = a.optJSONObject(i) ?: return@mapNotNull null
            TocEntry(e.optString("label"), e.optInt("level", 0), e.optInt("page", -1))
        }.filter { it.label.isNotBlank() }
    }

    // ---- 操作 ----

    private fun onTap(x: Float, markId: String?) {
        if (imagePath != null || markDraft != null) return
        if (menuVisible || panel != null) {
            // メニューを出しているときにマークをタップしたら、そのマークを直す
            val mark = markId?.let { id -> Library.book(bookId)?.marks?.firstOrNull { it.id == id } }
            if (mark != null && panel == null) {
                editMark(mark)
                return
            }
            closeMenu()
            return
        }
        val zones = SettingsStore.state.value.tapZones(vertical)
        val action = when {
            x < 0.3f -> zones[0]
            x > 0.7f -> zones[2]
            else -> zones[1]
        }
        when (action) {
            TapAction.NEXT -> next()
            TapAction.PREV -> prev()
            TapAction.MENU -> menuVisible = true
            TapAction.NONE -> {}
        }
    }

    private fun onSwipe(dx: Float) {
        if (menuVisible || panel != null) {
            closeMenu()
            return
        }
        // 縦書き：指を右へ動かすと次のページ。横書き：指を左へ動かすと次のページ
        val forward = if (vertical) dx > 0 else dx < 0
        if (forward) next() else prev()
    }

    fun closeNote() {
        if (!noteOpen) return
        noteOpen = false
        pageView.js("gh.closeNote()")
    }

    fun closeMenu() {
        // 閉じた時刻をすぐ覚えておく（直後にめくるとき、バーが消えるのを待ってから写しを撮るため）
        if (menuVisible || panel != null) menuHiddenAt = android.os.SystemClock.uptimeMillis()
        menuVisible = false
        panel = null
    }

    fun togglePanel(p: Panel) {
        panel = if (panel == p) null else p
    }

    fun next() = turnBy(1)
    fun prev() = turnBy(-1)

    private fun turnBy(d: Int) {
        if (loading) return
        // 注の欄を出しているときは、欄を閉じるだけ（音量キーやタップでめくろうとしたとき）
        if (noteOpen) {
            closeNote()
            return
        }
        val target = page + d * step
        if (target !in 0 until total) return
        pageView.turn("gh.goTo($target)", if (vertical) d else -d, activity.window)
    }

    /** ページジャンプ（スライダー・目次・しおり）。戻る／進むの履歴に残す */
    fun jumpTo(p: Int) {
        if (p < 0 || total == 0) return
        val target = p.coerceIn(0, total - 1)
        if (target != page) recordHistory(page)
        pageView.js("gh.goTo($target)")
    }

    private fun recordHistory(from: Int) {
        backStack.add(from)
        forwardStack.clear()
    }

    fun goBack() {
        if (backStack.isEmpty()) return
        forwardStack.add(page)
        val p = backStack.removeAt(backStack.lastIndex)
        pageView.js("gh.goTo($p)")
    }

    fun goForward() {
        if (forwardStack.isEmpty()) return
        backStack.add(page)
        val p = forwardStack.removeAt(forwardStack.lastIndex)
        pageView.js("gh.goTo($p)")
    }

    // ---- しおり ----

    fun isPageMarked(bookmarks: List<Bookmark>): Boolean = bookmarks.any { b -> bookmarkPages[b.id]?.let { onScreen(it) } == true }

    fun toggleBookmark() {
        val book = Library.book(bookId) ?: return
        if (loading) return
        val here = book.bookmarks.filter { b -> bookmarkPages[b.id]?.let { onScreen(it) } == true }.map { it.id }.toSet()
        if (here.isNotEmpty()) {
            Library.updateBook(bookId) { b -> b.copy(bookmarks = b.bookmarks.filter { it.id !in here }) }
            return
        }
        pageView.js("gh.snippet()") { res ->
            val o = runCatching { JSONObject(res) }.getOrNull() ?: return@js
            val loc = o.optJSONObject("loc") ?: return@js
            val bm = Bookmark(
                id = Library.newId(),
                location = Location(loc.optInt("spine", 0), loc.optInt("offset", -1)),
                snippet = o.optString("text"),
                createdAt = System.currentTimeMillis(),
            )
            Library.updateBook(bookId) { it.copy(bookmarks = it.bookmarks + bm) }
        }
    }

    fun removeBookmark(id: String) {
        Library.updateBook(bookId) { b -> b.copy(bookmarks = b.bookmarks.filter { it.id != id }) }
    }

    /** しおりが今のレイアウトで何ページ目にあたるかを JS に聞き、ページ上の印も更新する */
    fun refreshBookmarkPages() {
        val book = Library.book(bookId) ?: return
        if (book.bookmarks.isEmpty()) {
            bookmarkPages = emptyMap()
            pageView.js("gh.setMarks([])")
            return
        }
        val locs = JSONArray(book.bookmarks.map { locJson(it.location) })
        pageView.js("gh.pagesOf($locs)") { res ->
            val a = runCatching { JSONArray(res) }.getOrNull() ?: return@js
            val m = book.bookmarks.mapIndexed { i, b -> b.id to a.optInt(i, -1) }.toMap()
            bookmarkPages = m
            pageView.js("gh.setMarks($locs)")
        }
    }

    // ---- 文字選択 ----

    /** メニューを出しているときだけ、長押しで文字を選べるようにする */
    fun setSelectable(on: Boolean) {
        if (!on) selectionActive = false
        selectable = on
        // 選べないときの長押しは何もしない（スマホが振動するだけになるのを防ぐ）
        pageView.webView.isHapticFeedbackEnabled = on
        pageView.js("gh.setSelectable($on)")
    }

    var selectable = false
        private set

    private fun onSelectionAction(action: SelectionAction, finish: () -> Unit) {
        pageView.js("gh.selection()") { res ->
            finish()
            val o = runCatching { JSONObject(res) }.getOrNull()
            pageView.js("gh.clearSelection()")
            if (o == null) return@js
            val text = o.optString("text").trim()
            when (action) {
                SelectionAction.MARK -> {
                    val s = o.optJSONObject("start") ?: return@js
                    val e = o.optJSONObject("end") ?: return@js
                    markDraft = MarkDraft(
                        id = null,
                        start = Location(s.optInt("spine"), s.optInt("offset")),
                        end = Location(e.optInt("spine"), e.optInt("offset")),
                        text = text,
                        style = lastMarkStyle,
                        color = lastMarkColor,
                        note = "",
                    )
                }
                SelectionAction.COPY -> {
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Glowhoo Reader", text))
                }
                SelectionAction.SHARE -> {
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    activity.startActivity(Intent.createChooser(intent, null))
                }
                SelectionAction.SEARCH -> openSearch(text)
                SelectionAction.WEB -> webSearch(text)
            }
        }
    }

    private fun webSearch(text: String) {
        if (text.isBlank()) return
        try {
            activity.startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text))
        } catch (e: ActivityNotFoundException) {
            openExternal("https://www.google.com/search?q=" + Uri.encode(text))
        }
    }

    // ---- マーカー・下線とメモ ----

    /** 新しいマークは、前回選んだ種類と色で始める */
    private var lastMarkStyle = "marker"
    private var lastMarkColor = "yellow"

    fun editMark(m: Mark) {
        markDraft = MarkDraft(m.id, m.start, m.end, m.text, m.style, m.color, m.note)
    }

    fun saveMark(d: MarkDraft) {
        val now = System.currentTimeMillis()
        lastMarkStyle = d.style
        lastMarkColor = d.color
        Library.updateBook(bookId) { b ->
            if (d.id == null) {
                b.copy(marks = b.marks + Mark(Library.newId(), d.start, d.end, d.style, d.color, d.text, d.note.trim(), now, now))
            } else {
                b.copy(marks = b.marks.map {
                    if (it.id == d.id) it.copy(style = d.style, color = d.color, note = d.note.trim(), updatedAt = now) else it
                })
            }
        }
        markDraft = null
    }

    fun deleteMark(id: String) {
        Library.updateBook(bookId) { b -> b.copy(marks = b.marks.filter { it.id != id }) }
        if (markDraft?.id == id) markDraft = null
    }

    /** マークを本文に塗り、今のレイアウトで何ページ目にあたるかを調べる */
    fun refreshMarks() {
        val book = Library.book(bookId) ?: return
        val list = JSONArray(book.marks.map { m ->
            JSONObject().put("id", m.id).put("start", locJson(m.start)).put("end", locJson(m.end))
                .put("style", m.style).put("color", m.color)
        })
        pageView.js("gh.setTextMarks($list)")
        if (book.marks.isEmpty()) {
            markPages = emptyMap()
            return
        }
        val starts = JSONArray(book.marks.map { locJson(it.start) })
        pageView.js("gh.pagesOf($starts)") { res ->
            val a = runCatching { JSONArray(res) }.getOrNull() ?: return@js
            markPages = book.marks.mapIndexed { i, m -> m.id to a.optInt(i, -1) }.toMap()
        }
    }

    // ---- 本の中の検索 ----

    fun openSearch(initial: String = "") {
        closeMenu()
        searchOpen = true
        if (initial.isNotBlank()) runSearch(initial)
    }

    fun runSearch(q: String) {
        searchQuery = q
        searchIndex = -1
        if (q.isBlank()) {
            searchHits = emptyList()
            searchDone = false
            pageView.js("gh.setSearch([], -1)")
            return
        }
        pageView.js("gh.search(${JSONObject.quote(q)})") { res ->
            val a = runCatching { JSONArray(res) }.getOrNull() ?: JSONArray()
            searchHits = (0 until a.length()).mapNotNull { i ->
                val h = a.optJSONObject(i) ?: return@mapNotNull null
                SearchHit(h.optInt("spine"), h.optInt("offset"), h.optInt("len"), h.optString("before"),
                    h.optString("match"), h.optString("after"), h.optInt("page", -1))
            }
            searchDone = true
            paintSearch()
        }
    }

    /** 結果を選んで本文へ移る。そのあとは前後の結果へ移るバーを出す */
    fun openSearchHit(i: Int) {
        val h = searchHits.getOrNull(i) ?: return
        searchIndex = i
        searchOpen = false
        paintSearch()
        jumpTo(h.page)
    }

    fun searchStep(d: Int) {
        if (searchHits.isEmpty()) return
        val i = (searchIndex + d).coerceIn(0, searchHits.lastIndex)
        if (i == searchIndex) return
        searchIndex = i
        paintSearch()
        val p = searchHits[i].page
        if (p != page) pageView.js("gh.goTo($p)")
    }

    fun closeSearch() {
        searchOpen = false
        searchIndex = -1
        searchHits = emptyList()
        searchQuery = ""
        searchDone = false
        pageView.js("gh.setSearch([], -1)")
    }

    private fun paintSearch() {
        val hits = JSONArray(searchHits.map { JSONObject().put("spine", it.spine).put("offset", it.offset).put("len", it.len) })
        pageView.js("gh.setSearch($hits, $searchIndex)")
    }

    /** 表示設定を変えてページの割り方が変わったら、検索結果のページを調べ直す */
    private fun refreshSearchPages() {
        val locs = JSONArray(searchHits.map { JSONObject().put("spine", it.spine).put("offset", it.offset) })
        pageView.js("gh.pagesOf($locs)") { res ->
            val a = runCatching { JSONArray(res) }.getOrNull() ?: return@js
            searchHits = searchHits.mapIndexed { i, h -> h.copy(page = a.optInt(i, h.page)) }
        }
    }

    private fun openExternal(url: String) {
        if (url.isBlank()) return
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Notice.show(activity, "開けるアプリがありません")
        }
    }

    // ---- 前回読んでいたページの画像 ----

    /** 本文を描き終えて画面に出たら、前回のページの画像を外す */
    private fun finishResumeShot() {
        pageView.webView.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                pageView.webView.postOnAnimation {
                    resumeShotDone = true
                    logTime("resume-shot-done")
                    // 消える動き（0.15秒）が済んでから画像を手放す
                    main.postDelayed({ resumeShot = null }, 500)
                }
            }
        })
    }

    /** ページが変わったりメニューを閉じたりしたら、落ち着いたところで今のページを写しておく */
    fun scheduleShot() {
        main.removeCallbacks(shotRunnable)
        main.postDelayed(shotRunnable, SHOT_DELAY_MS)
    }

    /** 本文だけが見えているか（メニュー・パネル・お知らせなどが写り込まないときだけ撮る） */
    private fun canShoot(): Boolean =
        started && !loading && error == null && resumeShot == null &&
            !menuVisible && panel == null && imagePath == null && !selectionActive &&
            markDraft == null && !noteOpen && searchIndex < 0 && !searchOpen && !showInfo && sliderPreview == null &&
            !pageView.isBusy && android.os.SystemClock.uptimeMillis() > Notice.busyUntil

    private fun captureShot() {
        if (!canShoot()) return
        val w = pageView.width
        val h = pageView.height
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        if (w == 0 || h == 0 || w != bounds.width() || h != bounds.height()) return
        val loc = Library.book(bookId)?.location ?: return
        val json = lastSettingsJson ?: return
        val xy = IntArray(2)
        pageView.getLocationInWindow(xy)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(activity.window, Rect(xy[0], xy[1], xy[0] + w, xy[1] + h), bmp, { result ->
                if (result == PixelCopy.SUCCESS && canShoot() && Library.book(bookId)?.location == loc &&
                    json == lastSettingsJson
                ) {
                    lastShot = ResumeShot.Shot(bmp, json, loc, w, h)
                }
            }, main)
        } catch (_: Exception) {
        }
    }

    /** 本を閉じるとき（別のアプリへ移るときも）に、今のページの画像を保存する */
    fun saveShot() {
        main.removeCallbacks(shotRunnable)
        val shot = lastShot ?: return
        lastShot = null
        if (Library.book(bookId)?.location == shot.location) ResumeShot.save(activity, bookId, shot)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        pageView.destroy()
        server.close()
    }

    companion object {
        private const val TAG = "GHReader"
        /** メニューのバーが消えきるまでの時間（ReaderScreen の fadeOut より少し長く） */
        const val MENU_FADE_MS = 110L
        /** ページが落ち着いてから写すまでの時間 */
        private const val SHOT_DELAY_MS = 600L
    }
}

private fun locJson(l: Location): JSONObject = JSONObject().put("spine", l.spine).put("offset", l.offset)

private val LINE_HEIGHTS = listOf(1.5, 1.8, 2.1)
private val MARGINS = listOf(10, 22, 40)
private const val HEADER_SPACE = 20
/** 書名と本文の間を、下の余白より広くあける分 */
private const val HEADER_GAP = 8

private fun cssColor(c: Color): String = String.format("#%06X", c.toArgb() and 0xFFFFFF)

/** 表示設定を、JS（reader.js）に渡す形にする。値が変わると組み直しになる */
fun readerSettingsJson(s: ReaderSettings, vertical: Boolean, topInset: Float): String {
    val theme = ReaderTheme.of(s.theme)
    val font = FontStore.find(s.fontId)
    val mv = MARGINS[s.marginV.coerceIn(0, 2)]
    val mh = MARGINS[s.marginH.coerceIn(0, 2)]
    return JSONObject().apply {
        put("vertical", vertical)
        put("fontUrl", "${BookServer.ORIGIN}/fonts/${BookServer.encodePath(font.path)}")
        put("generic", font.generic)
        put("fontScale", s.fontScale)
        put("lineHeight", LINE_HEIGHTS[s.lineSpacing.coerceIn(0, 2)])
        // 下の余白にも、ステータスバー＋ヘッダーの分を空ける。上は書名と本文が近く見えるので、少しだけ広くする
        val edge = (topInset + HEADER_SPACE + mv).toDouble()
        put("mt", edge + HEADER_GAP)
        put("mb", edge)
        put("ms", mh.toDouble())
        put("insetTop", topInset.toDouble())
        put("bg", cssColor(theme.bg))
        put("fg", cssColor(theme.fg))
        put("showHeader", s.showHeader)
        put("showChapterLeft", s.showChapterLeft)
        put("spread", s.spread)
    }.toString()
}
