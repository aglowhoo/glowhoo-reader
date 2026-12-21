package com.glowhoo.glowhooreader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 表紙として SVG が登録されている EPUB で、中に埋め込んだ絵の場所を読み取る */
class SvgCoverTest {
    private fun b(s: String) = s.toByteArray()

    @Test fun `SVG の image の xlink_href を読む`() = assertEquals(
        "../Images/cover.jpg",
        EpubParser.svgImageHref(b("""<?xml version="1.0"?><svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 600 800"><image width="600" height="800" xlink:href="../Images/cover.jpg"/></svg>""")),
    )

    @Test fun `href だけでも、名前空間の付いた image でも読む`() {
        assertEquals("c.png", EpubParser.svgImageHref(b("""<svg><image href='c.png' /></svg>""")))
        assertEquals("c.png", EpubParser.svgImageHref(b("""<svg:svg><svg:image xlink:href="c.png"/></svg:svg>""")))
    }

    @Test fun `絵を埋め込んでいない SVG と、data の絵は使わない`() {
        assertNull(EpubParser.svgImageHref(b("""<svg><rect width="10" height="10"/></svg>""")))
        assertNull(EpubParser.svgImageHref(b("""<svg><image href="data:image/png;base64,AAAA"/></svg>""")))
    }

    @Test fun `JPEG は XML ではない`() {
        assertFalse(EpubParser.looksLikeXml(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertNull(EpubParser.svgImageHref(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertTrue(EpubParser.looksLikeXml(b("\uFEFF  <?xml version=\"1.0\"?><svg/>")))
    }
}
