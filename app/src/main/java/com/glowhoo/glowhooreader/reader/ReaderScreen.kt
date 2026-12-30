package com.glowhoo.glowhooreader.reader

import android.graphics.BitmapFactory
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.ReaderSettings
import com.glowhoo.glowhooreader.data.ReaderTheme
import com.glowhoo.glowhooreader.data.SettingsStore
import androidx.compose.animation.EnterTransition
import com.glowhoo.glowhooreader.ui.Accent
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.rememberReduceMotion
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.Ribbon
import com.glowhoo.glowhooreader.ui.BarBg
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.formatSize
import com.glowhoo.glowhooreader.ui.Outline
import com.glowhoo.glowhooreader.ui.ghColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(c: ReaderController, rotate: RotateAsk, onClose: () -> Unit) {
    val common by SettingsStore.state.collectAsState()
    val lib by Library.state.collectAsState()
    val book = lib.books.firstOrNull { it.id == c.bookId }
    if (book == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // この本で使う設定（本ごとに覚える見た目は、この本の値を使う）
    // 夜のテーマへの自動切り替えがオンなら、端末がダークモードのあいだは夜のテーマにする（読んでいる途中に切り替わっても、その場で変わる）
    val systemDark = isSystemInDarkTheme()
    val settings = remember(common, book.look, systemDark) { common.forBook(book.look).forTime(systemDark) }
    val theme = ReaderTheme.of(settings.theme)
    val density = LocalDensity.current
    val topInset = with(density) {
        maxOf(WindowInsets.statusBarsIgnoringVisibility.getTop(this), WindowInsets.displayCutout.getTop(this)).toDp().value
    }
    val settingsJson = remember(settings, book.isVertical, topInset) {
        readerSettingsJson(settings, book.isVertical, topInset)
    }
    LaunchedEffect(settingsJson, c.meta, c.pageReady) {
        if (topInset <= 0f) return@LaunchedEffect
        c.vertical = book.isVertical
        c.applySettings(settingsJson)
    }
    LaunchedEffect(settings.pageTurn) { c.pageView.fade = settings.pageTurn == "fade" }
    LaunchedEffect(theme) { c.pageView.setPageColor(theme.bg.toArgb()) }
    LaunchedEffect(book.bookmarks) { if (!c.loading) c.refreshBookmarkPages() }
    LaunchedEffect(book.marks) { if (!c.loading) c.refreshMarks() }
    val menuShown = c.menuVisible || c.panel != null
    LaunchedEffect(menuShown) { if (!menuShown) c.menuHiddenAt = android.os.SystemClock.uptimeMillis() }
    // 文字は、メニュー（上下のバー）を出しているときだけ長押しで選べる。
    // 選び始めるとメニューは隠れるが、選んでいる間は選べるままにする
    LaunchedEffect(c.menuVisible, c.panel, c.loading, c.selectionActive) {
        c.setSelectable(((c.menuVisible && c.panel == null) || c.selectionActive) && !c.loading)
    }
    WindowEffects(c, settings, theme)

    // メニューやパネルを閉じたり、しおり・マークが変わったりしたら、落ち着いたところで今のページを写しておく
    // （次に本を開いたとき、組み立てが済むまで見せる画像。撮れるかどうかは c.scheduleShot の中で調べる）
    LaunchedEffect(
        c.loading, menuShown, c.imagePath, c.searchIndex, c.searchOpen,
        c.markDraft, c.showInfo, c.selectionActive, c.resumeShot, book.bookmarks, book.marks, c.noteOpen,
    ) { c.scheduleShot() }

    BackHandler(enabled = c.searchIndex >= 0) { c.closeSearch() }
    // 表示設定などのパネルを開いているときは、パネルだけ閉じる。
    // メニュー（上下のバー）だけを出しているときの戻るは、そのまま本を閉じる（本棚に戻る）
    BackHandler(enabled = c.panel != null) { c.panel = null }
    // 注の欄を出しているときの戻るは、欄だけを閉じる
    BackHandler(enabled = c.noteOpen) { c.closeNote() }

    Box(Modifier.fillMaxSize().background(theme.bg)) {
        AndroidView(factory = { c.pageView }, modifier = Modifier.fillMaxSize())

        // 前回読んでいたページの画像。表示設定が撮ったときと同じなら、本文を描き終えるまで重ねておく
        val shot = c.resumeShot
        val shotVisible = shot != null && !c.resumeShotDone && shot.settingsJson == settingsJson
        AnimatedVisibility(
            visible = shotVisible,
            enter = EnterTransition.None,
            exit = fadeOut(tween(150)),
        ) {
            val bmp = remember(shot) { shot?.bitmap?.asImageBitmap() }
            if (bmp != null) {
                Image(bmp, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            }
        }

        c.error?.let { msg ->
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(msg, color = theme.fg, fontSize = 16.sp)
                TextButton(onClick = onClose) { Text("本棚に戻る", color = Accent) }
            }
        }

        AnimatedVisibility(
            visible = c.menuVisible && c.panel == null,
            enter = fadeIn(),
            // 閉じたらすぐ消す。消えきる前にめくると、消えかけのバーがページの写しに入ってしまう
            exit = fadeOut(tween(90)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopBar(
                book.title,
                marked = c.isPageMarked(book.bookmarks),
                onClose = onClose,
                onBookmark = { c.toggleBookmark() },
                onSearch = { c.openSearch() },
            )
        }
        // 検索結果から本文に移ったあとの、前後の結果へ移るバー
        AnimatedVisibility(
            visible = c.searchIndex >= 0 && !c.menuVisible && c.panel == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            SearchStepBar(c, book.isVertical)
        }
        AnimatedVisibility(
            visible = c.menuVisible || c.panel != null,
            enter = fadeIn() + slideInVertically { it / 4 },
            exit = fadeOut(tween(90)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            BottomArea(
                c = c,
                book = book,
                settings = settings,
                onJump = { p ->
                    c.closeMenu()
                    c.jumpTo(p)
                },
            )
        }

        // 組み立て中は、ステータスバーのすぐ下（ページ上部の見出しの上）に細い線を出す（縦書きの本は右から左へ伸びる）
        LoadingBar(
            loading = c.loading && c.error == null,
            target = c.loadProgress,
            rtl = book.isVertical,
            light = theme.light,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = topInset.dp),
        )

        // 挿絵をダブルタップしたときの拡大表示。もう一度ダブルタップするか「戻る」で読書に戻る
        c.imagePath?.let { path ->
            key(path) {
                ImageZoom(
                    server = c.server,
                    path = path,
                    startRect = c.imageRect,
                    tap = c.imageTap,
                    background = theme.bg,
                    onClosed = { c.imagePath = null },
                )
            }
        }
    }

    if (c.showInfo) BookInfoDialog(book) { c.showInfo = false }
    if (c.showPageJump) PageJumpDialog(c.page + 1, c.total, onJump = c::jumpTo, onClose = { c.showPageJump = false })
    c.remotePosition?.let { r -> RemotePositionDialog(r, onAnswer = c::answerRemotePosition) }
    rotate.asking?.let { to -> RotateDialog(to, onAnswer = rotate::answer) }
    if (c.searchOpen) SearchScreen(c)
    c.markDraft?.let { d -> MarkDialog(c, d) }
}

@Composable
private fun WindowEffects(c: ReaderController, s: ReaderSettings, theme: ReaderTheme) {
    val window = c.activity.window
    val menu = c.menuVisible || c.panel != null
    val topBarShown = c.menuVisible && c.panel == null
    // ダイアログを閉じたときや、ほかのアプリから戻ったときにも隠し直す（窓に操作が戻るたびにやり直す）
    val focused = LocalWindowInfo.current.isWindowFocused
    val appLight = ghColors.light
    LaunchedEffect(menu, topBarShown, s.alwaysShowStatusBar, theme, focused, appLight) {
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (menu) {
            ctl.show(WindowInsetsCompat.Type.systemBars())
        } else {
            ctl.hide(WindowInsetsCompat.Type.navigationBars())
            if (s.alwaysShowStatusBar) ctl.show(WindowInsetsCompat.Type.statusBars())
            else ctl.hide(WindowInsetsCompat.Type.statusBars())
        }
        // 上のバーが出ているときはアプリの色に、本文の上に出るときは読書テーマに合わせる
        ctl.isAppearanceLightStatusBars = if (topBarShown) appLight else theme.light
        ctl.isAppearanceLightNavigationBars = appLight
        if (!menu) {
            // メニューを閉じたあと（窓に操作が戻ったあとも）、バーの出し入れの動きが済んだころに確かめる。
            // 下端からのスワイプで一時的に出たあとなどに、Android には「隠すよう頼まれている」と記録されたまま
            // バーが画面に残ることがある。そのときは隠す頼みを何度出しても聞き流されるので、
            // いったん「出す」を頼み、それが届いてから（数コマあと）改めて隠す
            delay(NAV_RECHECK_MS)
            if (navBarShown(window)) {
                android.util.Log.d("GHReader", "nav bar left on screen; hiding again")
                ctl.show(WindowInsetsCompat.Type.navigationBars())
                delay(NAV_REHIDE_GAP_MS)
                ctl.hide(WindowInsetsCompat.Type.navigationBars())
            }
        }
    }
    LaunchedEffect(s.useSystemBrightness, s.brightness, s.keepScreenOn) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (s.useSystemBrightness) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else s.brightness
        }
        if (s.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun ReaderTopBar(title: String, marked: Boolean, onClose: () -> Unit, onBookmark: () -> Unit, onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(BarBg).grain().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(GhIcons.Close, "本棚に戻る", tint = PaperMuted) }
        Text(
            title,
            color = Paper,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 8.dp),
        )
        IconButton(onClick = onBookmark) {
            Icon(
                if (marked) GhIcons.BookmarkFilled else GhIcons.Bookmark,
                if (marked) "しおりを外す" else "しおりを挟む",
                tint = if (marked) Ribbon else Paper,
            )
        }
        IconButton(onClick = onSearch) { Icon(GhIcons.Search, "本の中を検索", tint = Paper) }
    }
}

@Composable
private fun BottomArea(c: ReaderController, book: Book, settings: ReaderSettings, onJump: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        // 設定パネルは、下のバーから少しせり上がりながら 200ms で出て、140ms で消える。
        // 別のパネルへの切り替えはよく使うので動かさず、中身だけすぐ入れ替える
        var lastPanel by remember { mutableStateOf(c.panel) }
        if (c.panel != null) lastPanel = c.panel
        val reduce = rememberReduceMotion()
        val rise = with(LocalDensity.current) { 12.dp.roundToPx() }
        AnimatedVisibility(
            visible = c.panel != null,
            enter = fadeIn(tween(200, easing = EaseOutStrong)) +
                (if (reduce) EnterTransition.None else slideInVertically(tween(200, easing = EaseOutStrong)) { rise }),
            exit = fadeOut(tween(140)),
        ) {
            when (lastPanel) {
                Panel.TOC -> TocPanel(c, book, onJump = onJump, onInfo = { c.showInfo = true })
                Panel.TEXT -> TextPanel(settings, book, book.isVertical)
                Panel.THEME -> ThemePanel(settings, book, settings.isNight(isSystemInDarkTheme()))
                Panel.PAGING -> PagingPanel(book, settings)
                Panel.OTHER -> OtherPanel(settings)
                null -> {}
            }
        }
        Column(Modifier.fillMaxWidth().background(BarBg).grain().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TabIcon(c.panel == Panel.TOC, { c.togglePanel(Panel.TOC) }) { Icon(GhIcons.Toc, "目次・しおり・ハイライト") }
                TabIcon(c.panel == Panel.TEXT, { c.togglePanel(Panel.TEXT) }) {
                    Text("A", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                }
                TabIcon(c.panel == Panel.THEME, { c.togglePanel(Panel.THEME) }) { Icon(GhIcons.Brightness, "明るさ・テーマ") }
                TabIcon(c.panel == Panel.PAGING, { c.togglePanel(Panel.PAGING) }) { Icon(GhIcons.PageTurn, "ページ送り") }
                TabIcon(c.panel == Panel.OTHER, { c.togglePanel(Panel.OTHER) }) { Icon(GhIcons.Tune, "その他の設定") }
            }
            // 設定を開いても、ページ番号とスライダーの行は残す。
            // 消すとアイコンの行が下にずれ、同じボタンをもう一度押して閉じられなくなるため
            PageRow(c, book)
            SliderRow(c, book.isVertical)
        }
    }
}

@Composable
private fun TabIcon(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(64.dp, 42.dp).pressClickable(onClick = onClick), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides if (selected) Lamp else Paper) { content() }
    }
}

@Composable
private fun PageRow(c: ReaderController, book: Book) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val shown = (c.sliderPreview ?: c.page) + 1
        // 見開きでは「3-4/120」のように2ページを出す（スライダーを動かしているあいだは、動かした先のページだけ）
        val label = if (c.spread && c.sliderPreview == null && c.lastVisible > c.page) "$shown-${c.lastVisible + 1}" else "$shown"
        // 押すと、番号を打って移動する窓を出す
        Box(
            Modifier
                .height(34.dp)
                .pressClickable(enabled = c.total > 0 && !c.loading) { c.showPageJump = true }
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (c.total > 0) "$label/${c.total}" else "–", color = Paper, fontSize = 16.sp)
        }
    }
}

/** 下のバーのページ番号を押すと出る、番号を打って移動する窓。今のページ番号を選んだ状態で出すので、打てば入れ替わる */
@Composable
private fun PageJumpDialog(current: Int, total: Int, onJump: (Int) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue("$current", TextRange(0, "$current".length))) }
    val focus = remember { FocusRequester() }
    val target = text.text.toIntOrNull()
    fun go() {
        if (target == null) return
        onJump((target - 1).coerceAtLeast(0))
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("ページを移動") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.copy(text = v.text.filter(Char::isDigit).take(6)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                    modifier = Modifier.width(140.dp).focusRequester(focus),
                )
                Text("/ $total", fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp))
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = { go() }, enabled = target != null) { Text("移動") } },
        dismissButton = { TextButton(onClick = onClose) { Text("キャンセル") } },
    )
}

@Composable
private fun SliderRow(c: ReaderController, vertical: Boolean) {
    // 縦書き（右とじ）はスライダーを右から左へ進める
    CompositionLocalProvider(LocalLayoutDirection provides if (vertical) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val canBack = c.backStack.isNotEmpty()
            IconButton(onClick = { c.goBack() }, enabled = canBack, modifier = Modifier.size(40.dp, 36.dp)) {
                Icon(GhIcons.Undo, "ジャンプ前に戻る", tint = if (canBack) Paper else ghColors.disabled)
            }
            val max = (c.total - 1).coerceAtLeast(0)
            var dragging by remember { mutableStateOf(false) }
            var value by remember { mutableFloatStateOf(0f) }
            Slider(
                value = (if (dragging) value else c.page.toFloat()).coerceIn(0f, max.toFloat()),
                onValueChange = {
                    dragging = true
                    value = it
                    c.sliderPreview = it.roundToInt()
                },
                onValueChangeFinished = {
                    dragging = false
                    c.sliderPreview = null
                    c.jumpTo(value.roundToInt())
                },
                valueRange = 0f..max.toFloat().coerceAtLeast(1f),
                enabled = max > 0 && !c.loading,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Outline,
                ),
                modifier = Modifier.weight(1f).height(32.dp),
            )
            val canFwd = c.forwardStack.isNotEmpty()
            IconButton(onClick = { c.goForward() }, enabled = canFwd, modifier = Modifier.size(40.dp, 36.dp)) {
                Icon(GhIcons.Redo, "ジャンプ後に進む", tint = if (canFwd) Paper else ghColors.disabled)
            }
        }
    }
}

/** ほかの端末で開いていた位置に移動するかを聞く。外をタップして閉じたときは「このまま」 */
@Composable
private fun RemotePositionDialog(r: RemotePosition, onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text("最新の読書位置") },
        text = { Text("ほかの端末で ${r.page + 1} ページを開いていました。\nそこへ移動しますか？", lineHeight = 22.sp) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text("移動する") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("このまま") } },
    )
}

/** 端末の縦横が変わったとき、画面も切り替えるかを聞く（3.17）。外をタップして閉じたときは「このまま」 */
@Composable
private fun RotateDialog(to: Int, onAnswer: (Boolean) -> Unit) {
    val name = if (to == android.content.res.Configuration.ORIENTATION_LANDSCAPE) "横向き" else "縦向き"
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text("${name}に切り替えますか？") },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text("切り替える") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("このまま") } },
    )
}

/** 「この本の詳細情報」。目次パネルの ⓘ と、本棚の詳細の欄の ⓘ で出す */
@Composable
fun BookInfoDialog(book: Book, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
        title = { Text("この本の詳細情報") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoLine("タイトル", book.title)
                InfoLine("著者", book.author)
                InfoLine("出版社", book.publisher)
                InfoLine("言語", book.language)
                InfoLine("書字方向", if (book.isVertical) "縦書き（右とじ）" else "横書き（左とじ）")
                InfoLine("ファイル名", book.fileName)
                InfoLine("サイズ", formatSize(book.fileSize))
                InfoLine("置き場所", Library.placeLabel(book.rowId))
            }
        },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row {
        Text(label, color = PaperMuted, fontSize = 14.sp, modifier = Modifier.width(84.dp))
        Text(value, fontSize = 14.sp)
    }
}

/** メニューを閉じてから、ナビゲーションバーが消えたかを確かめるまでの時間 */
private const val NAV_RECHECK_MS = 400L
/** 隠し直すとき、「出す」を頼んでから「隠す」を頼むまでの間（同じコマだと1つにまとめられて何も起きない） */
private const val NAV_REHIDE_GAP_MS = 120L

/** このアプリの窓から見て、ナビゲーションバーが出ているか */
private fun navBarShown(window: android.view.Window): Boolean =
    ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.navigationBars()) == true
