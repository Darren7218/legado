package io.legado.app.lib.cronet

import androidx.annotation.Keep
import okhttp3.RequestBody
import okio.BufferedSource
import okio.Pipe
import okio.buffer
import org.chromium.net.UploadDataProvider
import org.chromium.net.UploadDataSink
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService

/**
 * 用于上传大型文件
 *
 * @property body
 * @property executorService
 */
@Keep
class LargeBodyUploadProvider(
    private val body: RequestBody,
    private val executorService: ExecutorService
) : UploadDataProvider(), AutoCloseable {
    @Volatile
    private var pipe = Pipe(BUFFER_SIZE.toLong())
    @Volatile
    private var source: BufferedSource = pipe.source.buffer()

    @Volatile
    private var filled: Boolean = false
    override fun getLength(): Long {
        return body.contentLength()
    }

    override fun read(uploadDataSink: UploadDataSink, byteBuffer: ByteBuffer) {
        if (!filled) {
            fillBuffer()
        }
        check(byteBuffer.hasRemaining()) { "Cronet passed a buffer with no bytes remaining" }
        var bytesRead = 0
        while (bytesRead == 0) {
            val read = source.read(byteBuffer)
            if (read < 0) {
                uploadDataSink.onReadSucceeded(getLength() == -1L)
                return
            }
            bytesRead += read
        }
        uploadDataSink.onReadSucceeded(false)
    }

    @Synchronized
    private fun fillBuffer() {
        if (filled) return
        filled = true
        val activePipe = pipe
        executorService.submit {
            try {
                activePipe.sink.buffer().use { writeSink ->
                    body.writeTo(writeSink)
                    writeSink.flush()
                }
            } catch (e: IOException) {
                activePipe.cancel()
                e.printStackTrace()
            }
        }
    }

    override fun rewind(p0: UploadDataSink?) {
        check(!body.isOneShot()) { "Okhttp RequestBody is OneShot" }
        synchronized(this) {
            pipe.cancel()
            runCatching { source.close() }
            pipe = Pipe(BUFFER_SIZE.toLong())
            source = pipe.source.buffer()
            filled = false
        }
        fillBuffer()
        p0?.onRewindSucceeded()
    }

    override fun close() {
        pipe.cancel()
        runCatching { source.close() }
        super.close()
    }
}