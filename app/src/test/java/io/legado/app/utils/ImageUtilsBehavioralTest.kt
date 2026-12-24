package io.legado.app.utils

import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.RssSource
import io.legado.app.data.entities.rule.ContentRule
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ImageUtilsBehavioralTest {

    @Test
    fun `skipDecode reflects coverDecodeJs and content imageDecode rules accurately`() {
        assertTrue(ImageUtils.skipDecode(null, isCover = true))
        assertTrue(ImageUtils.skipDecode(null, isCover = false))

        val blankBookSource = BookSource().apply {
            coverDecodeJs = "   "
            ruleContent = ContentRule(imageDecode = "")
        }
        assertTrue(ImageUtils.skipDecode(blankBookSource, isCover = true))
        assertTrue(ImageUtils.skipDecode(blankBookSource, isCover = false))

        val bookSourceWithRules = BookSource().apply {
            coverDecodeJs = "result;"
            ruleContent = ContentRule(imageDecode = "result;")
        }
        assertFalse(ImageUtils.skipDecode(bookSourceWithRules, isCover = true))
        assertFalse(ImageUtils.skipDecode(bookSourceWithRules, isCover = false))

        val rssWithRule = RssSource().apply { coverDecodeJs = "result;" }
        val rssWithoutRule = RssSource()
        assertFalse(ImageUtils.skipDecode(rssWithRule, isCover = true))
        assertFalse(ImageUtils.skipDecode(rssWithRule, isCover = false))
        assertTrue(ImageUtils.skipDecode(rssWithoutRule, isCover = true))
    }

    @Test
    fun `decode returns original bytes or stream when rule is missing or blank`() {
        val raw = byteArrayOf(1, 2, 3, 4)
        assertSame(raw, ImageUtils.decode("https://img.test/a.jpg", raw, isCover = true, source = null))

        val stream = ByteArrayInputStream(raw)
        val blankSource = BookSource().apply { coverDecodeJs = "  " }
        assertSame(stream, ImageUtils.decode("https://img.test/a.jpg", stream, isCover = true, source = blankSource))
    }

    @Test
    fun `decode executes Rhino JS for BookSource and RssSource and returns null on JS failure`() {
        val bookSource = BookSource().apply {
            bookSourceUrl = "https://book.example"
            coverDecodeJs = "result[0] = 42; result[1] = 43; result;"
            ruleContent = ContentRule(imageDecode = "result[0] = 99; result;")
        }

        val coverOut = ImageUtils.decode(
            src = "https://book.example/cover.png",
            bytes = byteArrayOf(1, 2, 3),
            isCover = true,
            source = bookSource,
        )
        assertArrayEquals(byteArrayOf(42, 43, 3), coverOut)

        val contentOut = ImageUtils.decode(
            src = "https://book.example/page.png",
            bytes = byteArrayOf(5, 6),
            isCover = false,
            source = bookSource,
        )
        assertArrayEquals(byteArrayOf(99, 6), contentOut)

        val rssSource = RssSource().apply {
            sourceUrl = "https://rss.example"
            coverDecodeJs = "java.hexDecodeToByteArray('0708');"
        }
        val streamResult = ImageUtils.decode(
            src = "https://rss.example/rss.png",
            inputStream = ByteArrayInputStream(byteArrayOf(1, 2)),
            isCover = true,
            source = rssSource,
        )
        assertArrayEquals(byteArrayOf(7, 8), streamResult?.readBytes())

        val failingSource = BookSource().apply {
            bookSourceUrl = "https://broken.example"
            coverDecodeJs = "throw new Error('decrypt boom');"
        }
        assertNull(
            ImageUtils.decode(
                src = "https://broken.example/bad.png",
                bytes = byteArrayOf(1, 2),
                isCover = true,
                source = failingSource,
            ),
        )
        assertNull(
            ImageUtils.decode(
                src = "https://broken.example/bad.png",
                inputStream = ByteArrayInputStream(byteArrayOf(1, 2)),
                isCover = true,
                source = failingSource,
            ),
        )
    }
}
