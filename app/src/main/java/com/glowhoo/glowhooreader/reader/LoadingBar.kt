package com.glowhoo.glowhooreader.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.LampFill
import kotlinx.coroutines.delay
import kotlin.math.exp
import kotlin.math.min

/**
 * 本を組み立てている間、ステータスバーのすぐ下（ページ上部の見出しの上）に出す細い灯り色の線。
 * target は JS から届く読み込みの段階（0〜1）。線は段階に追いついたあとも、次の段階へ向けてゆっくり伸び続ける
 * （本全体の組み立てのように、途中の知らせがない長い段階でも止まって見えないように）。
 * 組み立てが済んだら端まで伸ばしてから消える。縦書きの本（rtl）は右から左へ伸びる。
 * light は明るいテーマのとき true。紙の地では灯り色が沈むので、少し濃い灯り色にして、薄い溝も濃くする
 */
@Composable
fun LoadingBar(loading: Boolean, target: Float, rtl: Boolean, light: Boolean, modifier: Modifier = Modifier) {
    var shown by remember { mutableFloatStateOf(0f) }
    val alpha = remember { Animatable(0f) }
    val targetNow by rememberUpdatedState(target)

    LaunchedEffect(loading) {
        if (loading) {
            shown = 0f
            // すぐ終わる組み直し（表示設定の小さな変更など）では出さない
            delay(SHOW_DELAY_MS)
            alpha.snapTo(1f)
            var last = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    val dt = (now - last) / 1_000_000_000f
                    last = now
                    val t = targetNow.coerceIn(0f, 1f)
                    // 段階より遅れていればすばやく追いつき、追いついたら次の段階へ向けてゆっくり進む
                    val (aim, tau) = if (shown < t) t to 0.18f else min(t + 0.22f, 0.94f) to 1.4f
                    shown += (aim - shown) * (1f - exp(-dt / tau))
                }
            }
        } else if (alpha.value > 0f) {
            animate(shown, 1f, animationSpec = tween(180, easing = EaseOutStrong)) { v, _ -> shown = v }
            alpha.animateTo(0f, tween(240))
            shown = 0f
        }
    }

    if (alpha.value <= 0f) return
    Canvas(modifier.fillMaxWidth().height(16.dp).graphicsLayer { this.alpha = alpha.value }) {
        val h = 3.dp.toPx()
        // 線の通り道（溝）を薄く出しておき、どこまで進んだかを分かりやすくする
        drawRect(color = if (light) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.10f), size = Size(size.width, h))
        val len = size.width * shown
        if (len <= 0f) return@Canvas
        val lamp = if (light) LampDeep else LampFill
        val x0 = if (rtl) size.width - len else 0f
        val head = if (rtl) x0 else len
        // 尾は淡く、先へいくほど濃くする
        val faint = lamp.copy(alpha = 0.3f)
        val mid = lamp.copy(alpha = 0.85f)
        val stops = if (rtl) arrayOf(0f to lamp, 0.4f to mid, 1f to faint) else arrayOf(0f to faint, 0.6f to mid, 1f to lamp)
        drawRoundRect(
            brush = Brush.horizontalGradient(*stops, startX = x0, endX = x0 + len),
            topLeft = Offset(x0, 0f),
            size = Size(len, h),
            cornerRadius = CornerRadius(h / 2),
        )
        // 先にほのかな光をにじませる
        val glow = 14.dp.toPx()
        val c = Offset(head, h / 2)
        drawCircle(
            brush = Brush.radialGradient(listOf(lamp.copy(alpha = 0.5f), Color.Transparent), center = c, radius = glow),
            radius = glow,
            center = c,
        )
        drawCircle(color = HeadCore, radius = h * 0.8f, center = c)
    }
}

private const val SHOW_DELAY_MS = 120L
/** 明るいテーマで使う、少し濃い灯り色 */
private val LampDeep = Color(0xFFD9900F)
/** 線の先の、いちばん明るい点 */
private val HeadCore = Color(0xFFFFE3AE)
