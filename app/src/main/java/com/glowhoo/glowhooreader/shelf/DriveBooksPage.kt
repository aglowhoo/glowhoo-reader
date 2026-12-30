package com.glowhoo.glowhooreader.shelf

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.NaturalOrder
import com.glowhoo.glowhooreader.drive.BoxTree
import com.glowhoo.glowhooreader.drive.DriveBox
import com.glowhoo.glowhooreader.drive.DriveFile
import com.glowhoo.glowhooreader.drive.DriveLibrary
import com.glowhoo.glowhooreader.drive.Upload
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.Notice
import com.glowhoo.glowhooreader.ui.OnLamp
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.formatSize
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.OnPrimary
import com.glowhoo.glowhooreader.ui.LampFill
import com.glowhoo.glowhooreader.ui.Danger
import kotlinx.coroutines.launch
import java.text.Normalizer

/** 道すじのいちばん上の名前 */
private const val ROOT_NAME = "Glowhoo Reader"

/** フォルダを先に、名前はパソコンと同じ並べ方で。本は「.epub」を除いた名前で比べる */
private val boxOrder = compareBy<DriveFile> { !it.isFolder }
    .thenBy(NaturalOrder) { it.shownName }
    .thenBy(NaturalOrder) { it.name }

private val DriveFile.shownName: String get() = if (isFolder) name else name.substringBeforeLast('.')

/** 名前を入れる・確かめるダイアログ */
private sealed interface BoxDialog {
    data class NewFolder(val parent: String) : BoxDialog
    data class Rename(val folder: DriveFile) : BoxDialog
    data class Delete(val files: List<DriveFile>) : BoxDialog
}

/**
 * ドライブの本。アプリ専用の隠しフォルダの中をたどって、本を本棚に加える（ダウンロードする）。
 * 本のアップロード、フォルダを作る・名前を変える、移動、完全な削除もここでする。
 * チェックはフォルダを移っても残る。移動先を選ぶときは、同じ画面がフォルダだけの一覧になる
 */
@Composable
fun DriveBooksPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lib by Library.state.collectAsState()
    val tree by DriveBox.tree.collectAsState()
    val uploads by DriveBox.uploads.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    // 今見ているフォルダ。いちばん上は空文字
    var folderId by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    // 移動先を選んでいるとき、移すもの
    var moving by remember { mutableStateOf<List<DriveFile>?>(null) }
    // 検索しているとき、入れた文字
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<BoxDialog?>(null) }
    var busy by remember { mutableStateOf(false) }
    // 書き出しの画面を重ねているとき、書き出すもの
    var exporting by remember { mutableStateOf<List<DriveFile>?>(null) }

    // 下のフォルダに入るときに覚えておくスクロール位置。戻る操作で戻ったときだけ使い、道すじを押して戻ったときは使わない
    val remembered = remember { mutableMapOf<String, Pair<Int, Int>>() }
    var restoreTo by remember { mutableStateOf(0 to 0) }

    val t = tree
    val root = t?.root.orEmpty()
    // ほかの端末で消されたフォルダを見ていたら、いちばん上を出す
    val current = if (t != null && folderId.isNotEmpty() && t.file(folderId) == null) root else folderId.ifEmpty { root }
    val path = t?.path(current).orEmpty()
    val listState = remember(current, query == null) { LazyListState(restoreTo.first, restoreTo.second) }
    val have = remember(lib) { lib.books.filter { it.isDrive }.map { it.driveId }.toSet() }
    val picked = selected.mapNotNull { t?.file(it) }

    fun enter(f: DriveFile) {
        remembered[current] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        restoreTo = 0 to 0
        query = null
        folderId = f.id
    }
    fun up() {
        val parent = path.dropLast(1).lastOrNull()?.id ?: root
        restoreTo = remembered.remove(parent) ?: (0 to 0)
        folderId = parent
    }
    fun jumpTo(id: String) {
        remembered.clear()
        restoreTo = 0 to 0
        folderId = id
    }
    /** ドライブの操作をする。終わるまで次の操作は受けない */
    fun run(f: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                f()
            } catch (e: Exception) {
                Notice.show(context, driveErrorText(e), long = true)
            }
            busy = false
        }
    }
    suspend fun load() {
        error = null
        try {
            DriveBox.refresh()
        } catch (e: Exception) {
            error = driveErrorText(e)
        }
    }

    LaunchedEffect(Unit) { load() }
    // 送り終えた本はチェックしておき、続けて本棚に加えられるようにする
    LaunchedEffect(Unit) { DriveBox.finished.collect { if (it.id !in selected) selected.add(it.id) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && current.isNotEmpty()) DriveBox.enqueue(uris, current)
    }

    exporting?.let { files ->
        DriveExportPage(files) { exporting = null }
        return
    }
    BackHandler {
        when {
            query != null -> query = null
            path.isNotEmpty() -> up()
            moving != null -> moving = null
            else -> onBack()
        }
    }

    Column(Modifier.fillMaxSize().background(Night).grain()) {
        BoxTopBar(
            query = query,
            moving = moving,
            ready = t != null && !busy,
            onQuery = { query = it },
            onClose = {
                when {
                    query != null -> query = null
                    moving != null -> moving = null
                    else -> onBack()
                }
            },
            onUpload = { picker.launch(EPUB_TYPES) },
            onNewFolder = { dialog = BoxDialog.NewFolder(current) },
        )
        HorizontalDivider(color = Hairline)
        if (query == null) {
            Crumbs(ROOT_NAME, path, onRoot = { jumpTo(root) }, onFolder = { jumpTo(it.id) })
            HorizontalDivider(color = Hairline)
        }

        val shown = remember(t, current, query, moving) { if (t == null) emptyList() else shownFiles(t, current, query, moving) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().imePadding(), state = listState) {
            if (t == null) {
                item {
                    val e = error
                    if (e == null) Hint("読み込んでいます…")
                    else Column {
                        Text(e, color = Danger, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                        TextButton(onClick = { scope.launch { load() } }, modifier = Modifier.padding(start = 4.dp)) { Text("もう一度", color = Lamp) }
                    }
                }
                return@LazyColumn
            }
            if (query == null && moving == null) {
                items(uploads.filter { it.parent == current }, key = { "up-" + it.id }) { UploadRow(it) }
            }
            val books = shown.filter { !it.isFolder }
            if (books.size >= 2) {
                item(key = "all") {
                    val all = books.all { it.id in selected }
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            if (all) selected.removeAll(books.map { it.id }) else books.forEach { if (it.id !in selected) selected.add(it.id) }
                        }) {
                            val where = if (query == null) "このフォルダの" else "見つかった"
                            Text(if (all) "${where}選択を外す" else "${where}本をすべて選ぶ", color = Lamp, fontSize = 14.sp)
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { f ->
                // 検索結果では、どのフォルダにあるかを添える
                val place = if (query == null) null else (listOf(ROOT_NAME) + t.path(f.parent).map { it.name }).joinToString(" › ")
                if (f.isFolder) {
                    FolderRow(
                        name = f.name,
                        sub = listOfNotNull("${t.under(f).count { !it.isFolder }}冊", place).joinToString("・"),
                        menu = moving == null,
                        onOpen = { enter(f) },
                        onRename = { dialog = BoxDialog.Rename(f) },
                        onMove = { moving = listOf(f) },
                        onExport = { exporting = listOf(f) },
                        onDelete = { dialog = BoxDialog.Delete(listOf(f)) },
                    )
                } else {
                    BookRow(f, added = f.id in have, place = place, checked = f.id in selected) { on ->
                        if (on) selected.add(f.id) else selected.remove(f.id)
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    when {
                        query != null -> if (query.orEmpty().isNotBlank()) Hint("見つかりませんでした")
                        moving != null -> Hint("この中にフォルダはありません")
                        uploads.none { it.parent == current } -> Hint("このフォルダには、まだ何もありません。右上の＋から EPUB をアップロードできます")
                    }
                }
            }
        }
        HorizontalDivider(color = Hairline)
        val m = moving
        if (m != null) {
            val here = path.lastOrNull()?.name ?: ROOT_NAME
            val can = m.any { it.parent != current }
            MainButton(if (can) "「$here」に移す" else "移すフォルダを開いてください", can && !busy, Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth()) {
                run {
                    DriveBox.move(m, current)
                    val n = m.size
                    Notice.show(context, if (n == 1) "「${m[0].shownName}」を移しました" else "${n}冊を移しました")
                    selected.removeAll(m.map { it.id })
                    moving = null
                }
            }
        } else {
            val toAdd = picked.filter { it.id !in have }
            Row(
                Modifier.navigationBarsPadding().imePadding().padding(16.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (picked.isNotEmpty()) {
                    SmallAction(GhIcons.Move, "移動", Paper, !busy) {
                        query = null
                        moving = picked
                    }
                    SmallAction(GhIcons.Export, "書き出す", Paper, !busy) { exporting = picked }
                    SmallAction(GhIcons.Delete, "削除", Danger, !busy) { dialog = BoxDialog.Delete(picked) }
                }
                MainButton(
                    when {
                        picked.isEmpty() -> "本を選んでください"
                        toAdd.isEmpty() -> "本棚にあります"
                        else -> "${toAdd.size}冊をダウンロード"
                    },
                    toAdd.isNotEmpty(),
                    Modifier.weight(1f),
                ) {
                    val n = DriveLibrary.addFiles(toAdd)
                    Notice.show(context, "${n}冊をダウンロードしています。本棚の「未分類」に並びます", long = true)
                    onBack()
                }
            }
        }
    }

    when (val d = dialog) {
        is BoxDialog.NewFolder -> NameDialog("新しいフォルダ", "", onDismiss = { dialog = null }) { name ->
            dialog = null
            // 作ったら、その中を開く（続けてアップロードしたり、移したりできるように）
            run { enter(DriveBox.createFolder(name, d.parent)) }
        }

        is BoxDialog.Rename -> NameDialog("フォルダの名前", d.folder.name, onDismiss = { dialog = null }) { name ->
            dialog = null
            run { DriveBox.rename(d.folder, name) }
        }

        is BoxDialog.Delete -> {
            val inside = t?.let { tr -> d.files.flatMap { tr.under(it) } }.orEmpty().filter { !it.isFolder }
            val onShelf = inside.count { it.id in have }
            val what = d.files.singleOrNull()?.let { if (it.isFolder) "フォルダ「${it.name}」と中の本 ${inside.size}冊" else "「${it.shownName}」" } ?: "${inside.size}冊"
            ConfirmDialog(
                title = "ドライブから完全に削除",
                message = "${what}をドライブから消します。元に戻せません。" +
                    (if (onShelf == 0) "" else (if (inside.size == 1) "この本は" else "このうち${onShelf}冊は") + "本棚にあり、すべての端末の本棚からも外れます。読書位置・しおり・ハイライトも消えます。") +
                    "アップロードするときに選んだ、もとの EPUB は消えません。",
                ok = "削除",
                danger = true,
                onDismiss = { dialog = null },
            ) {
                run {
                    DriveBox.delete(d.files)
                    selected.removeAll(inside.map { it.id })
                    Notice.show(context, "ドライブから削除しました")
                }
            }
        }

        null -> Unit
    }
}

/** 今のフォルダの中身、または検索の結果。移動先を選んでいるときはフォルダだけ（移すフォルダ自身は除く） */
private fun shownFiles(t: BoxTree, current: String, query: String?, moving: List<DriveFile>?): List<DriveFile> {
    val list = if (query == null) t.children(current) else {
        // 全角と半角、大文字と小文字は区別しない
        fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
        val words = plain(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) emptyList() else t.files.filter { f -> plain(f.shownName).let { name -> words.all { it in name } } }
    }
    return list.filter { moving == null || (it.isFolder && moving.none { m -> m.id == it.id }) }.sortedWith(boxOrder)
}

// ---------------------------------------------------------------- 部品

@Composable
private fun BoxTopBar(
    query: String?,
    moving: List<DriveFile>?,
    ready: Boolean,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
    onUpload: () -> Unit,
    onNewFolder: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            if (moving != null) Icon(GhIcons.Close, "移動をやめる", tint = Paper)
            else Icon(GhIcons.ArrowBack, if (query != null) "検索を閉じる" else "戻る", tint = Paper)
        }
        if (query != null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("ドライブの本を検索") },
                singleLine = true,
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            return@Row
        }
        Text(
            when {
                moving == null -> "ドライブの本"
                moving.size == 1 -> "移す先を選ぶ"
                else -> "${moving.size}冊を移す先を選ぶ"
            },
            color = Paper,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
        if (!ready) return@Row
        if (moving != null) {
            TextButton(onClick = onNewFolder) { Text("新しいフォルダ", color = Lamp, fontSize = 14.sp) }
        } else {
            IconButton(onClick = { onQuery("") }) { Icon(GhIcons.Search, "検索", tint = Paper) }
            Box {
                var open by remember { mutableStateOf(false) }
                IconButton(onClick = { open = true }) { Icon(GhIcons.Add, "加える", tint = Paper) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("EPUB をアップロード") }, onClick = {
                        open = false
                        onUpload()
                    })
                    DropdownMenuItem(text = { Text("新しいフォルダ") }, onClick = {
                        open = false
                        onNewFolder()
                    })
                }
            }
        }
    }
}

/**
 * たどってきたフォルダの道すじ。上のフォルダの名前（灯り色）を押すと、そこまで一気に戻る。
 * 今いるフォルダは太字で、押せない。1行に入らなければ横にスクロールし、今いるフォルダが見える右端に寄せる
 */
@Composable
internal fun Crumbs(root: String, path: List<DriveFile>, onRoot: () -> Unit, onFolder: (DriveFile) -> Unit) {
    val scroll: ScrollState = rememberScrollState()
    // 新しいフォルダの名前が並んで幅が決まってから寄せる（すぐに寄せると、前の幅のままの右端で止まる）
    LaunchedEffect(path) { snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) } }
    Row(
        Modifier.fillMaxWidth().height(48.dp).horizontalScroll(scroll).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb(root, last = path.isEmpty(), onRoot)
        path.forEachIndexed { i, f ->
            Text("›", color = PaperMuted, fontSize = 14.sp)
            Crumb(f.name, last = i == path.lastIndex) { onFolder(f) }
        }
    }
}

@Composable
private fun Crumb(name: String, last: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxHeight().let { if (last) it else it.clickable(onClick = onClick) }.padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            color = if (last) Paper else Lamp,
            fontWeight = if (last) FontWeight.Bold else FontWeight.Medium,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = PaperMuted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(16.dp))
}

@Composable
internal fun FolderRow(
    name: String,
    sub: String,
    menu: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(GhIcons.Folder, null, tint = Lamp, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Text(name, color = Paper, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, color = PaperMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (!menu) {
            Text("›", color = PaperMuted, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
            return@Row
        }
        Box {
            var open by remember { mutableStateOf(false) }
            IconButton(onClick = { open = true }) { Icon(GhIcons.MoreVert, "「$name」の操作", tint = PaperMuted, modifier = Modifier.size(20.dp)) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("名前を変える") }, onClick = {
                    open = false
                    onRename()
                })
                DropdownMenuItem(text = { Text("移動") }, onClick = {
                    open = false
                    onMove()
                })
                DropdownMenuItem(text = { Text("書き出す") }, onClick = {
                    open = false
                    onExport()
                })
                DropdownMenuItem(text = { Text("完全に削除", color = Danger) }, onClick = {
                    open = false
                    onDelete()
                })
            }
        }
    }
}

/** 本の1行。本棚にある本も、移動や削除のために選べる（題名を淡くして区別する） */
@Composable
private fun BookRow(file: DriveFile, added: Boolean, place: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) }.padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(file.shownName, color = if (added) PaperMuted else Paper, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(if (added) "本棚にあります" else null, formatSize(file.size), place).joinToString("・"),
                color = PaperMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(checkedColor = Lamp, checkmarkColor = OnPrimary, uncheckedColor = PaperMuted),
        )
    }
}

/** 送っている本の1行。下の線で進み具合を示す。うまくいかなかったときは「もう一度」を出す */
@Composable
private fun UploadRow(u: Upload) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(u.name.substringBeforeLast('.'), color = PaperMuted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val part = if (u.size > 0) u.sent.toFloat() / u.size else 0f
            Text(
                when {
                    u.error.isNotEmpty() -> u.error
                    u.sent > 0 -> "アップロード中 ${(part * 100).toInt()}%"
                    else -> "アップロード待ち"
                },
                color = if (u.error.isNotEmpty()) Danger else PaperMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Box(Modifier.padding(top = 6.dp, end = 8.dp).fillMaxWidth().height(3.dp).background(Hairline, RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(3.dp).background(Lamp, RoundedCornerShape(2.dp)))
            }
        }
        if (u.error.isNotEmpty()) TextButton(onClick = { DriveBox.resumeUploads(retry = true) }) { Text("もう一度", color = Lamp, fontSize = 14.sp) }
        IconButton(onClick = { DriveBox.cancelUpload(u.id) }) { Icon(GhIcons.Close, "アップロードをやめる", tint = PaperMuted, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, tint: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.size(52.dp).let { if (enabled) it.pressClickable(onClick = onClick) else it },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** 下の大きなボタン。押せないときは地の線の色 */
@Composable
internal fun MainButton(label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 52.dp)
            .background(if (enabled) LampFill else Hairline, RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.pressClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) OnLamp else PaperMuted,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
