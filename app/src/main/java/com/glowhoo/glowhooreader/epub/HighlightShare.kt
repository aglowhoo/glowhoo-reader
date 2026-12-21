package com.glowhoo.glowhooreader.epub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.ZipFile

/** ハイライトの書き出しを、共有やコピーで渡す。読書画面の目次パネルと、本棚の「本の操作」から使う */
object HighlightShare {

    /** その本のハイライトを書き出した文。目次が読めないときは、章の名前なしで書き出す */
    suspend fun text(book: Book): String = withContext(Dispatchers.IO) {
        val chapters = try {
            ZipFile(Library.epubFile(book.id)).use { TocReader.read(it) }
        } catch (e: Exception) {
            Log.w("HighlightShare", "目次を読めませんでした", e)
            emptyList()
        }
        HighlightExport.format(book.title, book.author, book.marks, chapters)
    }

    /** Android の共有画面に、文字として渡す */
    fun share(context: Context, book: Book, text: String) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, book.title)
            .putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, null))
    }

    /** コピーする。知らせはアプリからは出さない（Android 13 以上は Android 自身が確認を出す。文字選択のコピーと同じ） */
    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Glowhoo Reader", text))
    }
}
