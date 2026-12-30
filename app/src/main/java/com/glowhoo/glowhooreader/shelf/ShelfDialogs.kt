package com.glowhoo.glowhooreader.shelf

import kotlinx.coroutines.CoroutineScope
import com.glowhoo.glowhooreader.ui.CoverNight
import com.glowhoo.glowhooreader.ui.ghColors
import androidx.compose.ui.graphics.drawscope.scale
import com.glowhoo.glowhooreader.ui.OnLamp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.foundation.layout.ColumnScope
import com.glowhoo.glowhooreader.ui.Notice
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.epub.HighlightShare
import com.glowhoo.glowhooreader.ui.CoverCache
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.pressClickable
import kotlin.math.roundToInt
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import com.glowhoo.glowhooreader.ui.grain
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.drive.DriveLibrary
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.data.Shelf
import com.glowhoo.glowhooreader.data.UNSORTED
import com.glowhoo.glowhooreader.epub.BookImporter
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import com.glowhoo.glowhooreader.ui.Accent
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.LampFill
import com.glowhoo.glowhooreader.ui.Danger
import com.glowhoo.glowhooreader.ui.OnWood
import com.glowhoo.glowhooreader.ui.OnWoodMuted
import com.glowhoo.glowhooreader.ui.WeakText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ShelfDialog {
    data class Name(val title: String, val initial: String, val onOk: (String) -> Unit) : ShelfDialog
    data class Confirm(val title: String, val message: String, val okLabel: String, val onOk: () -> Unit) : ShelfDialog
    data class EditBook(val bookId: String) : ShelfDialog
    data class MoveBook(val bookId: String) : ShelfDialog
    /** ハイライトとメモの書き出し（共有かコピーを選ぶ） */
    data class ExportMarks(val bookId: String) : ShelfDialog
    /** 選んだ何冊かを、まとめて同じ段へ移す */
    data class MoveBooks(val bookIds: List<String>, val onDone: () -> Unit) : ShelfDialog
    data class RowMenu(val rowId: String) : ShelfDialog
    data class ShelfMenu(val shelfId: String) : ShelfDialog
    data class ImportTarget(val uris: List<Uri>) : ShelfDialog
}

@Composable
fun ShelfDialogs(
    dialog: ShelfDialog,
    state: LibraryState,
    currentShelf: Shelf,
    onDismiss: () -> Unit,
    onShow: (ShelfDialog) -> Unit,
    onImport: (List<Uri>, String) -> Unit,
    onBookDeleted: () -> Unit,
    /** メニューを閉じたあとも続ける作業（表紙の読み込み直しなど）に使う。本棚の画面のもの */
    scope: CoroutineScope,
) {
    val context = LocalContext.current
    when (dialog) {
        is ShelfDialog.Name -> NameDialog(dialog.title, dialog.initial, onDismiss) {
            dialog.onOk(it)
            onDismiss()
        }

        is ShelfDialog.Confirm -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(dialog.title) },
            text = { Text(dialog.message) },
            confirmButton = {
                TextButton(onClick = {
                    dialog.onOk()
                    onDismiss()
                }) { Text(dialog.okLabel, color = Danger) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
        )

        is ShelfDialog.EditBook -> {
            val book = state.books.firstOrNull { it.id == dialog.bookId } ?: return
            MenuDialog(
                title = "本の操作",
                onDismiss = onDismiss,
                items = buildList<Pair<String, () -> Unit>> {
                    add("置き場所を変える" to { onShow(ShelfDialog.MoveBook(book.id)) })
                    // 章の名前を本の目次から取るので、ダウンロードしていない灰色の本では出さない
                    if (book.downloaded && book.marks.isNotEmpty()) {
                        add("ハイライトを書き出す" to { onShow(ShelfDialog.ExportMarks(book.id)) })
                    }
                    if (book.downloaded) {
                        add(
                            "表紙を読み込み直す" to {
                                onDismiss()
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { BookImporter.refetchCover(book) }
                                    Library.updateBook(book.id) { it.copy(hasCover = ok, coverVersion = it.coverVersion + 1) }
                                    Notice.show(context, if (ok) "表紙を読み込み直しました" else "表紙画像が見つかりませんでした")
                                }
                            },
                        )
                    }
                    if (book.isDrive) {
                        // ドライブの本は、端末のダウンロードだけを消すか、本棚から外すかを選べる
                        if (book.downloaded) {
                            add(
                                "ダウンロードを消す" to {
                                    onShow(
                                        ShelfDialog.Confirm(
                                            "ダウンロードを消す",
                                            "「${book.title}」のファイルを端末から消します。本は灰色の本として本棚に残り、読書位置・しおり・ハイライトも残ります。もう一度開くとダウンロードし直します。",
                                            "消す",
                                        ) { DriveLibrary.removeDownload(book.id) },
                                    )
                                },
                            )
                        }
                        add(
                            "本棚から外す" to {
                                onShow(
                                    ShelfDialog.Confirm(
                                        "本棚から外す",
                                        "「${book.title}」を本棚から外します。同期しているほかの端末の本棚からも外れ、しおり・ハイライト・読書位置も消えます。ドライブのファイルは消えません。",
                                        "外す",
                                    ) {
                                        Library.deleteBook(book.id)
                                        onBookDeleted()
                                    },
                                )
                            },
                        )
                    } else {
                        add(
                            "本を削除" to {
                                onShow(
                                    ShelfDialog.Confirm(
                                        "本を削除",
                                        "「${book.title}」を削除します。しおり・ハイライト・読書位置も消え、元に戻せません。",
                                        "削除",
                                    ) {
                                        Library.deleteBook(book.id)
                                        onBookDeleted()
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }

        is ShelfDialog.MoveBooks -> {
            MovePicker(
                title = "${dialog.bookIds.size}冊の置き場所を選ぶ",
                state = state,
                current = state.books.filter { it.id in dialog.bookIds }.map { it.rowId }.toSet(),
                onDismiss = onDismiss,
            ) { rowId ->
                Library.moveBooks(dialog.bookIds, rowId)
                dialog.onDone()
                onDismiss()
            }
        }

        is ShelfDialog.ExportMarks -> {
            val book = state.books.firstOrNull { it.id == dialog.bookId } ?: return
            MenuDialog(
                title = "ハイライトを書き出す",
                onDismiss = onDismiss,
                items = listOf(
                    "共有" to {
                        onDismiss()
                        scope.launch { HighlightShare.share(context, book, HighlightShare.text(book)) }
                    },
                    "コピー" to {
                        onDismiss()
                        scope.launch { HighlightShare.copy(context, HighlightShare.text(book)) }
                    },
                ),
            )
        }

        is ShelfDialog.MoveBook -> {
            val book = state.books.firstOrNull { it.id == dialog.bookId } ?: return
            MovePicker(
                title = "「${book.title}」の置き場所を選ぶ",
                state = state,
                current = setOf(book.rowId),
                onDismiss = onDismiss,
            ) { rowId ->
                Library.updateBook(book.id) { it.copy(rowId = rowId) }
                onDismiss()
            }
        }

        is ShelfDialog.RowMenu -> {
            val shelf = state.shelves.firstOrNull { sh -> sh.rows.any { it.id == dialog.rowId } } ?: return
            val row = shelf.rows.first { it.id == dialog.rowId }
            val index = shelf.rows.indexOf(row)
            MenuDialog(
                title = "段「${row.name}」",
                onDismiss = onDismiss,
                items = buildList<Pair<String, () -> Unit>> {
                    add("名前を変更" to { onShow(ShelfDialog.Name("段の名前を変更", row.name) { Library.renameRow(row.id, it) }) })
                    // 端にあるときは、その向きの項目を出さない
                    if (index > 0) add("上へ移動" to {
                        Library.moveRow(row.id, -1)
                        onDismiss()
                    })
                    if (index < shelf.rows.lastIndex) add("下へ移動" to {
                        Library.moveRow(row.id, 1)
                        onDismiss()
                    })
                    add("段を削除" to {
                        onShow(
                            ShelfDialog.Confirm(
                                "段を削除",
                                "段「${row.name}」を削除します。中の本は「未分類」の先頭に移ります。",
                                "削除",
                            ) { Library.deleteRow(row.id) },
                        )
                    })
                },
            )
        }

        is ShelfDialog.ShelfMenu -> {
            val shelf = state.shelves.firstOrNull { it.id == dialog.shelfId } ?: return
            val index = state.shelves.indexOf(shelf)
            MenuDialog(
                title = "本棚「${shelf.name}」",
                onDismiss = onDismiss,
                items = buildList<Pair<String, () -> Unit>> {
                    add("名前を変更" to { onShow(ShelfDialog.Name("本棚の名前を変更", shelf.name) { Library.renameShelf(shelf.id, it) }) })
                    // サイドメニューでの並び。端にあるときは、その向きの項目を出さない
                    if (index > 0) add("上へ移動" to {
                        Library.moveShelf(shelf.id, -1)
                        onDismiss()
                    })
                    if (index < state.shelves.lastIndex) add("下へ移動" to {
                        Library.moveShelf(shelf.id, 1)
                        onDismiss()
                    })
                    add("本棚を削除" to { onShow(deleteShelfDialog(shelf.id, shelf.name)) })
                },
            )
        }

        is ShelfDialog.ImportTarget -> RowPicker(
            title = "置き場所を選ぶ（${dialog.uris.size}冊）",
            shelves = listOf(currentShelf, Library.unsortedShelf),
            initial = UNSORTED,
            okLabel = "取り込む",
            onDismiss = onDismiss,
        ) { rowId ->
            onDismiss()
            onImport(dialog.uris, rowId)
        }
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("名前") }) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onOk(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

/** 下から出るシートの共通の見た目：夜の面、上の角 20dp、つまみ */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Night,
        contentColor = Paper,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = PaperMuted.copy(alpha = 0.5f)) },
    ) {
        content()
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SheetTitle(title: String) {
    Text(
        title,
        color = Paper,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
}

/** 本・段・本棚のメニュー。下から出るシートに、押せる行を並べる。消す・外す操作は Danger の色 */
@Composable
private fun MenuDialog(title: String, onDismiss: () -> Unit, items: List<Pair<String, () -> Unit>>) {
    Sheet(onDismiss) {
        SheetTitle(title)
        HorizontalDivider(color = Hairline)
        items.forEach { (label, action) ->
            val danger = label.contains("削除") || label.contains("外す") || label.contains("消す")
            Text(
                label,
                color = if (danger) Danger else Paper,
                fontSize = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .pressClickable(onClick = action)
                    .padding(horizontal = 20.dp, vertical = 15.dp),
            )
        }
    }
}

/** 置き場所（段）を選ぶシート。選んでいる段は灯り色、下の灯り色のボタンで決める */
@Composable
private fun RowPicker(
    title: String,
    shelves: List<Shelf>,
    initial: String,
    okLabel: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var selected by remember { mutableStateOf(initial) }
    Sheet(onDismiss) {
        SheetTitle(title)
        HorizontalDivider(color = Hairline)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            shelves.forEach { sh ->
                item(key = "h-" + sh.id) {
                    Text(
                        sh.name,
                        color = PaperMuted,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                if (sh.rows.isEmpty()) {
                    item(key = "e-" + sh.id) {
                        Text("まだ段がありません", color = PaperMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 20.dp, bottom = 4.dp))
                    }
                }
                items(sh.rows, key = { "r-" + sh.id + it.id }) { r ->
                    val on = selected == r.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { selected = r.id }
                            .padding(start = 8.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = on, onClick = { selected = r.id }, colors = RadioButtonDefaults.colors(selectedColor = Lamp))
                        Text(r.name, color = if (on) Lamp else Paper, fontSize = 16.sp)
                    }
                }
            }
        }
        HorizontalDivider(color = Hairline)
        val ready = selected.isNotEmpty()
        Box(
            Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (ready) LampFill else Hairline)
                .then(if (ready) Modifier.pressClickable { onPick(selected) } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (ready) okLabel else "段を選んでください",
                color = if (ready) OnLamp else PaperMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        }
    }
}

/**
 * 本を移すときの置き場所のシート。まず本棚を選び、次にその本棚の段を選ぶ（2段階）。
 * 段の画面のいちばん下の「段を追加」で名前を付けて段を作ると、そのままそこへ移す。段のない本棚にも移せる。
 * 段の画面で端末の戻るを押すと、本棚の一覧へ戻る。「未分類」は段がないので、押すとそのまま移す
 */
@Composable
private fun MovePicker(
    title: String,
    state: LibraryState,
    /** 移す本が今ある段（今の置き場所の印と、段の画面で最初に選んでおく段に使う） */
    current: Set<String>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val shelves = Library.allShelves(state)
    var shelfId by remember { mutableStateOf<String?>(null) }
    val open = shelves.firstOrNull { it.id == shelfId }
    var adding by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        if (open == null) {
            SheetTitle(title)
            HorizontalDivider(color = Hairline)
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(shelves, key = { it.id }) { sh ->
                    val rowIds = sh.rows.map { it.id }.toSet()
                    val count = state.books.count { it.rowId in rowIds }
                    val here = rowIds.any { it in current }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .pressClickable { if (sh.id == UNSORTED) onPick(UNSORTED) else shelfId = sh.id }
                            .padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WoodChip(sh.woodIndex, count, lit = here)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(sh.name, color = Paper, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                buildString {
                                    append(
                                        when {
                                            sh.id == UNSORTED -> "${count}冊"
                                            sh.rows.isEmpty() -> "まだ段がありません"
                                            else -> "${sh.rows.size}段・${count}冊"
                                        },
                                    )
                                    if (here) append("・今の置き場所")
                                },
                                color = if (here) Lamp else PaperMuted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                        }
                        if (sh.id != UNSORTED) Icon(GhIcons.ChevronRight, null, tint = PaperMuted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        } else {
            // 段の画面：選んでいる段は灯り色、下の灯り色のボタンで決める
            androidx.activity.compose.BackHandler { shelfId = null }
            var selected by remember(open.id) {
                mutableStateOf(open.rows.firstOrNull { it.id in current }?.id ?: open.rows.singleOrNull()?.id ?: "")
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { shelfId = null }) { Icon(GhIcons.ArrowBack, "本棚の一覧へ戻る", tint = PaperMuted) }
                Text(
                    open.name,
                    color = Paper,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = Hairline)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (open.rows.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "まだ段がありません。「段を追加」で作ると、そのまま移します",
                            color = PaperMuted,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                    }
                }
                items(open.rows, key = { it.id }) { r ->
                    val on = selected == r.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { selected = r.id }
                            .padding(start = 8.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = on, onClick = { selected = r.id }, colors = RadioButtonDefaults.colors(selectedColor = Lamp))
                        Text(
                            r.name,
                            color = if (on) Lamp else Paper,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (r.id in current) Text("今の段", color = PaperMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                run {
                    item(key = "add") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { adding = true }
                                .padding(start = 20.dp, end = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(GhIcons.Add, null, tint = PaperMuted, modifier = Modifier.size(20.dp))
                            Text("段を追加", color = PaperMuted, fontSize = 16.sp, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
            }
            HorizontalDivider(color = Hairline)
            val ready = selected.isNotEmpty()
            Box(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (ready) LampFill else Hairline)
                    .then(if (ready) Modifier.pressClickable { onPick(selected) } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when { ready -> "ここに置く"; open.rows.isEmpty() -> "段を追加してください"; else -> "段を選んでください" },
                    color = if (ready) OnLamp else PaperMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            }
            if (adding) {
                NameDialog("段を追加", "", onDismiss = { adding = false }) { name ->
                    adding = false
                    onPick(Library.addRow(open.id, name))
                }
            }
        }
    }
}

@Composable
fun ShelfDrawer(
    state: LibraryState,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Shelf) -> Unit,
    onSettings: () -> Unit,
    onOpenBook: (String) -> Unit,
) {
    // 紙の目を敷くため、色は外側で塗る
    ModalDrawerSheet(
        modifier = Modifier
            .width(300.dp)
            .clip(DrawerDefaults.shape)
            .background(Night)
            // 左上から灯りがうっすら差す（本棚の画面の灯りと同じ考え方）。メニュー全体に広げて、境目を作らない
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0f to LampFill.copy(alpha = 0.24f),
                        0.4f to LampFill.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.15f, 0f),
                        radius = size.width * 1.3f,
                    ),
                )
            }
            .grain(),
        drawerContainerColor = Color.Transparent,
        drawerContentColor = Paper,
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            DrawerHeader(state, onSettings, onOpenBook)
            HorizontalDivider(color = Hairline)
            Text(
                "本棚",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Paper,
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
            )
            Library.allShelves(state).forEach { sh ->
                ShelfItem(sh, state, selected = sh.id == state.currentShelfId, onSelect = { onSelect(sh.id) }, onEdit = { onEdit(sh) })
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onAdd).padding(start = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GhIcons.Add, null, tint = PaperMuted, modifier = Modifier.size(20.dp))
                Text("本棚を追加", color = PaperMuted, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

/** メニューの見出し：アイコンとアプリ名、上から差す灯り、最近読んだ本 */
@Composable
private fun DrawerHeader(state: LibraryState, onSettings: () -> Unit, onOpenBook: (String) -> Unit) {
    val recent = remember(state.books) {
        state.books.filter { it.lastReadAt > 0 && !it.isUnread }.sortedByDescending { it.lastReadAt }.take(3)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppMark(Modifier.size(28.dp))
            Text(
                "Glowhoo Reader",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Paper,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
            )
            IconButton(onClick = onSettings) { Icon(GhIcons.Settings, "設定", tint = PaperMuted) }
        }
        if (recent.isNotEmpty()) {
            Text("最近読んだ本", color = PaperMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                recent.forEach { b -> RecentCover(b) { onOpenBook(b.id) } }
            }
        }
    }
}

/** アイコンと同じ、棚に並ぶ本の背（左から2冊目に灯り）。紙の色の背はライトの面に溶けるので、ライトでは夜色の地を敷く */
@Composable
private fun AppMark(modifier: Modifier) {
    val night = ghColors.light
    Canvas(modifier) {
        if (night) drawRoundRect(CoverNight, cornerRadius = CornerRadius(8.dp.toPx()))
        scale(if (night) 0.74f else 1f) {
        // アイコンの絵（108 の座標）のうち、本の並ぶ x 22〜86、y 22〜86 の範囲を描く
        val s = size.width / 64f
        fun r(x: Float, y: Float, w: Float, h: Float, c: Color) =
            drawRoundRect(c, Offset((x - 22f) * s, (y - 22f) * s), Size(w * s, h * s), CornerRadius(2.5f * s))
        r(28f, 42f, 11f, 36f, Color(0xFFCFC5B1))
        r(42f, 30f, 11f, 48f, LampFill)
        r(56f, 46f, 11f, 32f, OnWood)
        rotate(14f, pivot = Offset((75.5f - 22f) * s, (78f - 22f) * s)) { r(70f, 40f, 11f, 38f, OnWoodMuted) }
        r(24f, 79f, 60f, 4f, Color(0xFF8A5A36))
        }
    }
}

/** 最近読んだ本の表紙。下の端に進み具合の線。押すとその本を開く */
@Composable
private fun RecentCover(book: Book, onClick: () -> Unit) {
    val cover by produceState<ImageBitmap?>(null, book.id, book.coverVersion, book.hasCover) {
        value = withContext(Dispatchers.IO) { CoverCache.load(book) }
    }
    Box(
        Modifier
            .size(46.dp, 66.dp)
            .pressClickable(ripple = false, onClick = onClick)
            .shadow(3.dp)
            .background(Color(0xFF2E3A55))
            .semantics { contentDescription = book.title + "を開く" },
    ) {
        cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x88000000))) {
            Box(Modifier.fillMaxWidth(book.progress.coerceIn(0f, 1f)).fillMaxSize().background(LampFill))
        }
    }
}

/** 本棚の1行：その本棚の木目の札、名前、冊数と段の数、メニュー（⋯）。未分類は段がないので冊数だけ */
@Composable
private fun ShelfItem(sh: Shelf, state: LibraryState, selected: Boolean, onSelect: () -> Unit, onEdit: () -> Unit) {
    val rowIds = remember(sh) { sh.rows.map { it.id }.toSet() }
    val books = remember(state.books, rowIds) { state.books.filter { it.rowId in rowIds } }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onSelect)
            // いま開いている本棚は、左の灯り色の線と、左からうっすら差す灯りで示す
            .drawBehind {
                if (selected) {
                    drawRect(Brush.horizontalGradient(listOf(LampFill.copy(alpha = 0.14f), Color.Transparent), endX = size.width * 0.7f))
                    drawRect(Lamp, size = Size(3.dp.toPx(), size.height))
                }
            }
            .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WoodChip(sh.woodIndex, books.size, lit = selected)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                sh.name,
                color = if (selected) Paper else WeakText,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    books.isEmpty() && sh.rows.isNotEmpty() && sh.id != UNSORTED -> "まだ本がありません・${sh.rows.size}段"
                    books.isEmpty() -> "まだ本がありません"
                    sh.id == UNSORTED -> "${books.size}冊"
                    else -> "${books.size}冊・${sh.rows.size}段"
                },
                color = PaperMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        if (sh.id != UNSORTED) {
            Box(Modifier.size(48.dp).clickable(onClick = onEdit), contentAlignment = Alignment.Center) {
                Text("⋯", color = PaperMuted, fontSize = 18.sp, modifier = Modifier.semantics { contentDescription = "本棚を編集" })
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

/**
 * 本棚の木目の小さな札。その本棚の奥の壁と同じ木目に、入っている本の背を小さく（3冊まで）立てる。
 * いま開いている本棚では、真ん中の本に灯りが当たる
 */
@Composable
private fun WoodChip(kind: Int, count: Int, lit: Boolean) {
    val density = LocalDensity.current
    val w = 26.dp
    val h = 36.dp
    val img = remember(kind) {
        with(density) { Wood.chip(kind, w.toPx().roundToInt().coerceAtLeast(1), h.toPx().roundToInt().coerceAtLeast(1)) }
    }
    Canvas(Modifier.size(w, h).clip(RoundedCornerShape(3.dp))) {
        drawImage(img, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low)
        val plank = 4.dp.toPx()
        val sw = 4.dp.toPx()
        val gap = 2.dp.toPx()
        val heights = listOf(0.50f, 0.64f, 0.44f)
        val colors = listOf(Color(0xFFCFC5B1), if (lit) LampFill else OnWood, Color(0xFFDDD6C6))
        val n = count.coerceAtMost(3)
        val total = n * sw + (n - 1).coerceAtLeast(0) * gap
        var x = (size.width - total) / 2f
        for (i in 0 until n) {
            val bh = size.height * heights[i]
            drawRoundRect(colors[i], Offset(x, size.height - plank - bh), Size(sw, bh), CornerRadius(1.dp.toPx()))
            x += sw + gap
        }
        drawRect(Color(0xFF8A5A36), Offset(0f, size.height - plank), Size(size.width, plank))
        drawRect(Color(0x73FFE1B4), Offset(0f, size.height - plank), Size(size.width, 1.dp.toPx()))
    }
}
