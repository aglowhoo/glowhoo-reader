package com.glowhoo.glowhooreader.data

/**
 * 読書の見た目（文字サイズ・行間・余白・フォント・テーマ）を変える窓口。
 * 設定画面の「本ごとに覚える設定」でチェックした項目は、その本だけを変える（Book.look に保存）。
 * チェックしていない項目は、今までどおり全部の本で共通の設定（SettingsStore）を変える
 */
object Look {
    fun change(bookId: String, key: LookKey, f: (ReaderSettings) -> ReaderSettings) {
        val common = SettingsStore.state.value
        if (!common.remembersPerBook(key)) {
            SettingsStore.update(f)
            return
        }
        Library.updateBook(bookId) { b ->
            val next = f(common.forBook(b.look))
            b.copy(
                look = when (key) {
                    LookKey.FONT_SCALE -> b.look.copy(fontScale = next.fontScale)
                    LookKey.LINE_SPACING -> b.look.copy(lineSpacing = next.lineSpacing)
                    LookKey.MARGIN -> b.look.copy(marginV = next.marginV, marginH = next.marginH)
                    LookKey.FONT -> b.look.copy(fontId = next.fontId)
                    LookKey.THEME -> b.look.copy(theme = next.theme)
                },
            )
        }
    }

    /** この本だけの設定を消して、共通の設定で読むようにする */
    fun resetToCommon(bookId: String, keys: Collection<LookKey>) = Library.updateBook(bookId) { b ->
        var l = b.look
        keys.forEach { k ->
            l = when (k) {
                LookKey.FONT_SCALE -> l.copy(fontScale = null)
                LookKey.LINE_SPACING -> l.copy(lineSpacing = null)
                LookKey.MARGIN -> l.copy(marginV = null, marginH = null)
                LookKey.FONT -> l.copy(fontId = null)
                LookKey.THEME -> l.copy(theme = null)
            }
        }
        b.copy(look = l)
    }

    /** この本の今の見た目を、ほかの本でも使う共通の設定にする（この本は共通の設定で読むようになる） */
    fun makeCommon(bookId: String, keys: Collection<LookKey>) {
        val book = Library.book(bookId) ?: return
        val own = SettingsStore.state.value.forBook(book.look)
        SettingsStore.update { s ->
            var n = s
            keys.filter { s.remembersPerBook(it) }.forEach { k ->
                n = when (k) {
                    LookKey.FONT_SCALE -> n.copy(fontScale = own.fontScale)
                    LookKey.LINE_SPACING -> n.copy(lineSpacing = own.lineSpacing)
                    LookKey.MARGIN -> n.copy(marginV = own.marginV, marginH = own.marginH)
                    LookKey.FONT -> n.copy(fontId = own.fontId)
                    LookKey.THEME -> n.copy(theme = own.theme)
                }
            }
            n
        }
        resetToCommon(bookId, keys)
    }

    /** 全部の本の「この本だけの設定」を消す */
    fun clearAll() = Library.update { s -> s.copy(books = s.books.map { if (it.look.isEmpty) it else it.copy(look = BookLook()) }) }
}
