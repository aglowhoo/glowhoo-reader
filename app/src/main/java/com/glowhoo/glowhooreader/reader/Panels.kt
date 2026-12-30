package com.glowhoo.glowhooreader.reader

import com.glowhoo.glowhooreader.ui.Notice
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.FontStore
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.ReaderSettings
import com.glowhoo.glowhooreader.data.ReaderTheme
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.data.TapAction
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import com.glowhoo.glowhooreader.data.FontChoice
import com.glowhoo.glowhooreader.data.Look
import com.glowhoo.glowhooreader.data.LookKey
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import com.glowhoo.glowhooreader.ui.Accent
import com.glowhoo.glowhooreader.ui.EaseInOutStrong
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.rememberReduceMotion
import com.glowhoo.glowhooreader.ui.Gothic
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Mincho
import com.glowhoo.glowhooreader.ui.OnLamp
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.MutedText
import com.glowhoo.glowhooreader.ui.PanelBg
import com.glowhoo.glowhooreader.ui.OnPrimary
import com.glowhoo.glowhooreader.ui.Outline
import com.glowhoo.glowhooreader.ui.ghColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SIZES3 = listOf("小", "標準", "大")
private val LineColor get() = Outline
private const val FONT_SAMPLE = "夜更けに、本をひらく。"

private val PanelShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
private val PanelShadow = Color(0x1F000000)
private val PanelEdge get() = Paper.copy(alpha = 0.10f)

@Composable
internal fun PanelBox(spacing: Dp = 12.dp, modifier: Modifier = Modifier, bg: Color = PanelBg, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            // 本文の上に重なっていることが分かるよう、上へやわらかい影を落とす
            .drawBehind {
                val h = 12.dp.toPx()
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, PanelShadow), startY = -h, endY = 0f),
                    topLeft = Offset(0f, -h),
                    size = Size(size.width, h),
                )
            }
            .clip(PanelShape)
            .background(bg)
            .grain()
            // 上の縁に灯りが当たったような細い明るい線
            .drawWithContent {
                drawContent()
                drawRect(PanelEdge, size = Size(size.width, 1.dp.toPx()))
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
private fun SettingRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = PaperMuted, fontSize = 14.sp, modifier = Modifier.width(76.dp))
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 選べるものの1つ。選んでいるものは灯り色にして下に線を引く（箱では囲まない） */
@Composable
internal fun RowScope.Choice(
    selected: Boolean,
    description: String,
    height: Dp = 44.dp,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    Box(
        Modifier
            .weight(1f)
            .height(height)
            .pressClickable(onClick = onClick)
            .semantics {
                contentDescription = description
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        content(if (selected) Lamp else PaperMuted)
    }
}

/**
 * 選択肢を同じ幅で並べ、選んでいるものの下に灯り色の線を引く。
 * 選び直すと、線が隣へ 200ms で滑る（アニメーションを削除しているときは、すぐ移る）
 */
@Composable
internal fun RowScope.ChoiceGroup(count: Int, selected: Int, content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(Modifier.weight(1f)) {
        val seg = maxWidth / count
        val reduce = rememberReduceMotion()
        val x by animateDpAsState(
            targetValue = seg * selected.coerceAtLeast(0) + seg * 0.15f,
            animationSpec = if (reduce) snap() else tween(200, easing = EaseInOutStrong),
            label = "choice",
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        if (selected >= 0) {
            Box(Modifier.align(Alignment.BottomStart).offset(x = x).width(seg * 0.7f).height(2.dp).background(Lamp))
        }
    }
}

@Composable
private fun RowScope.Segmented(options: List<String>, selected: Int, height: Dp = 44.dp, onSelect: (Int) -> Unit) {
    ChoiceGroup(options.size, selected) {
        options.forEachIndexed { i, s ->
            Choice(i == selected, s, height, { onSelect(i) }) { color ->
                Text(s, color = if (i == selected) color else Paper, fontSize = 16.sp)
            }
        }
    }
}

/** 行間の図。縦書きの本では縦線、横書きの本では横線の間隔で示す */
@Composable
private fun LineGlyph(level: Int, vertical: Boolean, color: Color) {
    Canvas(Modifier.size(26.dp)) {
        val gap = listOf(4f, 7f, 10f)[level].dp.toPx()
        val stroke = 2.dp.toPx()
        val pad = 3.dp.toPx()
        for (k in -1..1) {
            if (vertical) {
                val x = size.width / 2 + k * gap
                drawLine(color, Offset(x, pad), Offset(x, size.height - pad), stroke)
            } else {
                val y = size.height / 2 + k * gap
                drawLine(color, Offset(pad, y), Offset(size.width - pad, y), stroke)
            }
        }
    }
}

/** 余白の図。ページの枠の中で、本文の入る部分（塗りつぶし）がどれだけ空くかで示す */
@Composable
private fun MarginGlyph(level: Int, leftRight: Boolean, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val frame = 1.2.dp.toPx()
        val outer = 2.dp.toPx()
        drawRect(
            color,
            topLeft = Offset(outer, outer),
            size = Size(size.width - outer * 2, size.height - outer * 2),
            style = Stroke(frame),
        )
        val inset = listOf(3f, 5f, 7f)[level].dp.toPx()
        val other = 5f.dp.toPx()
        val ix = if (leftRight) inset else other
        val iy = if (leftRight) other else inset
        drawRect(color.copy(alpha = color.alpha * 0.45f), topLeft = Offset(ix, iy), size = Size(size.width - ix * 2, size.height - iy * 2))
    }
}

/** フォントの見本を、そのフォントで出すための FontFamily */
@Composable
private fun rememberFontFamily(f: FontChoice): FontFamily = remember(f.id) {
    when (f.id) {
        "mincho" -> Mincho
        "gothic" -> Gothic
        else -> runCatching { FontStore.file(f)?.let { FontFamily(Typeface.createFromFile(it)) } }.getOrNull() ?: FontFamily.Serif
    }
}

// ---------------------------------------------------------------- 文字

@Composable
fun TextPanel(s: ReaderSettings, book: Book, vertical: Boolean) {
    var fontDialog by remember { mutableStateOf(false) }
    val custom by FontStore.custom.collectAsState()
    val font = (FontStore.builtIn + custom).firstOrNull { it.id == s.fontId } ?: FontStore.builtIn[0]
    PanelBox(spacing = 6.dp) {
        SettingRow("行間") {
            ChoiceGroup(3, s.lineSpacing) {
                SIZES3.forEachIndexed { i, label ->
                    Choice(i == s.lineSpacing, "行間 $label", onClick = { Look.change(book.id, LookKey.LINE_SPACING) { it.copy(lineSpacing = i) } }) { color ->
                        LineGlyph(i, vertical, color)
                    }
                }
            }
        }
        SettingRow("フォント") {
            Row(
                Modifier.weight(1f).height(48.dp).pressClickable { fontDialog = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        FONT_SAMPLE,
                        color = Paper,
                        fontFamily = rememberFontFamily(font),
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(font.label, color = PaperMuted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("›", color = PaperMuted, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        SettingRow("文字サイズ") {
            fun step(d: Int) = Look.change(book.id, LookKey.FONT_SCALE) { it.copy(fontScale = (it.fontScale + d).coerceIn(50, 300)) }
            Box(
                Modifier.weight(1f).height(44.dp).pressClickable { step(-10) }.semantics { contentDescription = "文字を小さく" },
                contentAlignment = Alignment.Center,
            ) { Text("あ", color = Paper, fontSize = 13.sp) }
            Box(
                Modifier.weight(1f).height(44.dp).pressClickable { Look.change(book.id, LookKey.FONT_SCALE) { it.copy(fontScale = 100) } }
                    .semantics { contentDescription = "文字の大きさ ${s.fontScale}%。押すと標準に戻す" },
                contentAlignment = Alignment.Center,
            ) { Text("${s.fontScale}%", color = Paper, fontSize = 16.sp) }
            Box(
                Modifier.weight(1f).height(44.dp).pressClickable { step(10) }.semantics { contentDescription = "文字を大きく" },
                contentAlignment = Alignment.Center,
            ) { Text("あ", color = Paper, fontSize = 24.sp) }
        }
        SettingRow("上下余白") {
            ChoiceGroup(3, s.marginV) {
                SIZES3.forEachIndexed { i, label ->
                    Choice(i == s.marginV, "上下余白 $label", onClick = { Look.change(book.id, LookKey.MARGIN) { it.copy(marginV = i) } }) { color ->
                        MarginGlyph(i, leftRight = false, color = color)
                    }
                }
            }
        }
        SettingRow("左右余白") {
            ChoiceGroup(3, s.marginH) {
                SIZES3.forEachIndexed { i, label ->
                    Choice(i == s.marginH, "左右余白 $label", onClick = { Look.change(book.id, LookKey.MARGIN) { it.copy(marginH = i) } }) { color ->
                        MarginGlyph(i, leftRight = true, color = color)
                    }
                }
            }
        }
        OwnLookRow(s, book, listOf(LookKey.FONT_SCALE, LookKey.LINE_SPACING, LookKey.MARGIN, LookKey.FONT))
    }
    if (fontDialog) FontDialog(s.fontId, book.id) { fontDialog = false }
}

/**
 * この本だけの設定を使っているときに、パネルのいちばん下に出す行。
 * 「共通に戻す」でこの本の設定を消し、「共通にする」で今の値をほかの本の共通の設定にする
 */
@Composable
private fun OwnLookRow(s: ReaderSettings, book: Book, keys: List<LookKey>) {
    val common by SettingsStore.state.collectAsState()
    if (!common.hasOwnLook(book.look, keys)) return
    HorizontalDivider(color = Hairline)
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("この本だけの設定です", color = PaperMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box(Modifier.heightIn(min = 44.dp).pressClickable { Look.resetToCommon(book.id, keys) }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("共通に戻す", color = Paper, fontSize = 14.sp)
        }
        Box(Modifier.heightIn(min = 44.dp).pressClickable { Look.makeCommon(book.id, keys) }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("共通にする", color = Paper, fontSize = 14.sp)
        }
    }
}

@Composable
private fun FontDialog(currentId: String, bookId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val custom by FontStore.custom.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val r = withContext(Dispatchers.IO) { FontStore.import(context, uri) }
            r.onSuccess { f -> Look.change(bookId, LookKey.FONT) { it.copy(fontId = f.id) } }
                .onFailure { Notice.show(context, it.message ?: "読み込めませんでした", long = true) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("フォント") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
        dismissButton = { TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("TTF/OTFを追加") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (FontStore.builtIn + custom).forEach { f ->
                    val sel = f.id == currentId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { Look.change(bookId, LookKey.FONT) { it.copy(fontId = f.id) } }
                            .drawBehind { if (sel) drawRect(Lamp, size = Size(3.dp.toPx(), size.height)) }
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(FONT_SAMPLE, fontFamily = rememberFontFamily(f), fontSize = 18.sp, color = Paper, maxLines = 1)
                            Text(f.label, fontSize = 14.sp, color = if (sel) Lamp else PaperMuted)
                            Text(f.note, fontSize = 11.sp, color = PaperMuted)
                        }
                        if (f.custom) {
                            IconButton(onClick = {
                                FontStore.delete(f.id)
                                if (currentId == f.id) Look.change(bookId, LookKey.FONT) { it.copy(fontId = "mincho") }
                            }) { Icon(GhIcons.Delete, "フォントを削除", tint = PaperMuted) }
                        }
                    }
                }
            }
        },
    )
}

// ---------------------------------------------------------------- 明るさ・テーマ

@Composable
fun ThemePanel(s: ReaderSettings, book: Book, night: Boolean) {
    PanelBox {
        // 自動の切り替えがオンのときは、今どちらのテーマを選んでいるかを添える（選ぶと、今の時間帯のほうが変わる）
        if (s.autoNight) {
            Text(
                if (night) "夜のテーマ" else "昼のテーマ",
                color = PaperMuted,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                textAlign = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ReaderTheme.entries.forEach { t ->
                val sel = t.id == s.theme
                Column(
                    // 5つのテーマを1行に収めるため、幅を等分する
                    Modifier.weight(1f).pressClickable {
                        // 夜のテーマは全部の本で共通。昼のテーマは、今までどおり本ごとに覚える設定に従う
                        if (night) SettingsStore.update { it.copy(nightTheme = t.id) }
                        else Look.change(book.id, LookKey.THEME) { it.copy(theme = t.id) }
                    }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 小さな縦書きのページ。右の列から読む
                    Row(
                        Modifier
                            .size(50.dp, 70.dp)
                            .background(t.bg, RoundedCornerShape(2.dp))
                            .border(if (sel) 2.dp else 1.dp, if (sel) Lamp else LineColor, RoundedCornerShape(2.dp))
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End),
                    ) {
                        listOf("夜の灯り", "本をひらく").forEach { col ->
                            Text(
                                col.toList().joinToString("\n"),
                                color = t.fg,
                                fontSize = 10.sp,
                                lineHeight = 11.5.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Text(
                        t.label,
                        color = if (sel) Lamp else Paper,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        // 「低コントラスト」は等分した幅より少し長いので、隣の欄まではみ出して出す（切らない）
                        modifier = Modifier.padding(top = 4.dp).wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
        HorizontalDivider(color = Hairline)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(GhIcons.Brightness, null, tint = MutedText, modifier = Modifier.size(18.dp))
            Slider(
                value = s.brightness,
                onValueChange = { v -> SettingsStore.update { it.copy(brightness = v, useSystemBrightness = false) } },
                valueRange = 0.02f..1f,
                colors = SliderDefaults.colors(thumbColor = Lamp, activeTrackColor = Lamp, inactiveTrackColor = LineColor),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Icon(GhIcons.Brightness, null, tint = Paper, modifier = Modifier.size(28.dp))
        }
        CheckRow("システム設定を使用", s.useSystemBrightness) { v -> SettingsStore.update { it.copy(useSystemBrightness = v) } }
        CheckRow("画面の自動消灯を無効にする", s.keepScreenOn) { v -> SettingsStore.update { it.copy(keepScreenOn = v) } }
        CheckRow("ダークモードのときは夜のテーマにする", s.autoNight) { v -> SettingsStore.update { it.copy(autoNight = v) } }
        // 夜のテーマは本ごとに覚えないので、夜のあいだは「この本だけの設定です」を出さない
        if (!night) OwnLookRow(s, book, listOf(LookKey.THEME))
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Paper, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(checkedColor = Accent, checkmarkColor = OnPrimary, uncheckedColor = MutedText),
        )
    }
}

// ---------------------------------------------------------------- ページ送り

@Composable
fun PagingPanel(book: Book, s: ReaderSettings) {
    // スクロールしなくても全部見えるように、行を詰めて並べる
    PanelBox(spacing = 8.dp) {
        Row(Modifier.fillMaxWidth()) {
            DirTab("左とじ（横書き）", !book.isVertical, Modifier.weight(1f)) {
                Library.updateBook(book.id) { it.copy(direction = "horizontal") }
            }
            DirTab("右とじ（縦書き）", book.isVertical, Modifier.weight(1f)) {
                Library.updateBook(book.id) { it.copy(direction = "vertical") }
            }
        }
        Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (book.direction == "auto") "本の向きから自動で判定しています" else "この本だけ手動で切り替えています",
                color = MutedText,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            if (book.direction != "auto") {
                SmallLink("自動判定に戻す") { Library.updateBook(book.id) { it.copy(direction = "auto") } }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ページ送り", color = Paper, fontSize = 14.sp, modifier = Modifier.width(96.dp))
            Segmented(
                listOf("スライド", "フェード"),
                listOf("slide", "fade").indexOf(s.pageTurn).coerceAtLeast(0),
                height = 36.dp,
            ) { i -> SettingsStore.update { it.copy(pageTurn = listOf("slide", "fade")[i]) } }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "タップ（" + (if (book.isVertical) "縦書き" else "横書き") + "の本・押して切り替え）",
                color = Paper,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            SmallLink("元に戻す") {
                SettingsStore.update {
                    if (book.isVertical) it.copy(tapVertical = ReaderSettings().tapVertical)
                    else it.copy(tapHorizontal = ReaderSettings().tapHorizontal)
                }
            }
        }
        TapZoneEditor(book.isVertical, s)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("音量ボタン", color = Paper, fontSize = 14.sp, modifier = Modifier.width(96.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Segmented(
                    listOf("オフ", "＋で次", "－で次"),
                    listOf("off", "upNext", "downNext").indexOf(s.volumeKeys).coerceAtLeast(0),
                    height = 36.dp,
                ) { i -> SettingsStore.update { it.copy(volumeKeys = listOf("off", "upNext", "downNext")[i]) } }
            }
        }
    }
}

@Composable
private fun SmallLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Accent,
        fontSize = 14.sp,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/** 画面を左・中央・右の3つに分けた図。押すたびに 次へ → 前へ → メニュー → なし と切り替わる */
@Composable
private fun TapZoneEditor(vertical: Boolean, s: ReaderSettings) {
    val zones = s.tapZones(vertical)
    Row(Modifier.fillMaxWidth().height(50.dp).border(1.dp, LineColor, RoundedCornerShape(8.dp))) {
        val weights = listOf(3f, 4f, 3f)
        zones.forEachIndexed { i, a ->
            Box(
                Modifier
                    .weight(weights[i])
                    .fillMaxHeight()
                    .background(if (a == TapAction.MENU) ghColors.menuZone else Color.Transparent)
                    .clickable {
                        val order = TapAction.entries
                        val nextAction = order[(order.indexOf(a) + 1) % order.size]
                        SettingsStore.update { it.withTapZone(vertical, i, nextAction) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(a.label, color = if (a == TapAction.NONE) MutedText else Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            if (i < 2) Box(Modifier.width(1.dp).fillMaxHeight().background(LineColor))
        }
    }
}

@Composable
private fun DirTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Text(
            label,
            color = if (selected) Paper else MutedText,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (selected) Accent else Color.Transparent))
    }
}

// ---------------------------------------------------------------- その他

@Composable
fun OtherPanel(s: ReaderSettings) {
    PanelBox {
        CheckRow("書籍名とページ番号を表示", s.showHeader) { v -> SettingsStore.update { it.copy(showHeader = v) } }
        CheckRow("章の残りページを表示", s.showChapterLeft) { v -> SettingsStore.update { it.copy(showChapterLeft = v) } }
        CheckRow("横向きの広い画面では見開きにする", s.spread) { v -> SettingsStore.update { it.copy(spread = v) } }
        CheckRow("ステータスバーを常に表示", s.alwaysShowStatusBar) { v -> SettingsStore.update { it.copy(alwaysShowStatusBar = v) } }
    }
}
