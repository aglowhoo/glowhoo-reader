package com.glowhoo.glowhooreader.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 本ごとに覚えられる読書の見た目の設定 */
enum class LookKey(val id: String, val label: String) {
    FONT_SCALE("fontScale", "文字サイズ"),
    LINE_SPACING("lineSpacing", "行間"),
    MARGIN("margin", "上下余白・左右余白"),
    FONT("font", "フォント"),
    THEME("theme", "テーマ（背景色）"),
}

/** 読書画面の設定と、アプリ全体の設定（共通の設定）。本ごとの見た目は Book.look */
data class ReaderSettings(
    val fontId: String = "mincho",
    /** 文字サイズ（％） */
    val fontScale: Int = 100,
    /** 行間 0:小 1:標準 2:大 */
    val lineSpacing: Int = 1,
    /** 上下余白 0:小 1:標準 2:大 */
    val marginV: Int = 1,
    /** 左右余白 0:小 1:標準 2:大 */
    val marginH: Int = 1,
    val theme: String = "sepia",
    /** 端末がダークモードのあいだは、theme（昼のテーマ）の代わりに nightTheme で読む（機能の候補 21。はじめはオフ） */
    val autoNight: Boolean = false,
    /** 夜のテーマ。全部の本で共通（本ごとには覚えない） */
    val nightTheme: String = "invert",
    val brightness: Float = 0.5f,
    val useSystemBrightness: Boolean = true,
    val keepScreenOn: Boolean = true,
    val showHeader: Boolean = true,
    /** 本文の左下に「章の残り 8ページ」を出す（機能の候補 19。はじめはオフ） */
    val showChapterLeft: Boolean = false,
    /** 横向きの広い画面（タブレットの横向きなど）では、2ページを並べた見開きで読む（機能の候補 22。はじめはオン） */
    val spread: Boolean = true,
    val alwaysShowStatusBar: Boolean = false,
    /** 縦書きの本で、画面の左・中央・右をタップしたときの動き（TapAction の id を「,」でつなぐ） */
    val tapVertical: String = "next,menu,prev",
    /** 横書きの本で、画面の左・中央・右をタップしたときの動き */
    val tapHorizontal: String = "prev,menu,next",
    /** 音量キーでのページ送り："off" / "upNext"（＋で次）/ "downNext"（－で次） */
    val volumeKeys: String = "off",
    /** ページ送りの動き："slide"（スライド）/ "fade"（フェード） */
    val pageTurn: String = "slide",
    /** 本ごとに覚える見た目の設定（LookKey の id を「,」でつなぐ） */
    val perBook: String = "fontScale,lineSpacing,margin",
    /** 本棚で本をタップしたら、詳細を出さずにすぐ開く */
    val tapOpensBook: Boolean = false,
    /** 本棚で、読み終えた本の表紙に「読了」の帯を巻く（機能の候補 20。はじめはオフ） */
    val showFinished: Boolean = false,
    /** 起動したときに、最後に読んでいた本を開く */
    val startWithLastBook: Boolean = false,
    /** アプリの色："dark" / "light" / "system"（端末に合わせる）。本文の色は読書テーマ（theme）で決める */
    val appTheme: String = "dark",
) {
    fun remembersPerBook(key: LookKey): Boolean = key.id in perBook.split(',')

    fun withPerBook(key: LookKey, on: Boolean): ReaderSettings {
        val ids = perBook.split(',').filter { it.isNotBlank() && it != key.id } + if (on) listOf(key.id) else emptyList()
        return copy(perBook = LookKey.entries.filter { it.id in ids }.joinToString(",") { it.id })
    }

    /** その本で使う設定。本ごとに覚える項目は、その本の値があればそれを使う */
    fun forBook(look: BookLook): ReaderSettings {
        var s = this
        if (remembersPerBook(LookKey.FONT_SCALE)) look.fontScale?.let { s = s.copy(fontScale = it) }
        if (remembersPerBook(LookKey.LINE_SPACING)) look.lineSpacing?.let { s = s.copy(lineSpacing = it) }
        if (remembersPerBook(LookKey.MARGIN)) {
            look.marginV?.let { s = s.copy(marginV = it) }
            look.marginH?.let { s = s.copy(marginH = it) }
        }
        if (remembersPerBook(LookKey.FONT)) look.fontId?.let { s = s.copy(fontId = it) }
        if (remembersPerBook(LookKey.THEME)) look.theme?.let { s = s.copy(theme = it) }
        return s
    }

    /** 今が夜のテーマで読む時間帯か（自動の切り替えがオンで、端末がダークモード） */
    fun isNight(systemDark: Boolean): Boolean = autoNight && systemDark

    /** 時間帯に合わせたテーマにする。夜のあいだは、本ごとに覚えたテーマより夜のテーマを優先する */
    fun forTime(systemDark: Boolean): ReaderSettings = if (isNight(systemDark)) copy(theme = nightTheme) else this

    /** その本が、keys のどれかについて「この本だけの設定」を持っているか */
    fun hasOwnLook(look: BookLook, keys: Collection<LookKey>): Boolean = keys.any { k ->
        remembersPerBook(k) && when (k) {
            LookKey.FONT_SCALE -> look.fontScale != null
            LookKey.LINE_SPACING -> look.lineSpacing != null
            LookKey.MARGIN -> look.marginV != null || look.marginH != null
            LookKey.FONT -> look.fontId != null
            LookKey.THEME -> look.theme != null
        }
    }

    /** 本の向きに合わせた、左・中央・右のタップの動き */
    fun tapZones(vertical: Boolean): List<TapAction> {
        val ids = (if (vertical) tapVertical else tapHorizontal).split(',')
        val defaults = if (vertical) listOf(TapAction.NEXT, TapAction.MENU, TapAction.PREV)
        else listOf(TapAction.PREV, TapAction.MENU, TapAction.NEXT)
        return (0..2).map { i -> TapAction.of(ids.getOrNull(i)) ?: defaults[i] }
    }

    fun withTapZone(vertical: Boolean, index: Int, action: TapAction): ReaderSettings {
        val zones = tapZones(vertical).toMutableList().also { it[index] = action }.joinToString(",") { it.id }
        return if (vertical) copy(tapVertical = zones) else copy(tapHorizontal = zones)
    }
}

enum class TapAction(val id: String, val label: String) {
    NEXT("next", "次へ"),
    PREV("prev", "前へ"),
    MENU("menu", "メニュー"),
    NONE("none", "なし");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

enum class ReaderTheme(val id: String, val label: String, val bg: Color, val fg: Color, val light: Boolean) {
    ORIGINAL("original", "オリジナル", Color(0xFFFFFFFF), Color(0xFF111111), true),
    SEPIA("sepia", "セピア", Color(0xFFFBF6E6), Color(0xFF2B2118), true),
    LOW_CONTRAST("low", "低コントラスト", Color(0xFFD5D5D2), Color(0xFF4A4A48), true),
    // 電子ペーパーの画面のような、少し緑がかった灰色の紙と、真っ黒ではないインク
    E_INK("eink", "E ink", Color(0xFFCBD0C9), Color(0xFF121411), true),
    INVERT("invert", "反転", Color(0xFF000000), Color(0xFFD8D8D8), false);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: SEPIA
    }
}

object SettingsStore {
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(ReaderSettings())
    val state: StateFlow<ReaderSettings> = _state

    fun init(context: Context) {
        prefs = context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
        _state.value = read()
    }

    @Synchronized
    fun update(f: (ReaderSettings) -> ReaderSettings) {
        val n = f(_state.value)
        if (n == _state.value) return
        _state.value = n
        write(n)
    }

    private fun read(): ReaderSettings {
        val d = ReaderSettings()
        return ReaderSettings(
            fontId = prefs.getString("fontId", d.fontId) ?: d.fontId,
            fontScale = prefs.getInt("fontScale", d.fontScale),
            lineSpacing = prefs.getInt("lineSpacing", d.lineSpacing),
            marginV = prefs.getInt("marginV", d.marginV),
            marginH = prefs.getInt("marginH", d.marginH),
            theme = prefs.getString("theme", d.theme) ?: d.theme,
            autoNight = prefs.getBoolean("autoNight", d.autoNight),
            nightTheme = prefs.getString("nightTheme", d.nightTheme) ?: d.nightTheme,
            brightness = prefs.getFloat("brightness", d.brightness),
            useSystemBrightness = prefs.getBoolean("useSystemBrightness", d.useSystemBrightness),
            keepScreenOn = prefs.getBoolean("keepScreenOn", d.keepScreenOn),
            showHeader = prefs.getBoolean("showHeader", d.showHeader),
            showChapterLeft = prefs.getBoolean("showChapterLeft", d.showChapterLeft),
            spread = prefs.getBoolean("spread", d.spread),
            alwaysShowStatusBar = prefs.getBoolean("alwaysShowStatusBar", d.alwaysShowStatusBar),
            tapVertical = prefs.getString("tapVertical", d.tapVertical) ?: d.tapVertical,
            tapHorizontal = prefs.getString("tapHorizontal", d.tapHorizontal) ?: d.tapHorizontal,
            volumeKeys = prefs.getString("volumeKeys", d.volumeKeys) ?: d.volumeKeys,
            pageTurn = prefs.getString("pageTurn", d.pageTurn) ?: d.pageTurn,
            perBook = prefs.getString("perBook", d.perBook) ?: d.perBook,
            tapOpensBook = prefs.getBoolean("tapOpensBook", d.tapOpensBook),
            showFinished = prefs.getBoolean("showFinished", d.showFinished),
            startWithLastBook = prefs.getBoolean("startWithLastBook", d.startWithLastBook),
            appTheme = prefs.getString("appTheme", d.appTheme) ?: d.appTheme,
        )
    }

    private fun write(s: ReaderSettings) {
        prefs.edit()
            .putString("fontId", s.fontId)
            .putString("appTheme", s.appTheme)
            .putInt("fontScale", s.fontScale)
            .putInt("lineSpacing", s.lineSpacing)
            .putInt("marginV", s.marginV)
            .putInt("marginH", s.marginH)
            .putString("theme", s.theme)
            .putBoolean("autoNight", s.autoNight)
            .putString("nightTheme", s.nightTheme)
            .putFloat("brightness", s.brightness)
            .putBoolean("useSystemBrightness", s.useSystemBrightness)
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putBoolean("showHeader", s.showHeader)
            .putBoolean("showChapterLeft", s.showChapterLeft)
            .putBoolean("spread", s.spread)
            .putBoolean("alwaysShowStatusBar", s.alwaysShowStatusBar)
            .putString("tapVertical", s.tapVertical)
            .putString("tapHorizontal", s.tapHorizontal)
            .putString("volumeKeys", s.volumeKeys)
            .putString("pageTurn", s.pageTurn)
            .putString("perBook", s.perBook)
            .putBoolean("tapOpensBook", s.tapOpensBook)
            .putBoolean("showFinished", s.showFinished)
            .putBoolean("startWithLastBook", s.startWithLastBook)
            .apply()
    }
}
