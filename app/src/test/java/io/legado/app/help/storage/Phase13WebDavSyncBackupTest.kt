package io.legado.app.help.storage

import io.legado.app.help.encodeWebDavPathSegment
import io.legado.app.help.progressDisplayName
import io.legado.app.lib.webdav.resolveWebDavHttpUrl
import io.legado.app.lib.webdav.shouldForwardWebDavAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.SAXParseException
import java.io.File
import java.net.URL
import java.nio.file.Files

class Phase13WebDavSyncBackupTest {

    @Test
    fun `PreferenceSnapshot XML round-trip preserves all types and rejects XXE`() {
        val tempDir = Files.createTempDirectory("pref-snapshot").toFile()
        try {
            val file = File(tempDir, "config.xml")
            val values = linkedMapOf<String, Any?>(
                "str" to "A & B <tag> \"quote\" 'single'",
                "intVal" to 42,
                "longVal" to 9876543210L,
                "floatVal" to 1.5f,
                "boolVal" to true,
                "setVal" to linkedSetOf("alpha", "beta & gamma"),
            )
            writePreferenceMapToXml(file, values)
            val parsed = readPreferenceMapFromXml(file)
            assertNotNull(parsed)
            assertEquals("A & B <tag> \"quote\" 'single'", parsed!!["str"])
            assertEquals(42, parsed["intVal"])
            assertEquals(9876543210L, parsed["longVal"])
            assertEquals(1.5f, parsed["floatVal"])
            assertEquals(true, parsed["boolVal"])
            assertEquals(linkedSetOf("alpha", "beta & gamma"), parsed["setVal"])

            val xxeFile = File(tempDir, "xxe.xml").apply {
                writeText(
                    """
                    <?xml version="1.0"?>
                    <!DOCTYPE map [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
                    <map><string name="k">&secret;</string></map>
                    """.trimIndent()
                )
            }
            assertThrows(SAXParseException::class.java) {
                readPreferenceMapFromXml(xxeFile)
            }
            assertNull(readPreferenceMapFromXml(File(tempDir, "missing.xml")))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `shouldForwardWebDavAuth blocks scheme downgrade, port mismatch, and cross-host forwarding`() {
        val httpsOrigin = URL("https://dav.example.com/root/")
        assertTrue(shouldForwardWebDavAuth(httpsOrigin, "https", "dav.example.com", 443))
        assertTrue(shouldForwardWebDavAuth(httpsOrigin, "HTTPS", "DAV.EXAMPLE.COM", 443))
        assertFalse(shouldForwardWebDavAuth(httpsOrigin, "http", "dav.example.com", 80))
        assertFalse(shouldForwardWebDavAuth(httpsOrigin, "https", "dav.example.com", 8443))
        assertFalse(shouldForwardWebDavAuth(httpsOrigin, "https", "evil.example.com", 443))

        val ipv6Origin = URL(resolveWebDavHttpUrl("dav://[::1]:8080/dav/")!!)
        assertTrue(shouldForwardWebDavAuth(ipv6Origin, "http", "::1", 8080))
        assertFalse(shouldForwardWebDavAuth(ipv6Origin, "http", "::1", 9090))
    }

    @Test
    fun `progressDisplayName and encodeWebDavPathSegment align decoded lookup with encoded upload URL`() {
        val displayName = progressDisplayName("Book #1 & Co", "Jane (Doe)")
        val encoded = encodeWebDavPathSegment(displayName)
        assertTrue(displayName.contains(" "))
        assertTrue(displayName.contains("#"))
        assertTrue(displayName.endsWith(".json"))
        assertFalse(encoded.contains(" "))
        assertFalse(encoded.contains("#"))
        assertTrue(encoded.contains("%20"))
        assertTrue(encoded.contains("%23"))
        assertTrue(encoded.contains("%26"))
        assertTrue(encoded.endsWith(".json"))
    }

    @Test
    fun `WebDav, AppWebDav, RemoteBookWebDav and Restore hardening contracts remain intact`() {
        val webDav = projectFile("app/src/main/java/io/legado/app/lib/webdav/WebDav.kt")
        val appWebDav = projectFile("app/src/main/java/io/legado/app/help/AppWebDav.kt")
        val remoteBookWebDav = projectFile("app/src/main/java/io/legado/app/model/remote/RemoteBookWebDav.kt")
        val restore = projectFile("app/src/main/java/io/legado/app/help/storage/Restore.kt")
        val backup = projectFile("app/src/main/java/io/legado/app/help/storage/Backup.kt")
        val prefSnapshot = projectFile("app/src/main/java/io/legado/app/help/storage/PreferenceSnapshot.kt")

        assertTrue(webDav.contains("private val url: URL? = httpUrl?.let { kotlin.runCatching { URL(it) }.getOrNull() }"))
        assertTrue(webDav.contains("shouldForwardWebDavAuth("))
        assertTrue(webDav.contains("\"application/xml; charset=utf-8\""))
        assertTrue(webDav.contains("NetworkUtils.getAbsoluteURL(baseUrl, href)"))
        assertTrue(webDav.contains(".getOrDefault(false)"))

        assertFalse(appWebDav.substringAfter("init {").substringBefore("private val rootWebDavUrl").contains("runBlocking"))
        assertTrue(appWebDav.contains("book.syncTime = System.currentTimeMillis()\n            book.update()"))
        assertTrue(appWebDav.contains("map[progressDisplayName(book.name, book.author)]"))

        assertFalse(remoteBookWebDav.contains("runBlocking"))
        assertTrue(remoteBookWebDav.contains("appDb.bookDao.localBookFileNames"))
        assertTrue(remoteBookWebDav.contains("UrlUtil.replaceReservedChar(fileName)"))

        val restoreFn = restore.substringAfter("suspend fun restore(").substringBefore("suspend fun restoreOrThrow")
        assertTrue(restoreFn.contains("withContext(IO)"))
        assertTrue(restoreFn.contains("runCatchingCancellable"))
        assertTrue(restore.contains("copyFileAtomically("))
        assertFalse(restore.contains("FileUtils.delete(ThemeConfig.configFilePath)"))
        assertFalse(restore.contains("FileUtils.delete(ReadBookConfig.configFilePath)"))

        assertTrue(backup.contains("backupOldDoc"))
        assertFalse(prefSnapshot.contains("Context.getSharedPreferences"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
