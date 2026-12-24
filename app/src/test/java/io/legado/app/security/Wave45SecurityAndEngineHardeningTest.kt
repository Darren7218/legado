package io.legado.app.security

import com.script.ScriptBindings
import com.script.rhino.RhinoClassShutter
import com.script.rhino.RhinoScriptEngine
import io.legado.app.api.ReaderProviderRequestCode
import io.legado.app.api.ReaderProviderRoutes
import io.legado.app.data.entities.deriveLoginInfoKey
import io.legado.app.help.glide.progress.ProgressManager
import io.legado.app.help.http.BackstageWebView
import io.legado.app.help.http.readBoundedBytes
import io.legado.app.help.isReservedCacheKey
import io.legado.app.help.storage.BackupAES
import io.legado.app.help.storage.isSafeCoverFontPath
import io.legado.app.web.HttpServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.Socket
import java.util.concurrent.Executor

class Wave45SecurityAndEngineHardeningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `RhinoClassShutter blocks app singletons, sockets, thread factories and supertypes`() {
        val blocked = listOf(
            "io.legado.app.help.CacheManager",
            "io.legado.app.help.config.LocalConfig",
            "io.legado.app.help.source.SourceHelp",
            "io.legado.app.help.DirectLinkUpload",
            "io.legado.app.help.http.HttpLogStore",
            "io.legado.app.lib.webdav.WebDav",
            "io.legado.app.utils.compress.ZipUtils",
            "io.legado.app.utils.ArchiveUtils",
            "io.legado.app.utils.ACache",
            "javax.net.ssl.SSLSocketFactory",
            "java.util.concurrent.ThreadPoolExecutor",
            "java.util.Timer",
        )
        blocked.forEach { name ->
            assertFalse("Expected blocked: $name", RhinoClassShutter.visibleToScripts(name))
        }
        assertFalse(RhinoClassShutter.visibleToScripts(Socket::class.java))
        assertFalse(RhinoClassShutter.visibleToScripts(Executor::class.java))
        assertFalse(RhinoClassShutter.visibleToScripts(Thread("t")))
    }

    @Test
    fun `ScriptBindings seals root standard prototypes against pollution`() {
        try {
            RhinoScriptEngine.eval("Object.prototype.wave45Polluted = 123;")
        } catch (_: Throwable) {
            // Expected sealed error in Rhino
        }
        val leaked = RhinoScriptEngine.eval("({}).wave45Polluted === undefined")
        assertEquals(true, leaked)
    }

    @Test
    fun `BackupAES decrypts valid v2 empty plaintext`() {
        val aes = BackupAES("secret")
        val cipher = aes.encryptBase64("")
        assertTrue(cipher.startsWith(BackupAES.V2_PREFIX))
        assertEquals("", aes.decryptStr(cipher))
    }

    @Test
    fun `isReservedCacheKey blocks v_, infoMap_, cacheFile_ and _cookieJar`() {
        assertTrue(isReservedCacheKey("v_src_key"))
        assertTrue(isReservedCacheKey("infoMap_src"))
        assertTrue(isReservedCacheKey("cacheFile_abc_123"))
        assertTrue(isReservedCacheKey("example.com_cookieJar"))
        assertFalse(isReservedCacheKey("user_custom_key"))
    }

    @Test
    fun `deriveLoginInfoKey supports short and legacy androidId without throwing`() {
        val legacy = deriveLoginInfoKey("0123456789abcdef_extra")
        assertEquals(16, legacy.size)
        assertArrayEquals("0123456789abcdef".toByteArray(Charsets.UTF_8), legacy)

        val shortKey = deriveLoginInfoKey("null")
        assertEquals(16, shortKey.size)
        assertEquals(16, deriveLoginInfoKey("").size)
    }

    @Test
    fun `isSafeCoverFontPath enforces fontDir containment`() {
        val fontDir = tempFolder.newFolder("font")
        val validFont = File(fontDir, "cover.ttf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val outside = tempFolder.newFile("secret.db").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        assertTrue(isSafeCoverFontPath(validFont.absolutePath, fontDir))
        assertFalse(isSafeCoverFontPath(outside.absolutePath, fontDir))
        assertFalse(isSafeCoverFontPath(File(fontDir, "../secret.db").path, fontDir))
        assertFalse(isSafeCoverFontPath("", fontDir))
    }

    @Test
    fun `BackstageWebView allows only http and https schemes`() {
        assertTrue(BackstageWebView.isAllowedBackstageUrl("https://example.com/page"))
        assertTrue(BackstageWebView.isAllowedBackstageUrl("http://example.com/page"))
        assertFalse(BackstageWebView.isAllowedBackstageUrl("file:///etc/passwd"))
        assertFalse(BackstageWebView.isAllowedBackstageUrl("content://com.legado.app/secret"))
        assertFalse(BackstageWebView.isAllowedBackstageUrl("javascript:alert(1)"))
        assertFalse(BackstageWebView.isAllowedBackstageUrl(""))
    }

    @Test
    fun `readBoundedBytes closes ResponseBody when contentLength exceeds limit`() {
        var closed = false
        val body = object : ResponseBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = 1024L
            override fun source(): BufferedSource = Buffer()
            override fun close() {
                closed = true
                super.close()
            }
        }
        try {
            readBoundedBytes(body, 16L)
            fail("Expected IOException for oversized Content-Length")
        } catch (_: IOException) {
            // expected
        }
        assertTrue("ResponseBody must be closed when Content-Length exceeds limit", closed)
    }

    @Test
    fun `ProgressManager does not prematurely complete chunked downloads with unknown totalBytes`() {
        val url = "https://example.com/chunked-wave45.jpg"
        val events = mutableListOf<Pair<Boolean, Int>>()
        try {
            ProgressManager.addListener(url) { isComplete, percentage, _, _ ->
                events += isComplete to percentage
            }
            ProgressManager.LISTENER.onProgress(url, 1024L, -1L)
            assertNotNull("Listener must stay registered for chunked responses", ProgressManager.getProgressListener(url))
            assertFalse(events.last().first)
            assertEquals(0, events.last().second)

            ProgressManager.LISTENER.onProgress(url, 50L, 100L)
            assertFalse(events.last().first)
            assertEquals(50, events.last().second)

            ProgressManager.LISTENER.onProgress(url, 100L, 100L)
            assertTrue(events.last().first)
            assertEquals(100, events.last().second)
            assertEquals(null, ProgressManager.getProgressListener(url))
        } finally {
            ProgressManager.removeListener(url)
        }
    }

    @Test
    fun `ReaderProvider registers SaveBookProgress and HttpServer gates all API GET routes`() {
        assertEquals(
            ReaderProviderRequestCode.SaveBookProgress,
            ReaderProviderRoutes.requestForPath("book/progress/insert"),
        )
        assertTrue(HttpServer.PROTECTED_HTTP_LOG_READ_ROUTES.contains("/refreshToc"))
        assertTrue(HttpServer.PROTECTED_HTTP_LOG_READ_ROUTES.contains("/getBookContent"))
        assertTrue(HttpServer.PROTECTED_HTTP_LOG_READ_ROUTES.contains("/getBookshelf"))
        assertTrue(HttpServer.PROTECTED_HTTP_LOG_READ_ROUTES.contains("/getReviewDetail"))
    }
}
