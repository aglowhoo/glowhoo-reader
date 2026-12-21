package com.glowhoo.glowhooreader.reader

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 挿絵をダブルタップしたときの拡大表示（フリースクロール）。
 * - ダブルタップした画像が、画面の中のその位置から、指の下の所を保ったまま拡大する
 * - 指でどの向きにも動かせて、払うと勢いで流れる。画像の端で止まる。2本の指でつまむと拡大・縮小する
 * - もう一度ダブルタップするか「戻る」で、元の位置へ縮んで読書に戻る。閉じるボタンは出さない
 * - 背景は読書テーマの地の色
 *
 * 大きさは「画面に収まる大きさ（fit）」を 1 とした倍率 scale と、画面の真ん中からのずれ offset で持つ。
 */
@Composable
fun ImageZoom(
    server: BookServer,
    path: String,
    startRect: Rect?,
    tap: Offset?,
    background: Color,
    onClosed: () -> Unit,
) {
    // 画像を読み込む。読み込み終えるまでは何も出さない（読書画面がそのまま見えている）
    val loaded by produceState<Pair<Boolean, ImageBitmap?>>(false to null, path) {
        value = true to withContext(Dispatchers.IO) {
            server.readBytes(path)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
    }
    // 読み込めない画像（SVG など）は何もせず閉じる
    LaunchedEffect(loaded) { if (loaded.first && loaded.second == null) onClosed() }
    val image = loaded.second ?: return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sw = constraints.maxWidth.toFloat()
        val sh = constraints.maxHeight.toFloat()
        val center = Offset(sw / 2, sh / 2)
        // 画面に収まる大きさ（scale = 1）での画像の幅・高さ
        val fit = min(sw / image.width, sh / image.height)
        val baseW = image.width * fit
        val baseH = image.height * fit

        // 始まりの形：読書画面で見えていた画像の位置と大きさ（分からなければ画面に収まる大きさ）
        val startScale = startRect?.let { min(it.width / baseW, it.height / baseH) }?.takeIf { it > 0f } ?: 1f
        val startOffset = startRect?.let { it.center - center } ?: Offset.Zero
        // 拡大した形：画面を埋める大きさ（横長の画像は高さいっぱい）。少なくとも2倍
        val zoomScale = max(max(sw / baseW, sh / baseH), 2f)

        var scale by remember { mutableFloatStateOf(startScale) }
        var offset by remember { mutableStateOf(startOffset) }
        var backdrop by remember { mutableFloatStateOf(0f) }
        var closing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var flingJobs by remember { mutableStateOf<List<Job>>(emptyList()) }

        /** 画像が画面からはみ出さないよう、ずれを収める（画面より小さい向きは真ん中にそろえる） */
        fun clampOffset(o: Offset, s: Float): Offset {
            val mx = max(0f, (baseW * s - sw) / 2)
            val my = max(0f, (baseH * s - sh) / 2)
            return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        }

        /** 今の形から別の形へなめらかに動かす */
        fun animateTo(s1: Float, o1: Offset, bg1: Float, then: () -> Unit = {}) {
            flingJobs.forEach { it.cancel() }
            val s0 = scale
            val o0 = offset
            val b0 = backdrop
            flingJobs = listOf(scope.launch {
                animate(0f, 1f, animationSpec = tween(ZOOM_MS, easing = EaseOutStrong)) { t, _ ->
                    scale = s0 + (s1 - s0) * t
                    offset = o0 + (o1 - o0) * t
                    backdrop = b0 + (bg1 - b0) * t
                }
                then()
            })
        }

        // 開いたら：ダブルタップした所を指の下に保ったまま拡大する
        LaunchedEffect(Unit) {
            val p = tap ?: center
            // 始まりの形で、指の下にある画像の点（scale = 1 のときの、画像の真ん中からの位置）
            val q = (p - center - startOffset) / startScale
            val target = clampOffset(p - center - q * zoomScale, zoomScale)
            animateTo(zoomScale, target, 1f)
        }

        fun close() {
            if (closing) return
            closing = true
            animateTo(startScale, startOffset, 0f) { onClosed() }
        }
        BackHandler { close() }

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { close() })
                }
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (closing) return@awaitEachGesture
                        flingJobs.forEach { it.cancel() }
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var moved = Offset.Zero
                        var active = false
                        var multi = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.none { it.pressed }) break
                            if (ev.changes.count { it.pressed } >= 2) multi = true
                            val zoom = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            if (!active) {
                                moved += pan
                                // 指が少し動いただけでは動かさない（ダブルタップと見分けるため）
                                if (moved.getDistance() > slop || zoom != 1f) active = true
                            }
                            if (active) {
                                val c = ev.calculateCentroid(useCurrent = false)
                                val s1 = (scale * zoom).coerceIn(1f, MAX_SCALE)
                                val z = s1 / scale
                                // 指の間を軸に拡大し、指の動いた分だけずらす
                                val o1 = (offset - (c - center)) * z + (c - center) + pan
                                scale = s1
                                offset = clampOffset(o1, s1)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            ev.changes.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                        }
                        // 1本の指で払ったら、勢いで流す（端で止まる）
                        if (active && !multi) {
                            val v = tracker.calculateVelocity()
                            val spec = FloatExponentialDecaySpec()
                            flingJobs = listOf(
                                scope.launch {
                                    animateDecay(offset.x, v.x, spec) { x, _ -> offset = clampOffset(Offset(x, offset.y), scale) }
                                },
                                scope.launch {
                                    animateDecay(offset.y, v.y, spec) { y, _ -> offset = clampOffset(Offset(offset.x, y), scale) }
                                },
                            )
                        }
                    }
                },
        ) {
            drawRect(background.copy(alpha = backdrop))
            val w = baseW * scale
            val h = baseH * scale
            val left = center.x + offset.x - w / 2
            val top = center.y + offset.y - h / 2
            drawImage(
                image,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.High,
            )
        }
    }
}

private const val ZOOM_MS = 280
private const val MAX_SCALE = 6f
