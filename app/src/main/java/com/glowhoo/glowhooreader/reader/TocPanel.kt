package com.glowhoo.glowhooreader.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.alpha
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.platform.LocalContext
import com.glowhoo.glowhooreader.epub.HighlightShare
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.Ribbon
import com.glowhoo.glowhooreader.ui.WeakText2
import com.glowhoo.glowhooreader.ui.ghColors

private val LeaderColor get() = ghColors.leader

/**
 * 下のバーの「目次」で出すパネル：目次・しおり・ハイライトの一覧をタブで切り替える。
 * タブを押すか、一覧を左右に払って切り替える。ほかの設定パネルと同じく下から出す
 */
@Composable
fun TocPanel(c: ReaderController, book: Book, onJump: (Int) -> Unit, onInfo: () -> Unit) {
    // タブに指が届きやすいよう、画面の4割ほどの高さにとどめる
    val height = (LocalConfiguration.current.screenHeightDp * 0.4f).dp
    // いま読んでいる章：いまのページより前にある、いちばん近い目次の項目
    val currentToc = c.toc.indices.lastOrNull { c.toc[it].page in 0..c.lastVisible }
    val pager = rememberPagerState(initialPage = c.tocTab) { 3 }
    val scope = rememberCoroutineScope()
    // 払って切り替えたら、タブの線もついてくる（半分を越えたところで移る）
    LaunchedEffect(pager.currentPage) { c.tocTab = pager.currentPage }
    val select: (Int) -> Unit = { i -> scope.launch { pager.animateScrollToPage(i) } }
    // 一覧の文字が本文と重なって読みにくくならないよう、ほかのパネルと違って透けさせない
    PanelBox(spacing = 0.dp, modifier = Modifier.height(height), bg = Night) {
        CompositionLocalProvider(LocalContentColor provides Paper) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ChoiceGroup(3, c.tocTab) {
                    TabLabel(c.tocTab == 0, "目次", null) { select(0) }
                    TabLabel(c.tocTab == 1, "しおり", book.bookmarks.size) { select(1) }
                    TabLabel(c.tocTab == 2, "ハイライト", book.marks.size) { select(2) }
                }
                // 書き出しのボタンは「ハイライト」タブのときだけ見せる（ハイライトがない本では見せない）。
                // ほかのタブでも場所は空けておき、タブを切り替えたときにタブの並びがずれないようにする
                ExportMarksButton(book, visible = c.tocTab == 2 && book.marks.isNotEmpty())
                IconButton(onClick = onInfo) { Icon(GhIcons.Info, "この本の詳細情報", tint = PaperMuted) }
            }
            HorizontalDivider(color = Hairline)
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Top) { tab ->
                // 目次は、いま読んでいる章が上のほうに見えるところから始める
                val list = rememberLazyListState(
                    initialFirstVisibleItemIndex = if (tab == 0) ((currentToc ?: 0) - 2).coerceAtLeast(0) else 0,
                )
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 6.dp)) {
                    when (tab) {
                        0 -> {
                            if (c.toc.isEmpty()) {
                                item { EmptyNote(if (c.loading) "読み込み中…" else "目次がありません") }
                            }
                            itemsIndexed(c.toc) { i, e ->
                                TocRow(e, current = i == currentToc) { onJump(e.page) }
                            }
                        }
                        1 -> {
                            val marks = book.bookmarks.sortedBy { c.bookmarkPages[it.id] ?: Int.MAX_VALUE }
                            if (marks.isEmpty()) {
                                item { EmptyNote("上のバーのしおりボタンか、画面の長押しでしおりを挟めます") }
                            }
                            items(marks, key = { it.id }) { b ->
                                val p = c.bookmarkPages[b.id] ?: -1
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = p >= 0) { onJump(p) }
                                        .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RibbonMark()
                                    Text(
                                        b.snippet.ifBlank { "（本文のないページ）" },
                                        color = Paper,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(start = 10.dp),
                                    )
                                    if (p >= 0) Text("${p + 1}", fontSize = 14.sp, color = PaperMuted, modifier = Modifier.padding(start = 10.dp))
                                    IconButton(onClick = { c.removeBookmark(b.id) }) {
                                        Icon(GhIcons.Delete, "しおりを削除", tint = PaperMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        else -> {
                            val marks = book.marks.sortedWith(
                                compareBy({ c.markPages[it.id] ?: Int.MAX_VALUE }, { it.start.spine }, { it.start.offset }),
                            )
                            if (marks.isEmpty()) {
                                item { EmptyNote("メニューを出しているときに文字を長押しして、ハイライトを付けられます") }
                            }
                            items(marks, key = { "m-" + it.id }) { m ->
                                val p = c.markPages[m.id] ?: -1
                                MarkRow(mark = m, page = p, onJump = { onJump(p) }, onEdit = { c.editMark(m) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** ハイライトとメモの書き出し。押すと小さなメニューで「共有」「コピー」を選ぶ */
@Composable
private fun ExportMarksButton(book: Book, visible: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    // その場で 200ms かけて浮かぶ・消える（タブの線が滑るのと同じ長さ）
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200, easing = EaseOutStrong), label = "export")
    Box(Modifier.alpha(alpha)) {
        IconButton(onClick = { open = true }, enabled = visible) { Icon(GhIcons.Share, "ハイライトを書き出す", tint = PaperMuted) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("共有") }, onClick = {
                open = false
                scope.launch { HighlightShare.share(context, book, HighlightShare.text(book)) }
            })
            DropdownMenuItem(text = { Text("コピー") }, onClick = {
                open = false
                scope.launch { HighlightShare.copy(context, HighlightShare.text(book)) }
            })
        }
    }
}

/** 目次パネルのタブの1つ。数があれば名前の右に小さく添える */
@Composable
private fun RowScope.TabLabel(selected: Boolean, label: String, count: Int?, onClick: () -> Unit) {
    Choice(selected, label, onClick = onClick) { color ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = color, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (count != null && count > 0) {
                Text("$count", color = PaperMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
            }
        }
    }
}

/** 目次の1行。印刷された本の目次のように、章名からページ番号まで点線でつなぐ */
@Composable
private fun TocRow(e: TocEntry, current: Boolean, onClick: () -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = e.page >= 0, onClick = onClick)
            .drawBehind {
                if (current) drawRect(Lamp, topLeft = Offset(2.dp.toPx(), 6.dp.toPx()), size = Size(3.dp.toPx(), size.height - 12.dp.toPx()))
            }
            .padding(start = (14 + 14 * e.level).dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
    ) {
        Text(
            e.label,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            color = if (current) Paper else WeakText2,
            onTextLayout = { layout = it },
            modifier = Modifier
                .weight(1f)
                .alignBy(LastBaseline)
                .drawBehind {
                    val l = layout ?: return@drawBehind
                    if (e.page < 0 || l.lineCount == 0) return@drawBehind
                    val last = l.lineCount - 1
                    val start = l.getLineRight(last) + 6.dp.toPx()
                    val end = size.width - 6.dp.toPx()
                    if (end - start < 8.dp.toPx()) return@drawBehind
                    val y = l.getLineBaseline(last) - 1.dp.toPx()
                    drawLine(
                        LeaderColor,
                        Offset(start, y),
                        Offset(end, y),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.2.dp.toPx(), 3.dp.toPx())),
                    )
                },
        )
        if (e.page >= 0) {
            Text("${e.page + 1}", fontSize = 14.sp, color = PaperMuted, modifier = Modifier.alignBy(LastBaseline))
        }
    }
}

/** しおりの印。読書画面の上のバーのしおりボタンと同じ赤いリボン */
@Composable
private fun RibbonMark() {
    Canvas(Modifier.size(10.dp, 16.dp)) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height)
            lineTo(size.width / 2, size.height * 0.75f)
            lineTo(0f, size.height)
            close()
        }
        drawPath(path, Ribbon)
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(
        text,
        color = PaperMuted,
        fontSize = 14.sp,
        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
    )
}
