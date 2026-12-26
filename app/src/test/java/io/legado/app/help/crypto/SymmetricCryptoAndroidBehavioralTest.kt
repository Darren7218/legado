package io.legado.app.help.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

class SymmetricCryptoAndroidBehavioralTest {

    @Test
    fun `AES encryptBase64 overloads and hex or Base64 auto-decrypt round trip`() {
        val key = "1234567890123456".toByteArray(Charsets.UTF_8)
        val crypto = SymmetricCryptoAndroid("AES/ECB/PKCS5Padding", key)
        val text = "Legado 阅读 123"
        val gbk = Charset.forName("GBK")

        val fromBytes = crypto.encryptBase64(text.toByteArray(Charsets.UTF_8))
        val fromStr = crypto.encryptBase64(text)
        val fromStrCharsetName = crypto.encryptBase64(text, "GBK")
        val fromStrCharset = crypto.encryptBase64(text, gbk)
        val fromStream = crypto.encryptBase64(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

        assertEquals(fromBytes, fromStr)
        assertEquals(fromBytes, fromStream)
        assertEquals(fromStrCharsetName, fromStrCharset)

        assertEquals(text, String(crypto.decrypt(fromBytes), Charsets.UTF_8))
        assertEquals(text, String(crypto.decrypt(fromStrCharset), gbk))

        val hexCipher = crypto.encryptHex(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, String(crypto.decrypt(hexCipher), Charsets.UTF_8))
    }

    @Test
    fun `DES encryptBase64 and decrypt round trip binary bytes`() {
        val key = "87654321".toByteArray(Charsets.US_ASCII)
        val crypto = SymmetricCryptoAndroid("DES/ECB/PKCS5Padding", key)
        val raw = byteArrayOf(0, 1, 2, 127, -128, -1)
        val encoded = crypto.encryptBase64(raw)
        assertArrayEquals(raw, crypto.decrypt(encoded))
        assertArrayEquals(raw, crypto.decrypt(crypto.encryptHex(raw)))
    }
}
