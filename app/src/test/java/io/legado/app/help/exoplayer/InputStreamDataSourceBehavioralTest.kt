package io.legado.app.help.exoplayer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicInteger

class InputStreamDataSourceBehavioralTest {

    private fun spec(position: Long = 0L, length: Long = C.LENGTH_UNSET.toLong()): DataSpec {
        return DataSpec.Builder()
            .setUri(mock(Uri::class.java))
            .setPosition(position)
            .setLength(length)
            .build()
    }

    @Test
    fun `open skips offset reads bounded length and returns end of input`() {
        val data = "0123456789".toByteArray(Charsets.US_ASCII)
        val closeCount = AtomicInteger()
        val ds = InputStreamDataSource {
            object : FilterInputStream(ByteArrayInputStream(data)) {
                override fun close() {
                    closeCount.incrementAndGet()
                    super.close()
                }
            }
        }
        assertEquals(4L, ds.open(spec(position = 2L, length = 4L)))
        val out = ByteArray(10)
        assertEquals(0, ds.read(out, 0, 0))
        assertEquals(4, ds.read(out, 0, 10))
        assertArrayEquals("2345".toByteArray(Charsets.US_ASCII), out.copyOf(4))
        assertEquals(C.RESULT_END_OF_INPUT, ds.read(out, 0, 10))

        ds.close()
        ds.close()
        assertEquals(1, closeCount.get())
    }

    @Test
    fun `unbounded length reads until EOF cleanly`() {
        val data = "hello".toByteArray(Charsets.US_ASCII)
        val ds = InputStreamDataSource { ByteArrayInputStream(data) }
        assertEquals(C.LENGTH_UNSET.toLong(), ds.open(spec()))
        val out = ByteArray(16)
        assertEquals(5, ds.read(out, 0, out.size))
        assertArrayEquals(data, out.copyOf(5))
        assertEquals(C.RESULT_END_OF_INPUT, ds.read(out, 0, out.size))
        ds.close()
    }

    @Test
    fun `bounded read throws EOFException on premature stream end`() {
        val ds = InputStreamDataSource { ByteArrayInputStream(byteArrayOf(1, 2)) }
        ds.open(spec(position = 0L, length = 5L))
        val out = ByteArray(10)
        assertEquals(2, ds.read(out, 0, 10))
        assertThrows(EOFException::class.java) { ds.read(out, 0, 10) }
        ds.close()
        assertTrue(true)
    }
}
