package com.glowhoo.glowhooreader.ui

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlin.random.Random

/** 出てくるもの・押したときの戻りに使う、出だしが速く終わりがゆっくりの強めの緩急 */
val EaseOutStrong = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
/** 画面の中で動くもの（選んでいる印が隣へ滑るなど）に使う緩急 */
val EaseInOutStrong = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

/** 端末の設定で「アニメーションを削除」がオンのとき true。動きを止めて、色の変化だけにする */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * 押せるものに付ける。押した瞬間に 0.97 倍へ沈み（100ms）、離すと 160ms で戻る。
 * ripple=false のときは色の波紋を出さず、沈むだけにする（表紙など）
 */
fun Modifier.pressClickable(
    enabled: Boolean = true,
    ripple: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) 0.97f else 1f,
        animationSpec = tween(if (pressed) 100 else 160, easing = EaseOutStrong),
        label = "press",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = source,
            indication = if (ripple) LocalIndication.current else null,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/** 紙の目：点をごく薄く散らした小さな模様。面に敷き詰めて、のっぺりして見えないようにする。ダークは白、ライトは茶の点 */
private fun grainBrush(rgb: Int, max: Float): ShaderBrush {
    val size = 96
    val rnd = Random(20261128)
    val pixels = IntArray(size * size) {
        val a = (rnd.nextFloat() * rnd.nextFloat() * max).toInt()
        (a shl 24) or rgb
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    return ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
}

private val darkGrain by lazy { grainBrush(0x00FFFFFF, 22f) }
private val lightGrain by lazy { grainBrush(0x003A2E20, 14f) }

/** 背景の上・中身の下に紙の目を敷く。background の後ろに付ける */
fun Modifier.grain(alpha: Float = 1f): Modifier = drawBehind { drawRect(if (ghColors.light) lightGrain else darkGrain, alpha = alpha) }
