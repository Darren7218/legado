package io.legado.app.security

import com.script.ScriptException
import com.script.rhino.RhinoClassShutter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave29SecurityR8SubmoduleTest {

    private fun readRootFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("../$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `RhinoClassShutter blocks network, thread, and internal app packages`() {
        listOf(
            "java.net.HttpURLConnection",
            "java.net.Socket",
            "java.net.ServerSocket",
            "java.net.DatagramSocket",
            "java.lang.Thread",
            "java.util.concurrent.Executors",
            "io.legado.app.help.storage.Backup",
            "io.legado.app.web.HttpServer",
            "io.legado.app.api.controller.BookController",
        ).forEach { className ->
            assertFalse("Expected RhinoClassShutter to block $className", RhinoClassShutter.visibleToScripts(className))
        }
        assertTrue(RhinoClassShutter.visibleToScripts("java.net.URL"))
        assertTrue(RhinoClassShutter.visibleToScripts("java.lang.String"))
    }

    @Test
    fun `ScriptException message handles null message without throwing`() {
        val ex = ScriptException(null as String?)
        assertEquals("", ex.message)
    }

    @Test
    fun `JsExtensions MCP HttpServer LanBackup and modules book security contracts hold`() {
        val jsExt = readRootFile("app/src/main/java/io/legado/app/help/JsExtensions.kt")
        val downloadFn = jsExt.substringAfter("fun downloadFile(url: String)").substringBefore("fun downloadFile(content: String")
        assertTrue(downloadFn.contains("if (total > MAX_JS_FILE_BYTES)"))

        val mcpApp = readRootFile("app/src/main/java/io/legado/app/web/mcp/McpApplication.kt")
        assertTrue(mcpApp.contains("HttpHeaders.TransferEncoding"))
        assertTrue(mcpApp.contains("HttpStatusCode.LengthRequired"))

        val mcpTool = readRootFile("app/src/main/java/io/legado/app/web/mcp/McpToolServer.kt")
        assertTrue(mcpTool.contains("as? kotlinx.serialization.json.JsonPrimitive"))

        val httpServer = readRootFile("app/src/main/java/io/legado/app/web/HttpServer.kt")
        assertFalse(httpServer.contains("e.message ?: \"Internal server error\""))

        val lanBackup = readRootFile("app/src/main/java/io/legado/app/help/storage/LanBackupTransfer.kt")
        assertTrue(lanBackup.contains("URI.create("))
        assertTrue(lanBackup.contains("runCatching { input.close() }"))

        val epubSupport = readRootFile("modules/book/src/main/java/me/ag2s/epublib/epub/EpubProcessorSupport.java")
        assertTrue(epubSupport.contains("external-general-entities"))
        assertTrue(epubSupport.contains("external-parameter-entities"))
        assertTrue(epubSupport.contains("load-external-dtd"))
        assertTrue(epubSupport.contains("URI.create(systemId).toURL()"))

        val androidZip = readRootFile("modules/book/src/main/java/me/ag2s/epublib/util/zip/AndroidZipFile.java")
        assertFalse(androidZip.contains("protected void finalize()"))

        val umdReader = readRootFile("modules/book/src/main/java/me/ag2s/umdlib/umd/UmdReader.java")
        assertFalse(umdReader.contains("System.out.println"))

        val proguard = readRootFile("app/proguard-rules.pro")
        assertFalse(proguard.contains("class * extends android.view.View"))
    }
}
