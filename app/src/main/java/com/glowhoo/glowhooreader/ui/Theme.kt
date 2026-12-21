package com.glowhoo.glowhooreader.ui

import android.content.res.AssetManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

// 「夜の書斎の、手元の灯り」：夜の面に紙の色の文字。灯り色は、選んでいるもの・押すと進むものだけに使う
val Night = Color(0xFF1B2438)
val NightDeep = Color(0xFF141B2B)
val Lamp = Color(0xFFF0B54A)
val OnLamp = Color(0xFF412402)
val Paper = Color(0xFFEDE6D6)
val PaperMuted = Color(0xFFA69F92)
val Hairline = Color(0xFF2C3650)
/** しおりのリボン（読書画面の下のバーのしおりボタンと同じ赤） */
val Ribbon = Color(0xFFD64541)

val Accent = Lamp
val PanelBg = Color(0xF71B2438)
val BarBg = Night
val ShelfBar = Night
val MutedText = PaperMuted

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

@Composable
fun GhTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lamp,
            onPrimary = OnLamp,
            secondary = Lamp,
            onSecondary = OnLamp,
            secondaryContainer = Color(0xFF3A3424),
            onSecondaryContainer = Paper,
            background = NightDeep,
            surface = Night,
            onSurface = Paper,
            onBackground = Paper,
            surfaceContainerHigh = Color(0xFF232D45),
            surfaceContainer = Night,
            onSurfaceVariant = PaperMuted,
            outline = Color(0xFF4A5470),
        ),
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
        titleLarge = t.titleLarge.ui(), titleMedium = t.titleMedium.ui(), titleSmall = t.titleSmall.ui(),
        bodyLarge = t.bodyLarge.ui(), bodyMedium = t.bodyMedium.ui(), bodySmall = t.bodySmall.ui(),
        labelLarge = t.labelLarge.ui(), labelMedium = t.labelMedium.ui(), labelSmall = t.labelSmall.ui(),
    )
}
