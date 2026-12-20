package io.legado.app.lib.mobi

import android.os.ParcelFileDescriptor
import io.legado.app.lib.mobi.utils.readString
import io.legado.app.lib.mobi.utils.readUInt16
import io.legado.app.lib.mobi.utils.readUInt32
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

class PDBFile(
    private val fc: FileChannel,
    private val closeable: Closeable? = null,
) {
    constructor(pfd: ParcelFileDescriptor) : this(FileInputStream(pfd.fileDescriptor).channel, pfd)

    private val offsets: IntArray
    val name: String
    val type: String
    val creator: String
    val recordCount: Int

    init {
        try {
            var buffer = ByteBuffer.allocate(79)
            readFully(buffer, 0L)
            name = buffer.readString(0, 32)
            type = buffer.readString(60, 4)
            creator = buffer.readString(64, 4)
            recordCount = buffer.readUInt16(76)

            buffer = ByteBuffer.allocate(recordCount * 8)
            readFully(buffer, 78L)
            offsets = IntArray(recordCount) {
                buffer.readUInt32(it * 8)
            }
        } catch (t: Throwable) {
            kotlin.runCatching { close() }
            throw t
        }
    }

    private fun readFully(dst: ByteBuffer, startPosition: Long) {
        var pos = startPosition
        while (dst.hasRemaining()) {
            val read = fc.read(dst, pos)
            if (read <= 0) {
                throw java.io.EOFException("Unexpected EOF while reading PDB record at offset $pos")
            }
            pos += read
        }
    }

    fun getRecordData(index: Int): ByteBuffer {
        if (index !in 0..<recordCount) {
            throw IndexOutOfBoundsException("Record index out of bounds")
        }
        val fileSize = fc.size()
        val start = offsets[index].toLong() and 0xffffffffL
        val end = if (index + 1 < offsets.size) {
            offsets[index + 1].toLong() and 0xffffffffL
        } else {
            fileSize
        }
        val lenLong = end - start
        if (start > fileSize || end > fileSize || lenLong < 0L || lenLong > MAX_PDB_RECORD_SIZE) {
            throw IllegalStateException("Invalid PDB record bounds: start=$start end=$end fileSize=$fileSize")
        }
        val buffer = ByteBuffer.allocate(lenLong.toInt())
        readFully(buffer, start)
        buffer.flip()
        return buffer
    }

    fun close() {
        fc.close()
        closeable?.close()
    }

    companion object {
        private const val MAX_PDB_RECORD_SIZE = 64 * 1024 * 1024
    }

}
