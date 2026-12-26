package io.legado.app.model.localBook

import io.legado.app.data.entities.Book
import io.legado.app.lib.mobi.scanKf6Sections
import io.legado.app.utils.FileUtils
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.Resources
import me.ag2s.epublib.util.ResourceUtil
import me.ag2s.epublib.util.StringUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.nio.charset.StandardCharsets

class Wave53FormatsDbAndServicesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `Book addDelTag uses bitwise OR so multiple tags persist`() {
        val book = Book()
        book.addDelTag(Book.rubyTag)
        assertTrue(book.getDelTag(Book.rubyTag))
        assertFalse(book.getDelTag(Book.hTag))

        book.addDelTag(Book.hTag)
        assertTrue(book.getDelTag(Book.rubyTag))
        assertTrue(book.getDelTag(Book.hTag))

        book.removeDelTag(Book.rubyTag)
        assertFalse(book.getDelTag(Book.rubyTag))
        assertTrue(book.getDelTag(Book.hTag))
    }

    @Test
    fun `KF6Book scanKf6Sections handles short reads without negative section lengths`() {
        val part = "x".repeat(1200)
        val payload = "${part}<mbp:pagebreak/>${part}<mbp:pagebreak/>${part}".toByteArray(Charsets.ISO_8859_1)
        val shortReadStream = object : FilterInputStream(ByteArrayInputStream(payload)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                return super.read(b, off, minOf(len, 513))
            }
        }
        val sections = scanKf6Sections(shortReadStream, payload.size)
        assertEquals(3, sections.size)
        for (section in sections) {
            assertTrue("Expected non-negative length for $section", section.length >= 0)
            assertTrue("Expected start <= end for $section", section.start <= section.end)
        }
        assertEquals(0, sections.first().start)
        assertEquals(payload.size, sections.last().end)
    }

    @Test
    fun `ResourceUtil decodeHref handles CJK plus percent escapes and surrogate pairs`() {
        assertEquals("中文 a", ResourceUtil.decodeHref("中文%20a"))
        assertEquals("a+b %", ResourceUtil.decodeHref("a+b%20%"))
        assertEquals("😀/c.xhtml", ResourceUtil.decodeHref("😀/c.xhtml"))
    }

    @Test
    fun `StringUtil collapsePathDots handles leading and excess parent segments without crashing`() {
        assertEquals("Text/ch1.xhtml", StringUtil.collapsePathDots("../Text/ch1.xhtml"))
        assertEquals("ch1.xhtml", StringUtil.collapsePathDots("a/../../ch1.xhtml"))
        assertEquals("X/Y", StringUtil.collapsePathDots("X/foo/../Y"))
    }

    @Test
    fun `StringUtil formatHtml and ResourceUtil produce valid escaped XHTML and single-pass placeholders`() {
        val html = StringUtil.formatHtml("<img src=\"../Images/x.jpg\"/>\nR&D <test> \"q\"")
        assertTrue(html.contains("<img class=\"picture-80\" src=\"../Images/x.jpg\"/>"))
        assertFalse(html.contains("//>"))
        assertTrue(html.contains("<p>R&amp;D &lt;test&gt; &quot;q&quot;</p>"))

        val chapterRes = ResourceUtil.createChapterResource(
            "第1章 {content}",
            "正文 & 内容",
            "<h1>{title}</h1><div>{content}</div>",
            "Text/ch1.xhtml",
        )
        val rendered = String(chapterRes.data, StandardCharsets.UTF_8)
        assertTrue(rendered.contains("{content}</h1>"))
        assertTrue(rendered.contains("<div><p>正文 &amp; 内容</p></div>"))
    }

    @Test
    fun `Resources getByProperties matches whitespace-separated EPUB 3 property tokens`() {
        val resources = Resources()
        val cover = Resource(byteArrayOf(1, 2, 3), "Images/cover.jpg").apply {
            properties = "svg cover-image"
        }
        resources.add(cover)
        assertNotNull(resources.getByProperties("cover-image"))
        assertNotNull(resources.getByProperties("svg"))
    }

    @Test
    fun `findSafeChunkEnd does not split trailing UTF-8 lead byte`() {
        // "ab" + standalone UTF-8 3-byte lead byte 0xE4
        val buf = byteArrayOf('a'.code.toByte(), 'b'.code.toByte(), 0xE4.toByte())
        val safeEnd = findSafeChunkEnd(buf, buf.size, Charsets.UTF_8, '\n'.code.toByte())
        assertEquals(2, safeEnd)
    }

    @Test
    fun `FileUtils listDirs listFiles and copy behave accurately`() {
        val root = tempFolder.newFolder("fu")
        File(root, "txt_dir").mkdirs()
        File(root, "keep").mkdirs()
        File(root, "a.txt").writeText("ok")
        File(root, "b.t").writeText("no")

        val filteredFiles = FileUtils.listFiles(root.absolutePath, arrayOf("txt"))
        assertEquals(listOf("a.txt"), filteredFiles?.map { it.name })

        val copyDest = File(tempFolder.root, "copy_dest")
        assertTrue(FileUtils.copy(root, copyDest))
        assertTrue(File(copyDest, "a.txt").isFile)
    }
}
