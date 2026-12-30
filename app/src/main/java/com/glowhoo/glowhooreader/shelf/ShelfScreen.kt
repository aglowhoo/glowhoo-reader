package com.glowhoo.glowhooreader.shelf

import com.glowhoo.glowhooreader.ui.Notice
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import android.os.SystemClock
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.drive.DriveBox
import com.glowhoo.glowhooreader.drive.DriveLibrary
import com.glowhoo.glowhooreader.drive.SyncManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import com.glowhoo.glowhooreader.reader.BookInfoDialog
import com.glowhoo.glowhooreader.reader.ResumeShot
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.abs
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.ShelfRow
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.ui.NoticePill
import androidx.compose.ui.draw.clip
import com.glowhoo.glowhooreader.ui.Hairline
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.heightIn
import com.glowhoo.glowhooreader.ui.Night
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import com.glowhoo.glowhooreader.data.Shelf
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.glowhoo.glowhooreader.data.UNSORTED
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.toSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import kotlin.math.abs
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import com.glowhoo.glowhooreader.epub.BookImporter
import androidx.compose.animation.core.animateFloatAsState as animateFloat
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.first
import com.glowhoo.glowhooreader.ui.Accent
import com.glowhoo.glowhooreader.ui.EaseOutStrong
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.rememberReduceMotion
import com.glowhoo.glowhooreader.ui.CoverCache
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.MutedText
import com.glowhoo.glowhooreader.ui.OnLamp
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.ShelfBar
import com.glowhoo.glowhooreader.ui.LampFill
import com.glowhoo.glowhooreader.ui.Danger
import com.glowhoo.glowhooreader.ui.OnWood
import com.glowhoo.glowhooreader.ui.OnWoodMuted
import com.glowhoo.glowhooreader.ui.Outline
import com.glowhoo.glowhooreader.ui.ghColors
import com.glowhoo.glowhooreader.ui.CoverNight
import com.glowhoo.glowhooreader.ui.fillButtonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

private val WoodBack = Brush.horizontalGradient(
    listOf(Color(0xFF4A2616), Color(0xFF6B3820), Color(0xFF56301B), Color(0xFF6E3B22), Color(0xFF4A2616)),
)
private val Plank = Brush.verticalGradient(listOf(Color(0xFF94603A), Color(0xFF6A3D22), Color(0xFF4E2B17)))
private val ShelfBottom = Color(0xFF3A1F11)
/** 本の詳細のカード（と、それを指す▲）の地。夜より少し明るくして、木の上に浮かせる */
private val DetailBg get() = ghColors.surfaceLow
/** 格子の画面の詳細の欄と▲の縁。格子の地（GridBg）と DetailBg は色が近く、▲が地に溶けて見えないので線で囲む */
private val DetailEdge get() = Outline
/** 板の上の縁の明るい線 */
private val PlankEdge = Color(0x73FFE1B4)

/** すぐ上にある板（または上のバー）が、奥の壁に落とす影 */
private fun DrawScope.shadowFromAbove() {
    val h = 20.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent), startY = 0f, endY = h), size = Size(size.width, h))
}

/** 棚板の前の面のつや：上はわずかに明るく、下の角に向かって暗くする */
private val PlankSheen = Brush.verticalGradient(
    0f to Color(0x1AFFF0D7),
    0.35f to Color.Transparent,
    0.85f to Color(0x2E000000),
    1f to Color(0x73000000),
)
/** 表紙の左右のわずかな陰影（平らな紙ではなく、厚みのある本に見せる） */
private val CoverShade = Brush.horizontalGradient(
    0f to Color(0x1AFFFFFF),
    0.08f to Color.Transparent,
    0.92f to Color.Transparent,
    1f to Color(0x2E000000),
)
/**
 * 左上から差す灯り（本棚の切り替えメニューの灯りと同じ向き）。
 * 光源は画面のいちばん上の、左から 15% の所。上のバーと奥の壁で同じ光源を使い、1つながりに見せる。
 * top は、描く場所の上の端が画面の上からどれだけ下にあるか（px）。
 * strength は光の強さ。夜色のバーに灯り色を濃く重ねると灰色に濁るので、バーでは弱める。ライト（昼の本棚）は全体を 2/3 にする
 */
private fun DrawScope.lampLight(top: Float, strength: Float = 1f) {
    val w = size.width
    @Suppress("NAME_SHADOWING")
    val strength = if (ghColors.light) strength * (24f / 36f) else strength
    drawRect(
        Brush.radialGradient(
            0f to LampFill.copy(alpha = 0.36f * strength),
            0.4f to LampFill.copy(alpha = 0.12f * strength),
            1f to Color.Transparent,
            center = Offset(w * 0.15f, -top),
            radius = w * 1.35f,
        ),
    )
}

/** まだダウンロードしていないドライブの本の表紙を灰色にする */
private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** 棚の左右の端の暗がり */
private val CabinetSides = Brush.horizontalGradient(
    0f to Color(0x59000000),
    0.08f to Color.Transparent,
    0.92f to Color.Transparent,
    1f to Color(0x59000000),
)
/** 棚板の木目は、段ごとに違う所を使う（同じ模様が並ばないように） */
private const val PLANK_BANDS = 4

/**
 * 左端から引いてメニューを開く帯の幅。
 * 画面のいちばん端は Android の「戻る」の操作に使われていて、アプリには届かない。
 * その幅（端末の「戻る操作の感度」で変わる）に 24dp を足して、内側の部分を上から下まで使えるようにする。
 */
@Composable
fun rememberEdgeSwipeWidth(): Dp {
    val density = LocalDensity.current
    val back = with(density) { WindowInsets.systemGestures.getLeft(this, LayoutDirection.Ltr).toDp() }
    return maxOf(40.dp, back + 24.dp)
}


/**
 * 本棚の奥の壁。画面に固定した1枚の木目で、本棚をスクロールしても動かない。
 * kind は本棚ごとに決まった木目の番号。others はほかの本棚の番号で、裏で先に作っておく。
 * 木目は裏で作り、できたら浮かび上がらせる（初めてのときは、できるまで今までのグラデーション）
 */
@Composable
private fun WoodWall(kind: Int, others: List<Int>, top: Dp) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { (maxWidth.toPx() / 2f).roundToInt() }.coerceAtLeast(1)
        val h = with(density) { (maxHeight.toPx() / 2f).roundToInt() }.coerceAtLeast(1)
        // 本棚を切り替えたとき、新しい木目ができるまでは前の木目を出しておく
        var img by remember { mutableStateOf(Wood.cachedWall(kind, w, h)) }
        LaunchedEffect(kind, w, h) {
            img = Wood.cachedWall(kind, w, h) ?: withContext(Dispatchers.Default) { Wood.wall(kind, w, h) }
            // ほかの本棚の木目も、裏で作って保存しておく（切り替えたときにすぐ出るように）
            withContext(Dispatchers.Default) { others.distinct().filter { it != kind }.forEach { Wood.wall(it, w, h) } }
        }
        Crossfade(targetState = img, animationSpec = tween(300), label = "wood") { shown ->
            Canvas(Modifier.fillMaxSize()) {
                if (shown != null) {
                    drawImage(
                        shown,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        filterQuality = FilterQuality.Low,
                    )
                } else {
                    drawRect(WoodBack)
                }
                drawRect(CabinetSides)
                // 灯りは壁に当てる（表紙の色は変えない）
                lampLight(top.toPx())
            }
        }
    }
}
internal val EPUB_TYPES = arrayOf("application/epub+zip", "application/octet-stream", "application/zip")

private val collator: Collator = Collator.getInstance(Locale.JAPANESE)
/** 段に並べる本の幅の上限。スマホ（幅 432dp ほど）での大きさに合わせる */
private val MAX_COVER_WIDTH = 84.dp

/** 「すべて ›」の格子で、列を増やす目安にする本の幅 */
private val GRID_COVER_WIDTH = 90.dp

private val bookOrder = Comparator<Book> { a, b -> collator.compare(a.title, b.title) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfScreen(
    onOpen: (bookId: String, fromStart: Boolean) -> Unit,
    onSettings: () -> Unit,
    /** 設定画面の「本を取り込む」から戻ってきたとき true。ファイルを選ぶ画面を開く */
    importRequested: Boolean = false,
    onImportHandled: () -> Unit = {},
    /** 「Google ドライブ」。ドライブの本の画面を開く */
    onDriveAdd: () -> Unit = {},
) {
    val rawState by Library.state.collectAsState()
    // まとめて削除した本は、「元に戻す」を出しているあいだ本棚から隠しておき、時間が来たら本当に消す
    var pendingDelete by remember { mutableStateOf<List<String>>(emptyList()) }
    val state = remember(rawState, pendingDelete) {
        if (pendingDelete.isEmpty()) rawState else rawState.copy(books = rawState.books.filter { it.id !in pendingDelete })
    }
    val settings by SettingsStore.state.collectAsState()
    val downloads by DriveLibrary.downloads.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = remember(scope) { SideDrawerState(scope) }
    val shelf = Library.allShelves(state).firstOrNull { it.id == state.currentShelfId } ?: Library.unsortedShelf

    var selectedId by remember { mutableStateOf<String?>(null) }
    // 段ごとに、詳細の欄に出している本（閉じるアニメーションの間も残す）
    val detailBooks = remember { mutableStateMapOf<String, String>() }
    var pointerX by remember { mutableFloatStateOf(0f) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<ShelfDialog?>(null) }
    var importing by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    // 「すべて ›」で、本を格子に並べて見ている段
    var gridRow by remember { mutableStateOf<ShelfRow?>(null) }
    // 長押しで選んだ本（複数選択）。1冊でも選んでいるあいだは「選ぶモード」で、タップで選ぶ・外す
    val picked = remember { mutableStateListOf<String>() }
    val picking = picked.isNotEmpty()
    // 詳細の欄の ⓘ で、詳細情報を出している本
    var infoId by remember { mutableStateOf<String?>(null) }
    var pickMenuOpen by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    // 長押しで掴んでいる本。指の位置は画面の左上からの座標
    var drag by remember { mutableStateOf<BookDrag?>(null) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    // 段ごとの、画面の中の範囲と横のスクロール（動かした本を落とす場所を決めるのに使う）
    val rowBounds = remember { mutableStateMapOf<String, Rect>() }
    val rowStates = remember { HashMap<String, LazyListState>() }
    var screenBounds by remember { mutableStateOf(Rect.Zero) }
    // 格子の画面（未分類）で本を動かしているか
    var gridDragging by remember { mutableStateOf(false) }
    val dragging = rememberUpdatedState(drag != null || gridDragging)
    val density = LocalDensity.current
    fun togglePick(id: String) {
        if (id in picked) picked.remove(id) else picked.add(id)
    }
    fun endPicking() {
        picked.clear()
        pickMenuOpen = false
    }
    fun commitDelete() {
        if (pendingDelete.isNotEmpty()) Library.deleteBooks(pendingDelete)
        pendingDelete = emptyList()
    }
    /** 選んだ本を消す。5秒のあいだ「元に戻す」を出し、そのあいだは隠すだけにする */
    fun deletePicked() {
        commitDelete()
        pendingDelete = picked.toList()
        endPicking()
    }
    LaunchedEffect(pendingDelete) {
        if (pendingDelete.isNotEmpty()) {
            delay(5_000)
            commitDelete()
        }
    }
    // 本棚から離れる（本を開く・アプリを閉じる）ときは、待たずに消す
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) commitDelete() }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            commitDelete()
        }
    }
    val listState = rememberLazyListState()
    val unsortedState = rememberLazyGridState()
    // すりガラスの上のバーに映す、本棚の中身（壁と本）
    val contentLayer = rememberGraphicsLayer()
    val frostLayer = rememberGraphicsLayer()

    /**
     * 本を開く。まだダウンロードしていないドライブの本は、ダウンロードだけする（済んでも開かない）。
     * 何冊かをまとめてダウンロードすることがあるので、済むたびに本が開くと困るため
     */
    fun openBook(id: String, fromStart: Boolean) {
        val b = state.books.firstOrNull { it.id == id } ?: return
        if (b.isDrive && !b.downloaded) {
            if (downloads.containsKey(id)) {
                Notice.show(context, "「${b.title}」はダウンロードの途中です。済むと開けます")
                return
            }
            DriveLibrary.downloadBooks(listOf(id))
        } else {
            onOpen(id, fromStart)
        }
    }

    /** 本の詳細の欄。段の下と、格子（「すべて ›」・未分類）の行の下に出す */
    @Composable
    fun DetailOf(b: Book, outlined: Boolean = false) = BookDetail(
        book = b,
        outlined = outlined,
        onOpen = { openBook(b.id, false) },
        onOpenFromStart = { openBook(b.id, true) },
        downloadProgress = downloads[b.id],
        onInfo = { infoId = b.id },
        onShare = { shareBook(context, b) },
        onEdit = { dialog = ShelfDialog.EditBook(b.id) },
    )

    /** 選ぶモードの操作のバーと「元に戻す」。本棚と、その上に重ねる「すべて」の画面の、見えているほう（active）に出す */
    @Composable
    fun BoxScope.PickOverlay(active: Boolean) {
        // 選ぶモードの操作。指の届く下に、文字付きで浮かべる
        AnimatedVisibility(
            visible = active && picking,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(220, easing = EaseOutStrong)) { it } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(160, easing = EaseOutStrong)) { it } + fadeOut(tween(160)),
        ) {
            val pickedBooks = rawState.books.filter { it.id in picked }
            val downloadedDrive = pickedBooks.filter { it.isDrive && it.downloaded }
            val grayBooks = pickedBooks.filter { it.isDrive && !it.downloaded && !downloads.containsKey(it.id) }
            val readBooks = pickedBooks.filter { !it.isUnread }
            PickActionBar(
                buildList {
                    add(PickAction(GhIcons.Move, "移動") {
                        dialog = ShelfDialog.MoveBooks(picked.toList()) { endPicking() }
                    })
                    if (grayBooks.isNotEmpty()) {
                        add(PickAction(GhIcons.Download, "ダウンロード") {
                            val n = DriveLibrary.downloadBooks(grayBooks.map { it.id })
                            if (n > 1) Notice.show(context, "${n}冊をダウンロードしています")
                            endPicking()
                        })
                    }
                    if (readBooks.isNotEmpty()) {
                        add(PickAction(GhIcons.Unread, "未読にする") {
                            val ids = readBooks.map { it.id }
                            Library.markUnread(ids)
                            ids.forEach { ResumeShot.delete(context, it) }
                            Notice.show(context, if (ids.size == 1) "「${readBooks[0].title}」を未読にしました" else "${ids.size}冊を未読にしました")
                            endPicking()
                        })
                    }
                    if (downloadedDrive.isNotEmpty()) {
                        add(PickAction(GhIcons.CloudOff, "DLを消す") {
                            dialog = ShelfDialog.Confirm(
                                "ダウンロードを消す",
                                "ドライブの本 ${downloadedDrive.size}冊のファイルを端末から消します。本は灰色の本として本棚に残り、読書位置・しおり・ハイライトも残ります。",
                                "消す",
                            ) {
                                downloadedDrive.forEach { DriveLibrary.removeDownload(it.id) }
                                endPicking()
                            }
                        })
                    }
                    if (pickedBooks.size == 1) {
                        val b = pickedBooks.first()
                        add(PickAction(GhIcons.MoreVert, "その他") {
                            endPicking()
                            dialog = ShelfDialog.EditBook(b.id)
                        })
                    }
                    add(PickAction(GhIcons.Delete, "削除", danger = true) { deletePicked() })
                },
            )
        }
        // 消したあとの「元に戻す」
        AnimatedVisibility(
            visible = active && pendingDelete.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(220, easing = EaseOutStrong)) { it / 2 } + fadeIn(tween(220)),
            exit = fadeOut(tween(160)),
        ) {
            var shownCount by remember { mutableIntStateOf(0) }
            if (pendingDelete.isNotEmpty()) shownCount = pendingDelete.size
            NoticePill("${shownCount}冊を削除しました", action = "元に戻す") { pendingDelete = emptyList() }
        }
    }

    fun runImport(uris: List<Uri>, rowId: String) {
        scope.launch {
            importing = uris.size
            val results = withContext(Dispatchers.IO) {
                uris.map { u -> runCatching { BookImporter.import(context, u, rowId) } }
            }
            importing = 0
            // 選んだ順に、段の左端から並べる
            Library.addBooks(results.mapNotNull { it.getOrNull() })
            val failed = results.count { it.isFailure }
            val ok = results.size - failed
            val msg = when {
                failed == 0 -> "${ok}冊取り込みました"
                ok == 0 -> results.firstNotNullOfOrNull { it.exceptionOrNull()?.message } ?: "取り込めませんでした"
                else -> "${ok}冊取り込みました。${failed}冊は取り込めませんでした"
            }
            Notice.show(context, msg, long = true)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // 段を選ぶまでもないとき（段のない本棚、未分類）は、未分類へ
        if (shelf.rows.isEmpty() || shelf.id == UNSORTED) runImport(uris, UNSORTED)
        else dialog = ShelfDialog.ImportTarget(uris)
    }
    LaunchedEffect(importRequested) {
        if (importRequested) {
            onImportHandled()
            picker.launch(EPUB_TYPES)
        }
    }

    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }
    BackHandler(enabled = selectedId != null && !searching) { selectedId = null }
    BackHandler(enabled = picking) { endPicking() }

    // メニューは左端から引いたときだけ、指に合わせて引き出す（画面のどこを横に引いても開いてしまわないように）。
    // 開いたあとは、メニューか暗くした部分を左へ引くと閉じる
    SideDrawer(
        state = drawerState,
        drawerContent = {
            ShelfDrawer(
                state = state,
                onSelect = { id ->
                    Library.setCurrentShelf(id)
                    selectedId = null
                    endPicking()
                    scope.launch { drawerState.close() }
                },
                onAdd = { dialog = ShelfDialog.Name("本棚を追加", "") { Library.addShelf(it) } },
                onEdit = { sh -> dialog = ShelfDialog.ShelfMenu(sh.id) },
                onSettings = {
                    scope.launch { drawerState.close() }
                    onSettings()
                },
                onOpenBook = { id ->
                    scope.launch { drawerState.close() }
                    openBook(id, false)
                },
            )
        },
    ) {
        // 左端から右へ引いたら、本棚の切り替えメニューを開く（上のバーの左端からも）
        val edgeWidth = rememberEdgeSwipeWidth()
        Scaffold(
            // 本を動かしているあいだは、左端へ持っていってもメニューを開かない
            modifier = Modifier.edgeSwipeDrawer(edgeWidth, drawerState, blocked = { dragging.value }),
            containerColor = ShelfBottom,
            topBar = {
                TopAppBar(
                    title = {
                        if (picking) {
                            Text("${picked.size}冊を選択", maxLines = 1, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        } else if (searching) {
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            TextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = { Text("タイトル・著者で検索") },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                ),
                                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            )
                        } else {
                            Text(
                                shelf.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                            )
                        }
                    },
                    navigationIcon = {
                        if (picking) {
                            IconButton(onClick = { endPicking() }) { Icon(GhIcons.Close, "選ぶのをやめる") }
                            return@TopAppBar
                        }
                        IconButton(onClick = {
                            if (searching) {
                                searching = false
                                query = ""
                            } else scope.launch { drawerState.open() }
                        }) {
                            Icon(if (searching) GhIcons.ArrowBack else GhIcons.Menu, if (searching) "検索を閉じる" else "本棚を切り替え")
                        }
                    },
                    actions = {
                        if (picking) {
                            // 見えている本（この本棚、検索中なら検索結果）をすべて選ぶ・外す
                            val visible = shownBooks(state, shelf, if (searching) query else "")
                            val all = visible.isNotEmpty() && visible.all { it.id in picked }
                            TextButton(onClick = {
                                if (all) endPicking() else visible.forEach { if (it.id !in picked) picked.add(it.id) }
                            }) { Text(if (all) "すべて外す" else "すべて選ぶ", color = Lamp, fontSize = 16.sp) }
                            return@TopAppBar
                        }
                        WorkIndicator()
                        if (!searching) {
                            IconButton(onClick = { searching = true }) { Icon(GhIcons.Search, "検索") }
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(GhIcons.MoreVert, "その他") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(text = { Text("端末から取り込む") }, onClick = {
                                    menuOpen = false
                                    picker.launch(EPUB_TYPES)
                                })
                                DropdownMenuItem(text = { Text("Google ドライブ") }, onClick = {
                                    menuOpen = false
                                    onDriveAdd()
                                })
                                // 未分類は段のない受け皿なので、段の追加・名前の変更・削除は出さない
                                if (shelf.id != UNSORTED) {
                                    DropdownMenuItem(text = { Text("段を追加") }, onClick = {
                                        menuOpen = false
                                        dialog = ShelfDialog.Name("段を追加", "") { Library.addRow(shelf.id, it) }
                                    })
                                    DropdownMenuItem(text = { Text("本棚の名前を変更") }, onClick = {
                                        menuOpen = false
                                        dialog = ShelfDialog.Name("本棚の名前を変更", shelf.name) { Library.renameShelf(shelf.id, it) }
                                    })
                                    DropdownMenuItem(text = { Text("本棚を削除") }, onClick = {
                                        menuOpen = false
                                        dialog = deleteShelfDialog(shelf.id, shelf.name)
                                    })
                                }
                                DropdownMenuItem(text = { Text("設定") }, onClick = {
                                    menuOpen = false
                                    onSettings()
                                })
                            }
                        }
                    },
                    // 紙の目を敷くため、バーの色は外側の background で塗る
                    // 上のバーにも、壁と同じ光源から灯りを当てる
                    // すりガラス：下を流れる本棚をぼかして映し、バーの色を薄く重ねる。灯りは壁と同じ光源から。
                    // ライトで本を選んでいるときは不透明にする（暗い表紙が透けると「すべて選ぶ」が読めないため）
                    modifier = Modifier
                        .drawBehind {
                            // スクロールに合わせて描き直す
                            listState.firstVisibleItemScrollOffset
                            unsortedState.firstVisibleItemScrollOffset
                            if (contentLayer.size.width > 0) {
                                frostLayer.renderEffect = BlurEffect(16.dp.toPx(), 16.dp.toPx(), TileMode.Clamp)
                                frostLayer.record(size = contentLayer.size) { drawLayer(contentLayer) }
                                clipRect { drawLayer(frostLayer) }
                            }
                            drawRect(ShelfBar.copy(alpha = if (!ghColors.light) 0.55f else if (picking) 1f else 0.7f))
                            lampLight(0f, strength = 0.5f)
                            drawRect(Paper.copy(alpha = 0.08f), topLeft = Offset(0f, size.height - 1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
                        }
                        .grain(),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = Paper,
                        navigationIconContentColor = Paper,
                        actionIconContentColor = Paper,
                    ),
                )
            },
        ) { padding ->
            val rows: List<Pair<ShelfRow, List<Book>>> =
                if (state.books.isEmpty() && !searching) {
                    emptyList()
                } else if (searching && query.isNotBlank()) {
                    val q = query.trim()
                    listOf(
                        ShelfRow("search", "検索結果") to state.books
                            .filter { it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
                            .sortedWith(bookOrder),
                    )
                } else {
                    shelf.rows.map { r -> r to state.books.filter { it.rowId == r.id }.sortedWith(Library.shelfOrder) }
                }

            /** 動かしている本を今離したら入る場所：段と、その左に入る本（null なら段の右端）、印を出す x */
            fun dropTarget(): DropTarget? {
                val d = drag?.takeIf { it.moved } ?: return null
                val p = dragAt
                val (rowId, rect) = rowBounds.entries.firstOrNull { p.y >= it.value.top && p.y < it.value.bottom }?.toPair() ?: return null
                val list = rows.firstOrNull { it.first.id == rowId }?.second ?: return null
                val others = list.filter { it.id != d.book.id }
                val st = rowStates[rowId]
                val info = st?.layoutInfo
                val gap = with(density) { 9.dp.toPx() }
                if (others.isEmpty() || info == null) return DropTarget(rowId, null, rect.left + gap)
                val visible = info.visibleItemsInfo.filter { it.key != d.book.id }
                fun left(i: androidx.compose.foundation.lazy.LazyListItemInfo) = rect.left + (i.offset - info.viewportStartOffset)
                val hit = visible.firstOrNull { left(it) + it.size / 2f > p.x }
                if (hit != null) return DropTarget(rowId, hit.key as String, left(hit) - gap / 2)
                val last = visible.lastOrNull() ?: return DropTarget(rowId, null, rect.left + gap)
                val k = others.indexOfFirst { it.id == last.key }
                return DropTarget(rowId, others.getOrNull(k + 1)?.id, left(last) + last.size + gap / 2)
            }
            fun drop(cancelled: Boolean) {
                val d = drag
                val t = if (cancelled) null else dropTarget()
                drag = null
                if (d == null || t == null) return
                // 同じ段で、もとの位置に戻しただけなら何もしない
                val list = rows.firstOrNull { it.first.id == t.rowId }?.second.orEmpty()
                val i = list.indexOfFirst { it.id == d.book.id }
                if (t.rowId == d.book.rowId && i >= 0 && list.getOrNull(i + 1)?.id == t.beforeId) return
                Library.placeBook(d.book.id, t.rowId, t.beforeId)
            }
            // 動かしている本が段や画面の端に来たら、その向きへ少しずつスクロールする（掴んだだけでは動かさない）
            LaunchedEffect(drag?.moved == true) {
                if (drag?.moved != true) return@LaunchedEffect
                val edge = with(density) { 56.dp.toPx() }
                val speed = with(density) { 14.dp.toPx() }
                val top = with(density) { padding.calculateTopPadding().toPx() } + screenBounds.top
                val bottom = screenBounds.bottom - with(density) { (if (picking) 110.dp else 24.dp).toPx() }
                while (drag != null) {
                    withFrameNanos { }
                    val p = dragAt
                    fun pull(d: Float) = (1f - (d / edge).coerceIn(0f, 1f)) * speed
                    when {
                        p.y < top + edge -> listState.dispatchRawDelta(-pull(p.y - top))
                        p.y > bottom - edge -> listState.dispatchRawDelta(pull(bottom - p.y))
                    }
                    val rowId = rowBounds.entries.firstOrNull { p.y >= it.value.top && p.y < it.value.bottom }?.key
                    val st = rowId?.let { rowStates[it] }
                    if (st != null) {
                        val l = screenBounds.left
                        val r = screenBounds.right
                        when {
                            p.x < l + edge -> st.dispatchRawDelta(-pull(p.x - l))
                            p.x > r - edge -> st.dispatchRawDelta(pull(r - p.x))
                        }
                    }
                }
            }
            // 本棚を上下にスクロールし始めたら、詳細を閉じる
            LaunchedEffect(listState) {
                listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) selectedId = null }
            }
            // 下のほうの段では、詳細の欄が広がるのに合わせて、全部見えるところまで送る（格子と同じ）
            val navBottom = WindowInsets.navigationBars.getBottom(density)
            LaunchedEffect(selectedId) {
                val id = selectedId ?: return@LaunchedEffect
                val rowId = detailBooks.entries.firstOrNull { it.value == id }?.key ?: return@LaunchedEffect
                val margin = with(density) { 12.dp.toPx() }
                val step = with(density) { 48.dp.toPx() }
                val start = withFrameNanos { it }
                while (withFrameNanos { it } - start < 400_000_000) {
                    val info = listState.layoutInfo
                    val limit = info.viewportEndOffset - navBottom - margin
                    val card = info.visibleItemsInfo.firstOrNull { it.key == "detail-$rowId" }
                    val row = info.visibleItemsInfo.firstOrNull { it.key == "row-$rowId" }
                    when {
                        card != null -> (card.offset + card.size - limit).takeIf { it > 0 }?.let { listState.scrollBy(it) }
                        // 詳細の欄がまだ画面の下の外にあって描かれていないときは、段の下まで送って欄を画面に入れる
                        row != null && row.offset + row.size >= limit -> listState.scrollBy(row.offset + row.size - limit + step)
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    // 中身は上のバーの下まで敷き、すりガラスのバーに映せるよう記録しておく
                    .drawWithContent {
                        contentLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(contentLayer)
                    }
                    .onGloballyPositioned { screenBounds = it.boundsInRoot() },
            ) {
                WoodWall(kind = shelf.woodIndex, others = Library.allShelves(state).map { it.woodIndex }, top = 0.dp)
                // 未分類は段に分けず、「すべて」と同じ格子に並べる（検索しているあいだは、ほかの本棚と同じ検索結果）
                val showUnsorted = shelf.id == UNSORTED && state.books.isNotEmpty() && !(searching && query.isNotBlank())
                if (showUnsorted) {
                    val books = rows.firstOrNull()?.second.orEmpty()
                    Box(Modifier.fillMaxSize().background(GridBg)) {
                        BookGrid(
                            books = books,
                            state = unsortedState,
                            picked = if (picking) picked.toSet() else null,
                            onOpen = { openBook(it.id, false) },
                            onPick = { togglePick(it.id) },
                            onMove = { id, beforeId -> Library.placeBook(id, UNSORTED, beforeId) },
                            onDragging = { gridDragging = it },
                            detail = if (settings.tapOpensBook) null else ({ DetailOf(it, outlined = true) }),
                            topPadding = padding.calculateTopPadding() + 16.dp,
                        )
                        if (books.isEmpty()) {
                            Box(Modifier.padding(top = padding.calculateTopPadding() + 32.dp)) {
                                EmptyCard("未分類の本はありません", "Google ドライブから加える", onAction = onDriveAdd)
                            }
                        }
                    }
                }
                // 端まで引っ張ったときの伸びる効果（overscroll）は使わない。
                // 伸びている最中に詳細が閉じて中身の高さが変わると、効果が戻りきらずに残り、
                // それ以降のタップがすべてスクロールとして扱われて本が選べなくなるため
                else LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    overscrollEffect = null,
                    contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                ) {
                    if (state.books.isEmpty() && !searching) {
                        item { EmptyLibrary { picker.launch(EPUB_TYPES) } }
                    } else if (rows.isEmpty() && !searching) {
                        item {
                            EmptyCard("この本棚には段がありません", "段を追加", onWood = true) {
                                dialog = ShelfDialog.Name("段を追加", "") { Library.addRow(shelf.id, it) }
                            }
                        }
                    }
                    rows.forEachIndexed { index, (row, books) ->
                        item(key = "row-" + row.id) {
                            DisposableEffect(row.id) { onDispose { rowBounds.remove(row.id) } }
                            // 詳細が広がる・縮むのに合わせて下の段も動くので、段そのものには動きを付けない
                            Box(Modifier.onGloballyPositioned { rowBounds[row.id] = it.boundsInRoot() }) {
                                ShelfRowView(
                                    row = row,
                                    rowState = rowStates.getOrPut(row.id) { LazyListState() },
                                    // 本を長押しすると、掴んだまま動かせる。選ぶモードでなければ、その本を選んで選ぶモードに入る
                                    // （検索結果の中では動かさず、onBookLongClick で選ぶだけ）
                                    drag = if (row.id != "search") RowDrag(
                                        draggingId = drag?.book?.id,
                                        onStart = { b, at, grab, w ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (!picking) {
                                                selectedId = null
                                                togglePick(b.id)
                                            }
                                            drag = BookDrag(b, at, grab, w)
                                            dragAt = at
                                        },
                                        onMove = {
                                            dragAt += it
                                            drag?.let { d -> if ((dragAt - d.from).getDistance() > with(density) { 8.dp.toPx() }) d.moved = true }
                                        },
                                        onEnd = { cancelled -> drop(cancelled) },
                                    ) else null,
                                    band = index,
                                    books = books,
                                    selectedId = selectedId,
                                    picked = if (picking) picked.toSet() else null,
                                    onBookClick = { b, x ->
                                        if (picking) {
                                            togglePick(b.id)
                                        } else if (settings.tapOpensBook) {
                                            openBook(b.id, false)
                                        } else {
                                            selectedId = if (selectedId == b.id) null else b.id
                                            if (selectedId != null) detailBooks[row.id] = b.id
                                            pointerX = x
                                        }
                                    },
                                    // 検索結果の中の長押し。選ぶモードに入る（選んだ本は、まとめて移動・削除できる）
                                    onBookLongClick = { b ->
                                        if (!picking) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedId = null
                                        }
                                        togglePick(b.id)
                                    },
                                    // 選ぶモードでは、段の板をタップするとその段の本をまとめて選ぶ・外す
                                    onRowTap = if (picking && books.isNotEmpty()) {
                                        {
                                            if (books.all { it.id in picked }) books.forEach { picked.remove(it.id) }
                                            else books.forEach { b -> if (b.id !in picked) picked.add(b.id) }
                                        }
                                    } else null,
                                    onRowMenu = if (row.id != "search") {
                                        { dialog = ShelfDialog.RowMenu(row.id) }
                                    } else null,
                                    // 段を横にスクロールすると▲の位置がずれるので、詳細を閉じる
                                    onScrollStart = { if (books.any { it.id == selectedId }) selectedId = null },
                                    pointerX = if (books.any { it.id == selectedId }) pointerX else null,
                                    onShowAll = if (books.size >= SHOW_ALL_MIN && !picking) {
                                        {
                                            selectedId = null
                                            gridRow = row
                                        }
                                    } else null,
                                )
                            }
                        }
                        // 詳細は、閉じるアニメーションが終わるまで残しておく（detailBooks から外すのは閉じ終わってから）
                        val sel = books.firstOrNull { it.id == detailBooks[row.id] }
                        if (sel != null) {
                            val open = books.any { it.id == selectedId }
                            item(key = "detail-" + row.id) {
                                // 開くときは上から下へ広がりながら浮かび上がり、閉じるときは上へ縮みながら消える
                                val shown = remember { MutableTransitionState(false) }
                                shown.targetState = open
                                LaunchedEffect(shown.isIdle, shown.currentState) {
                                    if (shown.isIdle && !shown.currentState) detailBooks.remove(row.id)
                                }
                                // 縮んでいく途中も木目が見えるように、下地を木目にしておく
                                Box(Modifier.fillMaxWidth()) {
                                    AnimatedVisibility(
                                        visibleState = shown,
                                        enter = expandVertically(animationSpec = tween(220, easing = EaseOutStrong), expandFrom = Alignment.Top) +
                                            fadeIn(animationSpec = tween(220, easing = EaseOutStrong)),
                                        // 閉じるほうを速くして、きびきび感じるようにする
                                        exit = shrinkVertically(animationSpec = tween(160, easing = EaseOutStrong), shrinkTowards = Alignment.Top) +
                                            fadeOut(animationSpec = tween(160)),
                                    ) {
                                        DetailOf(sel)
                                    }
                                }
                            }
                        }
                    }
                    // 選ぶモードでは、下の操作のバーに最後の段が隠れないように空けておく
                    item { Spacer(Modifier.navigationBarsPadding().height(if (picking) 96.dp else 24.dp)) }
                }
                // 動かしている本：指に付いてくる表紙と、離すと入る場所の灯り色の線
                drag?.let { d ->
                    Box(
                        Modifier
                            .zIndex(1f)
                            .offset {
                                IntOffset(
                                    (dragAt.x - d.grab.x - screenBounds.left).roundToInt(),
                                    (dragAt.y - d.grab.y - screenBounds.top).roundToInt(),
                                )
                            }
                            .graphicsLayer {
                                scaleX = 1.06f
                                scaleY = 1.06f
                                alpha = 0.92f
                            },
                    ) {
                        CoverView(book = d.book, width = d.coverWidth, selected = false, picked = null, modifier = Modifier, onClick = {}, onLongClick = {})
                    }
                    // 線は、指に付いてくる表紙に隠れないよう、その上に描く
                    val t = dropTarget()
                    val r = t?.let { rowBounds[it.rowId] }
                    if (t != null && r != null) {
                        Canvas(Modifier.fillMaxSize().zIndex(2f)) {
                            val x = t.x - screenBounds.left
                            val y0 = r.top - screenBounds.top + 12.dp.toPx()
                            val y1 = r.bottom - screenBounds.top - 24.dp.toPx()
                            drawRoundRect(LampFill, Offset(x - 1.5.dp.toPx(), y0), Size(3.dp.toPx(), (y1 - y0).coerceAtLeast(0f)), CornerRadius(1.5.dp.toPx()))
                        }
                    }
                }
                PickOverlay(gridRow == null)
                if (importing > 0) {
                    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = LampFill)
                            Text("取り込み中…（${importing}冊）", color = Color.White, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                }
            }
        }
    }

    // 「すべて ›」で開く、段の本を格子に並べた画面。本棚の上に重ねる
    val gridBooks = gridRow?.let { r ->
        if (r.id == "search") {
            val q = query.trim()
            state.books.filter { it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
            .sortedWith(bookOrder)
        } else {
            state.books.filter { it.rowId == r.id }.sortedWith(Library.shelfOrder)
        }
    }
    RowGrid(
        row = gridRow,
        books = gridBooks.orEmpty(),
        onClose = { gridRow = null },
        picked = if (picking) picked.toSet() else null,
        onOpen = { openBook(it.id, false) },
        onPick = { togglePick(it.id) },
        onPickAll = { ids ->
            if (ids.all { it in picked }) endPicking() else ids.forEach { if (it !in picked) picked.add(it) }
        },
        onEndPick = { endPicking() },
        // 検索結果は、いろいろな段の本が題名の順に並ぶだけなので、動かせない
        onMove = gridRow?.takeIf { it.id != "search" }?.let { r -> { id, beforeId -> Library.placeBook(id, r.id, beforeId) } },
        detail = if (settings.tapOpensBook) null else ({ DetailOf(it, outlined = true) }),
        overlay = { PickOverlay(gridRow != null) },
    )

    infoId?.let { id -> Library.book(id)?.let { BookInfoDialog(it) { infoId = null } } }
    dialog?.let { d ->
        ShelfDialogs(
            dialog = d,
            state = state,
            currentShelf = shelf,
            onDismiss = { dialog = null },
            onShow = { dialog = it },
            onImport = { uris, rowId -> runImport(uris, rowId) },
            onBookDeleted = { selectedId = null },
            scope = scope,
        )
    }
}

/** 表紙の形（角をほんの少し丸める） */
private val CoverShape = RoundedCornerShape(3.dp)

/** 棚板に載せる段の名前の札の地 */
private val RowTag get() = if (ghColors.light) Color(0xE0F5EFE3) else Color(0xB8141B2B)

/** 掴んでいる本。from は掴んだときの指の位置（画面の座標）、grab は表紙の中の、指を置いた位置 */
private class BookDrag(val book: Book, val from: Offset, val grab: Offset, val coverWidth: Dp) {
    /** 掴んでから指を動かしたか。動かさずに離したときは、本の場所を変えない */
    var moved by mutableStateOf(false)
}

/** 離したら入る場所。x は灯り色の線を出す位置（画面の左からの座標） */
private class DropTarget(val rowId: String, val beforeId: String?, val x: Float)

/** 格子の画面で、離したら入る場所。x と top は灯り色の線を出す位置（画面の座標） */
private class GridDrop(val beforeId: String?, val x: Float, val top: Float)

/** 段の本を長押しして動かすための受け口。at は指の位置（画面の座標）、grab は表紙の中の指の位置 */
private class RowDrag(
    val draggingId: String?,
    val onStart: (book: Book, at: Offset, grab: Offset, coverWidth: Dp) -> Unit,
    val onMove: (Offset) -> Unit,
    val onEnd: (cancelled: Boolean) -> Unit,
)

private class PickAction(val icon: ImageVector, val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/** 選ぶモードの、下に浮かぶ操作のバー。アイコンの下に何をするかを書く */
@Composable
private fun PickActionBar(actions: List<PickAction>) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .background(Night, RoundedCornerShape(16.dp))
            .border(1.dp, Paper.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        actions.forEach { a ->
            val color = if (a.danger) Danger else Paper
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .pressClickable(onClick = a.onClick),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(a.icon, null, tint = color, modifier = Modifier.size(22.dp))
                Text(a.label, color = color, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

/** ふつうの表紙の縦横の比（幅÷高さ）。表紙の絵がないとき・読み込む前もこれ */
private const val COVER_RATIO = 0.7f
/** 表紙の縦横の比の範囲。細すぎる・横に長すぎる絵は、この範囲に収めて切り取る */
private const val COVER_RATIO_MIN = 0.5f
private const val COVER_RATIO_MAX = 1.6f

/** 「すべて ›」を出す冊数（1段に見えるのは5冊ほど） */
private const val SHOW_ALL_MIN = 6

/**
 * 段の本を、題名付きの格子に並べて全部見せる画面。row が null のときは閉じている。
 * タップで詳細の欄を出し（設定によっては、すぐ開く）、長押しで本を選ぶ・動かす（本棚と同じ選ぶモード）。戻るか←で本棚に戻る
 */
@Composable
private fun RowGrid(
    row: ShelfRow?,
    books: List<Book>,
    onClose: () -> Unit,
    /** 選ぶモードのときに選んでいる本。選ぶモードでなければ null */
    picked: Set<String>?,
    onOpen: (Book) -> Unit,
    onPick: (Book) -> Unit,
    /** 渡した本をすべて選ぶ。全部選んでいれば、すべて外す */
    onPickAll: (List<String>) -> Unit,
    onEndPick: () -> Unit,
    /** 本を動かしたとき。beforeId の本の前に置く（null なら最後）。動かせない画面では null */
    onMove: ((id: String, beforeId: String?) -> Unit)?,
    /** タップした本の行の下に出す詳細の欄。null なら、タップですぐ開く */
    detail: (@Composable (Book) -> Unit)?,
    overlay: @Composable BoxScope.() -> Unit,
) {
    // 閉じるアニメーションのあいだも、最後に開いていた段を出しておく
    var shownRow by remember { mutableStateOf(row) }
    var shownBooks by remember { mutableStateOf(books) }
    if (row != null) {
        shownRow = row
        shownBooks = books
    }
    // 選んでいるあいだの戻るは、選ぶのをやめるだけ（本棚の側で受け取る）
    BackHandler(enabled = row != null && picked == null, onBack = onClose)
    AnimatedVisibility(
        visible = row != null,
        enter = fadeIn(tween(220, easing = EaseOutStrong)) + slideInVertically(tween(220, easing = EaseOutStrong)) { it / 24 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(160, easing = EaseOutStrong)) { it / 24 },
    ) {
        val r = shownRow ?: return@AnimatedVisibility
        Column(
            Modifier
                .fillMaxSize()
                .background(GridBg)
                // 下の本棚に指が届かないように、何もない所のタップもここで受け止める
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(64.dp)
                    .padding(start = 4.dp, end = if (picked != null) 4.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (picked != null) IconButton(onClick = onEndPick) { Icon(GhIcons.Close, "選ぶのをやめる", tint = Paper) }
                else IconButton(onClick = onClose) { Icon(GhIcons.ArrowBack, "本棚に戻る", tint = Paper) }
                Text(
                    if (picked != null) "${picked.size}冊を選択" else r.name,
                    color = Paper,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                if (picked != null) {
                    TextButton(onClick = { onPickAll(shownBooks.map { it.id }) }) {
                        Text(if (shownBooks.all { it.id in picked }) "すべて外す" else "すべて選ぶ", color = Lamp, fontSize = 16.sp)
                    }
                } else {
                    Text("${shownBooks.size}冊", color = PaperMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Box(Modifier.fillMaxSize()) {
                BookGrid(shownBooks, rememberLazyGridState(), picked, onOpen, onPick, onMove, detail = detail)
                overlay()
            }
        }
    }
}

/**
 * 本を題名付きの格子に並べる。「すべて ›」の画面と、未分類で使う。
 * タップで、その本の行のすぐ下に詳細の欄を広げる（選ぶモードでは選ぶ・外す）。長押しで選ぶモードに入り、指を離さずにそのまま動かせる。
 * 離すと入る場所に、灯り色の線を出す
 */
@Composable
private fun BookGrid(
    books: List<Book>,
    state: LazyGridState,
    /** 選ぶモードのときに選んでいる本。選ぶモードでなければ null */
    picked: Set<String>?,
    onOpen: (Book) -> Unit,
    onPick: (Book) -> Unit,
    /** 本を動かしたとき。beforeId の本の前に置く（null なら最後）。動かせないときは null */
    onMove: ((id: String, beforeId: String?) -> Unit)?,
    onDragging: (Boolean) -> Unit = {},
    /** タップした本の行の下に出す詳細の欄。null なら、タップですぐ開く */
    detail: (@Composable (Book) -> Unit)? = null,
    topPadding: Dp = 8.dp,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gap = 14.dp
    val side = 16.dp
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // 見えている本のマスの範囲（画面の座標）
    val cells = remember { mutableStateMapOf<String, Rect>() }
    var drag by remember { mutableStateOf<BookDrag?>(null) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    val current by rememberUpdatedState(books)
    val currentPicked by rememberUpdatedState(picked)
    val currentMove by rememberUpdatedState(onMove)
    val currentPick by rememberUpdatedState(onPick)

    var selectedId by remember { mutableStateOf<String?>(null) }
    // 行ごとに、詳細の欄に出している本（閉じるアニメーションの間も残す）
    val details = remember { mutableStateMapOf<Int, String>() }
    // ▲で指す本の中心の x と、開いている詳細の欄の下の端（画面の座標）
    var pointerX by remember { mutableFloatStateOf(0f) }
    var detailBottom by remember { mutableFloatStateOf(0f) }
    if (picked != null || detail == null) selectedId = null
    BackHandler(enabled = selectedId != null) { selectedId = null }
    // スクロールし始めたら、詳細を閉じる（本棚と同じ）
    LaunchedEffect(state) {
        state.interactionSource.interactions.collect { if (it is DragInteraction.Start) selectedId = null }
    }
    // 下のほうの行では、詳細の欄が広がるのに合わせて、全部見えるところまで送る
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    LaunchedEffect(selectedId) {
        val cell = cells[selectedId ?: return@LaunchedEffect] ?: return@LaunchedEffect
        detailBottom = 0f
        val bottom = bounds.bottom - navBottom
        if (cell.bottom > bottom) state.animateScrollBy(cell.bottom - bottom)
        val start = withFrameNanos { it }
        while (withFrameNanos { it } - start < 400_000_000) {
            if (detailBottom > bottom) state.scrollBy(detailBottom - bottom)
        }
    }

    // 先頭に本が入ったとき、先頭を見ていたなら先頭のままにする（格子は、前に先頭だった本を画面に残そうとするため）
    val firstId = books.firstOrNull()?.id
    val shownFirst = remember { arrayOf(firstId) }
    SideEffect {
        if (shownFirst[0] != firstId) {
            shownFirst[0] = firstId
            if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
        }
    }

    /** 動かしている本を今離したら入る場所。もとの位置のままなら null */
    fun target(): GridDrop? {
        val d = drag?.takeIf { it.moved } ?: return null
        val p = dragAt
        val shown = current.mapNotNull { b -> cells[b.id]?.let { b.id to it } }
        // 指にいちばん近い行を選び、その行の本の左右の真ん中と比べて、どの本の前かを決める
        val top = shown.minByOrNull { (_, r) -> if (p.y < r.top) r.top - p.y else if (p.y > r.bottom) p.y - r.bottom else 0f }?.second?.top ?: return null
        val line = shown.filter { abs(it.second.top - top) < 1f && it.first != d.book.id }
        val half = with(density) { gap.toPx() / 2 }
        val hit = line.firstOrNull { it.second.center.x > p.x }
        val last = line.lastOrNull() ?: return null
        val others = current.filter { it.id != d.book.id }
        val before = if (hit != null) hit.first else others.getOrNull(others.indexOfFirst { it.id == last.first } + 1)?.id
        val i = current.indexOfFirst { it.id == d.book.id }
        if (i >= 0 && current.getOrNull(i + 1)?.id == before) return null
        return GridDrop(before, if (hit != null) hit.second.left - half else last.second.right + half, top)
    }
    fun end(cancelled: Boolean) {
        val d = drag
        val t = if (cancelled) null else target()
        drag = null
        onDragging(false)
        if (d == null || t == null) return
        // いちばん上に見えている本を動かしても、格子がその本を追いかけて流れないように、今の位置を保つ
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        currentMove?.invoke(d.book.id, t.beforeId)
    }
    // 動かしている本が上か下の端に来たら、その向きへ少しずつスクロールする（掴んだだけでは動かさない）
    LaunchedEffect(drag?.moved == true) {
        if (drag?.moved != true) return@LaunchedEffect
        val edge = with(density) { 56.dp.toPx() }
        val speed = with(density) { 14.dp.toPx() }
        while (drag != null) {
            withFrameNanos { }
            val top = bounds.top + with(density) { topPadding.toPx() }
            val bottom = bounds.bottom - with(density) { 110.dp.toPx() }
            fun pull(d: Float) = (1f - (d / edge).coerceIn(0f, 1f)) * speed
            val y = dragAt.y
            when {
                y < top + edge -> state.dispatchRawDelta(-pull(y - top))
                y > bottom - edge -> state.dispatchRawDelta(pull(bottom - y))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }) {
        // スマホでは4列。広い画面では、本がスマホより大きくならないように列を増やす
        val cols = ((maxWidth - side * 2 + gap) / (GRID_COVER_WIDTH + gap)).toInt().coerceAtLeast(4)
        val cw = (maxWidth - side * 2 - gap * (cols - 1)) / cols
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = state,
            modifier = Modifier.fillMaxSize(),
            overscrollEffect = null,
            contentPadding = PaddingValues(start = side, end = side, top = topPadding, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            // 1行ずつ並べ、タップした本の行のすぐ下に、詳細の欄を幅いっぱいに入れる
            books.chunked(cols).forEachIndexed { line, lineBooks ->
                gridItems(lineBooks, key = { it.id }) { b ->
                    // 動かしている間は、スクロールして見えなくなっても指の動きを受け続けるよう、この本を残しておく
                    val pinnable = LocalPinnableContainer.current
                    var pin by remember { mutableStateOf<androidx.compose.ui.layout.PinnableContainer.PinnedHandle?>(null) }
                    // 長押しして動かした直後の指を離したときに、タップ（選ぶ・外す）にしない
                    var draggedAt by remember { mutableStateOf(0L) }
                    var cover by remember { mutableStateOf(Offset.Zero) }
                    var coverX by remember { mutableFloatStateOf(0f) }
                    fun release(cancelled: Boolean) {
                        draggedAt = SystemClock.uptimeMillis()
                        pin?.release()
                        pin = null
                        end(cancelled)
                    }
                    DisposableEffect(b.id) {
                        onDispose {
                            cells.remove(b.id)
                            pin?.release()
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { cells[b.id] = Rect(it.positionInRoot(), it.size.toSize()) }
                            .graphicsLayer { alpha = if (drag?.book?.id == b.id) 0.3f else 1f }
                            // 行の間。詳細の欄が広がり始めるときに段差が出ないよう、マスの中に入れておく
                            .padding(bottom = 20.dp),
                    ) {
                        // 表紙はマスの下の端にそろえる（横長の表紙は背が低くなるので、題名の位置をそろえるため）
                        Box(Modifier.height(cw / COVER_RATIO), contentAlignment = Alignment.BottomStart) {
                            CoverView(
                                book = b,
                                width = cw,
                                maxWidth = cw,
                                selected = b.id == selectedId,
                                picked = picked?.let { b.id in it },
                                modifier = Modifier.onGloballyPositioned {
                                    cover = it.positionInRoot()
                                    coverX = cover.x + it.size.width / 2f
                                },
                                gesture = if (onMove == null) Modifier
                                else Modifier.pointerInput(b.id, cw) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { at ->
                                            draggedAt = Long.MAX_VALUE
                                            pin = pinnable?.pin()
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val book = current.firstOrNull { it.id == b.id } ?: b
                                            if (currentPicked == null) currentPick(book)
                                            drag = BookDrag(book, cover + at, at, cw)
                                            dragAt = cover + at
                                            onDragging(true)
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragAt += amount
                                            drag?.let { d -> if ((dragAt - d.from).getDistance() > 8.dp.toPx()) d.moved = true }
                                        },
                                        onDragEnd = { release(false) },
                                        onDragCancel = { release(true) },
                                    )
                                },
                                onClick = {
                                    if (SystemClock.uptimeMillis() - draggedAt > 400) {
                                        when {
                                            picked != null -> onPick(b)
                                            detail == null -> onOpen(b)
                                            selectedId == b.id -> selectedId = null
                                            else -> {
                                                selectedId = b.id
                                                details[line] = b.id
                                                pointerX = coverX
                                            }
                                        }
                                    }
                                },
                                // 動かせるときの長押しは、上の gesture が受け取る
                                onLongClick = if (onMove != null) null else ({
                                    if (picked == null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onPick(b)
                                }),
                            )
                        }
                        Text(
                            b.title,
                            color = Paper,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                val sel = lineBooks.firstOrNull { it.id == details[line] }
                if (sel != null && detail != null) {
                    item(key = "detail-$line", span = { GridItemSpan(maxLineSpan) }) {
                        val open = lineBooks.any { it.id == selectedId }
                        val shown = remember { MutableTransitionState(false) }
                        shown.targetState = open
                        LaunchedEffect(shown.isIdle, shown.currentState) {
                            if (shown.isIdle && !shown.currentState) details.remove(line)
                        }
                        val pointerAlpha by animateFloatAsState(
                            if (open) 1f else 0f,
                            tween(if (open) 220 else 160, easing = EaseOutStrong),
                            label = "pointer",
                        )
                        var x by remember { mutableFloatStateOf(pointerX) }
                        if (open) x = pointerX
                        Box(
                            Modifier
                                // 本棚の詳細の欄と同じ幅になるよう、格子の左右の余白まで広げる
                                .layout { m, c ->
                                    val extra = side.roundToPx()
                                    val pl = m.measure(c.copy(minWidth = c.maxWidth + extra * 2, maxWidth = c.maxWidth + extra * 2))
                                    layout(c.maxWidth, pl.height) { pl.place(-extra, 0) }
                                }
                                .onGloballyPositioned { if (open) detailBottom = it.positionInRoot().y + it.size.height }
                                // タップした本を指す▲。行のすき間に描いて、すぐ下の詳細の欄とつなげる。
                                // 欄と同じ縁の線で囲み、▲の下の欄の縁は塗りで隠して、欄と▲をひと続きの形に見せる
                                .drawWithContent {
                                    drawContent()
                                    val half = 10.dp.toPx()
                                    val px = x - bounds.left
                                    val edge = 1.5.dp.toPx()
                                    val fill = Path().apply {
                                        moveTo(px - half, 0f)
                                        lineTo(px, -half)
                                        lineTo(px + half, 0f)
                                        lineTo(px + half, edge)
                                        lineTo(px - half, edge)
                                        close()
                                    }
                                    drawPath(fill, DetailBg, alpha = pointerAlpha)
                                    val line = Path().apply {
                                        moveTo(px - half, 0.5.dp.toPx())
                                        lineTo(px, -half)
                                        lineTo(px + half, 0.5.dp.toPx())
                                    }
                                    drawPath(line, DetailEdge, alpha = pointerAlpha, style = Stroke(width = 1.dp.toPx()))
                                },
                        ) {
                            // Box の中の、縦に並べないほうの AnimatedVisibility を使う
                            androidx.compose.animation.AnimatedVisibility(
                                visibleState = shown,
                                enter = expandVertically(tween(220, easing = EaseOutStrong), expandFrom = Alignment.Top) +
                                    fadeIn(tween(220, easing = EaseOutStrong)),
                                exit = shrinkVertically(tween(160, easing = EaseOutStrong), shrinkTowards = Alignment.Top) + fadeOut(tween(160)),
                            ) {
                                Box(Modifier.padding(bottom = 10.dp)) { detail(sel) }
                            }
                        }
                    }
                }
            }
            // 選ぶモードでは、下の操作のバーに最後の本が隠れないように空けておく
            item(key = "end", span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.navigationBarsPadding().height(if (picked != null) 88.dp else 0.dp))
            }
        }
        // 動かしている本：指に付いてくる表紙と、離すと入る場所の灯り色の線
        drag?.let { d ->
            Box(
                Modifier
                    .offset { IntOffset((dragAt.x - d.grab.x - bounds.left).roundToInt(), (dragAt.y - d.grab.y - bounds.top).roundToInt()) }
                    .graphicsLayer {
                        scaleX = 1.06f
                        scaleY = 1.06f
                        alpha = 0.92f
                    },
            ) {
                CoverView(d.book, d.coverWidth, selected = false, picked = null, modifier = Modifier, onClick = {}, onLongClick = {}, maxWidth = d.coverWidth)
            }
            target()?.let { t ->
                Canvas(Modifier.fillMaxSize()) {
                    val x = t.x - bounds.left
                    drawRoundRect(
                        Lamp,
                        Offset(x - 1.5.dp.toPx(), t.top - bounds.top),
                        Size(3.dp.toPx(), (cw / COVER_RATIO).toPx()),
                        CornerRadius(1.5.dp.toPx()),
                    )
                }
            }
        }
    }
}

/** 格子の画面の地の色（本棚の詳細の欄と同じ夜の色） */
private val GridBg get() = ghColors.surfaceLowest

/** 本棚に見えている本（検索中なら検索結果） */
private fun shownBooks(state: LibraryState, shelf: Shelf, query: String): List<Book> {
    val q = query.trim()
    return if (q.isNotEmpty()) state.books.filter { it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
    else state.books.filter { b -> shelf.rows.any { it.id == b.rowId } }
}

internal fun deleteShelfDialog(id: String, name: String) = ShelfDialog.Confirm(
    "本棚を削除",
    "「$name」を削除します。中の本は「${Library.placeLabel(UNSORTED)}」の左端に移ります。",
    "削除",
) { Library.deleteShelf(id) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfRowView(
    row: ShelfRow,
    rowState: LazyListState,
    /** 長押しで本を掴んで動かせるとき。動かせないとき（検索結果）は null */
    drag: RowDrag?,
    /** 何段目か。棚板の木目を段ごとに変えるのに使う */
    band: Int,
    books: List<Book>,
    selectedId: String?,
    /** 選ぶモードのときに選んでいる本。選ぶモードでなければ null */
    picked: Set<String>?,
    onBookClick: (Book, Float) -> Unit,
    onBookLongClick: (Book) -> Unit,
    /** 段の名前を変える・並べ替えるメニューを開く。未分類と検索結果では null */
    onRowMenu: (() -> Unit)?,
    onRowTap: (() -> Unit)?,
    onScrollStart: () -> Unit,
    /** 詳細を開いている本の中心のx座標（画面左端から）。開いていなければ null */
    pointerX: Float?,
    /** 本が多い段の「すべて ›」。その段の本を格子に並べた画面を開く。出さないときは null */
    onShowAll: (() -> Unit)? = null,
) {
    // 端の消え具合。スクロールで端に着いたら、すっと戻す
    val fadeStart by animateFloatAsState(if (rowState.canScrollBackward) 1f else 0f, tween(180), label = "fadeStart")
    val fadeEnd by animateFloatAsState(if (rowState.canScrollForward) 1f else 0f, tween(180), label = "fadeEnd")
    LaunchedEffect(rowState) {
        rowState.interactionSource.interactions.collect { if (it is DragInteraction.Start) onScrollStart() }
    }
    // 段の左端に本が入ったとき（移した本・同期で届いた本）、左端を見ていたなら左端へ戻して、入った本を見せる。
    // LazyRow は前に先頭だった本を画面に残そうとするので、そのままだと入った本が左の外に隠れる
    val firstId = books.firstOrNull()?.id
    var shownFirst by remember { mutableStateOf(firstId) }
    LaunchedEffect(firstId) {
        val old = shownFirst
        shownFirst = firstId
        if (old == null || old == firstId) return@LaunchedEffect
        withFrameNanos { }
        val oldAt = books.indexOfFirst { it.id == old }
        if (oldAt > 0 && rowState.firstVisibleItemIndex == oldAt && rowState.firstVisibleItemScrollOffset == 0) {
            rowState.scrollToItem(0)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // スマホでは1段に5冊ほど見える大きさ（画面幅の約19%）。タブレットのような広い画面では、
        // 本はスマホと同じ大きさのまま、1段に並ぶ冊数を増やす
        val coverWidth = minOf(maxWidth * 0.19f, MAX_COVER_WIDTH)
        val density = LocalDensity.current
        val plankW = with(density) { (maxWidth.toPx() / 2f).roundToInt() }.coerceAtLeast(1)
        val bandH = with(density) { (22.dp.toPx() / 2f).roundToInt() }.coerceAtLeast(1)
        val plankImg by produceState(Wood.cachedPlank(plankW, bandH, PLANK_BANDS), plankW, bandH) {
            if (value == null) value = withContext(Dispatchers.Default) { Wood.plank(plankW, bandH, PLANK_BANDS) }
        }
        Column(Modifier.fillMaxWidth()) {
            // 本のない段も、本があるときと同じ高さを空けておく（中は空のまま）
            run {
                // 奥の壁は画面に固定した木目（WoodWall）が透けて見える。ここには板の上の面と、上の板の影だけを描く
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            // 本が立っている板の上の面。少しだけ上から見下ろしたように見せる
                            val h = 5.dp.toPx()
                            val top = size.height - h
                            drawRect(
                                Brush.verticalGradient(listOf(Color(0xFF6E4428), Color(0xFF9A6840)), startY = top, endY = size.height),
                                topLeft = Offset(0f, top),
                                size = Size(size.width, h),
                            )
                            drawRect(Color(0x40000000), topLeft = Offset(0f, top), size = Size(size.width, 1.dp.toPx()))
                        }
                        .drawWithContent {
                            drawContent()
                            shadowFromAbove()
                        },
                ) {
                    // 本は板の上の面に立てる
                    if (books.isEmpty()) {
                        // 表紙の高さ＋上下の余白（上 12dp・下 2dp）。本の置き場所として、表紙の大きさの点線の枠を1つ薄く出す
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(coverWidth / COVER_RATIO + 14.dp)
                                .drawBehind {
                                    val w = coverWidth.toPx()
                                    val sw = 1.dp.toPx()
                                    drawRoundRect(
                                        color = OnWood.copy(alpha = 0.2f),
                                        topLeft = Offset(9.dp.toPx() + sw / 2, 12.dp.toPx() + sw / 2),
                                        size = Size(w - sw, w / COVER_RATIO - sw),
                                        cornerRadius = CornerRadius(3.dp.toPx()),
                                        style = Stroke(
                                            width = sw,
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                                        ),
                                    )
                                },
                        )
                    } else LazyRow(
                        // 横にはみ出した本があるほうの端は、ふわっと消して「まだ続く」ことを示す
                        modifier = Modifier
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                val f = 28.dp.toPx()
                                if (fadeStart > 0f) {
                                    drawRect(
                                        Brush.horizontalGradient(
                                            listOf(Color.Black.copy(alpha = 1f - fadeStart), Color.Black),
                                            startX = 0f,
                                            endX = f,
                                        ),
                                        size = Size(f, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                                if (fadeEnd > 0f) {
                                    drawRect(
                                        Brush.horizontalGradient(
                                            listOf(Color.Black, Color.Black.copy(alpha = 1f - fadeEnd)),
                                            startX = size.width - f,
                                            endX = size.width,
                                        ),
                                        topLeft = Offset(size.width - f, 0f),
                                        size = Size(f, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            },
                        state = rowState,
                        contentPadding = PaddingValues(start = 9.dp, end = 9.dp, top = 12.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        items(books, key = { it.id }) { b ->
                            var cx by remember { mutableFloatStateOf(0f) }
                            var topLeft by remember { mutableStateOf(Offset.Zero) }
                            // 動かしている間は、段をスクロールして見えなくなっても指の動きを受け続けるよう、この本を残しておく
                            val pinnable = LocalPinnableContainer.current
                            var pin by remember { mutableStateOf<androidx.compose.ui.layout.PinnableContainer.PinnedHandle?>(null) }
                            // 長押しして動かした直後の指を離したときに、タップ（選ぶ・外す）にしない
                            var draggedAt by remember { mutableStateOf(0L) }
                            val current by rememberUpdatedState(drag)
                            CoverView(
                                book = b,
                                width = coverWidth,
                                selected = b.id == selectedId,
                                picked = picked?.let { b.id in it },
                                modifier = Modifier
                                    .onGloballyPositioned {
                                        cx = it.positionInRoot().x + it.size.width / 2f
                                        topLeft = it.positionInRoot()
                                    }
                                    .graphicsLayer { alpha = if (drag?.draggingId == b.id) 0.3f else 1f },
                                // 押したときの沈む動きより内側に置き、長押しを先に受け取る
                                gesture = if (drag == null) Modifier
                                        else Modifier.pointerInput(b.id) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { at ->
                                                    draggedAt = Long.MAX_VALUE
                                                    pin = pinnable?.pin()
                                                    current?.onStart?.invoke(b, topLeft + at, at, coverWidth)
                                                },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    current?.onMove?.invoke(amount)
                                                },
                                                onDragEnd = {
                                                    draggedAt = SystemClock.uptimeMillis()
                                                    pin?.release()
                                                    pin = null
                                                    current?.onEnd?.invoke(false)
                                                },
                                                onDragCancel = {
                                                    draggedAt = SystemClock.uptimeMillis()
                                                    pin?.release()
                                                    pin = null
                                                    current?.onEnd?.invoke(true)
                                                },
                                            )
                                        },
                                onClick = {
                                    if (SystemClock.uptimeMillis() - draggedAt > 400) onBookClick(b, cx)
                                },
                                // 動かせる段の長押しは、上の gesture が受け取る
                                onLongClick = if (drag != null) null else ({ onBookLongClick(b) }),
                            )
                            DisposableEffect(Unit) { onDispose { pin?.release() } }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    // 棚板の前の面：横に流れる木目、つや、上の縁に当たる灯り
                    .drawBehind {
                        val img = plankImg
                        if (img != null) {
                            drawImage(
                                img,
                                srcOffset = IntOffset(0, bandH * (band % PLANK_BANDS)),
                                srcSize = IntSize(img.width, bandH),
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                filterQuality = FilterQuality.Low,
                            )
                        } else {
                            drawRect(Plank)
                        }
                        drawRect(PlankSheen)
                        drawRect(PlankEdge, size = Size(size.width, 1.dp.toPx()))
                    }
                    .combinedClickable(onClick = { onRowTap?.invoke() }, onLongClick = onRowMenu)
                    .padding(start = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    // 段の名前は、棚板に載せた小さな札
                    Text(
                        row.name,
                        color = Paper,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .background(RowTag, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    // 冊数は本のない段も「0冊」と出して、どの段も同じ形にする
                    Text(
                        "${books.size}冊",
                        color = Color(0xCCF3E6D2),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 8.dp, end = if (onRowMenu != null || onShowAll != null) 0.dp else 10.dp),
                    )
                    // 本が多い段は、格子に並べた画面で全部を見られるようにする
                    if (onShowAll != null) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .clickable(onClick = onShowAll)
                                .padding(start = 10.dp, end = if (onRowMenu != null) 2.dp else 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("すべて ›", color = OnWood, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
                        }
                    }
                    // 段のメニュー（名前の変更・並べ替え・削除）。見た目は小さく、押せる幅は48dp取る
                    if (onRowMenu != null) {
                        Box(
                            Modifier.width(48.dp).fillMaxHeight().clickable(onClick = onRowMenu),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("⋯", color = Color(0xAAFFFFFF), fontSize = 16.sp, lineHeight = 16.sp)
                        }
                    }
                }
                // 詳細を開いている本を指す▲。板の下端に置き、すぐ下の詳細の欄とつなげる。
                // 詳細の欄と同じ速さで浮かび上がり・消えるようにする（開く0.22秒、閉じる0.16秒）
                val pointerAlpha by animateFloatAsState(
                    targetValue = if (pointerX != null) 1f else 0f,
                    animationSpec = tween(if (pointerX != null) 220 else 160, easing = EaseOutStrong),
                    label = "pointer",
                )
                var lastPointerX by remember { mutableFloatStateOf(0f) }
                if (pointerX != null) lastPointerX = pointerX
                if (pointerAlpha > 0f) {
                    Canvas(Modifier.matchParentSize()) {
                        val half = 10.dp.toPx()
                        val h = 10.dp.toPx()
                        // 板の左の内側余白（6dp）の分を差し引いて、画面上の位置に合わせる
                        val x = lastPointerX - 6.dp.toPx()
                        val path = Path().apply {
                            moveTo(x - half, size.height)
                            lineTo(x, size.height - h)
                            lineTo(x + half, size.height)
                            close()
                        }
                        drawPath(path, DetailBg, alpha = pointerAlpha)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverView(
    book: Book,
    /** 縦横の比 0.7 のふつうの表紙の幅。高さはこれで決まり、表紙の幅は表紙の絵の比率に合わせる */
    width: Dp,
    selected: Boolean,
    /** 選ぶモードで選んでいるか。選ぶモードでなければ null */
    picked: Boolean?,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    /** 幅の上限（格子の画面のマス）。これより広い横長の表紙は、この幅に収めて背を低くする */
    maxWidth: Dp? = null,
    /** 押す操作より内側で受け取る指の動き（選ぶモードで本を動かす） */
    gesture: Modifier = Modifier,
) {
    val showFinished = SettingsStore.state.collectAsState().value.showFinished
    val cached = CoverCache.peek(book)
    // 表紙の絵を読み込み終えたか。読み込んでいるあいだは仮の表紙を出さない（題名の仮の表紙が一瞬見えるのを防ぐ）
    var tried by remember(book.id, book.coverVersion, book.hasCover) { mutableStateOf(cached != null || !book.hasCover) }
    val cover by produceState(cached, book.id, book.coverVersion, book.hasCover) {
        value = withContext(Dispatchers.IO) { CoverCache.load(book) }
        tried = true
    }
    // 読み込みを待った表紙は、届いたらふわっと出す。もう読み込んであった表紙はそのまま出す
    val coverAlpha = remember(book.id, book.coverVersion) { Animatable(if (cached != null) 1f else 0f) }
    LaunchedEffect(cover != null) { if (cover != null) coverAlpha.animateTo(1f, tween(150, easing = EaseOutStrong)) }
    // 表紙の絵の縦横の比のまま出す（横向きの表紙は横に広く）。極端な比率で棚がくずれないよう、範囲に収める
    val ratio = (cover?.let { it.width.toFloat() / it.height } ?: CoverCache.ratio(book) ?: COVER_RATIO)
        .coerceIn(COVER_RATIO_MIN, COVER_RATIO_MAX)
    val baseH = width / COVER_RATIO
    var w = baseH * ratio
    var h = baseH
    if (maxWidth != null && w > maxWidth) {
        w = maxWidth
        h = maxWidth / ratio
    }
    // 読み進めて本棚に戻ったとき、進み具合の線を前の値から今の値まで伸ばす。
    // 本を開いている間（本棚が見えていない間）には動かさず、本棚が見えてから動かす
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reduce = rememberReduceMotion()
    var shownProgress by remember(book.id) { mutableFloatStateOf(book.progress) }
    LaunchedEffect(book.progress) {
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        shownProgress = book.progress
    }
    val progress by animateFloat(
        targetValue = shownProgress,
        animationSpec = if (reduce) tween(0) else tween(450, easing = EaseOutStrong),
        label = "progress",
    )
    Box(
        modifier
            .size(w, h)
            // 押すと沈む（色の波紋は表紙の絵にかぶるので出さない）
            .pressClickable(ripple = false, onLongClick = onLongClick, onClick = onClick)
            .then(gesture)
            // 影は2重：広くやわらかい影と、棚に接する所の締まった影。角はほんの少し丸める
            .shadow(10.dp, CoverShape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.55f))
            .shadow(1.5.dp, CoverShape)
            .clip(CoverShape)
            .background(Color(0xFF333333)),
    ) {
        val c = cover
        val dl by DriveLibrary.downloads.collectAsState()
        val loading = dl[book.id]
        val grey = book.isDrive && !book.downloaded
        // 色が戻った高さ（0〜1）。進み具合は飛び飛びに届くので、なめらかに上げる
        val rise by animateFloatAsState(loading ?: 0f, tween(450, easing = LinearEasing), label = "rise")
        if (c != null) {
            // まだダウンロードしていないドライブの本は灰色。ダウンロード中は、灯りの色の線が下から上がり、線が過ぎたところに色が戻る
            Image(
                c,
                book.title,
                Modifier.fillMaxSize().graphicsLayer { alpha = coverAlpha.value },
                contentScale = ContentScale.Crop,
                colorFilter = if (grey) GreyFilter else null,
            )
            if (grey && loading != null) {
                Image(
                    c,
                    null,
                    Modifier.fillMaxSize().drawWithContent {
                        clipRect(top = size.height * (1f - rise)) { this@drawWithContent.drawContent() }
                    },
                    contentScale = ContentScale.Crop,
                )
            }
        } else if (tried) {
            // 表紙の絵がない本（読み込めなかった本も）は、題名を書いた仮の表紙
            PlaceholderCover(book)
        }
        if (grey) {
            // 灰色のところだけを少し暗くして、色が戻ったところとの違いをはっきりさせる
            Box(
                Modifier.matchParentSize().drawBehind {
                    val y = if (loading != null) size.height * (1f - rise) else size.height
                    drawRect(Color(0x40000000), size = Size(size.width, y))
                },
            )
        }
        if (grey && loading != null) {
            // 色の戻る境目の線。上にやわらかい光をにじませる
            Box(
                Modifier.matchParentSize().drawBehind {
                    val y = size.height * (1f - rise)
                    val glow = 12.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(LampFill.copy(alpha = 0f), LampFill.copy(alpha = 0.4f)), startY = y - glow, endY = y),
                        topLeft = Offset(0f, y - glow),
                        size = Size(size.width, glow),
                    )
                    val line = 2.dp.toPx()
                    drawRect(LampFill, topLeft = Offset(0f, (y - line / 2).coerceIn(0f, size.height - line)), size = Size(size.width, line))
                },
            )
        }
        Box(Modifier.matchParentSize().background(CoverShade))
        val finished = book.isFinished && showFinished
        if (book.isUnread || finished) {
            // 未読は灯り色の帯、読了は夜色の帯を、表紙の下のほうに巻いて示す（形は同じ）
            Text(
                if (finished) "読了" else "未読",
                color = if (finished) OnWood else OnLamp,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 8.dp)
                    .fillMaxWidth()
                    .background(if (finished) CoverNight else LampFill)
                    .padding(vertical = 1.dp),
            )
        }
        if (finished) {
            // 帯と重なる「100%」は出さず、いっぱいまで伸びた進み具合の線だけを残す
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x88000000))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(LampFill))
            }
        } else if (!book.isUnread && book.progress > 0f) {
            Text(
                "${(book.progress * 100).roundToInt()}%",
                color = LampFill,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 3.dp, bottom = 6.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp),
            )
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x88000000))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(LampFill))
            }
        }
        if (selected) Box(Modifier.matchParentSize().border(2.dp, LampFill))
        if (picked != null) PickMark(picked)
    }
}

/**
 * 同期・ダウンロード・アップロードをしているあいだ、上のバーに回る矢印を出す。
 * ダウンロードは「2/5」のように済んだ冊数を（3冊まで並べて受け取るので、何冊目かは1つに決まらない）、
 * アップロードは何冊目かを添える。押すと、していることを文字で知らせる
 */
@Composable
private fun WorkIndicator() {
    val context = LocalContext.current
    val syncing = SyncManager.status.collectAsState().value.running
    val down = DriveLibrary.downloadBatch.collectAsState().value
    val up = DriveBox.uploadBatch.collectAsState().value
    val busy = syncing || down != null || up != null
    AnimatedVisibility(visible = busy, enter = fadeIn(tween(200)), exit = fadeOut(tween(400))) {
        val spin by rememberInfiniteTransition(label = "work").animateFloat(
            0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin",
        )
        val what = buildList {
            down?.let { add("本をダウンロードしています（${it.done}/${it.total}冊）") }
            up?.let { add("本をアップロードしています（${it.current}/${it.total}冊）") }
            if (syncing) add("ほかの端末と同期しています")
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { if (what.isNotEmpty()) Notice.show(context, what.joinToString("\n")) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Icon(GhIcons.Sync, "作業中", Modifier.size(20.dp).graphicsLayer { rotationZ = spin }, tint = Lamp)
            down?.let { BatchText(GhIcons.Download, "ダウンロード", it.done, it.total) }
            up?.let { BatchText(GhIcons.Export, "アップロード", it.current, it.total) }
        }
    }
}

@Composable
private fun BatchText(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, n: Int, total: Int) {
    Spacer(Modifier.width(6.dp))
    Icon(icon, label, Modifier.size(16.dp), tint = Paper.copy(alpha = 0.75f))
    Text("$n/$total", color = Paper, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 2.dp))
}

/** 選ぶモードの印。選んだ本は灯りの色の丸にチェックと枠、選んでいない本は薄い丸だけ */
@Composable
private fun BoxScope.PickMark(on: Boolean) {
    val t by animateFloatAsState(if (on) 1f else 0f, tween(140, easing = EaseOutStrong), label = "pick")
    if (t > 0f) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.18f * t)).border(2.dp, LampFill.copy(alpha = t)))
    Canvas(
        Modifier
            .align(Alignment.TopEnd)
            .padding(5.dp)
            .size(22.dp),
    ) {
        val r = size.minDimension / 2f
        drawCircle(Color(0x66000000), r)
        drawCircle(Color.White.copy(alpha = 0.9f * (1f - t)), r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        if (t > 0f) {
            drawCircle(LampFill, r * (0.6f + 0.4f * t), alpha = t)
            val p = Path().apply {
                moveTo(size.width * 0.29f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.66f)
                lineTo(size.width * 0.72f, size.height * 0.36f)
            }
            drawPath(p, OnLamp.copy(alpha = t), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** 表紙画像のない本：題名を明朝の縦書きで、右の列から並べる */
@Composable
private fun PlaceholderCover(book: Book) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF2E3A55))
            .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        val lineHeight = 13.sp
        val perColumn = with(LocalDensity.current) { (maxHeight.toPx() / lineHeight.toPx()).toInt() }.coerceAtLeast(1)
        val columns = verticalColumns(book.title, perColumn, maxColumns = 3)
        Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            columns.asReversed().forEach { col ->
                Text(
                    col.joinToString("\n"),
                    color = OnWood,
                    fontSize = 11.sp,
                    lineHeight = lineHeight,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 縦書き用に、1列 perColumn 字ずつに分ける。長音や横線は縦の線に置き換え、入りきらないときは最後を「︙」にする */
private fun verticalColumns(text: String, perColumn: Int, maxColumns: Int): List<List<Char>> {
    val chars = text.trim().map {
        when (it) {
            'ー', '－', '-', '—', '―', '─' -> '｜'
            '～', '〜' -> '≀'
            ' ' -> '　'
            else -> it
        }
    }
    val cols = chars.chunked(perColumn)
    if (cols.size <= maxColumns) return cols
    val kept = cols.take(maxColumns).toMutableList()
    kept[maxColumns - 1] = kept[maxColumns - 1].dropLast(1) + '︙'
    return kept
}

@Composable
private fun BookDetail(
    book: Book,
    onOpen: () -> Unit,
    onOpenFromStart: () -> Unit,
    onInfo: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    /** ダウンロード中なら 0〜1 */
    downloadProgress: Float? = null,
    /** 縁の線を付ける（格子の画面。地と色が近いため） */
    outlined: Boolean = false,
) {
    // ▲は、段では名前の板の下端に（ShelfRowView）、格子では行のすき間に（BookGrid）描くので、カードはすぐ下から始める
    val notDownloaded = book.isDrive && !book.downloaded
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 10.dp)
            .shadow(10.dp, RoundedCornerShape(16.dp))
            .background(DetailBg, RoundedCornerShape(16.dp))
            .then(if (outlined) Modifier.border(1.dp, DetailEdge, RoundedCornerShape(16.dp)) else Modifier)
            .clip(RoundedCornerShape(16.dp))
            .grain()
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
    ) {
        // 長いタイトルは折り返さず、少し待ってからゆっくり横に流す
        Text(
            book.title,
            color = Paper,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            maxLines = 1,
            modifier = Modifier
                .padding(end = 8.dp)
                .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500, repeatDelayMillis = 2000, velocity = 28.dp),
        )
        // 著者と出版社の間は細い縦線。名前の中にも「・」や空白があるので、記号では切れ目が分かりにくい
        val meta = buildAnnotatedString {
            append(book.author)
            if (book.author.isNotBlank() && book.publisher.isNotBlank()) {
                withStyle(SpanStyle(color = MutedText.copy(alpha = 0.45f))) { append("\u2002|\u2002") }
            }
            append(book.publisher)
        }
        if (meta.isNotEmpty()) {
            Text(
                meta,
                color = MutedText,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, end = 8.dp),
            )
        }
        // 進み具合。まだ読んでいない本は、その状態を文字で出す
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!book.isUnread) {
                Box(Modifier.weight(1f).height(3.dp).background(Hairline, RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(book.progress.coerceIn(0f, 1f)).fillMaxHeight().background(Lamp, RoundedCornerShape(2.dp)))
                }
                Text("${(book.progress * 100).roundToInt()}%", color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp))
            } else {
                Text(
                    if (notDownloaded) "ドライブの本（まだダウンロードしていません）" else "未読",
                    color = MutedText,
                    fontSize = 12.sp,
                )
            }
        }
        // 開くボタン（灯り色の丸いボタン）、はじめから（枠だけ）、右に共有・編集
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(LampFill)
                    .pressClickable(onClick = onOpen)
                    .padding(start = 12.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (notDownloaded) GhIcons.Download else GhIcons.Play, null, tint = OnLamp, modifier = Modifier.size(20.dp))
                Text(
                    when {
                        downloadProgress != null -> "ダウンロード中 ${(downloadProgress * 100).roundToInt()}%"
                        notDownloaded -> "ダウンロード"
                        book.isUnread -> "読みはじめる"
                        else -> "続きから"
                    },
                    color = OnLamp,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            if (!book.isUnread && book.downloaded) {
                Row(
                    Modifier
                        .padding(start = 8.dp)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .border(1.dp, Outline, RoundedCornerShape(999.dp))
                        .pressClickable(onClick = onOpenFromStart)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(GhIcons.FromStart, null, tint = Paper, modifier = Modifier.size(16.dp))
                    Text("はじめから", color = Paper, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).pressClickable(onClick = onInfo), contentAlignment = Alignment.Center) {
                Icon(GhIcons.Info, "この本の詳細情報", tint = Paper, modifier = Modifier.size(20.dp))
            }
            if (book.downloaded) {
                Box(Modifier.size(44.dp).pressClickable(onClick = onShare), contentAlignment = Alignment.Center) {
                    Icon(GhIcons.Share, "共有", tint = Paper, modifier = Modifier.size(20.dp))
                }
            }
            Box(Modifier.size(44.dp).pressClickable(onClick = onEdit), contentAlignment = Alignment.Center) {
                Icon(GhIcons.MoreVert, "本の操作", tint = Paper, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(GhIcons.Shelf, null, tint = OnWoodMuted, modifier = Modifier.size(56.dp))
        Text("まだ本がありません", color = OnWood, fontSize = 20.sp, modifier = Modifier.padding(top = 16.dp))
        Text(
            "EPUBファイルを取り込むと、ここに並びます。",
            color = OnWoodMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        Button(onClick = onImport, colors = fillButtonColors()) { Text("本を取り込む") }
    }
}

@Composable
private fun EmptyCard(message: String, action: String, onWood: Boolean = false, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = if (onWood) OnWood else Paper, fontSize = 16.sp, modifier = Modifier.padding(bottom = 16.dp))
        Button(onClick = onAction, colors = fillButtonColors()) { Text(action) }
    }
}

private fun shareBook(context: Context, book: Book) {
    try {
        val dir = File(context.cacheDir, "share").apply {
            deleteRecursively()
            mkdirs()
        }
        val name = book.fileName.ifBlank { "book.epub" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val out = File(dir, name)
        Library.epubFile(book.id).copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", out)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/epub+zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, book.title))
    } catch (e: Exception) {
        Notice.show(context, "共有できませんでした")
    }
}
