package io.legado.app

import io.legado.app.api.ReturnData
import io.legado.app.help.coroutine.CompositeCoroutine
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.crypto.Sign
import io.legado.app.lib.mobi.decompress.Lz77Decompressor
import io.legado.app.lib.mobi.decompress.PlainDecompressor
import io.legado.app.lib.mobi.utils.readString
import io.legado.app.lib.mobi.utils.readUInt16
import io.legado.app.lib.mobi.utils.readUInt32
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyPairGenerator

class Phase18CoverageAndBuildHardeningTest {

    @Test
    fun `mobi PlainDecompressor, Lz77Decompressor, and ByteBuffer extensions work accurately`() {
        val raw = "Hello Mobi".encodeToByteArray()
        assertArrayEquals(raw, PlainDecompressor().decompress(raw))

        // Encode:
        // - 0x02 followed by 'A', 'B' (2 literal bytes via 0x01..0x08)
        // - 0xE1 ('a' xor 0x80) -> " a" (space + char pair encoding)
        // - back-reference length=3 (0 + 3), distance=4 -> (4 shl 3) or 0 = 0x0020 -> bytes 0x80, 0x20
        val encoded = byteArrayOf(
            0x02, 'A'.code.toByte(), 'B'.code.toByte(),
            ('a'.code xor 0x80).toByte(),
            0x80.toByte(), 0x20
        )
        val decompressed = Lz77Decompressor(64).decompress(encoded).decodeToString()
        assertEquals("AB aAB ", decompressed)

        val buf = ByteBuffer.allocate(16).apply {
            put('M'.code.toByte())
            put('O'.code.toByte())
            put('B'.code.toByte())
            put('I'.code.toByte())
            putShort(0xFFFF.toShort())
            putInt(0x12345678)
        }
        assertEquals("MOBI", buf.readString(0, 4))
        assertEquals(65535, buf.readUInt16(4))
        assertEquals(0x12345678, buf.readUInt32(6))
    }

    @Test
    fun `CompositeCoroutine tracks, deletes, removes and clears lazy coroutines`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val c1 = Coroutine(scope, Dispatchers.Default, CoroutineStart.LAZY, Dispatchers.Default) { 1 }
        val c2 = Coroutine(scope, Dispatchers.Default, CoroutineStart.LAZY, Dispatchers.Default) { 2 }
        val c3 = Coroutine(scope, Dispatchers.Default, CoroutineStart.LAZY, Dispatchers.Default) { 3 }

        val composite = CompositeCoroutine(c1)
        assertEquals(1, composite.size)
        assertFalse(composite.isEmpty)

        assertTrue(composite.addAll(c2, c3))
        assertEquals(3, composite.size)

        assertTrue(composite.delete(c2))
        assertEquals(2, composite.size)
        assertFalse(c2.isCancelled)

        assertTrue(composite.remove(c1))
        assertTrue(c1.isCancelled)
        assertEquals(1, composite.size)

        composite.clear()
        assertTrue(c3.isCancelled)
        assertEquals(0, composite.size)
        assertTrue(composite.isEmpty)
    }

    @Test
    fun `Sign supports RSA key generation, signing, verification, and tamper detection`() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val pair = kpg.generateKeyPair()

        val signer = Sign("SHA256withRSA").setPrivateKey(pair.private.encoded)
        val payload = "legado-signature-payload".encodeToByteArray()
        val signature = signer.sign(payload)

        val verifier = Sign("SHA256withRSA").setPublicKey(pair.public.encoded)
        assertTrue(verifier.verify(payload, signature))
        assertFalse(verifier.verify("tampered-payload".encodeToByteArray(), signature))
    }

    @Test
    fun `ReturnData and ProGuard rules preserve error diagnostics`() {
        val rd = ReturnData()
        assertFalse(rd.isSuccess)
        rd.setData("ok")
        assertTrue(rd.isSuccess)
        assertEquals("", rd.errorMsg)
        assertEquals("ok", rd.data)
        rd.setErrorMsg("boom")
        assertFalse(rd.isSuccess)
        assertEquals("boom", rd.errorMsg)

        val proguard = projectFile("app/proguard-rules.pro")
        assertFalse(proguard.contains("public static int e(...)"))
        assertFalse(proguard.contains("public static int w(...)"))
        assertTrue(proguard.contains("public static int v(...)"))

        val gradle = projectFile("app/build.gradle")
        assertFalse(gradle.contains("javaCompileOptions"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
