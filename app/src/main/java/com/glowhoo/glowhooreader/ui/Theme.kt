package com.glowhoo.glowhooreader.ui

import android.app.Activity
import android.content.res.AssetManager
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import com.glowhoo.glowhooreader.R
import com.glowhoo.glowhooreader.data.SettingsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

// 「夜の書斎の、手元の灯り」：ダークは夜の面に紙の色の文字、ライトは紙の面に夜の色の文字（docs/light-mode.md）。
// 灯り色は、選んでいるもの・押すと進むものだけに使う

/** アプリの色の1組。名前は Material 3 の役割に合わせ、役割に収まらないものは後ろに足している */
class GhColors(
    val light: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceLowest: Color,
    val surfaceLow: Color,
    val surfaceHigh: Color,
    val surfaceHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val outline: Color,
    val outlineVariant: Color,
    val error: Color,
    val onError: Color,
    val inverseSurface: Color,
    val inverseOnSurface: Color,
    val inversePrimary: Color,
    /** 少し弱い文字（本棚の名前、検索結果の文、目次の項目） */
    val weakText: Color,
    val weakText2: Color,
    /** 目次の点線 */
    val leader: Color,
    /** 使えない矢印 */
    val disabled: Color,
    /** タップ領域の図の、メニューの欄 */
    val menuZone: Color,
)

val DarkColors = GhColors(
    light = false,
    background = Color(0xFF141B2B),
    surface = Color(0xFF1B2438),
    surfaceLowest = Color(0xFF1A2236),
    surfaceLow = Color(0xFF1F2940),
    surfaceHigh = Color(0xFF232D45),
    surfaceHighest = Color(0xFF2C3650),
    onSurface = Color(0xFFEDE6D6),
    onSurfaceVariant = Color(0xFFA69F92),
    primary = Color(0xFFF0B54A),
    onPrimary = Color(0xFF412402),
    secondaryContainer = Color(0xFF3A3424),
    onSecondaryContainer = Color(0xFFEDE6D6),
    outline = Color(0xFF4A5470),
    outlineVariant = Color(0xFF2C3650),
    error = Color(0xFFFF8A7A),
    onError = Color(0xFF412402),
    inverseSurface = Color(0xFFEDE6D6),
    inverseOnSurface = Color(0xFF1B2438),
    inversePrimary = Color(0xFF854F0B),
    weakText = Color(0xFFCFC8B8),
    weakText2 = Color(0xFFDDD6C6),
    leader = Color(0xFF6B6658),
    disabled = Color(0xFF3A4460),
    menuZone = Color(0x33FFFFFF),
)

val LightColors = GhColors(
    light = true,
    background = Color(0xFFEDE5D5),
    surface = Color(0xFFF5EFE3),
    surfaceLowest = Color(0xFFFFFCF6),
    surfaceLow = Color(0xFFFBF6EC),
    surfaceHigh = Color(0xFFEFE7D8),
    surfaceHighest = Color(0xFFE8DFCF),
    onSurface = Color(0xFF1B2438),
    onSurfaceVariant = Color(0xFF585E70),
    primary = Color(0xFF854F0B),
    onPrimary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEADFC6),
    onSecondaryContainer = Color(0xFF1B2438),
    outline = Color(0xFF857D6D),
    outlineVariant = Color(0xFFDDD3C0),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    inverseSurface = Color(0xFF1B2438),
    inverseOnSurface = Color(0xFFEDE6D6),
    inversePrimary = Color(0xFFF0B54A),
    weakText = Color(0xFF333B50),
    weakText2 = Color(0xFF333B50),
    leader = Color(0xFFA39B8A),
    disabled = Color(0x80857D6D),
    menuZone = Color(0x141B2438),
)

/** 今の色。読むと、切り替わったときに描き直される */
var ghColors by mutableStateOf(DarkColors)

// 画面の部品が使う名前。アプリの色で変わる
val Night get() = ghColors.surface
val NightDeep get() = ghColors.background
/** 灯り色の文字・線・アイコン。ライトでは濃くする。塗りは LampFill */
val Lamp get() = ghColors.primary
val OnPrimary get() = ghColors.onPrimary
val Paper get() = ghColors.onSurface
val PaperMuted get() = ghColors.onSurfaceVariant
val Hairline get() = ghColors.outlineVariant
val Outline get() = ghColors.outline
val Danger get() = ghColors.error
val WeakText get() = ghColors.weakText
val WeakText2 get() = ghColors.weakText2
val Accent get() = Lamp
val PanelBg get() = Night.copy(alpha = 0xF7 / 255f)
val BarBg get() = Night
val ShelfBar get() = Night
val MutedText get() = PaperMuted

// 両方のモードで同じ色（木や表紙の上に描くもの、灯り色の塗り）
val LampFill = Color(0xFFF0B54A)
val OnLamp = Color(0xFF412402)
val OnWood = Color(0xFFEDE6D6)
val OnWoodMuted = Color(0xFFA69F92)
/** 表紙の「読了」の帯 */
val CoverNight = Color(0xFF1B2438)
/** しおりのリボン（読書画面の上のバーのしおりボタンと同じ赤） */
val Ribbon = Color(0xFFD64541)

/** 灯り色で塗るボタン */
@Composable
fun fillButtonColors() = ButtonDefaults.buttonColors(containerColor = LampFill, contentColor = OnLamp)

/** フォントの見本に使う明朝（アプリに入れているしっぽり明朝）。画面の部品の文字は端末のゴシック */
var Mincho: FontFamily = FontFamily.Serif
    private set
/** フォントの見本に使うゴシック */
var Gothic: FontFamily = FontFamily.SansSerif
    private set

fun initFonts(assets: AssetManager) {
    Mincho = FontFamily(Font("fonts/ShipporiMincho-Regular.ttf", assets))
    Gothic = FontFamily(Font("fonts/ZenKakuGothicNew-Regular.ttf", assets))
}

/**
 * 設定の「アプリの色」に合わせて色を選ぶ。systemBars は、ステータスバーなどのアイコンの色もここで合わせるとき true
 * （読書画面は本文のテーマによって変わるので、ReaderScreen で決める）
 */
@Composable
fun GhTheme(systemBars: Boolean = false, content: @Composable () -> Unit) {
    val appTheme by remember { SettingsStore.state.map { it.appTheme }.distinctUntilChanged() }
        .collectAsState(SettingsStore.state.value.appTheme)
    val light = when (appTheme) {
        "light" -> true
        "system" -> !isSystemInDarkTheme()
        else -> false
    }
    val c = if (light) LightColors else DarkColors
    if (ghColors !== c) ghColors = c
    val activity = LocalContext.current as? Activity
    if (activity != null) SideEffect {
        val window = activity.window
        // 画面を開く・切り替える一瞬に見える窓の地。ダークは今までどおり window_bg
        window.setBackgroundDrawable(ColorDrawable(if (c.light) c.background.toArgb() else activity.getColor(R.color.window_bg)))
        if (systemBars) WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = c.light
            isAppearanceLightNavigationBars = c.light
        }
    }
    val scheme = remember(c) {
        (if (c.light) lightColorScheme() else darkColorScheme()).copy(
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = LampFill,
            onPrimaryContainer = OnLamp,
            secondary = c.primary,
            onSecondary = c.onPrimary,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            background = c.background,
            onBackground = c.onSurface,
            surface = c.surface,
            onSurface = c.onSurface,
            onSurfaceVariant = c.onSurfaceVariant,
            surfaceContainerLowest = c.surfaceLowest,
            surfaceContainerLow = c.surfaceLow,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.surfaceHigh,
            surfaceContainerHighest = c.surfaceHighest,
            outline = c.outline,
            outlineVariant = c.outlineVariant,
            error = c.error,
            onError = c.onError,
            inverseSurface = c.inverseSurface,
            inverseOnSurface = c.inverseOnSurface,
            inversePrimary = c.inversePrimary,
        )
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = UiTypography,
        content = content,
    )
}

/**
 * 画面の部品の文字はすべて端末のゴシック。数字は幅をそろえる（%・冊数・ページ番号が変わってもがたつかない）。
 * かなは字の形に合わせて詰め（palt。全角の枠のままだと「う」「え」のまわりが空いて見える）、Material の既定の字間は足さない
 */
private val UiTypography: Typography = Typography().let { t ->
    fun TextStyle.ui() = copy(fontFamily = FontFamily.Default, fontFeatureSettings = "tnum, palt", letterSpacing = 0.sp)
    Typography(
        displayLarge = t.displayLarge.ui(), displayMedium = t.displayMedium.ui(), displaySmall = t.displaySmall.ui(),
        headlineLarge = t.headlineLarge.ui(), headlineMedium = t.headlineMedium.ui(), headlineSmall = t.headlineSmall.ui(),
        titleLarge = t.titleLarge.ui().copy(fontSize = 20.sp), titleMedium = t.titleMedium.ui(), titleSmall = t.titleSmall.ui(),
        bodyLarge = t.bodyLarge.ui(), bodyMedium = t.bodyMedium.ui(), bodySmall = t.bodySmall.ui(),
        labelLarge = t.labelLarge.ui(), labelMedium = t.labelMedium.ui(), labelSmall = t.labelSmall.ui(),
    )
}
