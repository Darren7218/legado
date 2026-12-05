package io.legado.app.lib.webdav

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

class WebDavSafetyTest {

    @Test
    fun resolveWebDavHttpUrlNormalizesDavSchemesAndRejectsInvalidUrls() {
        assertEquals(
            "https://dav.example.com/root/",
            resolveWebDavHttpUrl("davs://dav.example.com/root/"),
        )
        assertEquals(
            "http://dav.example.com:8080/dav",
            resolveWebDavHttpUrl("dav://dav.example.com:8080/dav"),
        )
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            resolveWebDavHttpUrl("https://dav.jianguoyun.com/dav/"),
        )
        assertNull(resolveWebDavHttpUrl("ftp://invalid.example.com/file"))
    }

    @Test
    fun writeStreamAtomicallyReplacesFilesAndPreservesExistingOnFailure() {
        val tempRoot = Files.createTempDirectory("legado-webdav-test").toFile()
        try {
            val dest = File(tempRoot, "nested/sync.zip")
            writeStreamAtomically(ByteArrayInputStream(byteArrayOf(1, 2, 3)), dest)
            assertTrue(dest.isFile)
            assertArrayEquals(byteArrayOf(1, 2, 3), dest.readBytes())
            assertEquals(listOf("sync.zip"), dest.parentFile!!.list()?.toList())

            writeStreamAtomically(ByteArrayInputStream(byteArrayOf(7, 8, 9, 10)), dest)
            assertArrayEquals(byteArrayOf(7, 8, 9, 10), dest.readBytes())
            assertEquals(listOf("sync.zip"), dest.parentFile!!.list()?.toList())

            val failingStream = object : InputStream() {
                private var reads = 0
                override fun read(): Int {
                    if (reads++ == 0) return 42
                    throw IOException("simulated truncated stream")
                }
            }
            try {
                writeStreamAtomically(failingStream, dest)
                fail("Expected failing stream to throw IOException")
            } catch (_: IOException) {
                // Expected failure
            }
            assertArrayEquals(byteArrayOf(7, 8, 9, 10), dest.readBytes())
            assertEquals(listOf("sync.zip"), dest.parentFile!!.list()?.toList())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun webDavAndAppWebDavContractsProtectResponsesAuthAndConcurrency() {
        val webDavSource = projectFile("src/main/java/io/legado/app/lib/webdav/WebDav.kt")
            .readText()
            .replace("\r\n", "\n")
        val appWebDavSource = projectFile("src/main/java/io/legado/app/help/AppWebDav.kt")
            .readText()
            .replace("\r\n", "\n")

        assertTrue(webDavSource.contains(".use { response ->"))
        assertTrue(webDavSource.contains("firstOrNull()?.text() ?: continue"))
        assertTrue(webDavSource.contains("val requestUrl = httpUrl ?: return false"))
        assertTrue(webDavSource.contains("writeStreamAtomically(byteStream, file)"))

        assertTrue(appWebDavSource.contains("configMutex.withLock"))
        assertTrue(appWebDavSource.contains("runCatchingCancellable"))
        assertTrue(appWebDavSource.contains("@Volatile\n    var authorization:"))
        assertTrue(
            appWebDavSource
                .substringAfter("suspend fun downloadAllBookProgress()")
                .contains("currentCoroutineContext().ensureActive()")
        )
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
