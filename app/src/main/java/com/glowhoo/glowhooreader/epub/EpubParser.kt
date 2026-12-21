package com.glowhoo.glowhooreader.epub

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipFile

class EpubException(message: String) : Exception(message)

data class ManifestItem(val id: String, val path: String, val mediaType: String, val properties: List<String>)

/** OPFから読み取った本の中身。path はすべてZIPの中のパス（URLデコード済み） */
data class EpubPackage(
    val opfPath: String,
    val title: String,
    /** 著者。イラストレーターなど、ほかの役割の人は入れない */
    val creators: List<String>,
    val publisher: String,
    val language: String,
    /** spine の page-progression-direction（"rtl" / "ltr" / ""） */
    val pageProgression: String,
    val manifest: Map<String, ManifestItem>,
    /** 読む順に並べた本文（XHTML）のパス */
    val spine: List<String>,
    val navPath: String?,
    val ncxPath: String?,
    val coverPath: String?,
)

/** dc:creator の1人。roles は役割（aut：著者、ill：イラストレーター など）。書いていなければ空 */
private class Creator(val id: String?, val name: String, val roles: MutableSet<String> = mutableSetOf())

object EpubParser {

    fun parse(zip: ZipFile): EpubPackage {
        val container = zip.getEntry("META-INF/container.xml")
            ?: throw EpubException("EPUBの構成ファイル（container.xml）が見つかりません")
        val opfPath = zip.getInputStream(container).use { findRootfile(it) }
            ?: throw EpubException("OPFファイルの場所が分かりません")
        val opf = zip.getEntry(opfPath) ?: throw EpubException("OPFファイル（$opfPath）が見つかりません")
        val pkg = zip.getInputStream(opf).use { parseOpf(it, opfPath) }
        if (pkg.spine.isEmpty()) throw EpubException("本文のファイルがありません")
        return pkg
    }

    /**
     * ZIP を手元に持たずに、中のファイルの名前から中身を読む関数で解析する。
     * ドライブの EPUB を、必要な部分だけ範囲指定で受け取って読むときに使う
     */
    fun parse(read: (String) -> ByteArray?): EpubPackage {
        val container = read("META-INF/container.xml")
            ?: throw EpubException("EPUBの構成ファイル（container.xml）が見つかりません")
        val opfPath = findRootfile(container.inputStream()) ?: throw EpubException("OPFファイルの場所が分かりません")
        val opf = read(opfPath) ?: throw EpubException("OPFファイル（$opfPath）が見つかりません")
        return parseOpf(opf.inputStream(), opfPath)
    }

    /**
     * 本の中の挿絵（SVG以外）の縦横の大きさ。ファイルの先頭だけを読むので速い。
     * 読書画面はこれを使って、挿絵の読み込みを待たずにページを割る。
     */
    fun imageSizes(zip: ZipFile, pkg: EpubPackage): Map<String, Pair<Int, Int>> {
        val out = HashMap<String, Pair<Int, Int>>()
        for (item in pkg.manifest.values) {
            if (!item.mediaType.startsWith("image/") || item.mediaType.contains("svg")) continue
            val entry = zip.getEntry(item.path) ?: continue
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts) }
                if (opts.outWidth > 0 && opts.outHeight > 0) out[item.path] = opts.outWidth to opts.outHeight
            } catch (e: Exception) {
                // 読めない画像は、これまでどおり読み込みを待つ
            }
        }
        return out
    }

    private fun newParser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setInput(input, null)
    }

    private fun findRootfile(input: InputStream): String? {
        val p = newParser(input)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "rootfile") {
                val path = p.getAttributeValue(null, "full-path")
                if (!path.isNullOrBlank()) return path
            }
        }
        return null
    }

    private const val OPF_NS = "http://www.idpf.org/2007/opf"

    private fun roleId(s: String) = s.trim().lowercase()

    private fun readText(p: XmlPullParser): String = try {
        p.nextText().trim()
    } catch (e: Exception) {
        ""
    }

    /** 著者（aut）だけを残す。役割が書いていない本は全員。aut がいなければ、役割のない人、それもいなければ最初の1人 */
    private fun authors(all: List<Creator>): List<String> {
        val aut = all.filter { "aut" in it.roles }
        val noRole = all.filter { it.roles.isEmpty() }
        return aut.ifEmpty { noRole }.ifEmpty { all.take(1) }.map { it.name }
    }

    private fun parseOpf(input: InputStream, opfPath: String): EpubPackage {
        val base = opfPath.substringBeforeLast('/', "")
        val p = newParser(input)
        var title = ""
        val creators = mutableListOf<Creator>()
        // EPUB 3 の役割：<meta refines="#creator01" property="role">aut</meta>（creator の id → 役割）
        val refinedRoles = mutableListOf<Pair<String, String>>()
        var publisher = ""
        var language = ""
        var coverId: String? = null
        var ppd = ""
        var tocId: String? = null
        val manifest = LinkedHashMap<String, ManifestItem>()
        val spineIds = mutableListOf<String>()
        var inMetadata = false

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "metadata" -> inMetadata = true
                    "title" -> if (inMetadata && title.isEmpty()) title = readText(p)
                    "creator" -> if (inMetadata) {
                        val id = p.getAttributeValue(null, "id")
                        // EPUB 2 の役割：<dc:creator opf:role="aut">
                        val role = p.getAttributeValue(OPF_NS, "role")
                        val name = readText(p)
                        if (name.isNotBlank()) creators += Creator(id, name).also { c -> role?.let { c.roles += roleId(it) } }
                    }
                    "publisher" -> if (inMetadata && publisher.isEmpty()) publisher = readText(p)
                    "language" -> if (inMetadata && language.isEmpty()) language = readText(p)
                    "meta" -> if (p.getAttributeValue(null, "name") == "cover") {
                        coverId = p.getAttributeValue(null, "content")
                    } else if (p.getAttributeValue(null, "property") == "role") {
                        val target = p.getAttributeValue(null, "refines")?.removePrefix("#")
                        val role = readText(p)
                        if (target != null) refinedRoles += target to roleId(role)
                    }
                    "item" -> {
                        val id = p.getAttributeValue(null, "id")
                        val href = p.getAttributeValue(null, "href")
                        if (id != null && href != null) {
                            manifest[id] = ManifestItem(
                                id = id,
                                path = resolve(base, href),
                                mediaType = p.getAttributeValue(null, "media-type") ?: "",
                                properties = (p.getAttributeValue(null, "properties") ?: "").split(' ').filter { it.isNotBlank() },
                            )
                        }
                    }
                    "spine" -> {
                        ppd = p.getAttributeValue(null, "page-progression-direction") ?: ""
                        tocId = p.getAttributeValue(null, "toc")
                    }
                    "itemref" -> p.getAttributeValue(null, "idref")?.let { spineIds += it }
                }
                XmlPullParser.END_TAG -> if (p.name == "metadata") inMetadata = false
            }
        }

        refinedRoles.forEach { (id, role) -> creators.filter { it.id == id }.forEach { it.roles += role } }
        val spine = spineIds.mapNotNull { manifest[it] }.filter { isHtml(it) }.map { it.path }
        val navPath = manifest.values.firstOrNull { "nav" in it.properties }?.path
        val ncxPath = tocId?.let { manifest[it] }?.path
            ?: manifest.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }?.path
        val coverPath = manifest.values.firstOrNull { "cover-image" in it.properties }?.path
            ?: coverId?.let { manifest[it] }?.takeIf { it.mediaType.startsWith("image/") }?.path
            ?: manifest.values.firstOrNull {
                it.mediaType.startsWith("image/") &&
                    (it.id.contains("cover", true) || it.path.substringAfterLast('/').contains("cover", true))
            }?.path

        return EpubPackage(
            opfPath = opfPath,
            title = title,
            creators = authors(creators),
            publisher = publisher,
            language = language,
            pageProgression = ppd,
            manifest = manifest,
            spine = spine,
            navPath = navPath,
            ncxPath = ncxPath,
            coverPath = coverPath,
        )
    }

    private fun isHtml(item: ManifestItem): Boolean {
        val mt = item.mediaType
        if (mt == "application/xhtml+xml" || mt == "text/html") return true
        val ext = item.path.substringAfterLast('.', "").lowercase()
        return mt.isEmpty() && ext in setOf("xhtml", "html", "htm")
    }

    /** 中身が XML（SVG・XHTML）か。表紙として登録されているのが絵ではないときを見分ける */
    fun looksLikeXml(data: ByteArray): Boolean {
        val head = String(data, 0, minOf(data.size, 256), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return head.startsWith("<")
    }

    /**
     * 表紙として登録されているのが SVG で、中に本当の絵を <image> で埋め込んでいるとき、その絵の href を返す
     * （SVG のある場所からの相対）。絵を埋め込んでいない・XML でないときは null
     */
    fun svgImageHref(data: ByteArray): String? {
        if (!looksLikeXml(data)) return null
        val head = String(data, 0, minOf(data.size, 64 * 1024), Charsets.UTF_8)
        val tag = Regex("<(?:[\\w-]+:)?image\\b[^>]*>", RegexOption.IGNORE_CASE).find(head)?.value ?: return null
        return Regex("""(?:xlink:)?href\s*=\s*["']([^"']+)["']""").find(tag)?.groupValues?.get(1)?.takeIf { !it.startsWith("data:") }
    }

    /**
     * 表紙のデータを読む。登録されているのが SVG なら、中に埋め込んだ絵を読む。
     * 絵として使えるものがなければ null（SVG だけの表紙は、絵として読めないので使わない）
     */
    fun readCover(coverPath: String, read: (String) -> ByteArray?): ByteArray? {
        val data = read(coverPath) ?: return null
        if (!looksLikeXml(data)) return data
        val href = svgImageHref(data) ?: return null
        return read(resolve(coverPath.substringBeforeLast('/', ""), href))?.takeIf { it.isNotEmpty() && !looksLikeXml(it) }
    }

    /** OPFのある場所を基準に href を解決する（../ などをたどり、URLデコードする） */
    fun resolve(base: String, href: String): String {
        val clean = Uri.decode(href.substringBefore('#'))
        val parts = ArrayList<String>()
        if (base.isNotEmpty() && !clean.startsWith("/")) parts += base.split('/').filter { it.isNotEmpty() }
        for (seg in clean.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts += seg
            }
        }
        return parts.joinToString("/")
    }
}
