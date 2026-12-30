package com.glowhoo.glowhooreader.reader

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs

/** JS（reader.js）からアプリへの通知。JS側は GHNative.post(event, json) で呼ぶ */
class ReaderBridge(private val handler: (String, String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun post(event: String, data: String) {
        main.post { handler(event, data) }
    }
}

/** 指でページをめくるときに、読書画面に問い合わせる */
interface DragHost {
    /** 指を fingerDir（+1 右へ／-1 左へ）に動かしたときに行くページ。めくれないときは null */
    fun dragTarget(fingerDir: Int): Int?
    fun currentPage(): Int
    /** 画面の写しを撮るまでに待つ時間。メニューを閉じた直後は、消えかけのバーが写り込まないよう少し待つ */
    fun snapshotDelayMs(): Long = 0L
    /** 指を置いてから、この時間のうちに横へ動かし始めたらページをめくる（それより遅いのは長押しとみなす） */
    fun swipeWindowMs(): Long = 600L
}

/**
 * 本文を表示する WebView と、ページ送りのスライドに使う「今のページの写し」を重ねたビュー。
 *
 * タップでのスライド：
 *   1. 今の画面を PixelCopy で写し取り、WebView の上にかぶせる
 *   2. WebView を次のページへ切り替える（見えているのは写しのまま）
 *   3. 描画が済んだら、写しを外へ、WebView を反対側から滑り込ませる
 * 指でのドラッグ：
 *   横に動かし始めた時点で写しを作り、写しは指に合わせて動かす。
 *   WebView は行き先のページに切り替えて、反対側の画面の外から写しの隣について来させる。
 *   指を離したとき、3割以上動かしたか勢いよく払ったらめくり、そうでなければ元に戻す。
 * フェード（fade）のとき：
 *   写しを動かす代わりに薄くしていき、下の次のページを見せる。
 *   指で払ったときは指についていかず、離したところでタップと同じように切り替える。
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class PageView(context: Context, private val server: BookServer, bridge: ReaderBridge) : FrameLayout(context) {
    val webView = GhWebView(context)
    private val overlay = ImageView(context)
    /**
     * 指でめくるとき、次のページを描き終えるまで WebView を隠しておく幕（ページの地の色）。
     * 隠さないと、めくり始めに「元のページ → 絵の抜けた描きかけのページ → 次のページ」と一瞬ずつ見えて、ちらつく
     */
    private val curtain = android.view.View(context)
    private var snapshot: Bitmap? = null
    private var busy = false
    /** ページをめくる動きの最中か */
    val isBusy: Boolean get() = busy
    private val main = Handler(Looper.getMainLooper())
    var onReady: (() -> Unit)? = null
    var dragHost: DragHost? = null
    var window: Window? = null
    /** ページ送りをフェードにする（false ならスライド） */
    var fade = false

    // ---- ドラッグの状態 ----
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var refused = false
    private var dragging = false
    /** 今の指の動きでは、ページをめくらないようにする（長押しを使ったあと） */
    fun ignoreSwipe() {
        refused = true
    }

    /** フェードで払っている最中。離すまで何も動かさない */
    private var fadeSwipe = false
    private var dragReady = false
    private var dragDir = 0
    private var dragOrigin = 0
    private var lastDx = 0f
    private var pendingRelease: Float? = null
    /** 指でめくるとき、次のページを描き終えたか */
    private var targetDrawn = false
    /** めくりの動きが終わったが、次のページをまだ描き終えていないので、描き終えたら片付ける */
    private var finishWhenDrawn = false
    private var dragSeq = 0
    private var velocity: VelocityTracker? = null

    init {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        webView.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = OVER_SCROLL_NEVER
        webView.addJavascriptInterface(bridge, "GHNative")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                server.handle(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun onPageFinished(view: WebView, url: String) {
                onReady?.invoke()
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                Log.d(TAG, "${m.message()} @${m.sourceId()}:${m.lineNumber()}")
                return true
            }
        }
        overlay.scaleType = ImageView.ScaleType.FIT_XY
        overlay.visibility = GONE
        curtain.visibility = GONE
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(curtain, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun load() = webView.loadUrl("${BookServer.ORIGIN}/app/reader.html")

    fun setPageColor(color: Int) {
        setBackgroundColor(color)
        webView.setBackgroundColor(color)
        curtain.setBackgroundColor(color)
    }

    fun js(code: String, callback: ((String) -> Unit)? = null) {
        webView.evaluateJavascript(code) { callback?.invoke(it ?: "null") }
    }

    /**
     * code（ページを切り替えるJS）を実行しながら、スライドまたはフェードでめくる。
     * contentDir は中身が動く向き：+1 なら右へ（縦書きの次ページ）、-1 なら左へ（横書きの次ページ）。
     */
    fun turn(code: String, contentDir: Int, window: Window) {
        if (busy) return
        val w = width
        val h = height
        if (w == 0 || h == 0) {
            js(code)
            return
        }
        busy = true
        val delay = dragHost?.snapshotDelayMs() ?: 0L
        if (delay > 0) main.postDelayed({ capturedTurn(code, contentDir, window, w, h) }, delay)
        else capturedTurn(code, contentDir, window, w, h)
    }

    private fun capturedTurn(code: String, contentDir: Int, window: Window, w: Int, h: Int) {
        val bmp = snapshot?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { snapshot = it }
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val safety = Runnable { finishTurn() }
        main.postDelayed(safety, 1500)
        try {
            PixelCopy.request(window, Rect(loc[0], loc[1], loc[0] + w, loc[1] + h), bmp, { result ->
                if (result != PixelCopy.SUCCESS) {
                    main.removeCallbacks(safety)
                    finishTurn()
                    js(code)
                    return@request
                }
                overlay.setImageBitmap(bmp)
                overlay.translationX = 0f
                overlay.visibility = VISIBLE
                js(code) {
                    webView.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            main.removeCallbacks(safety)
                            if (fade) {
                                overlay.animate().alpha(0f).setDuration(DURATION)
                                    .setInterpolator(LinearInterpolator())
                                    .withEndAction { finishTurn() }.start()
                                return
                            }
                            val dist = contentDir * w.toFloat()
                            webView.translationX = -dist
                            overlay.animate().translationX(dist).setDuration(DURATION)
                                .setInterpolator(DecelerateInterpolator(1.5f)).start()
                            webView.animate().translationX(0f).setDuration(DURATION)
                                .setInterpolator(DecelerateInterpolator(1.5f))
                                .withEndAction { finishTurn() }.start()
                        }
                    })
                }
            }, main)
        } catch (e: Exception) {
            main.removeCallbacks(safety)
            finishTurn()
            js(code)
        }
    }

    // ---------------------------------------------------------------- 指に合わせたページめくり

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                downTime = ev.eventTime
                refused = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!refused && !busy && abs(dx) > slop && abs(dx) > abs(dy) * 1.3f &&
                    ev.eventTime - downTime < (dragHost?.swipeWindowMs() ?: 600L)
                ) {
                    if (startDrag(dx)) return true
                    refused = true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.recycle()
                velocity = null
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (fadeSwipe) {
            velocity?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_UP -> endFadeSwipe(ev.x - downX)
                MotionEvent.ACTION_CANCEL -> fadeSwipe = false
            }
            return true
        }
        if (!dragging) return false
        velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                lastDx = ev.x - downX
                applyDrag(lastDx)
            }
            MotionEvent.ACTION_UP -> {
                val v = velocity
                v?.computeCurrentVelocity(1000)
                endDrag(lastDx, v?.xVelocity ?: 0f, cancel = false)
            }
            MotionEvent.ACTION_CANCEL -> endDrag(lastDx, 0f, cancel = true)
        }
        return true
    }

    private fun startDrag(dx: Float): Boolean {
        val host = dragHost ?: return false
        val win = window ?: return false
        val w = width
        val h = height
        if (w == 0 || h == 0) return false
        val dir = if (dx > 0) 1 else -1
        val target = host.dragTarget(dir) ?: return false
        if (fade) {
            dragDir = dir
            fadeSwipe = true
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        dragging = true
        dragReady = false
        dragDir = dir
        dragOrigin = host.currentPage()
        lastDx = dx
        pendingRelease = null
        busy = true
        parent?.requestDisallowInterceptTouchEvent(true)

        val delay = host.snapshotDelayMs()
        if (delay > 0) main.postDelayed({ if (dragging) captureDrag(win, w, h, target) else finishTurn() }, delay)
        else captureDrag(win, w, h, target)
        return true
    }

    /** フェードで払い終えたとき。払い始めた所の近くまで戻したり、逆へ払ったりしたときは、めくらない */
    private fun endFadeSwipe(dx: Float) {
        fadeSwipe = false
        velocity?.computeCurrentVelocity(1000)
        val vx = velocity?.xVelocity ?: 0f
        if (dx * dragDir < slop || vx * dragDir < -FLING_VELOCITY) return
        val win = window ?: return
        val target = dragHost?.dragTarget(dragDir) ?: return
        turn("gh.goTo($target)", dragDir, win)
    }

    private fun captureDrag(win: Window, w: Int, h: Int, target: Int) {
        val bmp = snapshot?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { snapshot = it }
        val loc = IntArray(2)
        getLocationInWindow(loc)
        try {
            PixelCopy.request(win, Rect(loc[0], loc[1], loc[0] + w, loc[1] + h), bmp, { result ->
                if (result != PixelCopy.SUCCESS || !dragging) {
                    dragging = false
                    finishTurn()
                    return@request
                }
                overlay.setImageBitmap(bmp)
                overlay.visibility = VISIBLE
                // 次のページを描き終えるまでは、指で開いた側に地の色だけを見せる
                curtain.translationX = 0f
                curtain.visibility = VISIBLE
                targetDrawn = false
                finishWhenDrawn = false
                val seq = ++dragSeq
                dragReady = true
                applyDrag(lastDx)
                js("gh.goTo($target)") {
                    webView.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            // 描き終えたことが画面に反映される次のコマで幕を外す
                            webView.postOnAnimation {
                                if (seq != dragSeq) return@postOnAnimation // 前のめくりの知らせは使わない
                                targetDrawn = true
                                curtain.visibility = GONE
                                if (finishWhenDrawn) finishTurn()
                            }
                        }
                    })
                }
                pendingRelease?.let { vx -> endDrag(lastDx, vx, cancel = false) }
            }, main)
        } catch (e: Exception) {
            dragging = false
            finishTurn()
        }
    }

    private fun applyDrag(rawDx: Float) {
        if (!dragReady) return
        val w = width.toFloat()
        val dx = if (dragDir > 0) rawDx.coerceIn(0f, w) else rawDx.coerceIn(-w, 0f)
        overlay.translationX = dx
        webView.translationX = dx - dragDir * w
    }

    private fun endDrag(rawDx: Float, vx: Float, cancel: Boolean) {
        if (!dragging) return
        if (!dragReady) {
            // 写しができる前に指が離れた。できしだい続きを行う
            if (cancel) {
                dragging = false
            } else {
                pendingRelease = vx
            }
            return
        }
        dragging = false
        dragReady = false
        pendingRelease = null
        val w = width.toFloat()
        val dx = if (dragDir > 0) rawDx.coerceIn(0f, w) else rawDx.coerceIn(-w, 0f)
        val flingForward = vx * dragDir > FLING_VELOCITY
        val flingBack = vx * dragDir < -FLING_VELOCITY
        val commit = !cancel && !flingBack && (abs(dx) > w * 0.3f || flingForward)
        val remaining = if (commit) 1f - abs(dx) / w else abs(dx) / w
        val duration = (DURATION * remaining).toLong().coerceIn(90L, DURATION)
        val interp = DecelerateInterpolator(1.5f)
        if (commit) {
            overlay.animate().translationX(dragDir * w).setDuration(duration).setInterpolator(interp).start()
            webView.animate().translationX(0f).setDuration(duration).setInterpolator(interp)
                .withEndAction {
                    // 次のページをまだ描き終えていなければ、幕をかけたまま待つ。
                    // ここで幕を外すと、切り替え前の元のページが一瞬見えてしまう
                    // （メニューを閉じた直後などで、ページの切り替えが遅れたとき）
                    if (targetDrawn) {
                        finishTurn()
                    } else {
                        finishWhenDrawn = true
                        main.postDelayed({ if (finishWhenDrawn) finishTurn() }, 1500)
                    }
                }.start()
        } else {
            val origin = dragOrigin
            overlay.animate().translationX(0f).setDuration(duration).setInterpolator(interp).start()
            webView.animate().translationX(-dragDir * w).setDuration(duration).setInterpolator(interp)
                .withEndAction {
                    // 写しで覆ったまま元のページに戻し、描き終わってから写しを外す。
                    // WebView が画面の外にあるままだと Android は描かないので、元のページが描かれないまま
                    // 写しを外すことになり、絵の抜けたページが2コマ見えていた。先に写しの下へ戻して描かせる
                    webView.translationX = 0f
                    curtain.visibility = GONE
                    js("gh.goTo($origin)") {
                        webView.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                // 絵の描き込みが画面に出るまで、念のためもう2コマ待つ
                                webView.postOnAnimation { webView.postOnAnimation { finishTurn() } }
                            }
                        })
                    }
                }.start()
        }
    }

    private fun finishTurn() {
        finishWhenDrawn = false
        overlay.animate().cancel()
        webView.animate().cancel()
        overlay.visibility = GONE
        overlay.setImageDrawable(null)
        overlay.translationX = 0f
        overlay.alpha = 1f
        curtain.visibility = GONE
        webView.translationX = 0f
        // 指で引いてめくると、画面の外にあるあいだに描いた所が抜けたまま残ることがある（右端のしおりの印など）。
        // 元の位置に収まったところで、必ず描き直す
        webView.invalidate()
        busy = false
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        webView.stopLoading()
        webView.destroy()
    }

    companion object {
        private const val TAG = "GHReader"
        private const val DURATION = 240L
        private const val FLING_VELOCITY = 900f
    }
}
