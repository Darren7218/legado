package io.legado.app.model.localBook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import kotlin.math.min

class TextFileStreamReadTest {

    private class ChunkedZeroSkipInputStream(
        private val data: ByteArray,
        private val maxChunkSize: Int = 3,
    ) : InputStream() {
        private var pos = 0

        override fun available(): Int = 0

        override fun skip(n: Long): Long = 0L

        override fun read(): Int {
            if (pos >= data.size) return -1
            return data[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            if (len == 0) return 0
            val count = min(min(len, maxChunkSize), data.size - pos)
            System.arraycopy(data, pos, b, off, count)
            pos += count
            return count
        }
    }

    @Test
    fun skipFullyAndReadHelpersHandleChunkedZeroSkipZeroAvailableStreams() {
        val payload = ByteArray(100) { index -> (index % 127).toByte() }

        ChunkedZeroSkipInputStream(payload, maxChunkSize = 3).use { input ->
            val skipped = skipFully(input, 25L)
            assertEquals(25L, skipped)

            val slice = ByteArray(10)
            val actualRead = readFully(input, slice)
            assertEquals(10, actualRead)
            assertArrayEquals(payload.copyOfRange(25, 35), slice)

            val rest = readUpTo(input, 50)
            assertArrayEquals(payload.copyOfRange(35, 85), rest)

            val tail = ByteArray(30)
            val eofRead = readFully(input, tail)
            assertEquals(15, eofRead)
            assertArrayEquals(payload.copyOfRange(85, 100), tail.copyOfRange(0, eofRead))
        }

        assertEquals(0L, skipFully(ChunkedZeroSkipInputStream(payload), -5L))
        assertEquals(0, readUpTo(ChunkedZeroSkipInputStream(payload), 0).size)
    }

    @Test
    fun textFileContractsAvoidAvailableAndGuardBufferBoundaries() {
        val source = projectFile("src/main/java/io/legado/app/model/localBook/TextFile.kt")
            .readText()
            .replace("\r\n", "\n")

        assertFalse(source.contains("bis.available()"))
        assertTrue(source.contains("start >= bufferEnd || end <= bufferStart"))
        assertTrue(source.contains("start < bufferStart || end > bufferEnd"))
        assertTrue(source.contains("skipFully("))
        assertTrue(source.contains("readUpTo("))
        assertTrue(source.contains("readFully("))
        assertTrue(source.contains("@Synchronized\n        fun clear()"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
