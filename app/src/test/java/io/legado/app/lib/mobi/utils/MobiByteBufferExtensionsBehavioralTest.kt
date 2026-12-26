package io.legado.app.lib.mobi.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MobiByteBufferExtensionsBehavioralTest {

    @Test
    fun `unsigned reads byte arrays int arrays and strings decode big endian values accurately`() {
        val buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        buf.put(0xFE.toByte())
        buf.put(0x81.toByte())
        buf.putShort(0xFFF0.toShort())
        buf.putInt(0x01020304)
        buf.putLong(0x0102030405060708L)
        buf.put("你好".toByteArray(Charsets.UTF_8))
        buf.flip()

        assertEquals(0xFE, buf.readUInt8(0))
        assertEquals(0x81, buf.readUInt8())
        assertEquals(0xFFF0, buf.readUInt16(2))
        assertArrayEquals(intArrayOf(0xFFF0), buf.readUInt16Array(2, 1))
        assertEquals(0x01020304, buf.readUInt32(4))
        assertArrayEquals(intArrayOf(0x01020304), buf.readIntArray(4, 1))
        assertEquals(0x0102030405060708L, buf.readUInt64(8))
        assertEquals("你好", buf.readString(16, 6, Charsets.UTF_8))
        assertArrayEquals(byteArrayOf(0xFE.toByte(), 0x81.toByte()), buf.readByteArray(0, 2))
        buf.position(4)
        assertEquals(0x01020304, buf.readUInt32())
    }
}
