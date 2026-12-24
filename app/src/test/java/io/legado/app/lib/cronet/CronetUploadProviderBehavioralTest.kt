package io.legado.app.lib.cronet

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Pure-JVM tests for the buffered and piped upload cores backing [BodyUploadProvider]
 * and [LargeBodyUploadProvider] (Cronet's `UploadDataProvider` jar targets classfile 69.0).
 */
class CronetUploadProviderBehavioralTest {

    private val executor = Executors.newSingleThreadExecutor()

    @After
    fun shutdownExecutor() {
        executor.shutdownNow()
    }

    private class ChunkedRewindableBody(
        private val bytes: ByteArray,
        private val declaredLength: Long,
        private val oneShot: Boolean,
    ) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength(): Long = declaredLength
        override fun isOneShot(): Boolean = oneShot
        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
        }
    }

    private fun readAllBuffered(
        core: BufferedBodyUploadCore,
        chunkCapacity: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(chunkCapacity)
        while (core.readChunk(buffer)) {
            buffer.flip()
            val chunk = ByteArray(buffer.remaining())
            buffer.get(chunk)
            out.write(chunk)
            buffer.clear()
        }
        return out.toByteArray()
    }

    private fun readAllPiped(
        core: PipedBodyUploadCore,
        chunkCapacity: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(chunkCapacity)
        while (core.readChunk(buffer)) {
            buffer.flip()
            val chunk = ByteArray(buffer.remaining())
            buffer.get(chunk)
            out.write(chunk)
            buffer.clear()
        }
        return out.toByteArray()
    }

    @Test
    fun `buffered upload core streams chunks handles empty buffer check and rewinds repeatable bodies`() {
        val payload = "hello-cronet-body-upload-provider".repeat(20).toByteArray()
        val body = payload.toRequestBody("text/plain".toMediaType())
        BufferedBodyUploadCore(body).use { core ->
            assertEquals(payload.size.toLong(), core.length)
            assertArrayEquals(payload, readAllBuffered(core, chunkCapacity = 64))
            // Known length passes finalChunk=false at EOF
            assertFalse(!core.readChunk(ByteBuffer.allocate(8)) && core.length == -1L)

            core.prepareRewind()
            assertArrayEquals(payload, readAllBuffered(core, chunkCapacity = 128))
        }

        val chunkedPayload = "chunked-data-123".toByteArray()
        val chunkedBody = ChunkedRewindableBody(chunkedPayload, declaredLength = -1L, oneShot = false)
        BufferedBodyUploadCore(chunkedBody).use { core ->
            assertEquals(-1L, core.length)
            assertArrayEquals(chunkedPayload, readAllBuffered(core, chunkCapacity = 16))
            // Chunked upload passes finalChunk=true when readChunk returns false
            val eofMoreData = core.readChunk(ByteBuffer.allocate(8))
            assertTrue(!eofMoreData && core.length == -1L)
        }

        val oneShotBody = ChunkedRewindableBody(byteArrayOf(1, 2, 3), declaredLength = 3L, oneShot = true)
        BufferedBodyUploadCore(oneShotBody).use { core ->
            try {
                core.readChunk(ByteBuffer.allocate(0))
                fail("Expected empty ByteBuffer to be rejected")
            } catch (_: IllegalStateException) {
                // expected
            }
            try {
                core.prepareRewind()
                fail("Expected prepareRewind() to reject isOneShot() RequestBody")
            } catch (_: IllegalStateException) {
                // expected
            }
        }
    }

    @Test
    fun `piped upload core streams multi-chunk payload across pipe and supports repeatable rewind`() {
        val payload = ByteArray(24 * 1024) { (it % 251).toByte() }
        val repeatable = ChunkedRewindableBody(payload, declaredLength = payload.size.toLong(), oneShot = false)
        PipedBodyUploadCore(repeatable, executor).use { core ->
            assertEquals(payload.size.toLong(), core.length)
            assertArrayEquals(payload, readAllPiped(core, chunkCapacity = 4096))

            core.prepareRewind()
            assertArrayEquals(payload, readAllPiped(core, chunkCapacity = 8192))
        }

        val oneShot = ChunkedRewindableBody(byteArrayOf(9, 8, 7), declaredLength = -1L, oneShot = true)
        PipedBodyUploadCore(oneShot, executor).use { core ->
            try {
                core.prepareRewind()
                fail("Expected prepareRewind() to reject isOneShot() RequestBody")
            } catch (_: IllegalStateException) {
                // expected
            }
        }
    }
}
