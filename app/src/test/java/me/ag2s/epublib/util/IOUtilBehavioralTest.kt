package me.ag2s.epublib.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.io.StringWriter
import java.nio.charset.StandardCharsets

class IOUtilBehavioralTest {

    @Test
    fun copiesMultiChunkStreamsConvertsCharsetsAndGuardsCalcNewNrReadSizeOverflow() {
        val data = ByteArray(25_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val copied = IOUtil.copy(ByteArrayInputStream(data), out, 4096)
        assertEquals(data.size.toLong(), copied)
        assertArrayEquals(data, out.toByteArray())
        assertArrayEquals(data, IOUtil.toByteArray(ByteArrayInputStream(data), 1024))

        val writer = StringWriter()
        IOUtil.copy(ByteArrayInputStream("中文UTF8".toByteArray(StandardCharsets.UTF_8)), writer, StandardCharsets.UTF_8)
        assertEquals("中文UTF8", writer.toString())

        val encodedBytes = IOUtil.toByteArray(StringReader("你好"), "UTF-8")
        assertEquals("你好", String(encodedBytes, StandardCharsets.UTF_8))

        assertEquals(-5, IOUtil.calcNewNrReadSize(10, -5))
        assertEquals(15, IOUtil.calcNewNrReadSize(10, 5))
        assertEquals(-1, IOUtil.calcNewNrReadSize(10, Int.MAX_VALUE - 5))
    }
}
