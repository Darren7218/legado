package io.legado.app.model.localBook

import io.legado.app.utils.EncodingDetect
import io.legado.app.utils.Utf8BomUtils
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.TOCReference
import me.ag2s.umdlib.tool.UmdUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.Deflater

class LocalBookFormatsDeepCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encodingDetectAndUtf8BomUtils_handleHtmlMetaBomAndGb18030Files() {
        val utf8Bytes = "第一行测试文本内容".toByteArray(Charsets.UTF_8)
        assertTrue(EncodingDetect.getEncode(utf8Bytes).isNotBlank())

        val gbFile = tempFolder.newFile("gb.txt")
        gbFile.writeBytes("第一章 山雨欲来风满楼，第二章 长风破浪会有时。".toByteArray(Charset.forName("GB18030")))
        assertTrue(EncodingDetect.getEncode(gbFile).isNotBlank())

        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Hello".toByteArray()
        assertTrue(Utf8BomUtils.hasBom(bomBytes))
        assertEquals("Hello", Utf8BomUtils.removeUTF8BOM(String(bomBytes)))
        assertArrayEquals("Hello".toByteArray(), Utf8BomUtils.removeUTF8BOM(bomBytes))

        val plainBytes = "Hello".toByteArray()
        assertFalse(Utf8BomUtils.hasBom(plainBytes))
        assertArrayEquals(plainBytes, Utf8BomUtils.removeUTF8BOM(plainBytes))
    }

    @Test
    fun epubTocNodes_flattensNestedTreeWithParentDepthAndCompleteHref() {
        val rootRes = Resource("ch1.xhtml".toByteArray(), "ch1.xhtml")
        val childRes = Resource("ch1.xhtml".toByteArray(), "ch1.xhtml")
        val childRef = TOCReference("Section 1.1", childRes, "sec1")
        val rootRef = TOCReference("Chapter 1", rootRes).apply {
            addChildSection(childRef)
        }
        val secondRef = TOCReference("Chapter 2", Resource("ch2.xhtml".toByteArray(), "ch2.xhtml"))

        val nodes = epubTocNodes(listOf(rootRef, secondRef))
        assertEquals(3, nodes.size)
        assertEquals(0, nodes[0].id)
        assertEquals(null, nodes[0].parentId)
        assertEquals(0, nodes[0].depth)
        assertEquals("Chapter 1", nodes[0].title)
        assertEquals("ch1.xhtml", nodes[0].href)

        assertEquals(1, nodes[1].id)
        assertEquals(0, nodes[1].parentId)
        assertEquals(1, nodes[1].depth)
        assertEquals("Section 1.1", nodes[1].title)
        assertEquals("ch1.xhtml#sec1", nodes[1].href)

        assertEquals(2, nodes[2].id)
        assertEquals(null, nodes[2].parentId)
        assertEquals("ch2.xhtml", nodes[2].href)
    }

    @Test
    fun umdUtils_encodesUnicodeFormatsHexAndDecompressesSafely() {
        val text = "天地玄黄"
        val bytes = UmdUtils.stringToUnicodeBytes(text)
        assertEquals(text, UmdUtils.unicodeBytesToString(bytes))
        assertEquals("", UmdUtils.unicodeBytesToString(null))
        assertThrows(NullPointerException::class.java) {
            UmdUtils.stringToUnicodeBytes(null)
        }

        assertEquals("000AFF", UmdUtils.toHex(byteArrayOf(0x00, 0x0A, 0xFF.toByte())))

        val raw = "Repeatable UMD paragraph ".repeat(10).toByteArray(Charsets.UTF_8)
        val compressed = ByteArrayOutputStream().use { out ->
            val deflater = Deflater()
            deflater.setInput(raw)
            deflater.finish()
            val buf = ByteArray(256)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            deflater.end()
            out.toByteArray()
        }
        assertArrayEquals(raw, UmdUtils.decompress(compressed))
        assertEquals(0, UmdUtils.decompress(ByteArray(0)).size)
        assertEquals(0, UmdUtils.decompress(null).size)
    }
}
