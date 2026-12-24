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

internal class PipedBodyUploadCore(
    private val body: RequestBody,
    private val executorService: ExecutorService,
    private val pipeCapacity: Long = BUFFER_SIZE.toLong(),
) : AutoCloseable {
    @Volatile
    private var pipe = Pipe(pipeCapacity)

    @Volatile
    private var source: BufferedSource = pipe.source.buffer()

    @Volatile
    private var filled: Boolean = false

    val length: Long
        get() = body.contentLength()

    fun readChunk(byteBuffer: ByteBuffer): Boolean {
        if (!filled) {
            fillBuffer()
        }
        return source.readUploadChunk(byteBuffer)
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

    fun prepareRewind() {
        check(!body.isOneShot()) { "Okhttp RequestBody is OneShot" }
        synchronized(this) {
            pipe.cancel()
            runCatching { source.close() }
            pipe = Pipe(pipeCapacity)
            source = pipe.source.buffer()
            filled = false
        }
        fillBuffer()
    }

    override fun close() {
        pipe.cancel()
        runCatching { source.close() }
    }
}

/**
 * 用于上传大型文件
 *
 * @property body
 * @property executorService
 */
@Keep
class LargeBodyUploadProvider(
    body: RequestBody,
    executorService: ExecutorService
) : UploadDataProvider(), AutoCloseable {

    private val core = PipedBodyUploadCore(body, executorService)

    override fun getLength(): Long = core.length

    override fun read(uploadDataSink: UploadDataSink, byteBuffer: ByteBuffer) {
        val hasMoreData = core.readChunk(byteBuffer)
        uploadDataSink.onReadSucceeded(!hasMoreData && core.length == -1L)
    }

    override fun rewind(p0: UploadDataSink?) {
        core.prepareRewind()
        p0?.onRewindSucceeded()
    }

    override fun close() {
        core.close()
        super.close()
    }
}
