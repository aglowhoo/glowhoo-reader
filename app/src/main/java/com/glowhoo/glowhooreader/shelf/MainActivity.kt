package com.glowhoo.glowhooreader.shelf

import com.glowhoo.glowhooreader.ui.Notice
import com.glowhoo.glowhooreader.ui.WithNotices
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import com.glowhoo.glowhooreader.ui.CoverCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.drive.DriveStore
import com.glowhoo.glowhooreader.reader.ReaderActivity
import com.glowhoo.glowhooreader.ui.GhTheme

/** 起動したとき、表紙の読み込みを待つ長さの上限 */
private const val WARM_WAIT_MS = 500L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // アプリのアイコンから開いたのに、すでにこのアプリの画面（読書画面など）が積まれているときは、
        // 新しい本棚を重ねずに閉じて、前の画面をそのまま見せる。
        // 最初に開いたのがアイコン以外（adb・インストール後の「開く」など）だと、Android がアイコンからの起動を
        // 同じものと見なさず、本棚をもう1つ重ねてしまうため
        if (!isTaskRoot && intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            GhTheme(systemBars = true) { WithNotices {
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                // 本棚の「⋮」の「Google ドライブ」から、ドライブの本の画面だけを開いているとき
                var drivePick by rememberSaveable { mutableStateOf(false) }
                var importRequested by remember { mutableStateOf(false) }
                if (settingsOpen || drivePick) {
                    SettingsScreen(
                        onBack = {
                            settingsOpen = false
                            drivePick = false
                        },
                        onImport = {
                            settingsOpen = false
                            importRequested = true
                        },
                        drivePickOnly = drivePick,
                    )
                } else {
                    ShelfScreen(
                        onOpen = ::openBook,
                        onSettings = { settingsOpen = true },
                        importRequested = importRequested,
                        onImportHandled = { importRequested = false },
                        onDriveAdd = {
                            if (DriveStore.state.value.linked) {
                                drivePick = true
                            } else {
                                // まだつないでいなければ、設定の「Google ドライブとつなぐ」から
                                Notice.show(this, "設定の「Google ドライブとつなぐ」から、先にドライブとつないでください", long = true)
                                settingsOpen = true
                            }
                        },
                    )
                }
            } }
        }
        // 本棚の表紙を読み込み終えるまで（長くても 0.5 秒）起動画面のままにして、仮の表紙が一瞬見えないようにする
        if (!CoverCache.warmed) {
            val start = SystemClock.uptimeMillis()
            val content = findViewById<View>(android.R.id.content)
            content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!CoverCache.warmed && SystemClock.uptimeMillis() - start < WARM_WAIT_MS) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            })
        }
        // 起動したときに、最後に読んでいた本を開く設定（本を閉じれば、この本棚に戻る）
        if (savedInstanceState == null && SettingsStore.state.value.startWithLastBook) {
            Library.state.value.books
                .filter { it.lastReadAt > 0 && !it.isUnread && it.downloaded && Library.epubFile(it.id).isFile }
                .maxByOrNull { it.lastReadAt }
                ?.let { openBook(it.id, false) }
        }
    }

    override fun onResume() {
        super.onResume()
        // ドライブとつないでいれば、アプリを開いたときに同期する（ほかの端末で加えた本は灰色の本として届く）
        com.glowhoo.glowhooreader.drive.SyncManager.syncInBackground()
        // 前に途中で止まったアップロードがあれば続ける
        com.glowhoo.glowhooreader.drive.DriveBox.resumeUploads(retry = true)
    }

    override fun onStop() {
        super.onStop()
        // 本棚を変えてすぐにアプリを離れても、ほかの端末に届くように送っておく
        com.glowhoo.glowhooreader.drive.SyncManager.syncIfEdited()
    }

    private fun openBook(id: String, fromStart: Boolean) {
        startActivity(
            Intent(this, ReaderActivity::class.java)
                .putExtra(ReaderActivity.EXTRA_BOOK_ID, id)
                .putExtra(ReaderActivity.EXTRA_FROM_START, fromStart),
        )
    }
}
