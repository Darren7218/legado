package io.legado.app.security

import com.script.ScriptBindings
import com.script.rhino.RhinoClassShutter
import com.script.rhino.RhinoScriptEngine
import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.constant.AppPattern
import io.legado.app.help.book.sameTitleLineMatcher
import io.legado.app.help.resolveJsExtensionsFile
import io.legado.app.help.storage.readPreferenceMapFromXml
import io.legado.app.help.storage.writePreferenceMapToXml
import io.legado.app.help.webView.sanitizeJsBridgeId
import io.legado.app.lib.webdav.Authorization
import io.legado.app.ui.association.isSafeOnlineImportUrl
import io.legado.app.utils.compress.ZipUtils
import io.legado.app.utils.findNS
import io.legado.app.utils.findNSPrefix
import io.legado.app.web.resolveAllowedCorsOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.xml.sax.SAXParseException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Phase28And29SecurityBackupWebTest {

    @Test
    fun `RhinoClassShutter blocks CoreJS internals and sensitive classes while preserving java net URL`() {
        val blocked = listOf(
            "org.htmlunit.corejs.javascript.Context",
            "org.htmlunit.corejs.javascript.ContextFactory",
            "org.htmlunit.corejs.javascript.SecurityController",
            "org.htmlunit.corejs.javascript.ScriptRuntime",
            "org.htmlunit.corejs.javascript.DefiningClassLoader",
            "org.htmlunit.corejs.javascript.ClassCache",
            "org.htmlunit.corejs.javascript.NativeJavaTopPackage",
            "org.htmlunit.corejs.javascript.optimizer.Codegen",
            "org.htmlunit.corejs.classfile.ClassFileWriter",
            "java.net.URLConnection",
            "java.nio.channels.FileChannel",
            "java.util.zip.ZipFile",
            "java.util.jar.JarFile",
            "javax.xml.parsers.DocumentBuilderFactory",
            "cn.hutool.core.util.ObjectUtil",
            "io.legado.app.utils.FileUtils",
            "io.legado.app.help.config.AppConfig",
            "io.legado.app.help.AppWebDav",
        )
        blocked.forEach { className ->
            assertFalse("Expected $className to be blocked", RhinoClassShutter.visibleToScripts(className))
        }

        assertTrue(RhinoClassShutter.visibleToScripts("java.net.URL"))
        assertTrue(RhinoClassShutter.visibleToScripts("java.lang.String"))
        assertTrue(RhinoClassShutter.visibleToScripts(String::class.java))
        assertFalse(RhinoClassShutter.visibleToScripts(File::class.java))
    }

    @Test
    fun `RhinoScriptEngine preserves nested eval state and cancels evalSuspend on coroutine cancel`() {
        val bindings = ScriptBindings().apply {
            put("nested", java.util.function.Supplier { RhinoScriptEngine.eval("1 + 2", ScriptBindings()) })
        }
        val nestedSum = RhinoScriptEngine.eval(
            "var inner = Number(nested.get()); inner + 3",
            bindings
        )
        assertEquals(6.0, (nestedSum as Number).toDouble(), 0.001)

        runBlocking {
            val job = async(Dispatchers.Default) {
                RhinoScriptEngine.evalSuspend(
                    "while (true) { var x = 1 + 1; }",
                    ScriptBindings()
                )
            }
            delay(50)
            job.cancel()
            try {
                job.await()
                fail("Expected CancellationException when coroutine cancelled during evalSuspend")
            } catch (_: CancellationException) {
                // expected
            }
        }
    }

    @Test
    fun `resolveJsExtensionsFile allows inside cacheDir and blocks traversal and symlinks`() {
        val root = Files.createTempDirectory("js-ext-test").toFile()
        val cacheDir = File(root, "cache").apply { mkdirs() }
        val outside = File(root, "secret.txt").apply { writeText("secret") }
        try {
            val ok = resolveJsExtensionsFile(cacheDir, "sub/test.txt")
            assertTrue(ok.canonicalFile.toPath().startsWith(cacheDir.canonicalFile.toPath()))

            try {
                resolveJsExtensionsFile(cacheDir, "../secret.txt")
                fail("Expected SecurityException for parent traversal")
            } catch (_: SecurityException) {
                // expected
            }

            val symlink = File(cacheDir, "link.txt")
            val linkCreated = runCatching {
                Files.createSymbolicLink(symlink.toPath(), outside.toPath())
                true
            }.getOrDefault(false)
            if (linkCreated) {
                try {
                    resolveJsExtensionsFile(cacheDir, "link.txt")
                    fail("Expected SecurityException for symlink escape")
                } catch (_: SecurityException) {
                    // expected
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `sanitizeJsBridgeId accepts safe identifiers and rejects injection payloads`() {
        assertEquals("req_cb_1-ok", sanitizeJsBridgeId("req_cb_1-ok"))
        assertNull(sanitizeJsBridgeId("cb_1-ok"))
        assertNull(sanitizeJsBridgeId(null))
        assertNull(sanitizeJsBridgeId(""))
        assertNull(sanitizeJsBridgeId("a');alert(1);//"))
        assertNull(sanitizeJsBridgeId("id\\nline"))
        assertNull(sanitizeJsBridgeId("id\"quote"))
    }

    @Test
    fun `notReadAloudRegex and sameTitleLineMatcher run in linear time without ReDoS`() {
        val longPunctuation = ".".repeat(50_000) + "a"
        val t0 = System.nanoTime()
        assertFalse(AppPattern.notReadAloudRegex.matches(longPunctuation))
        assertTrue(AppPattern.notReadAloudRegex.matches("   ...---!!!   "))
        val t1 = System.nanoTime()
        assertTrue("notReadAloudRegex took too long: ${(t1 - t0) / 1_000_000} ms", (t1 - t0) < 500_000_000L)

        val matcher = sameTitleLineMatcher(
            "   " + " ".repeat(10_000) + "第一章 开始\n正文",
            "   ",
            "第一章 开始"
        )
        val t2 = System.nanoTime()
        assertTrue(matcher.find())
        val t3 = System.nanoTime()
        assertTrue("sameTitleLineMatcher took too long: ${(t3 - t2) / 1_000_000} ms", (t3 - t2) < 500_000_000L)
    }

    @Test
    fun `isSafeOnlineImportUrl and isSafeWebImageSrc reject unsafe schemes and internal hosts`() {
        assertTrue(isSafeOnlineImportUrl("https://example.com/source.json"))
        assertFalse(isSafeOnlineImportUrl("file:///etc/passwd"))
        assertFalse(isSafeOnlineImportUrl("javascript:alert(1)"))
        assertFalse(isSafeOnlineImportUrl("http://127.0.0.1:8080/a.json"))
        assertFalse(isSafeOnlineImportUrl("http://localhost/a.json"))
        assertFalse(isSafeOnlineImportUrl("http://169.254.169.254/latest/meta-data"))

        assertTrue(isSafeWebImageSrc("https://cdn.example.com/a.jpg"))
        assertTrue(isSafeWebImageSrc("OEBPS/Images/1.jpg"))
        assertFalse(isSafeWebImageSrc("file:///etc/passwd"))
        assertFalse(isSafeWebImageSrc("content://com.android.providers/1"))
        assertFalse(isSafeWebImageSrc("javascript:alert(1)"))
        assertFalse(isSafeWebImageSrc("//127.0.0.1/a.png"))
        assertFalse(isSafeWebImageSrc("http://127.0.0.1/a.png"))
        assertFalse(isSafeWebImageSrc("http://10.0.0.1/a.png"))
        assertFalse(isSafeWebImageSrc("http://192.168.1.1/a.png"))
        assertFalse(isSafeWebImageSrc("http://169.254.169.254/latest"))
        assertFalse(isSafeWebImageSrc("http://100.64.0.1/a.png"))
    }

    @Test
    fun `PreferenceSnapshot strips illegal control chars preserves supplementary Unicode and blocks XXE`() {
        val dir = Files.createTempDirectory("pref-snapshot-test").toFile()
        try {
            val xmlFile = File(dir, "prefs.xml")
            writePreferenceMapToXml(
                xmlFile,
                mapOf(
                    "title" to "Legado\u0000\u000B\u001F 📚 Book & <tag>",
                    "count" to 7,
                    "enabled" to true,
                )
            )
            val parsed = readPreferenceMapFromXml(xmlFile)
            assertNotNull(parsed)
            assertEquals("Legado 📚 Book & <tag>", parsed!!["title"])
            assertEquals(7, parsed["count"])
            assertEquals(true, parsed["enabled"])

            val xxeFile = File(dir, "xxe.xml")
            xxeFile.writeText(
                """<?xml version="1.0" encoding="utf-8"?>
                <!DOCTYPE map [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <map><string name="a">&xxe;</string></map>""".trimIndent()
            )
            try {
                readPreferenceMapFromXml(xxeFile)
                fail("Expected SAXParseException on DOCTYPE/ENTITY XML")
            } catch (_: SAXParseException) {
                // expected
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `JsoupExtensions findNSPrefix and findNS support prefixed and default DAV namespaces`() {
        val prefixedDoc = Jsoup.parse(
            """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href></d:response></d:multistatus>""",
            "",
            Parser.xmlParser()
        )
        val prefixes = prefixedDoc.findNSPrefix("DAV:")
        assertEquals(1, prefixedDoc.findNS("response", prefixes).size)

        val defaultNsDoc = Jsoup.parse(
            """<multistatus xmlns="DAV:"><response><href>/b</href></response></multistatus>""",
            "",
            Parser.xmlParser()
        )
        val defaultPrefixes = defaultNsDoc.findNSPrefix("DAV:")
        assertEquals(1, defaultNsDoc.findNS("response", defaultPrefixes).size)
    }

    @Test
    fun `Authorization toString redacts password and resolveAllowedCorsOrigin enforces same-host or loopback`() {
        val auth = Authorization("alice", "super-secret-password")
        val rendered = auth.toString()
        assertFalse(rendered.contains("super-secret-password"))
        assertTrue(rendered.contains("password=***"))

        assertEquals("http://localhost:1122", resolveAllowedCorsOrigin("http://localhost:1122", "192.168.1.10:1122"))
        assertEquals(
            "http://192.168.1.10:1122",
            resolveAllowedCorsOrigin("http://192.168.1.10:1122", "192.168.1.10:1122")
        )
        assertNull(resolveAllowedCorsOrigin("https://evil.example", "192.168.1.10:1122"))
    }

    @Test
    fun `ZipUtils unZipToPath rejects zip archives exceeding 10000 entries and cleans up`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            repeat(10_001) { idx ->
                zos.putNextEntry(ZipEntry("f$idx.txt"))
                zos.closeEntry()
            }
        }
        val outDir = Files.createTempDirectory("zip-cap-test").toFile()
        try {
            try {
                ZipUtils.unZipToPath(ByteArrayInputStream(baos.toByteArray()), outDir)
                fail("Expected SecurityException when exceeding 10,000 entries")
            } catch (_: SecurityException) {
                // expected
            }
            assertEquals(0, outDir.listFiles()?.size ?: 0)
        } finally {
            outDir.deleteRecursively()
        }
    }

    @Test
    fun `Wave 9 security and backup source contracts hold`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml")
        val backupConfig = projectFile("app/src/main/java/io/legado/app/help/storage/BackupConfig.kt")
        val backup = projectFile("app/src/main/java/io/legado/app/help/storage/Backup.kt")
        val webDav = projectFile("app/src/main/java/io/legado/app/lib/webdav/WebDav.kt")
        val bookController = projectFile("app/src/main/java/io/legado/app/api/controller/BookController.kt")

        val mainActivityDecl = manifest.substringAfter("android:name=\".ui.main.MainActivity\"").substringBefore("</activity>")
        assertTrue(mainActivityDecl.contains("android:exported=\"false\""))

        listOf(
            "PreferKey.jsSourceApiTokenRequired",
            "PreferKey.mcpService",
            "PreferKey.webService",
        ).forEach { key ->
            assertTrue("BackupConfig missing $key", backupConfig.contains(key))
            assertTrue("Backup missing $key", backup.contains(key))
        }

        assertFalse(webDav.contains("trustAllCerts"))
        assertFalse(webDav.contains("unsafeSslSocketFactory"))

        val getContentBody = bookController.substringAfter("fun getBookContent(").substringBefore("/**")
        assertFalse(getContentBody.contains("delay(1000)"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
}
