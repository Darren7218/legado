package io.legado.app.security

import io.legado.app.api.controller.ReplaceRuleController
import io.legado.app.api.controller.isAllowedCoverPath
import io.legado.app.help.resolveDownloadCacheFile
import io.legado.app.web.sanitizeCorsOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Phase10SecurityAndWebApiTest {

    @Test
    fun `sanitizeCorsOrigin accepts valid http and https origins and rejects unsafe ones`() {
        assertEquals("http://localhost:1122", sanitizeCorsOrigin("http://localhost:1122"))
        assertEquals("https://reader.example.com", sanitizeCorsOrigin("https://reader.example.com"))
        assertNull(sanitizeCorsOrigin(null))
        assertNull(sanitizeCorsOrigin("   "))
        assertNull(sanitizeCorsOrigin("https://evil.example\r\nX-Injected: 1"))
        assertNull(sanitizeCorsOrigin("javascript:alert(1)"))
        assertNull(sanitizeCorsOrigin("https://user:pass@evil.example"))
        assertNull(sanitizeCorsOrigin("https://evil.example/path"))
        assertNull(sanitizeCorsOrigin("https://evil.example?a=1"))
        assertNull(sanitizeCorsOrigin("https://evil.example#frag"))
    }

    @Test
    fun `resolveDownloadCacheFile blocks traversal and normalizes extensions`() {
        val cacheDir = Files.createTempDirectory("js-download-cache").toFile()
        try {
            val normal = resolveDownloadCacheFile(cacheDir, "https://example.com/a.zip", "zip")
            assertTrue(normal.canonicalFile.toPath().startsWith(cacheDir.canonicalFile.toPath()))
            assertTrue(normal.name.endsWith(".zip"))

            val traversal = resolveDownloadCacheFile(
                cacheDir,
                "https://example.com/evil",
                "../../databases/legado.db",
            )
            assertTrue(traversal.canonicalFile.toPath().startsWith(cacheDir.canonicalFile.toPath()))
            assertEquals(cacheDir.canonicalFile, traversal.parentFile?.canonicalFile)
            assertTrue(traversal.name.endsWith(".ext"))

            val oversized = resolveDownloadCacheFile(
                cacheDir,
                "https://example.com/bigext",
                "toolongextension12345",
            )
            assertTrue(oversized.name.endsWith(".ext"))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `isAllowedCoverPath allows only known bookshelf cover paths`() {
        val known = listOf(
            "https://cdn.example/cover.jpg",
            "/storage/emulated/0/Legado/cover.png",
        )
        assertTrue(isAllowedCoverPath("https://cdn.example/cover.jpg", known))
        assertTrue(isAllowedCoverPath(" /storage/emulated/0/Legado/cover.png ", known))
        assertFalse(isAllowedCoverPath(null, known))
        assertFalse(isAllowedCoverPath("   ", known))
        assertFalse(isAllowedCoverPath("http://127.0.0.1:8080/internal", known))
        assertFalse(isAllowedCoverPath("/data/data/io.legado.app/files/secret.png", known))
    }

    @Test
    fun `ReplaceRuleController testRule returns error on empty pattern or non-string text`() {
        val emptyPattern = ReplaceRuleController.testRule(
            """{"rule":{"name":"r","pattern":"","replacement":"x"},"text":"abc"}"""
        )
        assertFalse(emptyPattern.isSuccess)
        assertEquals("替换规则不能为空", emptyPattern.errorMsg)

        val missingText = ReplaceRuleController.testRule(
            """{"rule":{"name":"r","pattern":"a","replacement":"x"}}"""
        )
        assertFalse(missingText.isSuccess)
        assertEquals("测试文本不能为空", missingText.errorMsg)

        val nonStringText = ReplaceRuleController.testRule(
            """{"rule":{"name":"r","pattern":"a","replacement":"x"},"text":123}"""
        )
        assertFalse(nonStringText.isSuccess)
        assertEquals("测试文本不能为空", nonStringText.errorMsg)
    }

    @Test
    fun `security and web API source contracts remain intact`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml")
        val provider = projectFile("app/src/main/java/io/legado/app/api/ReaderProvider.kt")
        val bookController = projectFile(
            "app/src/main/java/io/legado/app/api/controller/BookController.kt"
        )
        val searchWs = projectFile(
            "app/src/main/java/io/legado/app/web/socket/BookSearchWebSocket.kt"
        )

        assertTrue(manifest.contains("android:name=\"\${applicationId}.permission.READER_PROVIDER\""))
        assertTrue(manifest.contains("android:protectionLevel=\"signature\""))
        assertTrue(manifest.contains("android:permission=\"\${applicationId}.permission.READER_PROVIDER\""))
        assertFalse(manifest.contains("ExportedContentProvider"))

        assertTrue(provider.contains("isCallerAuthorized()"))
        assertTrue(provider.contains("requireAuthorizedCaller()"))
        assertTrue(provider.contains("Binder.getCallingUid() == Process.myUid()"))

        val getContentBody = bookController.substringAfter("fun getBookContent(")
        assertTrue(getContentBody.indexOf("appDb.bookDao.getBook(bookUrl)") < getContentBody.indexOf("runBlocking {"))
        assertTrue(bookController.contains("synchronized(defaultCoverCache)"))
        assertTrue(bookController.contains(".toIntOrNull()?.coerceIn(1, 4096)"))

        assertTrue(searchWs.contains("AtomicBoolean(false)"))
        assertTrue(searchWs.contains("requestReceived.compareAndSet(false, true)"))
        assertTrue(searchWs.contains("catch (e: CancellationException)"))
        assertTrue(searchWs.substringAfter("override fun onException(").substringBefore("override fun").contains("cancel()"))
        assertTrue(searchWs.contains("IO.limitedParallelism(1)"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
}
