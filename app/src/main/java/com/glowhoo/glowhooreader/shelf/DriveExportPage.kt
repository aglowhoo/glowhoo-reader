package com.glowhoo.glowhooreader.shelf

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glowhoo.glowhooreader.drive.DriveBox
import com.glowhoo.glowhooreader.drive.DriveExport
import com.glowhoo.glowhooreader.drive.DriveFile
import com.glowhoo.glowhooreader.ui.Danger
import com.glowhoo.glowhooreader.ui.GhIcons
import com.glowhoo.glowhooreader.ui.Hairline
import com.glowhoo.glowhooreader.ui.Lamp
import com.glowhoo.glowhooreader.ui.Night
import com.glowhoo.glowhooreader.ui.Notice
import com.glowhoo.glowhooreader.ui.Paper
import com.glowhoo.glowhooreader.ui.PaperMuted
import com.glowhoo.glowhooreader.ui.formatSize
import com.glowhoo.glowhooreader.ui.grain

/**
 * ドライブの本の書き出し。files はフォルダか本（null なら全部）。
 * 書き出しているあいだにこの画面を離れても続き、もう一度開くと進み具合が出る
 */
@Composable
fun DriveExportPage(files: List<DriveFile>?, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by DriveExport.state.collectAsState()
    val tree by DriveBox.tree.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val close = {
        DriveExport.reset()
        onBack()
    }
    BackHandler { close() }
    LaunchedEffect(reload) {
        error = null
        if (DriveBox.tree.value == null || files == null) {
            try {
                DriveBox.refresh()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = driveErrorText(e)
            }
        }
    }
    val t = tree
    val books = remember(t, files) { if (t == null) emptyList() else DriveExport.books(t, files) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && t != null) DriveExport.start(t, books, uri) else Notice.show(context, "保存先を選ばなかったので、書き出していません")
    }

    Column(Modifier.fillMaxSize().background(Night).grain()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(GhIcons.ArrowBack, "戻る", tint = Paper) }
            Text("ドライブの本を書き出す", color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, modifier = Modifier.padding(start = 8.dp))
        }
        HorizontalDivider(color = Hairline)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            val e = error
            when {
                state.total > 0 -> Progress(state, close)
                e != null -> {
                    Text(e, color = Danger, fontSize = 14.sp)
                    TextButton(onClick = { reload++ }) { Text("もう一度", color = Lamp) }
                }
                t == null -> Body("読み込んでいます…")
                books.isEmpty() -> Body("この中に本はありません")
                else -> {
                    val one = files?.singleOrNull()
                    Head(
                        when {
                            files == null -> "ドライブの本すべて"
                            one == null -> "選んだ本"
                            one.isFolder -> "フォルダ「${one.name}」"
                            else -> "「${one.name.substringBeforeLast('.')}」"
                        },
                    )
                    Body("${books.size}冊・${formatSize(books.sumOf { it.size })}")
                    Body(
                        "選んだ保存先に「Glowhoo Reader」フォルダを作り、フォルダ分けのまま EPUB を入れます。" +
                            "保存先にあるファイルは上書きしません。前に書き出した本は飛ばします。",
                    )
                    Body("ドライブからダウンロードするので、冊数が多いときは Wi-Fi につないでください。ドライブの本と本棚は変わりません。")
                    MainButton("保存先を選ぶ", true, Modifier.padding(top = 24.dp).fillMaxWidth()) { picker.launch(null) }
                }
            }
        }
    }
}

@Composable
private fun Head(text: String) = Text(text, color = Paper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Body(text: String) = Text(text, color = PaperMuted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun Progress(s: DriveExport.State, onClose: () -> Unit) {
    // 書き出しているあいだは、画面を消さない
    val view = LocalView.current
    DisposableEffect(s.running) {
        view.keepScreenOn = s.running
        onDispose { view.keepScreenOn = false }
    }
    Head(if (s.running) "書き出しています" else if (s.ok) "書き出しが終わりました" else "書き出しは終わっていません")
    val part = if (s.totalBytes > 0) s.bytes.toFloat() / s.totalBytes else 0f
    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(3.dp).background(Hairline, RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(3.dp).background(Lamp, RoundedCornerShape(2.dp)))
    }
    Text("${s.done} / ${s.total}冊・${formatSize(s.bytes)} / ${formatSize(s.totalBytes)}", color = PaperMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    Body(if (s.running) "終わるまで、アプリを閉じないでください。止まっても、あとで残りだけを書き出せます" else s.message)
    if (s.running) TextButton(onClick = { DriveExport.cancel() }, modifier = Modifier.padding(top = 12.dp)) { Text("やめる", color = Lamp) }
    else MainButton("閉じる", true, Modifier.padding(top = 24.dp).fillMaxWidth(), onClose)
}
