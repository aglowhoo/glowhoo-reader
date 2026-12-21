package com.glowhoo.glowhooreader.drive

import com.glowhoo.glowhooreader.epub.EpubPackage
import com.glowhoo.glowhooreader.epub.EpubParser
import java.io.IOException
import java.util.zip.Inflater

/**
 * ドライブの EPUB を、全部ダウンロードせずに必要なところだけ読む。
 * EPUB は ZIP なので、まず末尾の「中身の一覧」（セントラルディレクトリ）を範囲指定で受け取り、
 * そこから container.xml・OPF・表紙の画像の場所を調べて、その部分だけを受け取る
 */
class RemoteEpub(private val token: String, private val fileId: String, private val size: Long) {

    private class Entry(val name: String, val method: Int, val compressedSize: Long, val localOffset: Long)

    private val entries: Map<String, Entry> by lazy { readDirectory() }

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, o: Int) = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)

    private fun readDirectory(): Map<String, Entry> {
        if (size < 22) throw IOException("EPUB として読めません")
        // 末尾の「一覧の終わり」（EOCD）は、最大 64KB のコメントのあとにある
        val tailLen = minOf(size, 66_000L)
        val tailStart = size - tailLen
        val tail = DriveApi.range(token, fileId, tailStart, size - 1)
        var eocd = -1
        for (i in tail.size - 22 downTo 0) {
            if (u32(tail, i) == 0x06054b50L) { eocd = i; break }
        }
        if (eocd < 0) throw IOException("EPUB として読めません")
        val count = u16(tail, eocd + 10)
        val cdSize = u32(tail, eocd + 12)
        val cdOffset = u32(tail, eocd + 16)
        val cd = if (cdOffset >= tailStart) {
            tail.copyOfRange((cdOffset - tailStart).toInt(), (cdOffset - tailStart + cdSize).toInt())
        } else {
            DriveApi.range(token, fileId, cdOffset, cdOffset + cdSize - 1)
        }
        val out = HashMap<String, Entry>()
        var p = 0
        repeat(count) {
            if (p + 46 > cd.size || u32(cd, p) != 0x02014b50L) return out
            val method = u16(cd, p + 10)
            val comp = u32(cd, p + 20)
            val nameLen = u16(cd, p + 28)
            val extraLen = u16(cd, p + 30)
            val commentLen = u16(cd, p + 32)
            val local = u32(cd, p + 42)
            val name = String(cd, p + 46, nameLen, Charsets.UTF_8)
            out[name] = Entry(name, method, comp, local)
            p += 46 + nameLen + extraLen + commentLen
        }
        return out
    }

    /** ZIP の中のファイルを1つ読む。なければ null */
    fun read(name: String): ByteArray? {
        val e = entries[name] ?: return null
        // ファイルの頭（30 バイト＋名前＋おまけ）と中身をまとめて受け取る。おまけの長さは頭を読むまで分からないので多めに取る
        val headGuess = 30 + e.name.toByteArray().size + 1024
        val chunk = DriveApi.range(token, fileId, e.localOffset, minOf(size - 1, e.localOffset + headGuess + e.compressedSize))
        if (u32(chunk, 0) != 0x04034b50L) return null
        val start = 30 + u16(chunk, 26) + u16(chunk, 28)
        val end = start + e.compressedSize.toInt()
        val data = if (end <= chunk.size) chunk.copyOfRange(start, end)
        else DriveApi.range(token, fileId, e.localOffset + start, e.localOffset + end - 1)
        return when (e.method) {
            0 -> data
            8 -> inflate(data)
            else -> null
        }
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inf = Inflater(true)
        inf.setInput(data)
        val out = java.io.ByteArrayOutputStream(data.size * 3)
        val buf = ByteArray(32 * 1024)
        try {
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
            }
        } finally {
            inf.end()
        }
        return out.toByteArray()
    }

    /** 題名・著者などと、表紙の画像（あれば） */
    fun readInfo(): Pair<EpubPackage, ByteArray?> {
        val pkg = EpubParser.parse { read(it) }
        val cover = pkg.coverPath?.let { p -> EpubParser.readCover(p) { runCatching { read(it) }.getOrNull() } }
        return pkg to cover
    }
}
