package com.glowhoo.glowhooreader.drive

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Google ドライブとのつながりの設定。
 * linked：ドライブとつないでいるか（許可そのものは Google が持ち、ここには保存しない）
 */
data class DriveConfig(
    val linked: Boolean = false,
    val email: String = "",
    /** 最後に同期できた時刻 */
    val lastSyncAt: Long = 0,
    /** アプリ専用の隠しフォルダにある同期ファイルの id（見つけたら覚えておく） */
    val syncFileId: String = "",
)

object DriveStore {
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(DriveConfig())
    val state: StateFlow<DriveConfig> = _state

    fun init(context: Context) {
        prefs = context.getSharedPreferences("drive", Context.MODE_PRIVATE)
        _state.value = DriveConfig(
            linked = prefs.getBoolean("linked", false),
            email = prefs.getString("email", "") ?: "",
            lastSyncAt = prefs.getLong("lastSyncAt", 0),
            syncFileId = prefs.getString("syncFileId", "") ?: "",
        )
    }

    @Synchronized
    fun update(f: (DriveConfig) -> DriveConfig) {
        val n = f(_state.value)
        if (n == _state.value) return
        _state.value = n
        prefs.edit()
            .putBoolean("linked", n.linked)
            .putString("email", n.email)
            .remove("folderId")
            .remove("folderName")
            .putLong("lastSyncAt", n.lastSyncAt)
            .putString("syncFileId", n.syncFileId)
            .apply()
    }
}
