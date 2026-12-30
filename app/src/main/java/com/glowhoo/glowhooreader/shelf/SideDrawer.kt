package com.glowhoo.glowhooreader.shelf

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 左から出す本棚の切り替えメニューの状態。
 * Material の引き出しは「開く／閉じる」の動きしか外から動かせず、指に合わせて動かせないので、自分で持つ。
 * offset は、メニューが画面に出ている幅（px）。0 で閉じている、width で開いている。
 *
 * 指で動かしている間は、指の動きをその場で offset に反映する（後回しにすると、指を離したあとに
 * 遅れて届いた動きが、始まった開く・閉じる動きを止めてしまい、メニューが途中で止まるため）
 */
@Stable
class SideDrawerState(private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(0f)
        private set
    internal var width = 1f

    /** 開いている（または開く途中の）とき true */
    var isOpen by mutableStateOf(false)
        private set
    private var animating by mutableStateOf(false)
    private var job: Job? = null

    internal val visible: Boolean get() = offset > 0f || animating
    internal val fraction: Float get() = (offset / width).coerceIn(0f, 1f)

    /** ☰ から開くとき：ふつうの開く動き */
    fun open() = animateTo(width, tween(260, easing = EaseOutStrong), 0f)
    fun close() = animateTo(0f, tween(220, easing = EaseOutStrong), 0f)

    /** 指で動かしている間：指の動いた分だけ、その場で動かす（動いている途中の開く・閉じる動きは止める） */
    internal fun dragBy(dx: Float) {
        job?.cancel()
        animating = false
        offset = (offset + dx).coerceIn(0f, width)
    }

    /** 指を離したとき：右へはじいたら開く、左へはじいたら閉じる。ゆっくり離したら、半分より出ていれば開く */
    internal fun settle(velocity: Float, flingVelocity: Float) {
        val toOpen = when {
            velocity > flingVelocity -> true
            velocity < -flingVelocity -> false
            else -> fraction > 0.5f
        }
        // 指の速さを引き継いで、最後まで動かしきる
        animateTo(
            if (toOpen) width else 0f,
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            velocity,
        )
    }

    private fun animateTo(target: Float, spec: AnimationSpec<Float>, velocity: Float) {
        job?.cancel()
        isOpen = target > 0f
        animating = true
        job = scope.launch {
            try {
                animate(offset, target, velocity, spec) { value, _ -> offset = value }
            } finally {
                animating = false
            }
        }
    }
}

/** メニューの下の画面を暗くする濃さ（開ききったとき） */
private const val SCRIM_ALPHA = 0.45f

/**
 * 左から出すメニュー。content の上に、drawerContent を左から重ねる。
 * 開いている間は、メニューか暗くした部分を左へ引くと閉じ、暗くした部分をタップしても閉じる
 */
@Composable
fun SideDrawer(
    state: SideDrawerState,
    drawerWidth: Dp = 300.dp,
    drawerContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val fling = with(density) { 400.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        state.width = with(density) { drawerWidth.coerceAtMost(maxWidth).toPx() }
        content()
        if (state.visible) {
            val drag = rememberDraggableState { dx -> state.dragBy(dx) }
            Box(
                Modifier
                    .fillMaxSize()
                    .draggable(drag, Orientation.Horizontal, onDragStopped = { v -> state.settle(v, fling) })
                    .graphicsLayer { alpha = state.fraction }
                    .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                    .pointerInput(Unit) { detectTapGestures { state.close() } },
            )
            Box(
                Modifier
                    .width(drawerWidth)
                    .fillMaxHeight()
                    .offset { IntOffset((state.offset - state.width).roundToInt(), 0) }
                    .draggable(drag, Orientation.Horizontal, onDragStopped = { v -> state.settle(v, fling) }),
            ) { drawerContent() }
        }
    }
}

/**
 * 左端の帯から右へ引いたときに、メニューを指に合わせて引き出す（指の動いた分だけ出す。指の位置までは飛ばさない）。
 * 子（本の列や表紙）より先に指の動きを見て、右へ引いたときだけ横取りする。
 * タップ、上下のスクロール、本の列を左へ流す操作はそのまま子に渡す
 */
fun Modifier.edgeSwipeDrawer(
    edge: Dp,
    state: SideDrawerState,
    /** true を返すあいだは開かない（本棚で本を動かしている最中など） */
    blocked: () -> Boolean = { false },
): Modifier = pointerInput(edge, state) {
    val edgePx = edge.toPx()
    val slop = viewConfiguration.touchSlop
    val fling = 400.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.x > edgePx || state.isOpen) return@awaitEachGesture
        // はじく速さは、指を置いたところから測る（引き始めてから測ると、速くはじいたときに数が足りず、速さが 0 になる）
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(down)
        var dx = 0f
        var dy = 0f
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!ch.pressed || blocked()) return@awaitEachGesture
            tracker.addPointerInputChange(ch)
            dx += ch.position.x - ch.previousPosition.x
            dy += ch.position.y - ch.previousPosition.y
            if (abs(dy) > slop && abs(dy) >= abs(dx)) return@awaitEachGesture // 上下のスクロール
            if (dx < -slop) return@awaitEachGesture // 本の列を左へ流す
            if (dx > slop && dx > abs(dy)) break
        }
        // ここから指を離すまで、指に合わせて動かす
        state.dragBy(dx - slop)
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val ch = ev.changes.firstOrNull { it.id == down.id }
            ev.changes.forEach { it.consume() }
            if (ch == null || !ch.pressed) break
            tracker.addPointerInputChange(ch)
            state.dragBy(ch.position.x - ch.previousPosition.x)
        }
        state.settle(tracker.calculateVelocity().x, fling)
    }
}
