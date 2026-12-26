package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ConvertExtensionsBehavioralTest {

    @Test
    fun `formatFileSize handles zero standard units and petabyte scale without overflow`() {
        assertEquals("0", ConvertUtils.formatFileSize(0L))
        assertEquals("0", ConvertUtils.formatFileSize(-10L))
        assertEquals("512 b", ConvertUtils.formatFileSize(512L))
        assertEquals("1 kb", ConvertUtils.formatFileSize(ConvertUtils.KB))
        assertEquals("1 M", ConvertUtils.formatFileSize(ConvertUtils.MB))
        assertEquals("1 G", ConvertUtils.formatFileSize(ConvertUtils.GB))
        assertEquals("1 T", ConvertUtils.formatFileSize(ConvertUtils.GB * 1024L))

        val huge = ConvertUtils.formatFileSize(Long.MAX_VALUE)
        assertTrue("Expected TB unit cap for Long.MAX_VALUE, got $huge", huge.endsWith(" T"))
    }

    @Test
    fun `toInt byte array decodes little endian unsigned bytes`() {
        assertEquals(0x01, ConvertUtils.toInt(byteArrayOf(0x01)))
        assertEquals(0x02FF, ConvertUtils.toInt(byteArrayOf(0xFF.toByte(), 0x02)))
        assertEquals(
            0x010203FF,
            ConvertUtils.toInt(byteArrayOf(0xFF.toByte(), 0x03, 0x02, 0x01)),
        )
    }

    @Test
    fun `toInt toFloat and toString handle valid and invalid inputs`() {
        assertEquals(42, ConvertUtils.toInt("42"))
        assertEquals(-1, ConvertUtils.toInt("not-an-int"))
        assertEquals(3.5f, ConvertUtils.toFloat("3.5"), 0.0001f)
        assertEquals(-1f, ConvertUtils.toFloat("bad"), 0.0001f)
        assertEquals("a|b|c|", ConvertUtils.toString(arrayOf("a", "b", "c"), "|"))
        assertEquals("line1\nline2\n", ConvertUtils.toString(ByteArrayInputStream("line1\nline2".toByteArray())))
    }

    @Test
    fun `calculatePowerOfTwoSampleSize computes downsampling factor`() {
        assertEquals(1, calculatePowerOfTwoSampleSize(0, 100, 50, 50))
        assertEquals(1, calculatePowerOfTwoSampleSize(100, 100, 100, 100))
        assertEquals(2, calculatePowerOfTwoSampleSize(400, 400, 101, 101))
        assertEquals(4, calculatePowerOfTwoSampleSize(400, 400, 100, 100))
        assertEquals(8, calculatePowerOfTwoSampleSize(800, 800, 100, 100))
    }
}
