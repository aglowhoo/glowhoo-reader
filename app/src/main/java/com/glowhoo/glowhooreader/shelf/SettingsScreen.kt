package com.glowhoo.glowhooreader.shelf

import com.glowhoo.glowhooreader.ui.Notice
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.app.Activity
import androidx.activity.result.IntentSenderRequest
import com.glowhoo.glowhooreader.data.FontChoice
import com.glowhoo.glowhooreader.drive.DriveApi
import com.glowhoo.glowhooreader.drive.DriveAuth
import com.glowhoo.glowhooreader.drive.DriveBox
import com.glowhoo.glowhooreader.drive.DriveExport
import com.glowhoo.glowhooreader.drive.DriveLibrary
import com.glowhoo.glowhooreader.drive.DriveStore
import com.glowhoo.glowhooreader.drive.SyncManager
import com.google.android.gms.common.api.ApiException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.glowhoo.glowhooreader.data.FontStore
import com.glowhoo.glowhooreader.data.Library
import com.glowhoo.glowhooreader.data.Look
import com.glowhoo.glowhooreader.data.LookKey
import com.glowhoo.glowhooreader.data.SettingsStore
import com.glowhoo.glowhooreader.epub.BookImporter
import com.glowhoo.glowhooreader.ui.CoverCache
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Gothic
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Mincho
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.OnLamp
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.formatSize
import com.glowhoo.glowhooreader.ui.grain
import com.glowhoo.glowhooreader.ui.pressClickable
import com.glowhoo.glowhooreader.ui.OnPrimary
import com.glowhoo.glowhooreader.ui.Danger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PRIVACY_URL = "https://aglowhoo.github.io/glowhoo-reader-site/privacy.html"
/** アプリの色の選択肢（保存する値と、画面の名前） */
private val APP_THEMES = listOf("light" to "ライト", "dark" to "ダーク", "system" to "端末に合わせる")

private const val FONT_SAMPLE = "夜更けに、本をひらく。"

private enum class Page(val title: String) {
    MAIN("設定"),
    PER_BOOK("本ごとに覚える設定"),
    FONTS("フォントの管理"),
    LICENSES("ライセンス"),
    DRIVE_PICK("ドライブの本"),
    DRIVE_EXPORT("ドライブの本を書き出す"),
}

/** アプリの設定画面。本棚の切り替えメニューの歯車か、本棚の「⋮」メニューから開く */
@Composable
fun SettingsScreen(onBack: () -> Unit, onImport: () -> Unit, drivePickOnly: Boolean = false) {
    var page by rememberSaveable { mutableStateOf(if (drivePickOnly) Page.DRIVE_PICK else Page.MAIN) }
    // 本棚の「⋮」の「Google ドライブ」から開いたときは、戻ると本棚へ
    val back = { if (page == Page.MAIN || drivePickOnly) onBack() else page = Page.MAIN }
    if (page == Page.DRIVE_PICK) {
        DriveBooksPage(onBack = back)
        return
    }
    if (page == Page.DRIVE_EXPORT) {
        DriveExportPage(files = null, onBack = back)
        return
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().background(Night).grain()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = back) {
                Icon(GhIcons.ArrowBack, "戻る", tint = Paper)
            }
            Text(
                page.title,
                color = Paper,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        HorizontalDivider(color = Hairline)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (page) {
                Page.MAIN -> MainPage(onImport = onImport, onOpen = { page = it })
                Page.PER_BOOK -> PerBookPage()
                Page.FONTS -> FontsPage()
                Page.LICENSES -> LicensesPage()
                Page.DRIVE_PICK, Page.DRIVE_EXPORT -> Unit
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }
}

// ---------------------------------------------------------------- 一覧

@Composable
private fun MainPage(onImport: () -> Unit, onOpen: (Page) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by SettingsStore.state.collectAsState()
    val lib by Library.state.collectAsState()
    val custom by FontStore.custom.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var rebuilding by remember { mutableStateOf(false) }

    Section("表示")
    Item(
        title = "アプリの色",
        value = APP_THEMES.first { it.first == s.appTheme }.second,
        onClick = { dialog = "appTheme" },
    )
    Divider()

    Section("本棚")
    Item(
        title = "本をタップしたとき",
        sub = if (s.tapOpensBook) "詳細は、読書画面の目次の ⓘ で見られます" else null,
        value = if (s.tapOpensBook) "本をすぐ開く" else "詳細メニューを出す",
        onClick = { dialog = "tap" },
    )
    CheckItem("読み終えた本に「読了」の印をつける", s.showFinished) { v -> SettingsStore.update { it.copy(showFinished = v) } }
    Item(title = "本を取り込む", sub = "端末のファイルから EPUB を選ぶ", onClick = onImport)
    Item(title = "本棚の情報", sub = "${lib.books.size}冊・${formatSize(lib.books.sumOf { it.fileSize })}")
    Divider()

    DriveSection(onOpen)
    Divider()

    Section("読書")
    Item(
        title = "起動したときに開く画面",
        value = if (s.startWithLastBook) "最後に読んでいた本" else "本棚",
        onClick = { dialog = "start" },
    )
    Item(
        title = "本ごとに覚える設定",
        sub = LookKey.entries.filter { s.remembersPerBook(it) }.joinToString("・") { it.label.substringBefore("（") }
            .ifEmpty { "なし（全部の本で共通）" },
        value = "›",
        onClick = { onOpen(Page.PER_BOOK) },
    )
    Item(title = "フォントの管理", sub = "読み込んだフォント ${custom.size}", value = "›", onClick = { onOpen(Page.FONTS) })
    Divider()

    Section("データ")
    Item(
        title = if (rebuilding) "作り直しています…" else "本棚の画像を作り直す",
        sub = "本棚に並ぶ表紙や棚の木目の表示がおかしいときに使います",
        onClick = if (rebuilding) null else ({ dialog = "rebuild" }),
    )
    Divider()

    Section("このアプリについて")
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "—"
    }
    Item(title = "バージョン", value = version)
    Item(title = "プライバシーポリシー", value = "↗", onClick = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
    })
    Item(title = "ライセンス", sub = "フォント（SIL Open Font License）など", value = "›", onClick = { onOpen(Page.LICENSES) })

    when (dialog) {
        "tap" -> ChoiceDialog(
            title = "本をタップしたとき",
            options = listOf("詳細メニューを出す", "本をすぐ開く"),
            selected = if (s.tapOpensBook) 1 else 0,
            onDismiss = { dialog = null },
        ) { i -> SettingsStore.update { it.copy(tapOpensBook = i == 1) } }

        "appTheme" -> ChoiceDialog(
            title = "アプリの色",
            options = APP_THEMES.map { it.second },
            selected = APP_THEMES.indexOfFirst { it.first == s.appTheme },
            onDismiss = { dialog = null },
        ) { i -> SettingsStore.update { it.copy(appTheme = APP_THEMES[i].first) } }

        "start" -> ChoiceDialog(
            title = "起動したときに開く画面",
            options = listOf("本棚", "最後に読んでいた本"),
            selected = if (s.startWithLastBook) 1 else 0,
            onDismiss = { dialog = null },
        ) { i -> SettingsStore.update { it.copy(startWithLastBook = i == 1) } }

        "rebuild" -> ConfirmDialog(
            title = "本棚の画像を作り直す",
            message = "本棚に並べるために保存してある表紙と棚の木目の画像を、作り直します。本のファイルや読書位置は変わりません。木目は作り直すのに少し時間がかかります。",
            ok = "作り直す",
            onDismiss = { dialog = null },
        ) {
            rebuilding = true
            scope.launch {
                // ダウンロードしていないドライブの本は、ファイルがないので表紙を作り直さない（今の表紙を残す）
                val books = Library.state.value.books.filter { it.downloaded }
                val results = withContext(Dispatchers.IO) {
                    Wood.clearAll()
                    CoverCache.clear()
                    books.map { it.id to BookImporter.refetchCover(it) }
                }
                results.forEach { (id, ok) -> Library.updateBook(id) { it.copy(hasCover = ok, coverVersion = it.coverVersion + 1) } }
                rebuilding = false
                Notice.show(context, "本棚の画像を作り直しました")
            }
        }
    }
}

// ---------------------------------------------------------------- Google ドライブ

/** 設定の一覧の「Google ドライブ」の区分 */
@Composable
private fun DriveSection(onOpen: (Page) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by DriveStore.state.collectAsState()
    val sync by SyncManager.status.collectAsState()
    val export by DriveExport.state.collectAsState()
    val lib by Library.state.collectAsState()
    var confirmUnlink by remember { mutableStateOf(false) }

    fun linked(email: String?) {
        DriveStore.update { it.copy(linked = true, email = email ?: it.email) }
        Notice.show(context, "Google ドライブとつなぎました")
        SyncManager.syncInBackground()
        // まだドライブの本が1冊もなければ、そのまま本を選ぶ画面へ
        if (Library.state.value.books.none { it.isDrive }) onOpen(Page.DRIVE_PICK)
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            runCatching { DriveAuth.fromIntent(context, res.data) }
                .onSuccess { linked(it.email) }
                .onFailure { Notice.show(context, driveErrorText(it), long = true) }
        } else {
            Notice.show(context, "Google ドライブとはつなぎませんでした")
        }
    }

    fun connect() {
        scope.launch {
            try {
                when (val r = DriveAuth.authorize(context)) {
                    is DriveAuth.Result.Granted -> linked(r.email)
                    is DriveAuth.Result.NeedsUser ->
                        authLauncher.launch(IntentSenderRequest.Builder(r.pendingIntent.intentSender).build())
                }
            } catch (e: Exception) {
                Notice.show(context, driveErrorText(e), long = true)
            }
        }
    }

    // つないだときにはアカウント名が届かないことがあるので、ドライブに聞いて覚えておく
    LaunchedEffect(cfg.linked, cfg.email) {
        if (!cfg.linked || cfg.email.isNotEmpty()) return@LaunchedEffect
        val email = runCatching { withContext(Dispatchers.IO) { DriveApi.email(DriveAuth.token(context)) } }.getOrDefault("")
        if (email.isNotEmpty()) DriveStore.update { if (it.linked) it.copy(email = email) else it }
    }

    Section("Google ドライブ")
    if (!cfg.linked) {
        Item(
            title = "Google ドライブとつなぐ",
            sub = "ドライブの中のアプリ専用の場所に EPUB を置き、本棚の構成・読書位置・しおり・ハイライトを端末どうしで同期します",
            value = "›",
            onClick = { connect() },
        )
        return
    }
    Item(title = "アカウント", sub = cfg.email.ifEmpty { "Google ドライブにつながっています" })
    Item(
        title = "ドライブの本",
        sub = "EPUB をアップロードしてフォルダで整理し、本棚に加えます（${lib.books.count { it.isDrive }}冊が本棚にあります）",
        value = "›",
        onClick = { onOpen(Page.DRIVE_PICK) },
    )
    Item(
        title = "ドライブの本を書き出す",
        sub = if (export.running) "書き出しています（${export.done} / ${export.total}冊）" else "全部の本を、フォルダ分けのまま EPUB でスマホのフォルダに保存します",
        value = "›",
        onClick = { onOpen(Page.DRIVE_EXPORT) },
    )
    Item(
        title = if (sync.running) "同期しています…" else "今すぐ同期",
        sub = sync.message.takeIf { it.isNotEmpty() && it != "同期しました" }
            ?: if (cfg.lastSyncAt > 0) "最後に同期：" + SimpleDateFormat("M月d日 H:mm", Locale.JAPAN).format(Date(cfg.lastSyncAt)) else "まだ同期していません",
        onClick = if (sync.running) null else ({ scope.launch { SyncManager.syncNow() } }),
    )
    Item(title = "ドライブとのつながりをやめる", titleColor = Danger, onClick = { confirmUnlink = true })

    if (confirmUnlink) {
        ConfirmDialog(
            title = "ドライブとのつながりをやめる",
            message = "まだダウンロードしていないドライブの本（灰色の本）をこの端末の本棚から外し、同期もやめます。ダウンロードした本と、端末から取り込んだ本は残ります。" +
                "Google 側の許可も取り消すときは、Google アカウントの「サードパーティ製のアプリとサービス」から取り消してください。",
            ok = "やめる",
            danger = true,
            onDismiss = { confirmUnlink = false },
        ) {
            DriveStore.update { it.copy(linked = false, email = "", syncFileId = "", lastSyncAt = 0) }
            DriveLibrary.forgetUndownloaded()
            DriveBox.forget()
        }
    }
}

/** ドライブのエラーを、利用者に分かる文にする（よくあるものは原因と直し方も） */
internal fun driveErrorText(e: Throwable): String {
    if (e is ApiException) {
        return when (e.statusCode) {
            10 -> "Google Cloud の登録（パッケージ名・SHA-1）とアプリが合っていません（エラー 10）"
            7 -> "ネットワークにつながっていません"
            16 -> "Google ドライブとはつなぎませんでした"
            else -> "Google ドライブとつなげませんでした（エラー ${e.statusCode}）"
        }
    }
    return e.message ?: "Google ドライブとつなげませんでした"
}

// ---------------------------------------------------------------- 本ごとに覚える設定

@Composable
private fun PerBookPage() {
    val s by SettingsStore.state.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    Text(
        "チェックした設定は、本ごとに覚えます。読書画面で変えると、その本だけが変わります。まだ変えていない本は「共通の設定」で開きます。",
        color = PaperMuted,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
    LookKey.entries.forEach { k ->
        CheckItem(k.label, s.remembersPerBook(k)) { on -> SettingsStore.update { it.withPerBook(k, on) } }
    }
    Divider()
    Item(
        title = "本ごとの設定をすべて消す",
        sub = "全部の本を、共通の設定で読むようにします",
        titleColor = Danger,
        onClick = { confirm = true },
    )
    if (confirm) {
        ConfirmDialog(
            title = "本ごとの設定をすべて消す",
            message = "全部の本の「この本だけの設定」を消して、共通の設定に戻します。元に戻せません。",
            ok = "消す",
            danger = true,
            onDismiss = { confirm = false },
        ) { Look.clearAll() }
    }
}

// ---------------------------------------------------------------- フォントの管理

@Composable
private fun FontsPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val custom by FontStore.custom.collectAsState()
    var deleting by remember { mutableStateOf<FontChoice?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val r = withContext(Dispatchers.IO) { FontStore.import(context, uri) }
            r.onSuccess { Notice.show(context, "「${it.label}」を読み込みました") }
                .onFailure { Notice.show(context, it.message ?: "読み込めませんでした", long = true) }
        }
    }
    Section("アプリに入っているフォント")
    FontStore.builtIn.forEach { FontRow(it, onDelete = null) }
    Divider()
    Section("読み込んだフォント")
    if (custom.isEmpty()) {
        Text(
            "まだありません。TTF・OTF のファイルを読み込むと、読書画面のフォントに使えます。",
            color = PaperMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    custom.forEach { f -> FontRow(f, onDelete = { deleting = f }) }
    Item(title = "＋ TTF/OTF を読み込む", onClick = { picker.launch(arrayOf("*/*")) })

    deleting?.let { f ->
        ConfirmDialog(
            title = "フォントを削除",
            message = "「${f.label}」を削除します。このフォントで読んでいた本は、しっぽり明朝で表示されます。",
            ok = "削除",
            danger = true,
            onDismiss = { deleting = null },
        ) {
            FontStore.delete(f.id)
            if (SettingsStore.state.value.fontId == f.id) SettingsStore.update { it.copy(fontId = "mincho") }
        }
    }
}

@Composable
private fun FontRow(f: FontChoice, onDelete: (() -> Unit)?) {
    val family = remember(f.id) {
        when (f.id) {
            "mincho" -> Mincho
            "gothic" -> Gothic
            else -> runCatching { FontStore.file(f)?.let { FontFamily(Typeface.createFromFile(it)) } }.getOrNull() ?: FontFamily.Serif
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(FONT_SAMPLE, fontFamily = family, fontSize = 18.sp, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.label, fontSize = 14.sp, color = PaperMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.note, fontSize = 11.sp, color = PaperMuted)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(GhIcons.Delete, "フォントを削除", tint = PaperMuted) }
        }
    }
}

// ---------------------------------------------------------------- ライセンス

@Composable
private fun LicensesPage() {
    val context = LocalContext.current
    fun asset(name: String) = runCatching { context.assets.open("fonts/$name").bufferedReader().use { it.readText() } }.getOrDefault("")
    val mincho = remember { asset("ShipporiMincho-OFL.txt") }
    val gothic = remember { asset("ZenKakuGothicNew-OFL.txt") }
    LicenseBlock("しっぽり明朝", "SIL Open Font License 1.1", mincho)
    LicenseBlock("Zen Kaku Gothic New", "SIL Open Font License 1.1", gothic)
    LicenseBlock(
        "Android Jetpack（AndroidX・Jetpack Compose）、Kotlin",
        "Apache License 2.0",
        "https://www.apache.org/licenses/LICENSE-2.0",
    )
    LicenseBlock(
        "Google Play 開発者サービス（ログイン）",
        "Android Software Development Kit License",
        "https://developer.android.com/studio/terms",
    )
}

@Composable
private fun LicenseBlock(name: String, license: String, text: String) {
    Section(name)
    Text(license, color = Paper, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp))
    if (text.isNotBlank()) {
        Text(
            text.trim(),
            color = PaperMuted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    Divider()
}

// ---------------------------------------------------------------- 部品

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = Paper,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
    )
}

@Composable
private fun Divider() {
    HorizontalDivider(color = Hairline, modifier = Modifier.padding(top = 6.dp))
}

/** 設定の1行。onClick があるときは押せる（押すと沈む） */
@Composable
private fun Item(
    title: String,
    sub: String? = null,
    value: String? = null,
    titleColor: Color = Paper,
    onClick: (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    Row(
        (if (onClick != null) base.pressClickable(onClick = onClick) else base).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor, fontSize = 16.sp)
            if (sub != null) Text(sub, color = PaperMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        }
        if (value != null) Text(value, color = PaperMuted, fontSize = 14.sp)
    }
}

@Composable
private fun CheckItem(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onChange(!checked) }.padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Paper, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(checkedColor = Lamp, checkmarkColor = OnPrimary, uncheckedColor = PaperMuted),
        )
    }
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, label ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                            onSelect(i)
                            onDismiss()
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = i == selected, onClick = {
                            onSelect(i)
                            onDismiss()
                        })
                        Text(label, color = if (i == selected) Lamp else Paper, fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる", color = PaperMuted) } },
    )
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    ok: String,
    danger: Boolean = false,
    onDismiss: () -> Unit,
    onOk: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message, lineHeight = 22.sp) },
        confirmButton = {
            TextButton(onClick = {
                onOk()
                onDismiss()
            }) { Text(ok, color = if (danger) Danger else Lamp) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル", color = PaperMuted) } },
    )
}
