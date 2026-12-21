package com.glowhoo.glowhooreader.reader

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import com.glowhoo.glowhooreader.data.FontStore
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * WebView からの読み込みに答える、アプリの中だけの仮のサーバー（https://gh.local/）。
 *   /app/…   読書画面のHTMLとJS（assets/reader）
 *   /fonts/… 本文のフォント
 *   /book/<本ごとの印>/…  EPUB（ZIP）の中のファイル。展開せずにそのまま読む
 * ほかの場所への読み込みはすべて断るので、本の表示でネットワークには出ない。
 */
class BookServer(private val context: Context, bookId: String, epub: File) : Closeable {
    private val zip = ZipFile(epub)
    @Volatile private var closed = false

    /**
     * 本の中のファイルのアドレスの頭（/book/<本ごとの印>/）。
     * WebView は読み込んだファイルをアドレスごとに覚えて使い回すので、本ごとにアドレスを分ける。
     * 分けないと、中のファイル名が同じ本（Calibre で作った EPUB の cover.jpeg など）を続けて開いたとき、
     * 前に開いた本の表紙や本文が出てしまう。EPUB を入れ替えたとき（ダウンロードし直したとき）も印が変わる
     */
    val prefix: String = "/book/" + Integer.toHexString("$bookId:${epub.length()}:${epub.lastModified()}".hashCode()) + "/"
    /** 本の中のファイルのアドレスの頭（https://gh.local/book/<印>/） */
    val base: String get() = ORIGIN + prefix

    fun handle(uri: Uri): WebResourceResponse {
        if (uri.host != HOST) return notFound()
        val path = uri.path ?: return notFound()
        val stream: InputStream? = try {
            when {
                path.startsWith("/app/") -> context.assets.open("reader/" + path.removePrefix("/app/"))
                path.startsWith("/fonts/") -> FontStore.open(context, path.removePrefix("/fonts/"))
                path.startsWith(prefix) -> if (closed) null else zip.getEntry(path.removePrefix(prefix))?.let { zip.getInputStream(it) }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
        if (stream == null) return notFound()
        val mime = mimeType(path)
        val textual = mime.startsWith("text/") || mime.endsWith("xml") || mime.contains("javascript")
        return WebResourceResponse(
            mime,
            if (textual) "utf-8" else null,
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=3600"),
            stream,
        )
    }

    /** ZIPの中のファイルをそのまま読む（挿絵の全画面表示用） */
    fun readBytes(path: String): ByteArray? = try {
        if (closed) null else zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
    } catch (e: Exception) {
        null
    }

    override fun close() {
        closed = true
        try {
            zip.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val HOST = "gh.local"
        const val ORIGIN = "https://gh.local"

        private fun notFound() =
            WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

        fun mimeType(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "xhtml", "xht" -> "application/xhtml+xml"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js" -> "text/javascript"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "ttc" -> "font/collection"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ncx", "xml", "opf" -> "application/xml"
            else -> "application/octet-stream"
        }

        /** ZIPの中のパスを、URLとして使える形にする */
        fun encodePath(path: String): String = path.split('/').joinToString("/") { Uri.encode(it) }
    }
}
