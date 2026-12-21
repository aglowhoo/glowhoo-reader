package com.glowhoo.glowhooreader

import android.app.Application
import com.glowhoo.glowhooreader.data.FontStore
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.SettingsStore

class GlowhooApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        SettingsStore.init(this)
        FontStore.init(this)
        com.glowhoo.glowhooreader.ui.CoverCache.init(this)
        // 今の本棚の表紙を先に読み込んでおく（本棚はこれが済むまで起動画面のまま待つ）
        Thread { com.glowhoo.glowhooreader.ui.CoverCache.warmUp(Library.state.value) }.start()
        com.glowhoo.glowhooreader.ui.initFonts(assets)
        com.glowhoo.glowhooreader.shelf.Wood.init(this)
        com.glowhoo.glowhooreader.epub.BookImporter.refreshAuthorsOnce(this)
        // 第3段階：Google ドライブの本と同期
        com.glowhoo.glowhooreader.drive.DriveStore.init(this)
        com.glowhoo.glowhooreader.drive.DriveLibrary.init(this)
        com.glowhoo.glowhooreader.drive.DriveBox.init(this)
        com.glowhoo.glowhooreader.drive.DriveExport.init(this)
        com.glowhoo.glowhooreader.drive.SyncManager.init(this)
    }
}
