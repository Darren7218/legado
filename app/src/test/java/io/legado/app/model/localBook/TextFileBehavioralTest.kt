package io.legado.app.model.localBook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream

class TextFileBehavioralTest {

    @Test
    fun stripTextBomDetectsUtf8AndUtf16Variants() {
        assertEquals(3, stripTextBom(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), Charsets.UTF_8))
        assertEquals(2, stripTextBom(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41), Charsets.UTF_16LE))
        assertEquals(2, stripTextBom(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00), Charsets.UTF_16BE))
        assertEquals(2, stripTextBom(byteArrayOf(0xFF.toByte(), 0xFE.toByte()), Charsets.UTF_16))
        assertEquals(2, stripTextBom(byteArrayOf(0xFE.toByte(), 0xFF.toByte()), Charsets.UTF_16))
        assertEquals(0, stripTextBom(byteArrayOf(0xFF.toByte(), 0xFE.toByte()), Charsets.UTF_8))
        assertEquals(0, stripTextBom(byteArrayOf(0x41), Charsets.UTF_16LE))
        assertEquals(0, stripTextBom(byteArrayOf(), Charsets.UTF_8))
    }

    @Test
    fun findSafeChunkEndPrefersNewlinesAndProtectsMultiByteSequences() {
        val utf8Lines = "hello\nworld".toByteArray(Charsets.UTF_8)
        assertEquals(6, findSafeChunkEnd(utf8Lines, utf8Lines.size, Charsets.UTF_8))

        // Trailing truncated 3-byte UTF-8 CJK character ("中" = E4 B8 AD)
        val truncated3 = byteArrayOf(0x61, 0x62, 0xE4.toByte(), 0xB8.toByte())
        assertEquals(2, findSafeChunkEnd(truncated3, truncated3.size, Charsets.UTF_8))

        // Trailing truncated 4-byte UTF-8 emoji ("😀" = F0 9F 98 80)
        val truncated4 = byteArrayOf(0x61, 0xF0.toByte(), 0x9F.toByte(), 0x98.toByte())
        assertEquals(1, findSafeChunkEnd(truncated4, truncated4.size, Charsets.UTF_8))

        // Complete 3-byte UTF-8 character stays intact
        val complete3 = byteArrayOf(0x61, 0xE4.toByte(), 0xB8.toByte(), 0xAD.toByte())
        assertEquals(4, findSafeChunkEnd(complete3, complete3.size, Charsets.UTF_8))

        // UTF-16LE / BE align to code-unit boundaries and split on matching newline pair
        val utf16Le = "A\nB".toByteArray(Charsets.UTF_16LE)
        assertEquals(4, findSafeChunkEnd(utf16Le, utf16Le.size, Charsets.UTF_16LE))
        val utf16Be = "A\nB".toByteArray(Charsets.UTF_16BE)
        assertEquals(4, findSafeChunkEnd(utf16Be, utf16Be.size, Charsets.UTF_16BE))
        // Odd length without newline backs up to even boundary
        val oddUtf16 = byteArrayOf(0x41, 0x00, 0x42, 0x00, 0x43)
        assertEquals(4, findSafeChunkEnd(oddUtf16, oddUtf16.size, Charsets.UTF_16LE))
        assertEquals(1, findSafeChunkEnd(byteArrayOf(0x41), 1, Charsets.UTF_16LE))
        assertEquals(0, findSafeChunkEnd(byteArrayOf(), 0, Charsets.UTF_8))
    }

    @Test
    fun streamHelpersHandleShortSkipsAndPartialReads() {
        val data = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
        // Simulate stream whose skip() returns 0 and read() yields at most 2 bytes
        val tricky = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun skip(n: Long): Long = 0L
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                return super.read(b, off, minOf(len, 2))
            }
        }
        assertEquals(5L, skipFully(tricky, 5L))
        assertArrayEquals("56789".toByteArray(Charsets.US_ASCII), readUpTo(tricky, 5))

        val target = ByteArray(10)
        val count = readFully(tricky, target)
        assertEquals(6, count)
        assertArrayEquals("ABCDEF".toByteArray(Charsets.US_ASCII), target.copyOf(count))
        assertEquals(0, readUpTo(ByteArrayInputStream(data), 0).size)
        assertEquals(0L, skipFully(ByteArrayInputStream(data), -3L))
    }
}
