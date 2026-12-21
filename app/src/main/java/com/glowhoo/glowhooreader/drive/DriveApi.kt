package com.glowhoo.glowhooreader.drive

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** ドライブとのやり取りがうまくいかなかったとき。message は利用者に見せる文 */
class DriveException(val code: Int, message: String) : IOException(message)

/** ドライブのファイル（またはフォルダ） */
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val modifiedTime: String,
    /** 入っているフォルダの id */
    val parent: String = "",
    /** 中身の md5（フォルダにはない） */
    val md5: String = "",
) {
    val isFolder: Boolean get() = mimeType == FOLDER
    val isEpub: Boolean get() = mimeType == "application/epub+zip" || name.endsWith(".epub", ignoreCase = true)

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
    }
}

private const val TRIES = 4
private const val RETRY_MS = 2_000L

/** ドライブとのやり取りを、通信の切れ・混み合いなら少し待ってやり直す（4回まで） */
internal suspend fun <T> retryDrive(f: suspend () -> T): T {
    var n = 1
    while (true) {
        try {
            return f()
        } catch (e: IOException) {
            val again = e !is DriveException || e.code == 429 || e.code in 500..599
            if (!again || n == TRIES) throw e
            delay(RETRY_MS * n * n)
            n++
        }
    }
}

/**
 * Google ドライブの REST API（v3）を、鍵（アクセストークン）を付けて直接呼ぶ。
 * 大きなライブラリを入れず、必要なものだけを持つ
 */
object DriveApi {
    private const val EPUB = "application/epub+zip"
    private const val API = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val FILE_FIELDS = "id,name,mimeType,size,modifiedTime,parents,md5Checksum"
    private const val FIELDS = "nextPageToken,files($FILE_FIELDS)"
    /** DriveException の code：ドライブの空き容量が足りない */
    const val FULL = 1
    /** アプリ専用の隠しフォルダのいちばん上を指す、決まった名前 */
    const val APP_ROOT = "appDataFolder"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun open(token: String, url: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
        }

    /** 返事が失敗だったら、分かりやすい文の DriveException にする */
    private fun check(c: HttpURLConnection) {
        val code = c.responseCode
        if (code in 200..299) return
        val body = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        if (code == 401) DriveAuth.invalidate()
        val msg = when {
            code == 401 -> "Google ドライブの許可が切れました。もう一度つないでください"
            code == 403 && body.contains("accessNotConfigured") -> "Google Cloud で Drive API が有効になっていません"
            code == 403 -> "Google ドライブに断られました（403）"
            code == 404 -> "ドライブのファイルが見つかりません"
            else -> "Google ドライブとのやり取りに失敗しました（$code）"
        }
        // 混み合いの 403 は 429 と同じに扱い、空きが足りない 403 は見分けられるようにする
        if (code == 403 && body.contains("ateLimitExceeded")) throw DriveException(429, "Google ドライブが混み合っています")
        if (code == 403 && body.contains("storageQuotaExceeded")) throw DriveException(FULL, "ドライブの空き容量が足りません")
        throw DriveException(code, msg)
    }

    private fun json(c: HttpURLConnection): JSONObject {
        check(c)
        return c.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    }

    private fun JSONObject.toFile() = DriveFile(
        id = getString("id"),
        name = optString("name"),
        mimeType = optString("mimeType"),
        size = optString("size", "0").toLongOrNull() ?: 0,
        modifiedTime = optString("modifiedTime"),
        parent = optJSONArray("parents")?.optString(0).orEmpty(),
        md5 = optString("md5Checksum"),
    )

    /** q で探したファイルを、ページをまたいで全部返す（アプリ専用の隠しフォルダの中だけ） */
    fun list(token: String, q: String, spaces: String = APP_ROOT, orderBy: String = "folder,name"): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        var page: String? = null
        do {
            val url = "$API/files?q=${enc(q)}&spaces=$spaces&pageSize=1000&orderBy=${enc(orderBy)}&fields=${enc(FIELDS)}" +
                (page?.let { "&pageToken=${enc(it)}" } ?: "")
            val res = json(open(token, url))
            val files = res.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) out += files.getJSONObject(i).toFile()
            page = res.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    /** ファイルの一部（start〜end のバイト、end を含む）を受け取る。EPUB の表紙だけを取り出すのに使う */
    fun range(token: String, fileId: String, start: Long, end: Long): ByteArray {
        val c = open(token, "$API/files/${enc(fileId)}?alt=media")
        c.setRequestProperty("Range", "bytes=$start-$end")
        check(c)
        return c.inputStream.use { it.readBytes() }
    }

    /** ファイル全体を out に保存する。onProgress には受け取ったバイト数を渡す */
    fun download(token: String, fileId: String, out: File, onProgress: (Long) -> Unit) {
        val c = open(token, "$API/files/${enc(fileId)}?alt=media")
        c.readTimeout = 120_000
        check(c)
        val tmp = File(out.parentFile, out.name + ".part")
        c.inputStream.use { input ->
            tmp.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastReport = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (done - lastReport > 128 * 1024) {
                        onProgress(done)
                        lastReport = done
                    }
                }
                onProgress(done)
            }
        }
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
    }

    // ---- アプリ専用の隠しフォルダ（appDataFolder） ----

    /** 隠しフォルダの本とフォルダを、階層をまたいで全部返す（同期ファイルなどは除く） */
    fun appFiles(token: String): List<DriveFile> =
        list(token, "trashed = false", spaces = APP_ROOT, orderBy = "name").filter { it.isFolder || it.isEpub }

    /** 隠しフォルダのいちばん上の、本当の id */
    fun appRootId(token: String): String = json(open(token, "$API/files/$APP_ROOT?fields=id")).getString("id")

    /** JSON を送って、できた（変わった）ファイルを受け取る。HttpURLConnection は PATCH を送れないので、上書きの指定を付けて POST する */
    private fun send(token: String, url: String, body: JSONObject, patch: Boolean = false): DriveFile {
        val c = open(token, url, "POST")
        if (patch) c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        return json(c).toFile()
    }

    fun createFolder(token: String, name: String, parent: String): DriveFile =
        send(
            token, "$API/files?fields=${enc(FILE_FIELDS)}",
            JSONObject().put("name", name).put("mimeType", DriveFile.FOLDER).put("parents", JSONArray().put(parent)),
        )

    fun rename(token: String, fileId: String, name: String): DriveFile =
        send(token, "$API/files/${enc(fileId)}?fields=${enc(FILE_FIELDS)}", JSONObject().put("name", name), patch = true)

    fun move(token: String, f: DriveFile, to: String): DriveFile = send(
        token,
        "$API/files/${enc(f.id)}?addParents=${enc(to)}&removeParents=${enc(f.parent)}&fields=${enc(FILE_FIELDS)}",
        JSONObject(), patch = true,
    )

    /** つないでいるアカウントのメールアドレス */
    fun email(token: String): String =
        json(open(token, "$API/about?fields=${enc("user(emailAddress)")}")).optJSONObject("user")?.optString("emailAddress").orEmpty()

    /** すぐに消す（隠しフォルダにはごみ箱がない）。フォルダなら中身ごと消える。もうなければ何もしない */
    fun delete(token: String, fileId: String) {
        val c = open(token, "$API/files/${enc(fileId)}", "DELETE")
        if (c.responseCode != 404) check(c)
    }

    // ---- 途中から続けられるアップロード ----

    /** アップロードを始めて、送り先の URL を返す。この URL は1週間使え、途中からの続きにも使う */
    fun startUpload(token: String, name: String, parent: String, size: Long): String {
        val c = open(token, "$UPLOAD/files?uploadType=resumable&fields=${enc(FILE_FIELDS)}", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.setRequestProperty("X-Upload-Content-Type", EPUB)
        c.setRequestProperty("X-Upload-Content-Length", size.toString())
        val meta = JSONObject().put("name", name).put("mimeType", EPUB).put("parents", JSONArray().put(parent))
        c.outputStream.use { it.write(meta.toString().toByteArray()) }
        check(c)
        return c.getHeaderField("Location") ?: throw IOException("アップロードを始められませんでした")
    }

    private fun openUpload(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "PUT"
        connectTimeout = 15_000
        readTimeout = 120_000
        doOutput = true
        // 308 は「まだ途中」の返事で、ほかの場所への案内ではない
        instanceFollowRedirects = false
    }

    /** どこまで届いているかを聞く。もう全部届いていれば、できたファイルを返す */
    fun uploadStatus(url: String, size: Long): Pair<Long, DriveFile?> {
        val c = openUpload(url)
        c.setFixedLengthStreamingMode(0)
        c.setRequestProperty("Content-Range", "bytes */$size")
        c.outputStream.close()
        if (c.responseCode != 308) return size to json(c).toFile()
        // Range は「bytes=0-12345」。まだ何も届いていなければ付かない
        val got = c.getHeaderField("Range")?.substringAfterLast('-')?.toLongOrNull()
        return (if (got == null) 0L else got + 1) to null
    }

    /** from バイト目から最後までを送る。onProgress には届けたバイト数を渡す */
    fun upload(url: String, file: File, from: Long, onProgress: (Long) -> Unit): DriveFile {
        val size = file.length()
        val c = openUpload(url)
        c.setFixedLengthStreamingMode(size - from)
        c.setRequestProperty("Content-Type", EPUB)
        if (from > 0) c.setRequestProperty("Content-Range", "bytes $from-${size - 1}/$size")
        file.inputStream().use { input ->
            input.channel.position(from)
            c.outputStream.use { out ->
                val buf = ByteArray(64 * 1024)
                var done = from
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    onProgress(done)
                }
            }
        }
        return json(c).toFile()
    }

    // ---- 同期ファイル ----

    fun findAppFile(token: String, name: String): DriveFile? =
        list(token, "name = '${name.replace("'", "\\'")}'", spaces = "appDataFolder", orderBy = "modifiedTime desc").firstOrNull()

    fun readText(token: String, fileId: String): String {
        val c = open(token, "$API/files/${enc(fileId)}?alt=media")
        check(c)
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    /** 隠しフォルダに新しいファイルを作って、その id を返す */
    fun createAppFile(token: String, name: String, text: String): String {
        val boundary = "glowhoo-" + System.nanoTime()
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder")).toString()
        val body = buildString {
            append("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n")
            append("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$text\r\n")
            append("--$boundary--\r\n")
        }.toByteArray()
        val c = open(token, "$UPLOAD/files?uploadType=multipart&fields=id", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        c.outputStream.use { it.write(body) }
        return json(c).getString("id")
    }

    /** 隠しフォルダのファイルの中身を書き換える */
    fun updateFile(token: String, fileId: String, text: String) {
        // HttpURLConnection は PATCH を送れないので、上書きの指定を付けて POST する
        val c = open(token, "$UPLOAD/files/${enc(fileId)}?uploadType=media&fields=id", "POST")
        c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.outputStream.use { it.write(text.toByteArray()) }
        check(c)
        c.inputStream.close()
    }
}
