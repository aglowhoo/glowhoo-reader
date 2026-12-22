package com.glowhoo.glowhooreader.reader

import com.glowhoo.glowhooreader.ui.Notice
import com.glowhoo.glowhooreader.ui.WithNotices
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.epub.BookMeta
import com.glowhoo.glowhooreader.ui.GhTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReaderActivity : ComponentActivity() {
    private var controller: ReaderController? = null
    private var rotateAsk: RotateAsk? = null
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        val book = intent.getStringExtra(EXTRA_BOOK_ID)?.let { Library.book(it) }
        val file = book?.let { Library.epubFile(it.id) }
        if (book == null || file == null || !file.exists()) {
            Notice.show(this, "本のファイルが見つかりません", long = true)
            finish()
            return
        }
        val c = try {
            ReaderController(this, book.id, fromStart = intent.getBooleanExtra(EXTRA_FROM_START, false))
        } catch (e: Exception) {
            Notice.show(this, "本を開けませんでした：${e.message}", long = true)
            finish()
            return
        }
        controller = c
        val rotate = RotateAsk(this)
        rotateAsk = rotate

        // 読書画面を開いている間に、同期でほかの端末の読書位置が届いたら、移動するかを聞く
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { Library.state.collect { c.checkRemotePosition() } }
        }

        lifecycleScope.launch {
            // 一度開いた本は、覚えておいた中身の一覧を使う（OPF と挿絵を読み直さない）
            val result = withContext(Dispatchers.IO) { runCatching { BookMeta.load(book.id, file) } }
            result.onSuccess { meta ->
                c.logTime("opf")
                c.meta = meta
            }.onFailure {
                c.error = "EPUBを開けませんでした：${it.message}"
                c.loading = false
            }
        }

        setContent {
            GhTheme { WithNotices { ReaderScreen(c, rotate, onClose = { finish() }) } }
        }
    }

    /** 音量ボタンでページを送る設定のとき、音量は変えずにページを送る */
    private fun volumeTurn(keyCode: Int): Boolean? {
        val mode = SettingsStore.state.value.volumeKeys
        if (mode == "off" || controller == null) return null
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return null
        return (keyCode == KeyEvent.KEYCODE_VOLUME_UP) == (mode == "upNext")
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val next = volumeTurn(keyCode) ?: return super.onKeyDown(keyCode, event)
        val c = controller!!
        if (event.repeatCount == 0 && !c.menuVisible && c.panel == null && c.markDraft == null) {
            if (next) c.next() else c.prev()
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        volumeTurn(keyCode) ?: return super.onKeyUp(keyCode, event)
        return true
    }

    override fun onResume() {
        super.onResume()
        // 読書画面のまま離れたアプリに戻ってきたときも、ほかの端末での変更を受け取る（はじめて開いたときは本棚で同期したばかり）
        if (resumedOnce) com.glowhoo.glowhooreader.drive.SyncManager.syncInBackground()
        resumedOnce = true
    }

    override fun onStart() {
        super.onStart()
        rotateAsk?.start()
    }

    override fun onStop() {
        super.onStop()
        rotateAsk?.stop()
        // 次に開いたときにすぐ見せる、今のページの画像を保存する
        controller?.saveShot()
        // 本を閉じたり別のアプリへ移ったりしたら、読書位置などをすぐ同期する
        com.glowhoo.glowhooreader.drive.SyncManager.syncInBackground()
    }

    override fun onDestroy() {
        controller?.destroy()
        controller = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BOOK_ID = "bookId"
        const val EXTRA_FROM_START = "fromStart"
    }
}
