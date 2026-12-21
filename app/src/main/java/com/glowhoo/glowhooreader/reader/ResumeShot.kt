package com.glowhoo.glowhooreader.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.glowhoo.glowhooreader.data.Location
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * 読みかけの本を開くときに、組み立てを待たずにすぐ見せる「前回読んでいたページの画像」。
 * 本を閉じるときに保存し、次に開いたとき、表示設定・画面の大きさ・読書位置が前回と同じなら、
 * 本文の組み立てが済むまでの間この画像を出しておく。
 * 端末のキャッシュに置くので、消えても次に読んだときに作り直すだけ
 */
object ResumeShot {
    class Shot(
        val bitmap: Bitmap,
        /** 撮ったときの表示設定（readerSettingsJson） */
        val settingsJson: String,
        val location: Location,
        val width: Int,
        val height: Int,
    )

    private const val VERSION = 1
    private val io = Executors.newSingleThreadExecutor()

    private fun dir(context: Context) = File(context.cacheDir, "resume")
    private fun safe(bookId: String) = bookId.replace(Regex("[^A-Za-z0-9._-]"), "_")
    private fun imageFile(context: Context, bookId: String) = File(dir(context), "${safe(bookId)}.png")
    private fun infoFile(context: Context, bookId: String) = File(dir(context), "${safe(bookId)}.json")

    /** 保存してある画像を読む。IO スレッドで呼ぶ */
    fun load(context: Context, bookId: String): Shot? = try {
        val info = infoFile(context, bookId)
        val img = imageFile(context, bookId)
        if (!info.exists() || !img.exists()) null
        else {
            val o = JSONObject(info.readText())
            if (o.optInt("version") != VERSION) null
            else BitmapFactory.decodeFile(img.path)?.let { bmp ->
                Shot(
                    bitmap = bmp,
                    settingsJson = o.getString("settings"),
                    location = Location(o.getInt("spine"), o.getInt("offset")),
                    width = o.getInt("w"),
                    height = o.getInt("h"),
                )
            }
        }
    } catch (e: Exception) {
        null
    }

    /** 裏のスレッドで保存する（本を閉じるときに呼ぶ） */
    fun save(context: Context, bookId: String, shot: Shot) {
        val app = context.applicationContext
        io.execute {
            try {
                val d = dir(app).apply { mkdirs() }
                val img = imageFile(app, bookId)
                val tmp = File(d, img.name + ".tmp")
                tmp.outputStream().use { shot.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                // 先に古い説明を消してから画像を入れ替える（途中で止まっても、画像と説明が食い違わないように）
                infoFile(app, bookId).delete()
                tmp.renameTo(img)
                infoFile(app, bookId).writeText(
                    JSONObject().apply {
                        put("version", VERSION)
                        put("settings", shot.settingsJson)
                        put("spine", shot.location.spine)
                        put("offset", shot.location.offset)
                        put("w", shot.width)
                        put("h", shot.height)
                    }.toString()
                )
            } catch (_: Exception) {
            }
        }
    }

    /** 保存してある画像を消す（読書位置が画像と合わなくなったとき） */
    fun delete(context: Context, bookId: String) {
        val app = context.applicationContext
        io.execute {
            infoFile(app, bookId).delete()
            imageFile(app, bookId).delete()
        }
    }
}
