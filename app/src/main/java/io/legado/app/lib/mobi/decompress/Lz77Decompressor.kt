package io.legado.app.lib.mobi.decompress

import androidx.core.util.Pools.SynchronizedPool

class Lz77Decompressor(private val textRecordSize: Int) : Decompressor {

    val pool = SynchronizedPool<ByteArray>(2)

    override fun decompress(data: ByteArray): ByteArray {
        val initialCapacity = textRecordSize.coerceAtLeast(4096)
        val maxOutputSize = maxOf(textRecordSize * 4, 65536)
        var out = pool.acquire() ?: ByteArray(initialCapacity)
        var o = 0

        fun ensureCapacity(needed: Int) {
            if (needed <= out.size) return
            if (needed > maxOutputSize) {
                throw IllegalStateException("LZ77 output exceeds limit: $needed > $maxOutputSize")
            }
            val grown = maxOf(out.size * 2, needed).coerceAtMost(maxOutputSize)
            out = out.copyOf(grown)
        }

        try {
            var i = 0
            while (i < data.size) {
                var c = data[i++].toInt() and 0x00FF
                if (c in 0x01..0x08) {
                    val count = minOf(c, data.size - i)
                    ensureCapacity(o + count)
                    var j = 0
                    while (j < count) {
                        out[o++] = data[i + j]
                        j++
                    }
                    i += c
                } else if (c <= 0x7f) {
                    ensureCapacity(o + 1)
                    out[o++] = c.toByte()
                } else if (c >= 0xC0) {
                    ensureCapacity(o + 2)
                    out[o++] = ' '.code.toByte()
                    out[o++] = (c xor 0x80).toByte()
                } else {
                    if (i < data.size) {
                        c = c shl 8 or (data[i++].toInt() and 0xFF)
                        val length = (c and 0x0007) + 3
                        val location = (c shr 3) and 0x7FF

                        if (location in 1..o) {
                            ensureCapacity(o + length)
                            for (j in 0 until length) {
                                val idx = o - location
                                out[o++] = out[idx]
                            }
                        }
                    }
                }
            }

            return out.copyOf(o)
        } finally {
            if (out.size == textRecordSize) {
                pool.release(out)
            }
        }
    }

}
