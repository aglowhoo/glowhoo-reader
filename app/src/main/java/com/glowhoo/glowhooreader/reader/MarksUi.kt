package com.glowhoo.glowhooreader.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import com.glowhoo.glowhooreader.ui.ghColors
import com.glowhoo.glowhooreader.ui.BarBg
import com.glowhoo.glowhooreader.ui.EaseInOutStrong
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.rememberReduceMotion
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.LampFill
import com.glowhoo.glowhooreader.ui.Danger
import com.glowhoo.glowhooreader.ui.WeakText
import com.glowhoo.glowhooreader.ui.Outline
import com.glowhoo.glowhooreader.ui.NightDeep

/** マークの色。fill は一覧や見本に使う色（本文の塗りは reader.js の CSS） */
enum class MarkColor(val id: String, val label: String, val fill: Color, val line: Color) {
    YELLOW("yellow", "黄", Color(0xFFFFD84D), Color(0xFFD9A400)),
    PINK("pink", "桃", Color(0xFFFF8FB4), Color(0xFFE0457B)),
    BLUE("blue", "青", Color(0xFF86BDFF), Color(0xFF2F7FE0)),
    GREEN("green", "緑", Color(0xFF94DCA0), Color(0xFF2E9E4F));

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: YELLOW
    }
}

private val PagePaper = Color(0xFFF3E9D2)
private val PageInk = Color(0xFF3A2E20)
private val MarkerInk = Color(0xFF2A2214)
private val Disabled get() = Outline

/**
 * マークした文を、付けたとおりの見た目（マーカーの塗り、または色の付いた下線）で出す。
 * underlineColor は下線の色（紙の上では濃い色、夜の面の上では明るい色を渡す）
 */
@Composable
fun MarkedText(
    text: String,
    style: String,
    color: MarkColor,
    textColor: Color,
    underlineColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    val underline = style == "underline"
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        if (underline) AnnotatedString(text)
        else buildAnnotatedString { withStyle(SpanStyle(background = color.fill, color = MarkerInk)) { append(text) } },
        color = textColor,
        fontSize = fontSize,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val l = layout ?: return@drawBehind
            if (!underline) return@drawBehind
            val w = 2.dp.toPx()
            for (i in 0 until l.lineCount) {
                val y = l.getLineBottom(i) - w
                drawLine(underlineColor, Offset(l.getLineLeft(i), y), Offset(l.getLineRight(i), y), w)
            }
        },
    )
}

/** マーカー・下線とメモを付ける・直すダイアログ */
@Composable
fun MarkDialog(c: ReaderController, d: MarkDraft) {
    var style by remember(d) { mutableStateOf(d.style) }
    var color by remember(d) { mutableStateOf(d.color) }
    var note by remember(d) { mutableStateOf(d.note) }
    val mc = MarkColor.of(color)
    val underline = style == "underline"
    AlertDialog(
        onDismissRequest = { c.markDraft = null },
        title = { Text(if (d.id == null) "ハイライトを付ける" else "ハイライトを直す") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 選んでいる種類と色の見た目を、紙の上でそのまま見せる
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(PagePaper, RoundedCornerShape(3.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    MarkedText(
                        d.text,
                        style = style,
                        color = mc,
                        textColor = PageInk,
                        underlineColor = mc.line,
                        fontSize = 15.sp,
                        lineHeight = 26.sp,
                        maxLines = 3,
                    )
                }
                // ハイライト・下線の切り替え。選んでいるほうの下の線が、隣へ滑る
                val reduce = rememberReduceMotion()
                val lineX by animateDpAsState(
                    targetValue = if (underline) STYLE_TAB_WIDTH else 0.dp,
                    animationSpec = if (reduce) snap() else tween(200, easing = EaseInOutStrong),
                    label = "styleTab",
                )
                Box {
                    Row {
                        StyleTab("ハイライト", !underline) { style = "marker" }
                        StyleTab("下線", underline) { style = "underline" }
                    }
                    Box(Modifier.align(Alignment.BottomStart).offset(x = lineX).width(STYLE_TAB_WIDTH).height(2.dp).background(Lamp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MarkColor.entries.forEach { m ->
                        val sel = m.id == color
                        // 選んでいる色は、外側に灯り色の輪を付ける
                        Box(
                            Modifier
                                .size(44.dp)
                                .border(2.dp, if (sel) Lamp else Color.Transparent, CircleShape)
                                .pressClickable { color = m.id }
                                .semantics { contentDescription = m.label + "色" }
                                .padding(6.dp)
                                .background(if (underline) Color.Transparent else m.fill, CircleShape)
                                .border(2.dp, if (underline) m.fill else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (underline) Box(Modifier.width(16.dp).height(3.dp).background(m.fill))
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("メモ（なくてもよい）") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { c.saveMark(d.copy(style = style, color = color, note = note)) }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (d.id != null) {
                    TextButton(onClick = { c.deleteMark(d.id) }) { Text("ハイライトを削除", color = Danger) }
                }
                TextButton(onClick = { c.markDraft = null }) { Text("キャンセル", color = PaperMuted) }
            }
        },
    )
}

private val STYLE_TAB_WIDTH = 88.dp

/** ハイライト・下線の切り替えの1つ。選んでいるほうは灯り色（下の線は MarkDialog が引く） */
@Composable
private fun StyleTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.width(STYLE_TAB_WIDTH).height(40.dp).pressClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Lamp else PaperMuted, fontSize = 16.sp)
    }
}

/** 検索結果の一覧の1行：章の見出し、またはヒット1件 */
private sealed interface SearchItem {
    data class Header(val label: String, val count: Int) : SearchItem
    data class Hit(val index: Int, val hit: SearchHit) : SearchItem
}

/** ヒットを章ごとにまとめる。章はヒットのページより前にある、いちばん近い目次の項目とする */
private fun groupByChapter(hits: List<SearchHit>, toc: List<TocEntry>): List<SearchItem> {
    val chapters = toc.filter { it.page >= 0 }.sortedBy { it.page }
    if (chapters.isEmpty()) return hits.mapIndexed { i, h -> SearchItem.Hit(i, h) }
    val out = mutableListOf<SearchItem>()
    var current: String? = null
    var headerAt = -1
    var count = 0
    hits.forEachIndexed { i, h ->
        val label = chapters.lastOrNull { it.page <= h.page }?.label ?: "はじめ"
        if (label != current) {
            if (headerAt >= 0) out[headerAt] = SearchItem.Header(current!!, count)
            current = label
            headerAt = out.size
            count = 0
            out += SearchItem.Header(label, 0)
        }
        count++
        out += SearchItem.Hit(i, h)
    }
    if (headerAt >= 0) out[headerAt] = SearchItem.Header(current!!, count)
    return out
}

/** 本の中の検索：入力欄と結果の一覧（全画面） */
@Composable
fun SearchScreen(c: ReaderController) {
    Dialog(
        onDismissRequest = { c.searchOpen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        var q by remember { mutableStateOf(c.searchQuery) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (c.searchQuery.isBlank()) focus.requestFocus() }
        BackHandler { c.searchOpen = false }
        val items = remember(c.searchHits, c.toc) { groupByChapter(c.searchHits, c.toc) }
        Column(Modifier.fillMaxSize().background(Night).grain()) {
            Row(
                Modifier.fillMaxWidth().background(BarBg).grain().statusBarsPadding().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { c.searchOpen = false }) { Icon(GhIcons.ArrowBack, "閉じる", tint = Paper) }
                TextField(
                    value = q,
                    onValueChange = { q = it },
                    placeholder = { Text("本の中を検索") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { c.runSearch(q.trim()) }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(onClick = { c.runSearch(q.trim()) }) { Icon(GhIcons.Search, "検索", tint = Paper) }
            }
            if (c.searchDone) {
                Text(
                    if (c.searchHits.isEmpty()) "「${c.searchQuery}」は見つかりませんでした"
                    else "${c.searchHits.size}件" + if (c.searchHits.size >= 500) "（500件まで表示）" else "",
                    color = PaperMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f).imePadding()) {
                items(items) { item ->
                    when (item) {
                        is SearchItem.Header -> Row(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind { drawLine(Hairline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                item.label,
                                color = Paper,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("${item.count}", color = PaperMuted, fontSize = 12.sp)
                        }

                        is SearchItem.Hit -> Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { c.openSearchHit(item.index) }
                                .padding(start = 26.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val h = item.hit
                            Text(
                                buildAnnotatedString {
                                    append("…" + h.before)
                                    withStyle(SpanStyle(background = LampFill.copy(alpha = 0.33f), color = Paper)) { append(h.match) }
                                    append(h.after + "…")
                                },
                                color = WeakText,
                                fontSize = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (h.page >= 0) {
                                Text("${h.page + 1}", color = PaperMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
            }
        }
    }
}

/** 検索結果から本文に移ったあと、画面の下に出す「前の結果・次の結果」のバー */
@Composable
fun SearchStepBar(c: ReaderController, vertical: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(12.dp)
            .background(NightDeep.copy(alpha = 0xEB / 255f), RoundedCornerShape(24.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { c.searchOpen = true }) { Icon(GhIcons.Search, "検索結果の一覧", tint = Paper) }
        Text(
            "「${c.searchQuery}」 ${c.searchIndex + 1}/${c.searchHits.size}",
            color = Paper,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // 縦書きは左が先へ進む向きなので、矢印の並びも本の向きに合わせる
        val prev = @Composable {
            IconButton(onClick = { c.searchStep(-1) }, enabled = c.searchIndex > 0) {
                Text("前", color = if (c.searchIndex > 0) Paper else Disabled, fontWeight = FontWeight.Bold)
            }
        }
        val next = @Composable {
            IconButton(onClick = { c.searchStep(1) }, enabled = c.searchIndex < c.searchHits.lastIndex) {
                Text("次", color = if (c.searchIndex < c.searchHits.lastIndex) Paper else Disabled, fontWeight = FontWeight.Bold)
            }
        }
        if (vertical) { next(); prev() } else { prev(); next() }
        IconButton(onClick = { c.closeSearch() }) { Icon(GhIcons.Close, "検索を終える", tint = Paper) }
    }
}

/** 目次パネルの「ハイライト」タブの1行。押すとそのページへ、鉛筆で色・メモを直す（削除も直す画面から） */
@Composable
fun MarkRow(mark: com.glowhoo.glowhooreader.data.Mark, page: Int, onJump: () -> Unit, onEdit: () -> Unit) {
    val mc = MarkColor.of(mark.color)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = page >= 0, onClick = onJump)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            MarkedText(
                mark.text,
                style = mark.style,
                color = mc,
                textColor = Paper,
                underlineColor = if (ghColors.light) mc.line else mc.fill,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                maxLines = 2,
            )
            if (mark.note.isNotBlank()) {
                Text(
                    mark.note,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = PaperMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(start = 10.dp, top = 4.dp)
                        .drawBehind { drawLine(Outline, Offset(0f, 0f), Offset(0f, size.height), 2.dp.toPx()) }
                        .padding(start = 8.dp),
                )
            }
        }
        if (page >= 0) Text("${page + 1}", fontSize = 14.sp, color = PaperMuted, modifier = Modifier.padding(start = 10.dp))
        IconButton(onClick = onEdit) { Icon(GhIcons.Edit, "ハイライトを直す", tint = PaperMuted, modifier = Modifier.size(18.dp)) }
    }
}
