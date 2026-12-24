package io.legado.app.lib.cronet

import androidx.annotation.Keep
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSource
import org.chromium.net.UploadDataProvider
import org.chromium.net.UploadDataSink
import java.io.IOException
import java.nio.ByteBuffer

internal fun BufferedSource.readUploadChunk(byteBuffer: ByteBuffer): Boolean {
    check(byteBuffer.hasRemaining()) { "Cronet passed a buffer with no bytes remaining" }
    var bytesRead = 0
    while (bytesRead == 0) {
        val read = read(byteBuffer)
        if (read < 0) {
            return false
        }
        bytesRead += read
    }
    return true
}

internal class BufferedBodyUploadCore(private val body: RequestBody) : AutoCloseable {
    private val buffer = Buffer()

    @Volatile
    private var filled: Boolean = false

    init {
        fillBuffer()
    }

    private fun fillBuffer() {
        try {
            buffer.clear()
            filled = true
            body.writeTo(buffer)
            buffer.flush()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    val length: Long
        get() = body.contentLength()

    fun readChunk(byteBuffer: ByteBuffer): Boolean {
        if (!filled) {
            fillBuffer()
        }
        return buffer.readUploadChunk(byteBuffer)
    }

    fun prepareRewind() {
        check(!body.isOneShot()) { "Okhttp RequestBody is oneShot" }
        filled = false
        fillBuffer()
    }

    override fun close() {
        buffer.close()
    }
}

@Keep
class BodyUploadProvider(body: RequestBody) : UploadDataProvider(), AutoCloseable {

    private val core = BufferedBodyUploadCore(body)

    @Throws(IOException::class)
    override fun getLength(): Long = core.length

    @Throws(IOException::class)
    override fun read(uploadDataSink: UploadDataSink, byteBuffer: ByteBuffer) {
        val hasMoreData = core.readChunk(byteBuffer)
        uploadDataSink.onReadSucceeded(!hasMoreData && core.length == -1L)
    }

    @Throws(IOException::class)
    override fun rewind(uploadDataSink: UploadDataSink) {
        core.prepareRewind()
        uploadDataSink.onRewindSucceeded()
    }

    @Throws(IOException::class)
    override fun close() {
        core.close()
        super.close()
    }
}
