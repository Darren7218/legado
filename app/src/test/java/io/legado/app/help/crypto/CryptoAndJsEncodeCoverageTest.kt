package io.legado.app.help.crypto

import io.legado.app.help.JsEncodeUtils
import io.legado.app.utils.EncoderUtils
import io.legado.app.utils.MD5Utils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.KeyPairGenerator

class CryptoAndJsEncodeCoverageTest {

    private val jsEncode = object : JsEncodeUtils {}

    @Test
    fun `AsymmetricCrypto and Sign roundtrip across byte array string and stream inputs`() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.genKeyPair()
        val crypto = AsymmetricCrypto("RSA")
            .setPublicKey(pair.public.encoded)
            .setPrivateKey(pair.private.encoded)

        val secret = "legado-rsa-payload"
        val encryptedBytes = crypto.encrypt(secret.toByteArray())
        assertEquals(secret, crypto.decryptStr(encryptedBytes, usePublicKey = false))
        assertArrayEquals(secret.toByteArray(), crypto.decrypt(encryptedBytes, usePublicKey = false))

        val encryptedHex = crypto.encryptHex(secret, usePublicKey = true)
        assertEquals(secret, crypto.decryptStr(encryptedHex, usePublicKey = false))
        assertEquals(secret, String(crypto.decrypt(ByteArrayInputStream(encryptedBytes), usePublicKey = false)))

        val encryptedFromStream = crypto.encrypt(ByteArrayInputStream(secret.toByteArray()))
        assertEquals(secret, crypto.decryptStr(ByteArrayInputStream(encryptedFromStream), usePublicKey = false))
        assertTrue(crypto.encryptHex(ByteArrayInputStream(secret.toByteArray())).isNotEmpty())

        assertThrows(IllegalArgumentException::class.java) { crypto.encrypt(123) }
        assertThrows(IllegalArgumentException::class.java) { crypto.decrypt(123) }
        assertThrows(IllegalArgumentException::class.java) { crypto.decryptStr(123) }
        assertThrows(IllegalArgumentException::class.java) { crypto.encryptHex(123) }

        // Private-key encrypt -> public-key decrypt
        val privHex = crypto.encryptHex(secret, usePublicKey = false)
        assertEquals(secret, crypto.decryptStr(privHex, usePublicKey = true))

        // Invalid PEM string overload fails clearly
        assertThrows(Exception::class.java) { AsymmetricCrypto("RSA").setPublicKey("not-a-key") }
        assertThrows(Exception::class.java) { AsymmetricCrypto("RSA").setPrivateKey("not-a-key") }

        val signer = Sign("SHA256withRSA")
            .setPrivateKey(pair.private.encoded)
            .setPublicKey(pair.public.encoded)
        val payload = "signed-manifest".toByteArray()
        val sig = signer.sign(payload)
        assertTrue(signer.verify(payload, sig))
        assertFalse(signer.verify("tampered".toByteArray(), sig))
    }

    @Test
    fun `JsEncodeUtils and MD5Utils and EncoderUtils escape work on pure jvm`() {
        val md5 = jsEncode.md5Encode("abc")
        assertEquals("900150983cd24fb0d6963f7d28e17f72", md5)
        assertEquals(md5.substring(8, 24), jsEncode.md5Encode16("abc"))
        assertEquals(md5, MD5Utils.md5Encode(ByteArrayInputStream("abc".toByteArray())))

        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            jsEncode.digestHex("abc", "SHA-256")
        )
        assertEquals(64, jsEncode.HMacHex("abc", "HmacSHA256", "secret").length)

        assertNotNull(jsEncode.createAsymmetricCrypto("RSA"))
        assertNotNull(jsEncode.createSign("SHA256withRSA"))

        val aesKey = "1234567890123456"
        val aesIv = "6543210987654321"
        val aesCbc = jsEncode.createSymmetricCrypto("AES/CBC/PKCS5Padding", aesKey, aesIv)
        val cipherHex = aesCbc.encryptHex("hello world")
        assertEquals("hello world", aesCbc.decryptStr(cipherHex))

        val aesNoIv = jsEncode.createSymmetricCrypto("AES", aesKey)
        assertEquals("hello", aesNoIv.decryptStr(aesNoIv.encryptHex("hello")))
        val aesBytesNoIv = jsEncode.createSymmetricCrypto("AES", aesKey.toByteArray())
        assertEquals("bytes", aesBytesNoIv.decryptStr(aesBytesNoIv.encryptHex("bytes")))

        @Suppress("DEPRECATION")
        run {
            val hex = jsEncode.aesEncodeToString("secret-data", aesKey, "AES/CBC/PKCS5Padding", aesIv)!!
            assertEquals(
                "secret-data",
                jsEncode.aesDecodeToString(hex, aesKey, "AES/CBC/PKCS5Padding", aesIv)
            )
            val raw = jsEncode.aesEncodeToByteArray("raw-data", aesKey, "AES/ECB/PKCS5Padding", "")!!
            assertEquals(
                "raw-data",
                String(jsEncode.aesDecodeToByteArray(cn.hutool.core.util.HexUtil.encodeHexStr(raw), aesKey, "AES/ECB/PKCS5Padding", "")!!)
            )

            val desKey = "12345678"
            val desIv = "87654321"
            val desCipherHex = jsEncode.createSymmetricCrypto("DES/CBC/PKCS5Padding", desKey, desIv).encryptHex("des-msg")
            assertEquals(
                "des-msg",
                jsEncode.desDecodeToString(desCipherHex, desKey, "DES/CBC/PKCS5Padding", desIv)
            )

            val des3Key = "123456789012345678901234"
            val des3Hex = jsEncode.createSymmetricCrypto("DESede/CBC/PKCS5Padding", des3Key, desIv).encryptHex("3des-msg")
            assertEquals(
                "3des-msg",
                jsEncode.tripleDESDecodeStr(des3Hex, des3Key, "CBC", "PKCS5Padding", desIv)
            )
        }

        // EncoderUtils.escape covers ASCII alphanumeric, <16, <256, >=256
        assertEquals("abc09%0a%20%u4e2d", EncoderUtils.escape("abc09\n 中"))
    }
}
