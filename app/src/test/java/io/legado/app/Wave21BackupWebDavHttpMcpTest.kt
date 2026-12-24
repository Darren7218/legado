package io.legado.app

import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.lib.webdav.normalizeWebDavUrlForCompare
import io.legado.app.lib.webdav.parseWebDavTimestamp
import io.legado.app.web.HttpServer
import io.legado.app.web.utils.resolveSafeAssetPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave21BackupWebDavHttpMcpTest {

    @Test
    fun webDavTimestampAndUrlNormalizationHandleIsoAndDavs() {
        val rfc = parseWebDavTimestamp("Tue, 15 Dec 2026 12:00:00 GMT")
        val isoZ = parseWebDavTimestamp("2026-12-15T12:00:00Z")
        val isoOffset = parseWebDavTimestamp("2026-12-15T20:00:00+08:00")
        assertTrue(rfc > 0L)
        assertEquals(rfc, isoZ)
        assertEquals(rfc, isoOffset)
        assertEquals(0L, parseWebDavTimestamp("not-a-date"))
        assertEquals(0L, parseWebDavTimestamp(""))

        assertEquals(
            normalizeWebDavUrlForCompare("davs://example.com/dav/legado/"),
            normalizeWebDavUrlForCompare("https://example.com:443/dav/legado"),
        )
        assertEquals(
            normalizeWebDavUrlForCompare("dav://example.com:80/dav/books"),
            normalizeWebDavUrlForCompare("http://example.com/dav/books/"),
        )
    }

    @Test
    fun assetsWebPathResolutionRejectsTraversalAndBackslashes() {
        assertEquals("web/index.html", resolveSafeAssetPath("web", "/index.html"))
        assertEquals("web/assets/app.js", resolveSafeAssetPath("web/", "/assets//app.js"))
        assertNull(resolveSafeAssetPath("web", "/../defaultData/bookSource.json"))
        assertNull(resolveSafeAssetPath("web", "/a/../../secret"))
        assertNull(resolveSafeAssetPath("web", "/a\\b.js"))
        assertNull(resolveSafeAssetPath("web", "/index.html\u0000.png"))
        assertNull(resolveSafeAssetPath("web", "/"))
    }

    @Test
    fun httpServerPostBodySizeValidationAndSsrfGuardsWork() {
        assertNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "1024")))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("transfer-encoding" to "chunked")))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "-1")))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "abc")))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to (100L * 1024L * 1024L).toString())))

        assertFalse(isSafeWebImageSrc("http://0x7f000001/cover.jpg"))
        assertFalse(isSafeWebImageSrc("http://127.0.0.1/cover.jpg"))
        assertFalse(isSafeWebImageSrc("http://100.64.0.1/cover.jpg"))
        assertTrue(isSafeWebImageSrc("https://cdn.example.com/cover.jpg"))
    }

    @Test
    fun wave21BackupRestoreWebDavMcpAndWebSocketContractsHold() {
        val backup = readRepoFile("app/src/main/java/io/legado/app/help/storage/Backup.kt")
        assertFalse(backup.contains("workingZipFile.absolutePath.replace(\"tmp_\", \"\")"))
        assertTrue(backup.contains("AppWebDav.backUpWebDav(zipFileName, workingZipFile.absolutePath)"))

        val restore = readRepoFile("app/src/main/java/io/legado/app/help/storage/Restore.kt")
        assertTrue(restore.contains("edit(commit = true)"))
        assertTrue(restore.contains("val bookUrlCache = hashMapOf<Pair<String, String>, String>()"))

        val webDav = readRepoFile("app/src/main/java/io/legado/app/lib/webdav/WebDav.kt")
        assertTrue(webDav.contains("response.isSuccessful || response.code == 404 -> CheckStatus.OK"))
        assertTrue(webDav.contains("MAX_ERROR_BODY_BYTES"))
        assertTrue(webDav.contains("MAX_IN_MEMORY_DOWNLOAD_BYTES"))

        val appWebDav = readRepoFile("app/src/main/java/io/legado/app/help/AppWebDav.kt")
        assertTrue(appWebDav.contains("getBookProgressByUrl(webDavFile.path)"))

        val httpServer = readRepoFile("app/src/main/java/io/legado/app/web/HttpServer.kt")
        assertTrue(httpServer.contains("val requestError = authError ?: validatePostBodySize(uri, session.headers)"))

        val mcpApp = readRepoFile("app/src/main/java/io/legado/app/web/mcp/McpApplication.kt")
        assertTrue(mcpApp.contains("MAX_MCP_REQUEST_BODY_BYTES"))

        val mcpToolServer = readRepoFile("app/src/main/java/io/legado/app/web/mcp/McpToolServer.kt")
        assertTrue(mcpToolServer.contains("val completedInTime = withTimeoutOrNull(maxWaitMs)"))

        val checkService = readRepoFile("app/src/main/java/io/legado/app/service/CheckSourceService.kt")
        assertTrue(checkService.contains("if (checkJobFinished || serviceDestroyed)"))

        val wsServer = readRepoFile("app/src/main/java/io/legado/app/web/WebSocketServer.kt")
        assertTrue(wsServer.contains("resolveAllowedCorsOrigin(origin, session.headers[\"host\"])"))

        val webService = readRepoFile("app/src/main/java/io/legado/app/service/WebService.kt")
        assertTrue(webService.contains("private val serverDispatcher = Dispatchers.IO.limitedParallelism(1)"))
        assertTrue(webService.contains("activeInstance?.acquireLocksIfNeeded()"))

        val bookController = readRepoFile("app/src/main/java/io/legado/app/api/controller/BookController.kt")
        assertTrue(bookController.contains("appDb.bookDao.getAllCoverPaths()"))
        assertTrue(bookController.contains("withTimeout(WEB_REQUEST_TIMEOUT_MS)"))
        assertFalse(bookController.contains("returnData.setErrorMsg(e.stackTraceStr)"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
            .let { File(it, relativePath) }
            .readText()
            .replace("\r\n", "\n")
    }
}
