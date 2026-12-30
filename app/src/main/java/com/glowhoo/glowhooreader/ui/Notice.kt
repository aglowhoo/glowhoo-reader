package com.glowhoo.glowhooreader.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * 画面の下に出す、紙の色の丸い帯のお知らせ（Android の小さなお知らせ「トースト」の代わり）。
 * 帯を出す場所（NoticeHost）が画面にないとき（本棚・読書画面の外、裏で動いているときなど）は、トーストで出す
 */
object Notice {
    class Msg(val text: String, val long: Boolean)

    private val flow = MutableSharedFlow<Msg>(extraBufferCapacity = 8)
    private val hosts = AtomicInteger(0)
    private val main = Handler(Looper.getMainLooper())
    /** 帯が画面から消えきる時刻（SystemClock.uptimeMillis）。読書画面は、それまでページを写さない */
    @Volatile var busyUntil = 0L

    /** どのスレッドから呼んでもよい */
    fun show(context: Context, text: String, long: Boolean = false) {
        if (hosts.get() > 0 && flow.tryEmit(Msg(text, long))) return
        val app = context.applicationContext
        main.post { Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
    }

    @Composable
    internal fun Collect(onMsg: (Msg) -> Unit) {
        DisposableEffect(Unit) {
            hosts.incrementAndGet()
            onDispose { hosts.decrementAndGet() }
        }
        LaunchedEffect(Unit) { flow.collect { onMsg(it) } }
    }
}

/** お知らせの帯を出す場所。画面いちばん外側の Box の中に置く */
@Composable
fun BoxScope.NoticeHost() {
    var current by remember { mutableStateOf<Notice.Msg?>(null) }
    var shown by remember { mutableStateOf<Notice.Msg?>(null) }
    Notice.Collect { current = it }
    LaunchedEffect(current) {
        val m = current ?: return@LaunchedEffect
        shown = m
        Notice.busyUntil = android.os.SystemClock.uptimeMillis() + (if (m.long) 4_000 else 2_500) + 400
        delay(if (m.long) 4_000 else 2_500)
        if (current === m) current = null
    }
    AnimatedVisibility(
        visible = current != null,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(tween(220, easing = EaseOutStrong)) { it / 2 } + fadeIn(tween(220)),
        exit = fadeOut(tween(160)),
    ) {
        NoticePill(shown?.text.orEmpty())
    }
}

/** 紙の色の丸い帯。action を渡すと右に灯り色の文字のボタン（「元に戻す」など）を付ける */
@Composable
fun NoticePill(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(999.dp))
            .background(ghColors.inverseSurface, RoundedCornerShape(999.dp))
            .heightIn(min = 48.dp)
            .padding(start = 18.dp, end = if (action != null) 4.dp else 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = ghColors.inverseOnSurface, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(action, color = ghColors.inversePrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

/** 画面いっぱいの Box で中身を包み、お知らせの帯を重ねる */
@Composable
fun WithNotices(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        NoticeHost()
    }
}
