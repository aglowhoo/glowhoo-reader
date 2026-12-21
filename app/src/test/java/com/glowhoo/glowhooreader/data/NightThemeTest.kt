package com.glowhoo.glowhooreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 夜のテーマへの自動切り替え（機能の候補 21） */
class NightThemeTest {
    private val day = ReaderSettings(theme = "sepia", nightTheme = "invert")

    @Test
    fun offKeepsDayTheme() {
        assertFalse(day.isNight(systemDark = true))
        assertEquals("sepia", day.forTime(systemDark = true).theme)
    }

    @Test
    fun onUsesNightThemeOnlyInDarkMode() {
        val s = day.copy(autoNight = true)
        assertTrue(s.isNight(systemDark = true))
        assertEquals("invert", s.forTime(systemDark = true).theme)
        assertEquals("sepia", s.forTime(systemDark = false).theme)
    }

    @Test
    fun nightThemeWinsOverBookTheme() {
        val s = day.copy(autoNight = true, perBook = "theme")
        val book = BookLook(theme = "eink")
        assertEquals("eink", s.forBook(book).forTime(systemDark = false).theme)
        assertEquals("invert", s.forBook(book).forTime(systemDark = true).theme)
    }
}
