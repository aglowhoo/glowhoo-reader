package com.glowhoo.glowhooreader.epub

import android.net.Uri
import android.util.Xml
import com.glowhoo.glowhooreader.data.Location
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * 本を開かずに、目次の各項目が本の中のどこにあるか（章＋何文字目）を求める。
 * ハイライトの書き出しで、ハイライトがどの章にあるかを決めるのに使う。
 * 何文字目かは、読書画面（reader.js の collectText）と同じ数え方にする：
 * body の中の文字で、空白だけのかたまりは数えず、ルビの読み（rt・rp）と style・title のすぐ下の文字、
 * 読書画面が取り除く要素（script・iframe など）の中は数えない
 */
object TocReader {

    private const val OPS_NS = "http://www.idpf.org/2007/ops"

    /** 読書画面が中身ごと取り除く要素（reader.js の UNSAFE_TAGS） */
    private val REMOVED = setOf("script", "iframe", "frame", "frameset", "object", "embed", "applet", "base", "meta")

    /** すぐ下の文字を数えない要素（reader.js の collectText） */
    private val NO_TEXT = setOf("rt", "rp", "style", "title")

    private class Entry(val label: String, val path: String, val fragment: String?)

    fun read(zip: ZipFile): List<TocPoint> {
        val pkg = EpubParser.parse(zip)
        val read: (String) -> ByteArray? = { path -> zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } }
        val entries = pkg.navPath?.let { p -> read(p)?.let { runCatching { parseNav(it.inputStream(), p) }.getOrNull() } }
            ?.takeIf { it.isNotEmpty() }
            ?: pkg.ncxPath?.let { p -> read(p)?.let { runCatching { parseNcx(it.inputStream(), p) }.getOrNull() } }
            ?: emptyList()
        val offsets = HashMap<String, Map<String, Int>>()
        return entries.mapNotNull { e ->
            val spine = pkg.spine.indexOf(e.path)
            if (spine < 0) return@mapNotNull null
            val offset = e.fragment?.let { f ->
                offsets.getOrPut(e.path) { read(e.path)?.let { runCatching { idOffsets(it.inputStream()) }.getOrNull() } ?: emptyMap() }[f]
            } ?: 0
            TocPoint(e.label, Location(spine, offset))
        }
    }

    private fun parser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        // &nbsp; など、XHTML で決めていない文字の参照があっても読み進める
        runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        setInput(input, null)
    }

    private fun entry(label: String, href: String?, file: String): Entry? {
        val l = label.replace(Regex("\\s+"), " ").trim()
        if (l.isEmpty() || href.isNullOrBlank()) return null
        val dir = file.substringBeforeLast('/', "")
        val frag = href.substringAfter('#', "").takeIf { it.isNotEmpty() }?.let { Uri.decode(it) }
        return Entry(l, EpubParser.resolve(dir, href), frag)
    }

    /** EPUB3 の目次（nav）。epub:type="toc" の nav があればそれ、なければ最初の nav の中のリンクを順に */
    private fun parseNav(input: InputStream, file: String): List<Entry> {
        val p = parser(input)
        val navs = ArrayList<Pair<Boolean, MutableList<Entry>>>()
        var navDepth = 0
        var current: MutableList<Entry>? = null
        var href: String? = null
        var label: StringBuilder? = null
        var skip = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    if (p.name == "nav") {
                        if (navDepth == 0) {
                            val type = p.getAttributeValue(OPS_NS, "type") ?: ""
                            current = ArrayList<Entry>().also { navs += (type.split(Regex("\\s+")).contains("toc") to it) }
                        }
                        navDepth++
                    } else if (current != null && p.name == "a") {
                        href = p.getAttributeValue(null, "href")
                        label = StringBuilder()
                    } else if (label != null && (p.name == "rt" || p.name == "rp")) {
                        skip++
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "nav") {
                        navDepth--
                        if (navDepth == 0) current = null
                    } else if (p.name == "a" && label != null) {
                        entry(label.toString(), href, file)?.let { current?.add(it) }
                        label = null
                        href = null
                    } else if (label != null && (p.name == "rt" || p.name == "rp")) {
                        skip--
                    }
                }
                XmlPullParser.TEXT -> if (label != null && skip == 0) label.append(p.text)
            }
        }
        return (navs.firstOrNull { it.first } ?: navs.firstOrNull())?.second ?: emptyList()
    }

    /** EPUB2 の目次（NCX）。navPoint の順に、navLabel の文字と content の行き先 */
    private fun parseNcx(input: InputStream, file: String): List<Entry> {
        val p = parser(input)
        val out = ArrayList<Entry>()
        var inLabel = false
        var label = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "navPoint" -> label = ""
                    "navLabel" -> inLabel = true
                    "content" -> entry(label, p.getAttributeValue(null, "src"), file)?.let { out += it }
                }
                XmlPullParser.END_TAG -> if (p.name == "navLabel") inLabel = false
                XmlPullParser.TEXT -> if (inLabel) label += p.text
            }
        }
        return out
    }

    /** 本文のファイルの中で、id の付いた要素が何文字目から始まるか */
    private fun idOffsets(input: InputStream): Map<String, Int> {
        val p = parser(input)
        val out = HashMap<String, Int>()
        val stack = ArrayList<String>()
        var inBody = false
        var removed = 0
        var offset = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    if (p.name == "body") inBody = true
                    if (p.name in REMOVED) removed++
                    if (inBody && removed == 0) p.getAttributeValue(null, "id")?.let { if (it !in out) out[it] = offset }
                    stack += p.name
                }
                XmlPullParser.END_TAG -> {
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                    if (p.name in REMOVED) removed--
                    if (p.name == "body") inBody = false
                }
                XmlPullParser.TEXT -> {
                    val t = p.text ?: ""
                    if (inBody && removed == 0 && stack.lastOrNull() !in NO_TEXT && t.isNotBlank()) offset += t.length
                }
            }
        }
        return out
    }
}
