package com.glowhoo.glowhooreader.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.LibraryState
import java.util.concurrent.ConcurrentHashMap

/** 本棚に並べる表紙の縮小画像と、表紙の縦横の比 */
object CoverCache {
    private val cache = LruCache<String, ImageBitmap>(80)
    // 表紙の縦横の比（幅÷高さ）。表紙を読み込む前から本棚の並びを決められるよう、端末に覚えておく
    private val ratios = ConcurrentHashMap<String, Float>()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("cover_ratio", Context.MODE_PRIVATE)
    }

    fun clear() = cache.evictAll()

    /** 起動したときの表紙の読み込みが済んだか（済むまで、本棚は起動画面のまま待つ） */
    @Volatile
    var warmed = false
        private set

    /**
     * 起動してすぐ見える本棚（今の本棚）の表紙を、本棚を描く前に読み込んでおく。
     * 描いてから読み込むと、読み終えるまでのあいだ仮の表紙が一瞬見えるため。段の上から、並びの順に limit 冊まで
     */
    fun warmUp(state: LibraryState, limit: Int = 60) {
        try {
            val shelf = Library.allShelves(state).firstOrNull { it.id == state.currentShelfId } ?: Library.unsortedShelf
            shelf.rows
                .flatMap { r -> state.books.filter { it.rowId == r.id }.sortedWith(Library.shelfOrder) }
                .take(limit)
                .forEach { runCatching { load(it) } }
        } finally {
            warmed = true
        }
    }

    private fun key(book: Book) = "${book.id}:${book.coverVersion}"

    /** もう読み込んである表紙。なければ null（ファイルは読まない） */
    fun peek(book: Book): ImageBitmap? = if (book.hasCover) cache.get(key(book)) else null

    /** 表紙の縦横の比（幅÷高さ）。表紙がない・まだ一度も読み込んでいなければ null */
    fun ratio(book: Book): Float? {
        if (!book.hasCover) return null
        val k = key(book)
        ratios[k]?.let { return it }
        val r = prefs?.getFloat(k, 0f) ?: 0f
        return if (r > 0f) r.also { ratios[k] = it } else null
    }

    fun load(book: Book): ImageBitmap? {
        if (!book.hasCover) return null
        val key = key(book)
        cache.get(key)?.let { return it }
        val f = Library.coverFile(book.id)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val r = bounds.outWidth.toFloat() / bounds.outHeight
            if (ratios[key] != r) {
                ratios[key] = r
                prefs?.edit()?.putFloat(key, r)?.apply()
            }
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 360) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return bmp.asImageBitmap().also { cache.put(key, it) }
    }
}

fun formatSize(bytes: Long): String =
    if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)}KB"
    else if (bytes < 1024 * 1024 * 1024) String.format("%.2fMB", bytes / 1024.0 / 1024.0)
    else String.format("%.2fGB", bytes / 1024.0 / 1024.0 / 1024.0)
