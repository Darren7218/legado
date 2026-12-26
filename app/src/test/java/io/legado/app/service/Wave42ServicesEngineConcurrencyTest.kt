package io.legado.app.service

import io.legado.app.help.filterDeviceBackupNames
import io.legado.app.help.http.decompressResponse
import io.legado.app.help.webView.shouldStopPoolCleanupTimer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class Wave42ServicesEngineConcurrencyTest {

    private fun readRepo(path: String): String {
        val root = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .first { File(it, "settings.gradle").isFile }
        return File(root, path).readText().replace("\r\n", "\n")
    }

    @Test
    fun `decompressResponse supports both zlib-wrapped RFC9110 and raw deflate`() {
        val payload = "Legado deflate test payload 1234567890".repeat(4).toByteArray(Charsets.UTF_8)

        fun deflateBytes(nowrap: Boolean): ByteArray {
            val out = ByteArrayOutputStream()
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, nowrap)
            DeflaterOutputStream(out, deflater).use { it.write(payload) }
            deflater.end()
            return out.toByteArray()
        }

        for (nowrap in listOf(false, true)) {
            val response = Response.Builder()
                .request(Request.Builder().url("https://example.com/test").build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Encoding", "deflate")
                .body(deflateBytes(nowrap).toResponseBody("text/plain".toMediaType()))
                .build()
            val decoded = decompressResponse(response).body.bytes()
            assertEquals("Failed for nowrap=$nowrap", String(payload), String(decoded))
        }
    }

    @Test
    fun `filterDeviceBackupNames scopes cleanup to current device only`() {
        val files = listOf(
            "backup2026-12-01-Pixel9.zip",
            "backup2026-12-02-Pixel9.zip",
            "backup2026-12-02-GalaxyS25.zip",
            "backup2026-12-01.zip",
            "notes.zip",
        )
        assertEquals(
            listOf("backup2026-12-01-Pixel9.zip", "backup2026-12-02-Pixel9.zip"),
            filterDeviceBackupNames(files, "Pixel9"),
        )
        assertEquals(
            listOf("backup2026-12-01.zip"),
            filterDeviceBackupNames(files, null),
        )
    }

    @Test
    fun `shouldStopPoolCleanupTimer accounts for recycling WebViews`() {
        assertTrue(shouldStopPoolCleanupTimer(0, 0, 0))
        assertFalse(shouldStopPoolCleanupTimer(0, 0, 1))
        assertFalse(shouldStopPoolCleanupTimer(1, 0, 0))
        assertFalse(shouldStopPoolCleanupTimer(0, 1, 0))
    }

    @Test
    fun `ExportBookService guards staging cleanup and uses containsKey`() {
        val src = readRepo("app/src/main/java/io/legado/app/service/ExportBookService.kt")
        assertTrue(src.contains("if (!exportProgress.containsKey(bookUrl))"))
        assertFalse(src.contains("if (!exportProgress.contains(bookUrl))"))
        assertTrue(Regex("""if \(!installed\) \{\s*cleanupExportFile\(stagingDoc""").containsMatchIn(src))
    }

    @Test
    fun `CacheDao uses exact range prefix matching instead of LIKE wildcards`() {
        val src = readRepo("app/src/main/java/io/legado/app/data/dao/CacheDao.kt")
        assertTrue(src.contains("`key` >= 'v_' || :key || '_' and `key` < 'v_' || :key || char(96)"))
        assertFalse(src.contains("like 'v_' || :key || '_%'"))
    }
}
