package io.legado.app.utils

import java.util.Base64

/**
 * 编码工具 escape base64
 */
@Suppress("unused")
object EncoderUtils {

    private const val BASE64_DEFAULT = 0
    private const val BASE64_NO_PADDING = 1
    private const val BASE64_NO_WRAP = 2
    private const val BASE64_URL_SAFE = 8

    fun escape(src: String): String {
        val tmp = StringBuilder()
        for (char in src) {
            val charCode = char.code
            if (charCode in 48..57 || charCode in 65..90 || charCode in 97..122) {
                tmp.append(char)
                continue
            }

            val hex = charCode.toString(16)
            when {
                charCode < 256 -> tmp.append('%').append(hex.padStart(2, '0'))
                else -> tmp.append("%u").append(hex.padStart(4, '0'))
            }
        }
        return tmp.toString()
    }

    @JvmOverloads
    fun base64Decode(str: String, flags: Int = BASE64_DEFAULT): String {
        val bytes = base64DecodeToByteArray(str, flags)
        return String(bytes)
    }

    @JvmOverloads
    fun base64Encode(str: String, flags: Int = BASE64_NO_WRAP): String {
        return base64Encode(str.toByteArray(), flags)
    }

    @JvmOverloads
    fun base64Encode(bytes: ByteArray, flags: Int = BASE64_NO_WRAP): String {
        val isUrlSafe = (flags and BASE64_URL_SAFE) != 0
        val noWrap = (flags and BASE64_NO_WRAP) != 0
        val noPadding = (flags and BASE64_NO_PADDING) != 0
        var encoder = when {
            isUrlSafe -> Base64.getUrlEncoder()
            noWrap -> Base64.getEncoder()
            else -> Base64.getMimeEncoder(76, byteArrayOf('\n'.code.toByte()))
        }
        if (noPadding) {
            encoder = encoder.withoutPadding()
        }
        val encoded = encoder.encodeToString(bytes)
        return if (!isUrlSafe && !noWrap && encoded.isNotEmpty()) "$encoded\n" else encoded
    }

    @JvmOverloads
    fun base64DecodeToByteArray(str: String, flags: Int = BASE64_DEFAULT): ByteArray {
        val decoder = if ((flags and BASE64_URL_SAFE) != 0) {
            Base64.getUrlDecoder()
        } else {
            Base64.getMimeDecoder()
        }
        return decoder.decode(str)
    }

}
