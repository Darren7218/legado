package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class HtmlFormatterBehavioralTest {

    @Test
    fun `format and formatIntro handle null escaped breaks entities and comments`() {
        assertEquals("", HtmlFormatter.format(null))
        assertEquals("", HtmlFormatter.formatIntro(null))

        val html = "<p>第一行\\r\\n<!--hidden-->&nbsp;&ensp;第二行</p><div>&thinsp;\u200C第三行</div>"
        val formatted = HtmlFormatter.format(html)
        // Matches HtmlFormatterTest.legacyFormat: Java regex \s does not match U+3000 full-width spaces.
        assertEquals("　　　　第一行\n　　第二行\n　　第三行\n　　", formatted)

        val intro = HtmlFormatter.formatIntro("<p>简介第一行</p><p>简介第二行</p>")
        assertEquals("简介第一行\n简介第二行", intro)
    }

    @Test
    fun `formatKeepImg resolves data-src relative urls and handles empty src safely`() {
        assertEquals("", HtmlFormatter.formatKeepImg(null))

        val baseUrl = URL("https://example.com/book/ch1.html")
        val html = "<p>文字<img data-src=\"../img/1.png\"><img src=\"\"></p>"
        val result = HtmlFormatter.formatKeepImg(html, baseUrl)
        assertTrue(result.contains("https://example.com/img/1.png"))
        assertTrue(result.contains("<img src="))
    }

    @Test
    fun `formatKeepImg preserves json request parameters on src url`() {
        val baseUrl = URL("https://example.com/book/ch1.html")
        val html = "<img src=\"/cover.jpg,{\\\"headers\\\":{\\\"Referer\\\":\\\"https://example.com\\\"}}\">"
        val result = HtmlFormatter.formatKeepImg(html, baseUrl)
        assertTrue(result.contains("https://example.com/cover.jpg"))
        assertTrue(result.contains("headers"))
    }
}
