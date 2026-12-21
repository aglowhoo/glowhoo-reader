package com.glowhoo.glowhooreader.reader

import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView

/** 文字を選んだときのメニューの項目 */
enum class SelectionAction(val id: Int, val label: String) {
    MARK(0x4701, "ハイライト"),
    COPY(0x4702, "コピー"),
    SHARE(0x4703, "共有"),
    SEARCH(0x4704, "本文検索"),
    WEB(0x4705, "Web検索");

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id }
    }
}

/**
 * 文字を選んだときに出る Android 標準のメニュー（コピー・共有・すべて選択など）を、
 * このアプリの項目に置き換えた WebView。
 */
class GhWebView(context: Context) : WebView(context) {
    /**
     * 項目が押されたとき。finish を呼ぶとメニューが閉じる。
     * 選んでいる文字を JS で読み取る前にメニューを閉じると選択が消えるので、読み取ってから呼ぶ
     */
    var onSelectionAction: ((SelectionAction, finish: () -> Unit) -> Unit)? = null

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionMode(wrap(callback), type)

    override fun startActionMode(callback: ActionMode.Callback): ActionMode? =
        super.startActionMode(wrap(callback))

    private fun wrap(cb: ActionMode.Callback): ActionMode.Callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            cb.onCreateActionMode(mode, menu)
            fill(menu)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            cb.onPrepareActionMode(mode, menu)
            fill(menu)
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val action = SelectionAction.of(item.itemId) ?: return cb.onActionItemClicked(mode, item)
            val handler = onSelectionAction
            if (handler == null) mode.finish() else handler(action) { mode.finish() }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) = cb.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            // メニューを選んだ文字のそばに出すため、元の位置の計算をそのまま使う
            if (cb is ActionMode.Callback2) cb.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
    }

    private fun fill(menu: Menu) {
        menu.clear()
        SelectionAction.entries.forEachIndexed { i, a ->
            menu.add(Menu.NONE, a.id, i, a.label).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
    }
}
