package io.legado.app.epub

import me.ag2s.epublib.util.commons.io.BOMInputStream
import me.ag2s.epublib.util.commons.io.ByteOrderMark
import me.ag2s.epublib.util.commons.io.XmlStreamReader
import me.ag2s.epublib.util.commons.io.XmlStreamReaderException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class BOMAndXmlStreamReaderBehavioralTest {

    @Test
    fun bomInputStreamPrioritizesLongestBomRespectsIncludeAndMarkReset() {
        val utf32Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00, 'Z'.code.toByte())
        BOMInputStream(
            ByteArrayInputStream(utf32Le),
            false,
            ByteOrderMark.UTF_16LE,
            ByteOrderMark.UTF_32LE,
        ).use { stream ->
            assertEquals(ByteOrderMark.UTF_32LE, stream.bom)
            assertTrue(stream.hasBOM(ByteOrderMark.UTF_32LE))
            assertFalse(stream.hasBOM(ByteOrderMark.UTF_16LE))
            stream.mark(10)
            assertEquals('Z'.code, stream.read())
            stream.reset()
            assertEquals('Z'.code, stream.read())
        }

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 'A'.code.toByte())
        BOMInputStream(ByteArrayInputStream(utf8Bom), true).use { stream ->
            assertEquals(ByteOrderMark.UTF_8, stream.bom)
            assertEquals(0xEF, stream.read())
            assertEquals(0xBB, stream.read())
            assertEquals(0xBF, stream.read())
            assertEquals('A'.code, stream.read())
        }
    }

    @Test
    fun xmlStreamReaderDetectsEncodingAndDistinguishesStrictVsLenientMismatch() {
        val xmlBytes = """<?xml version="1.0" encoding="UTF-8"?><root>hi</root>""".toByteArray(StandardCharsets.UTF_8)
        XmlStreamReader(ByteArrayInputStream(xmlBytes)).use { reader ->
            assertEquals("UTF-8", reader.encoding)
            assertTrue(reader.readText().contains("<root>hi</root>"))
        }

        val utf16LeWithMismatchProlog = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            """<?xml version="1.0" encoding="ISO-8859-1"?><r/>""".toByteArray(StandardCharsets.UTF_16LE)
        assertThrows(XmlStreamReaderException::class.java) {
            XmlStreamReader(ByteArrayInputStream(utf16LeWithMismatchProlog), false)
        }
        XmlStreamReader(ByteArrayInputStream(utf16LeWithMismatchProlog), true).use { reader ->
            assertEquals("ISO-8859-1", reader.encoding)
        }
    }
}
