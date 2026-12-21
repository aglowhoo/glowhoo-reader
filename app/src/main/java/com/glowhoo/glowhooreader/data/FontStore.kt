package com.glowhoo.glowhooreader.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream

/**
 * 本文のフォント。
 * path は読書画面の内部サーバーで配る場所（/fonts/<path>）。
 * 同梱フォントが無いときや字が足りないときは、generic（端末のNoto Serif/Sans CJK）で表示する。
 */
data class FontChoice(
    val id: String,
    val label: String,
    val note: String,
    val path: String,
    val generic: String,
    val custom: Boolean,
)

object FontStore {
    private lateinit var dir: File

    val builtIn = listOf(
        FontChoice("mincho", "しっぽり明朝", "明朝（足りない字は Noto Serif JP）", "asset/ShipporiMincho-Regular.ttf", "serif", false),
        FontChoice("gothic", "Zen Kaku Gothic New", "ゴシック（足りない字は Noto Sans JP）", "asset/ZenKakuGothicNew-Regular.ttf", "sans-serif", false),
    )

    private val _custom = MutableStateFlow<List<FontChoice>>(emptyList())
    val custom: StateFlow<List<FontChoice>> = _custom

    private val extensions = setOf("ttf", "otf", "ttc")

    fun init(context: Context) {
        dir = File(context.filesDir, "fonts").apply { mkdirs() }
        refresh()
    }

    private fun refresh() {
        _custom.value = (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension.lowercase() in extensions }
            .sortedBy { it.name.lowercase() }
            .map { FontChoice("custom:${it.name}", it.nameWithoutExtension, "読み込んだフォント", "user/${it.name}", "serif", true) }
    }

    fun find(id: String): FontChoice = (builtIn + _custom.value).firstOrNull { it.id == id } ?: builtIn[0]

    fun import(context: Context, uri: Uri): Result<FontChoice> = runCatching {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: throw IllegalArgumentException("ファイル名が分かりません")
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val ext = safe.substringAfterLast('.', "").lowercase()
        require(ext in extensions) { "TTF・OTFのファイルを選んでください" }
        val out = File(dir, safe)
        context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            ?: throw IllegalStateException("ファイルを開けません")
        refresh()
        find("custom:$safe")
    }

    /** 読み込んだフォントのファイル（同梱フォントは null） */
    fun file(f: FontChoice): File? =
        if (f.custom) File(dir, f.path.removePrefix("user/")).takeIf { it.isFile } else null

    fun delete(id: String) {
        val f = _custom.value.firstOrNull { it.id == id } ?: return
        File(dir, f.path.removePrefix("user/")).delete()
        refresh()
    }

    /** 内部サーバーから呼ばれる。path は "asset/…" か "user/…" */
    fun open(context: Context, path: String): InputStream? {
        val name = path.substringAfter('/')
        if (name.isEmpty() || name.contains('/') || name.contains("..")) return null
        return when {
            path.startsWith("asset/") -> runCatching { context.assets.open("fonts/$name") }.getOrNull()
            path.startsWith("user/") -> File(dir, name).takeIf { it.isFile }?.inputStream()
            else -> null
        }
    }
}
