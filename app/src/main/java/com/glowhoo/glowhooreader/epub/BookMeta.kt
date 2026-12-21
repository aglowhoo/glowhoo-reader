package com.glowhoo.glowhooreader.epub

import com.glowhoo.glowhooreader.data.Library
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * 読書画面を始めるのに要る、EPUB の中身の一覧（本文の並び・目次のファイル・挿絵の大きさ）。
 * 一度開いた本は本のフォルダに meta.json として覚えておき、次に開くときは EPUB の OPF を読み直さない。
 * EPUB ファイルの大きさか更新時刻が変わったら（ダウンロードし直したときなど）、読み直す
 */
data class BookMeta(
    /** 読む順に並べた本文（XHTML）のZIP内パス */
    val spine: List<String>,
    val navPath: String?,
    val ncxPath: String?,
    /** 挿絵のZIP内パス → (幅, 高さ) */
    val imageSizes: Map<String, Pair<Int, Int>>,
) {
    companion object {
        private const val VERSION = 1

        private fun file(bookId: String) = File(Library.bookDir(bookId), "meta.json")

        /** 覚えてあればそれを、なければ EPUB を読んで作り、覚えておく。IO スレッドで呼ぶ */
        fun load(bookId: String, epub: File): BookMeta {
            val stamp = "${epub.length()}:${epub.lastModified()}"
            readCache(bookId, stamp)?.let { return it }
            val meta = ZipFile(epub).use { zip ->
                val pkg = EpubParser.parse(zip)
                BookMeta(pkg.spine, pkg.navPath, pkg.ncxPath, EpubParser.imageSizes(zip, pkg))
            }
            writeCache(bookId, stamp, meta)
            return meta
        }

        private fun readCache(bookId: String, stamp: String): BookMeta? = try {
            val f = file(bookId)
            if (!f.exists()) null
            else {
                val o = JSONObject(f.readText())
                if (o.optInt("version") != VERSION || o.optString("stamp") != stamp) null
                else {
                    val sp = o.getJSONArray("spine")
                    val sizes = o.getJSONObject("imageSizes")
                    BookMeta(
                        spine = List(sp.length()) { sp.getString(it) },
                        navPath = o.optString("nav").ifEmpty { null },
                        ncxPath = o.optString("ncx").ifEmpty { null },
                        imageSizes = sizes.keys().asSequence().associateWith { k ->
                            val a = sizes.getJSONArray(k)
                            a.getInt(0) to a.getInt(1)
                        },
                    ).takeIf { it.spine.isNotEmpty() }
                }
            }
        } catch (e: Exception) {
            null
        }

        private fun writeCache(bookId: String, stamp: String, m: BookMeta) {
            try {
                val o = JSONObject().apply {
                    put("version", VERSION)
                    put("stamp", stamp)
                    put("spine", JSONArray(m.spine))
                    put("nav", m.navPath ?: "")
                    put("ncx", m.ncxPath ?: "")
                    put("imageSizes", JSONObject().apply {
                        m.imageSizes.forEach { (path, wh) -> put(path, JSONArray(listOf(wh.first, wh.second))) }
                    })
                }
                val f = file(bookId)
                val tmp = File(f.parentFile, "meta.json.tmp")
                tmp.writeText(o.toString())
                tmp.renameTo(f)
            } catch (_: Exception) {
                // 覚えられなくても、次に開くときに読み直すだけ
            }
        }
    }
}
