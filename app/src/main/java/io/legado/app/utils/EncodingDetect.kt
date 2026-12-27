package io.legado.app.utils

import io.legado.app.lib.icu4j.CharsetDetector
import org.jsoup.Jsoup
import java.io.File
import java.nio.charset.Charset

/**
 * 自动获取文件的编码
 * */
@Suppress("MemberVisibilityCanBePrivate", "unused")
object EncodingDetect {

    private val headTagRegex = "(?i)<head(?:\\s[^>]*)?>[\\s\\S]*?</head>".toRegex()
    private val headOpenBytes = "<head>".toByteArray()
    private val headCloseBytes = "</head>".toByteArray()

    fun getHtmlEncode(bytes: ByteArray): String {
        try {
            var head: String? = null
            val startIndex = bytes.indexOf(headOpenBytes)
            if (startIndex > -1) {
                val endIndex = bytes.indexOf(headCloseBytes, startIndex)
                if (endIndex > -1) {
                    head = String(bytes.copyOfRange(startIndex, endIndex + headCloseBytes.size))
                }
            }
            val fragment = head ?: headTagRegex.find(String(bytes))?.value ?: return getEncode(bytes)
            val doc = Jsoup.parseBodyFragment(fragment)
            val metaTags = doc.getElementsByTag("meta")
            var charsetStr: String
            for (metaTag in metaTags) {
                val attrCharset = normalizeMetaCharset(metaTag.attr("charset"))
                if (attrCharset != null) {
                    return attrCharset
                }
                val httpEquiv = metaTag.attr("http-equiv")
                if (httpEquiv.equals("content-type", true)) {
                    val content = metaTag.attr("content")
                    val idx = content.indexOf("charset=", ignoreCase = true)
                    val candidate = when {
                        idx > -1 -> content.substring(idx + "charset=".length)
                        ';' in content -> content.substringAfter(";")
                        else -> ""
                    }
                    val normalized = normalizeMetaCharset(candidate)
                    if (normalized != null) {
                        return normalized
                    }
                }
            }
        } catch (ignored: Exception) {
        }
        return getEncode(bytes)
    }

    private fun normalizeMetaCharset(raw: String?): String? {
        val cleaned = raw
            ?.substringBefore(';')
            ?.trim()
            ?.trim('"', '\'')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return if (runCatching { Charset.isSupported(cleaned) }.getOrDefault(false)) {
            cleaned
        } else {
            null
        }
    }

    fun getEncode(bytes: ByteArray): String {
        val match = CharsetDetector().setText(bytes).detect()
        return match?.name ?: "UTF-8"
    }

    /**
     * 得到文件的编码
     */
    fun getEncode(filePath: String): String {
        return getEncode(File(filePath))
    }

    /**
     * 得到文件的编码
     */
    fun getEncode(file: File): String {
        val tempByte = getFileBytes(file)
        if (tempByte.isEmpty()) {
            return "UTF-8"
        }
        return getEncode(tempByte)
    }

    private fun getFileBytes(file: File): ByteArray {
        val byteArray = ByteArray(8000)
        var pos = 0
        try {
            file.inputStream().buffered().use {
                while (pos < byteArray.size) {
                    val n = it.read(byteArray, pos, byteArray.size - pos)
                    if (n == -1) {
                        break
                    }
                    pos += n
                }
            }
        } catch (e: Exception) {
            System.err.println("Error: $e")
        }
        return byteArray.copyOf(pos)
    }
}