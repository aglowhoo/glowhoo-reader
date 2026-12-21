package com.glowhoo.glowhooreader.shelf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 本棚の木目を、乱数から絵として作る（写真は使わない）。
 * 作るのは時間がかかるので、裏で1回だけ作り、大きさごとに覚えておく。
 * 見本（ページの横幅 600 ほど）と同じ細かさになるよう、画面の半分ほどの大きさで作って引き伸ばす。
 */
internal object Wood {
    private const val GRAIN = 0.6f // 木目の強さ
    private const val PORES = 0.5f // 導管（細かい点と筋）の多さ

    /** 奥の壁の木目の1種類。色と、木目の間隔（ring）・うねりの長さ（warp）を少しずつ変える */
    private class WallKind(val base: Int, val dark: Int, val light: Int, val seed: Float, val ring: Float, val warp: Float)

    /**
     * 奥の壁の木目 10 種類（本棚ごとにどれか1つ。番号は data/Models.kt の Shelf.wood）。
     * どれも同じ茶色の仲間にして、夜と灯りの配色からはみ出さないようにする
     */
    private val WALLS = listOf(
        WallKind(0x5A311C, 0x3A1D0F, 0x7A4528, 1.3f, 9f, 260f), // 0 今までの木目
        WallKind(0x55301D, 0x361C10, 0x774429, 2.9f, 8f, 260f), // 1 少し詰まった木目
        WallKind(0x5E3420, 0x3C1F11, 0x80492C, 5.1f, 11f, 260f), // 2 少し明るく、ゆったり
        WallKind(0x4F2B19, 0x31190D, 0x6E3D24, 7.7f, 9f, 240f), // 3 くるみのように暗め
        WallKind(0x603722, 0x3E2213, 0x834D2F, 9.4f, 10f, 280f), // 4 あたたかい明るめ
        WallKind(0x58321E, 0x381E10, 0x7C482B, 12.2f, 9f, 300f), // 5 うねりが長い
        WallKind(0x5B2F1A, 0x3A1A0C, 0x7D4226, 14.8f, 9f, 250f), // 6 赤みのある桜のよう
        WallKind(0x53301E, 0x341C10, 0x744430, 17.3f, 7f, 260f), // 7 細かい木目
        WallKind(0x5D3521, 0x3B2012, 0x7F4A2E, 19.9f, 10f, 220f), // 8 うねりが強い
        WallKind(0x4C2A1A, 0x2F180D, 0x6A3B25, 23.6f, 9f, 270f), // 9 いちばん暗い
    )

    private val noise = Noise(20261205)

    /** 覚えておくのは最近使った4枚まで（壁1枚で 2MB ほどあるため）。それより前のものは保存から読み直す */
    private val cache = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 4
    }

    private fun wallKey(kind: Int, w: Int, h: Int) = "wall$kind-$w-$h"

    /** 奥の壁：縦に流れる木目。kind は 0〜9 */
    fun wall(kind: Int, w: Int, h: Int): ImageBitmap {
        val k = WALLS[Math.floorMod(kind, WALLS.size)]
        return cached(wallKey(Math.floorMod(kind, WALLS.size), w, h)) {
            paint(w, h, horizontal = false, base = k.base, dark = k.dark, light = k.light, seed = k.seed, ring = k.ring, warpLength = k.warp)
        }
    }

    /** 棚板の前の面：横に流れる木目。段ごとに違う所を使えるよう、bands 段ぶん縦に重ねて作る */
    fun plank(w: Int, bandHeight: Int, bands: Int): ImageBitmap = cached("plank-$w-$bandHeight-$bands") {
        paint(w, bandHeight * bands, horizontal = true, base = 0x7E4F2E, dark = 0x4A2814, light = 0xA06B42, seed = 4.7f)
    }

    private val chips = HashMap<String, ImageBitmap>()

    /**
     * 本棚の切り替えメニューに出す、その本棚の木目の小さな札（w×h px）。
     * 小さいので、その場で作って覚えておく。札は小さく、壁と同じ縮尺では木目が1本も入らないので、
     * 広い範囲の木目を縮めて描く（zoom）
     */
    fun chip(kind: Int, w: Int, h: Int): ImageBitmap = synchronized(chips) {
        val i = Math.floorMod(kind, WALLS.size)
        chips.getOrPut("$i-$w-$h") {
            val k = WALLS[i]
            paint(w, h, horizontal = false, base = k.base, dark = k.dark, light = k.light, seed = k.seed, ring = k.ring, warpLength = k.warp, zoom = 1.6f)
        }
    }

    fun cachedWall(kind: Int, w: Int, h: Int): ImageBitmap? =
        synchronized(cache) { cache[wallKey(Math.floorMod(kind, WALLS.size), w, h)] }
    fun cachedPlank(w: Int, bandHeight: Int, bands: Int): ImageBitmap? = synchronized(cache) { cache["plank-$w-$bandHeight-$bands"] }

    /** 作った木目を保存しておく場所（init で決める）。2回目からは保存したものを読むだけにする */
    private var dir: File? = null

    /** 木目の作り方を変えたら上げる（古い保存を使わないように） */
    private const val VERSION = 2

    fun init(context: Context) {
        dir = File(context.cacheDir, "wood").apply {
            mkdirs()
            // 作り方が変わる前に保存したものは消す
            listFiles()?.filter { !it.name.startsWith("v$VERSION-") }?.forEach { it.delete() }
        }
    }

    /** 覚えている木目と、保存した木目をすべて消す（次に本棚を開いたときに作り直す） */
    fun clearAll() {
        synchronized(cache) { cache.clear() }
        dir?.listFiles()?.forEach { it.delete() }
    }

    private fun cached(key: String, make: () -> ImageBitmap): ImageBitmap {
        synchronized(cache) { cache[key]?.let { return it } }
        val file = dir?.let { File(it, "v$VERSION-$key.png") }
        val img = file?.takeIf { it.isFile }?.let { f -> BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
            ?: make().also { made ->
                // 保存に失敗しても、次に開いたとき作り直すだけなので気にしない
                runCatching { file?.outputStream()?.use { made.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        synchronized(cache) { cache[key] = img }
        return img
    }

    private fun paint(
        w: Int,
        h: Int,
        horizontal: Boolean,
        base: Int,
        dark: Int,
        light: Int,
        seed: Float,
        ring: Float = 9f,
        warpLength: Float = 260f,
        /** 1 より大きいと、広い範囲の木目を縮めて描く */
        zoom: Float = 1f,
    ): ImageBitmap {
        val px = IntArray(w * h)
        val bR = (base shr 16 and 255).toFloat(); val bG = (base shr 8 and 255).toFloat(); val bB = (base and 255).toFloat()
        val dR = (dark shr 16 and 255).toFloat(); val dG = (dark shr 8 and 255).toFloat(); val dB = (dark and 255).toFloat()
        val lR = (light shr 16 and 255).toFloat(); val lG = (light shr 8 and 255).toFloat(); val lB = (light and 255).toFloat()
        for (j in 0 until h) {
            for (i in 0 until w) {
                // u は木目の流れる向き、v はそれと直角の向き
                val u = (if (horizontal) i else j) * zoom
                val v = (if (horizontal) j else i) * zoom
                val warp = noise.fbm(u / warpLength + seed, v / 40f) * 3.2f
                val ring = sin(v / ring + warp * 6f)
                val fine = noise.fbm(u / 18f + seed * 3f, v / 2.2f, 4)
                val t = (0.5f + 0.5f * ring).pow(1.6f)
                // 地の色 → 暗い筋
                var k = (1f - t) * 0.55f * GRAIN + (fine - 0.5f) * 0.35f * GRAIN
                var r = bR + (dR - bR) * k; var g = bG + (dG - bG) * k; var b = bB + (dB - bB) * k
                // 明るい筋
                k = max(0f, t - 0.75f) * 1.2f * GRAIN
                r += (lR - r) * k; g += (lG - g) * k; b += (lB - b) * k
                // 導管：木目に沿った短い暗い筋
                if (noise.v(u / 6f + seed * 9f, v / 0.9f) > 1f - 0.07f * PORES) {
                    r += (dR - r) * 0.55f; g += (dG - g) * 0.55f; b += (dB - b) * 0.55f
                }
                px[j * w + i] = (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun c(x: Float) = min(255, max(0, x.roundToInt()))

    /** なめらかな乱数（値ノイズ）と、それを重ねたもの */
    private class Noise(seed: Int) {
        private val p = FloatArray(256 * 256).also { a -> val r = Random(seed); for (i in a.indices) a[i] = r.nextFloat() }

        fun v(x: Float, y: Float): Float {
            val fx = floor(x); val fy = floor(y)
            val xi = fx.toInt(); val yi = fy.toInt()
            val xf = x - fx; val yf = y - fy
            val u = xf * xf * (3 - 2 * xf); val w = yf * yf * (3 - 2 * yf)
            val a = g(xi, yi); val b = g(xi + 1, yi); val c = g(xi, yi + 1); val d = g(xi + 1, yi + 1)
            return a + (b - a) * u + (c - a) * w + (a - b - c + d) * u * w
        }

        private fun g(i: Int, j: Int) = p[((j and 255) shl 8) or (i and 255)]

        fun fbm(x: Float, y: Float, octaves: Int = 5): Float {
            var t = 0f; var a = 0.5f; var f = 1f
            repeat(octaves) { t += a * v(x * f, y * f); f *= 2f; a *= 0.5f }
            return t
        }
    }
}
