package io.legado.app.model.localBook

import me.ag2s.epublib.util.ResourceUtil
import me.ag2s.umdlib.umd.UmdReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Wave41LocalFormatsIntegrityTest {

    @Test
    fun `findSafeChunkEnd keeps UTF-16 byte alignment when no newline is present`() {
        val oddBytes = ByteArray(7) { 0x41 }
        assertEquals(6, findSafeChunkEnd(oddBytes, oddBytes.size, Charsets.UTF_16LE))
        assertEquals(6, findSafeChunkEnd(oddBytes, oddBytes.size, Charsets.UTF_16BE))
        assertEquals(6, findSafeChunkEnd(oddBytes, oddBytes.size, Charsets.UTF_16))
        assertEquals(1, findSafeChunkEnd(ByteArray(1), 1, Charsets.UTF_16LE))
    }

    @Test
    fun `ResourceUtil decodeHref preserves literal plus and bare percent`() {
        assertEquals("chapter+1%20end.xhtml", ResourceUtil.decodeHref("chapter+1%2520end.xhtml"))
        assertEquals("a+b c.xhtml", ResourceUtil.decodeHref("a+b%20c.xhtml"))
        assertEquals("100%pure.xhtml", ResourceUtil.decodeHref("100%pure.xhtml"))
        assertEquals("中文.xhtml", ResourceUtil.decodeHref("%E4%B8%AD%E6%96%87.xhtml"))
    }

    @Test
    fun `UmdReader rejects oversized cover section without allocating huge buffer`() {
        val baos = ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0xde9a9b89.toInt()) // magic
        buf.put('#'.code.toByte())
        buf.putShort(130) // segType = cover
        buf.put(0) // segFlag
        buf.put(10) // len = 10 - 5 = 5
        buf.put(0) // cover format byte
        buf.putInt(1) // _AdditionalCheckNumber
        buf.put('$'.code.toByte())
        buf.putInt(1) // additionalCheckNumber
        buf.putInt(20 * 1024 * 1024 + 9) // 20 MiB > 16 MiB cap
        baos.write(buf.array(), 0, buf.position())

        try {
            UmdReader().read(ByteArrayInputStream(baos.toByteArray()))
            fail("Expected IOException for oversized UMD cover section")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("cover length"))
        }
    }
}
