package com.glowhoo.glowhooreader.epub

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/** 端末内のEPUBをアプリの中にコピーして、本棚に置ける Book を作る */
object BookImporter {

    fun import(context: Context, uri: Uri, rowId: String): Book {
        val id = Library.newId()
        val dir = Library.bookDir(id).apply { mkdirs() }
        try {
            val dest = Library.epubFile(id)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("ファイルを開けません")
            val fileName = displayName(context, uri) ?: "book.epub"

            val (pkg, hasCover, vertical) = try {
                ZipFile(dest).use { zip ->
                    val pkg = EpubParser.parse(zip)
                    val hasCover = pkg.coverPath?.let { extractEntry(zip, it, Library.coverFile(id)) } ?: false
                    Triple(pkg, hasCover, detectVertical(zip, pkg))
                }
            } catch (e: java.util.zip.ZipException) {
                throw EpubException("「$fileName」はEPUBとして開けませんでした")
            }

            val now = System.currentTimeMillis()
            return Book(
                id = id,
                title = pkg.title.ifBlank { fileName.substringBeforeLast('.') },
                author = pkg.creators.joinToString("、"),
                publisher = pkg.publisher,
                language = pkg.language,
                fileName = fileName,
                fileSize = dest.length(),
                rowId = rowId,
                source = "local",
                addedAt = now,
                lastReadAt = 0,
                progress = 0f,
                location = null,
                direction = "auto",
                detectedVertical = vertical,
                hasCover = hasCover,
                coverVersion = 0,
                bookmarks = emptyList(),
            )
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /**
     * 端末にある本の著者を、本の中の情報から入れ直す。2.2 より前は、イラストレーターなども著者に入れていたため。
     * アプリを更新したあとに1回だけ行う
     */
    fun refreshAuthorsOnce(context: Context) {
        val prefs = context.getSharedPreferences("migrations", Context.MODE_PRIVATE)
        if (prefs.getBoolean("authors", false)) return
        thread {
            val authors = HashMap<String, String>()
            Library.state.value.books.forEach { b ->
                val file = Library.epubFile(b.id)
                if (!file.exists()) return@forEach
                try {
                    val author = ZipFile(file).use { EpubParser.parse(it) }.creators.joinToString("、")
                    if (author.isNotBlank()) authors[b.id] = author
                } catch (e: Exception) {
                    Log.w("BookImporter", "author not refreshed: ${b.fileName}", e)
                }
            }
            Library.update { s -> s.copy(books = s.books.map { b -> authors[b.id]?.let { b.copy(author = it) } ?: b }) }
            prefs.edit().putBoolean("authors", true).apply()
        }
    }

    /**
     * ドライブからダウンロードし終えた本を調べて、題名・縦書きかどうか・表紙などを入れ直す。
     * 表紙は、まだ持っていなければ本の中から取り出す
     */
    fun inspectDownloaded(book: Book): Book {
        val file = Library.epubFile(book.id)
        return ZipFile(file).use { zip ->
            val pkg = EpubParser.parse(zip)
            val newCover = !book.hasCover && (pkg.coverPath?.let { extractEntry(zip, it, Library.coverFile(book.id)) } ?: false)
            book.copy(
                title = pkg.title.ifBlank { book.title },
                author = pkg.creators.joinToString("、").ifBlank { book.author },
                publisher = pkg.publisher.ifBlank { book.publisher },
                language = pkg.language.ifBlank { book.language },
                fileSize = file.length(),
                detectedVertical = detectVertical(zip, pkg),
                hasCover = book.hasCover || newCover,
                coverVersion = if (newCover) book.coverVersion + 1 else book.coverVersion,
                downloaded = true,
            )
        }
    }

    /** 「表紙画像の再取得」 */
    fun refetchCover(book: Book): Boolean = try {
        ZipFile(Library.epubFile(book.id)).use { zip ->
            val pkg = EpubParser.parse(zip)
            pkg.coverPath?.let { extractEntry(zip, it, Library.coverFile(book.id)) } ?: false
        }
    } catch (e: Exception) {
        false
    }

    /** 表紙を out に書き出す。登録されているのが SVG なら、中に埋め込んだ絵を書き出す（EpubParser.readCover） */
    private fun extractEntry(zip: ZipFile, path: String, out: File): Boolean {
        val data = EpubParser.readCover(path) { p -> zip.getEntry(p)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } } ?: return false
        out.writeBytes(data)
        return data.isNotEmpty()
    }

    /** 縦書きかどうか：spine が rtl か、CSS・本文に vertical-rl があれば縦書き */
    private fun detectVertical(zip: ZipFile, pkg: EpubPackage): Boolean {
        if (pkg.pageProgression == "rtl") return true
        if (pkg.pageProgression == "ltr") return false
        val candidates = pkg.manifest.values.filter { it.mediaType == "text/css" }.map { it.path } + pkg.spine.take(2)
        for (path in candidates) {
            val entry = zip.getEntry(path) ?: continue
            val head = zip.getInputStream(entry).use { input ->
                val buf = ByteArray(256 * 1024)
                val n = input.read(buf).coerceAtLeast(0)
                String(buf, 0, n, Charsets.UTF_8)
            }
            if (head.contains("vertical-rl")) return true
        }
        return false
    }

    fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}
