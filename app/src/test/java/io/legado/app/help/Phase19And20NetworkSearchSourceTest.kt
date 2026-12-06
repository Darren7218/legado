package io.legado.app.help

import io.legado.app.data.entities.BookSource
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.http.CookieStore
import io.legado.app.help.http.decompressResponse
import io.legado.app.help.source.exploreKinds
import io.legado.app.help.source.parseExploreJsBody
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class Phase19And20NetworkSearchSourceTest {

    @Test
    fun `decompressResponse decodes deflate stream and closes without leak`() {
        val original = "Legado deflate HTTP payload 1234567890"
        val baos = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        DeflaterOutputStream(baos, deflater).use { out ->
            out.write(original.toByteArray(Charsets.UTF_8))
        }
        deflater.end()

        val request = Request.Builder().url("https://example.com/book").build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Encoding", "deflate")
            .body(baos.toByteArray().toResponseBody("text/plain".toMediaType()))
            .build()

        decompressResponse(response).use { decompressed ->
            assertNull(decompressed.header("Content-Encoding"))
            assertEquals(original, decompressed.body.string())
        }
    }

    @Test
    fun `CookieStore clearMemoryCookies purges both persistent and session cookies from RAM`() {
        CacheManager.putMemory("example.com_cookie", "token=abc")
        CacheManager.putMemory("example.com_session_cookie", "sid=xyz")
        CookieStore.cachedCookieDomains.add("example.com")

        CookieStore.clearMemoryCookies()

        assertNull(CacheManager.getFromMemory("example.com_cookie"))
        assertNull(CacheManager.getFromMemory("example.com_session_cookie"))
        assertFalse(CookieStore.cachedCookieDomains.contains("example.com"))
    }

    @Test
    fun `BookSource exploreKinds rejects unclosed js tag with NoStackTraceException instead of SIOOBE`() {
        val source = BookSource(
            bookSourceUrl = "https://example.com/unclosed",
            bookSourceName = "Unclosed JS",
            exploreUrl = "<js>['a']"
        )
        val kinds = runBlocking { source.exploreKinds() }
        assertEquals(1, kinds.size)
        assertTrue(kinds[0].title.startsWith("ERROR:"))
        assertTrue(kinds[0].url?.contains(NoStackTraceException::class.java.simpleName) == true)
        assertEquals("['a']", parseExploreJsBody("<js>['a']</js>"))
        assertThrows(NoStackTraceException::class.java) {
            parseExploreJsBody("<js>['a']")
        }
    }

    @Test
    fun `Phase 19 and 20 HTTP, security, and concurrency contracts remain intact`() {
        val backstageWebView = projectFile("app/src/main/java/io/legado/app/help/http/BackstageWebView.kt")
        val okHttpUtils = projectFile("app/src/main/java/io/legado/app/help/http/OkHttpUtils.kt")
        val backupRules = projectFile("app/src/main/res/xml/backup_rules.xml")
        val dataExtraction = projectFile("app/src/main/res/xml/data_extraction_rules.xml")
        val filePaths = projectFile("app/src/main/res/xml/file_paths.xml")
        val sharedReceiver = projectFile("app/src/main/java/io/legado/app/receiver/SharedReceiverActivity.kt")

        val sniffBlock = backstageWebView.substringAfter("private fun completeSniff(")
            .substringBefore("override fun onPageFinished(")
        assertFalse(sniffBlock.contains("executeContext = IO"))
        assertTrue(okHttpUtils.contains("block.resume(response) { _, value, _ -> value.close() }"))
        assertTrue(backupRules.contains("legado.db"))
        assertTrue(dataExtraction.contains("legado.db"))
        assertFalse(filePaths.contains("name=\"files\""))
        assertTrue(sharedReceiver.contains("callingPackage == packageName"))

        val changeCoverVm = projectFile("app/src/main/java/io/legado/app/ui/book/changecover/ChangeCoverViewModel.kt")
        val bookSourceExt = projectFile("app/src/main/java/io/legado/app/help/source/BookSourceExtensions.kt")
        val bookSourceActivity = projectFile("app/src/main/java/io/legado/app/ui/book/source/manage/BookSourceActivity.kt")
        val bookSourceVm = projectFile("app/src/main/java/io/legado/app/ui/book/source/manage/BookSourceViewModel.kt")
        val debugKt = projectFile("app/src/main/java/io/legado/app/model/Debug.kt")
        val checkService = projectFile("app/src/main/java/io/legado/app/service/CheckSourceService.kt")
        val changeSourceVm = projectFile("app/src/main/java/io/legado/app/ui/book/changesource/ChangeBookSourceViewModel.kt")
        val changeSourceDialog = projectFile("app/src/main/java/io/legado/app/ui/book/changesource/ChangeBookSourceDialog.kt")
        val changeChapterDialog = projectFile("app/src/main/java/io/legado/app/ui/book/changesource/ChangeChapterSourceDialog.kt")
        val sourceEditVm = projectFile("app/src/main/java/io/legado/app/ui/book/source/edit/BookSourceEditViewModel.kt")

        assertTrue(changeCoverVm.contains("synchronized(searchBooks)"))
        assertTrue(changeCoverVm.contains("bookUrl = \"default_cover://local\""))
        assertTrue(changeCoverVm.contains("bookUrl = \"book_cover_rule://\$coverUrl\""))
        assertTrue(changeCoverVm.contains("filter = { fName, fAuthor, _ -> fName == name && fAuthor == author }"))
        assertTrue(changeCoverVm.contains("searchPool?.close()"))
        assertTrue(changeCoverVm.contains("catch (e: CancellationException)"))

        assertTrue(bookSourceExt.contains("ConcurrentHashMap<String, Mutex>()"))
        assertTrue(bookSourceExt.contains("mutexMap.computeIfAbsent(bookSourceUrl)"))
        assertTrue(bookSourceExt.contains("if (it is CancellationException) throw it"))
        assertTrue(bookSourceExt.contains("if (succeeded) {\n            exploreKindsMap[exploreKindsKey] = kinds"))

        assertTrue(bookSourceActivity.contains("private val hostMap = ConcurrentHashMap<String, String>()"))
        assertTrue(bookSourceActivity.contains("Debug.clearDebugMessagesIfIdle()"))
        assertTrue(bookSourceVm.contains("selection: List<BookSourcePart>"))
        assertTrue(debugKt.contains("val debugMessageMap = ConcurrentHashMap<String, String>()"))
        assertTrue(checkService.contains("private val notificationLock = Any()"))
        assertTrue(changeSourceVm.contains("AtomicInteger(0)"))
        assertTrue(changeSourceVm.contains("fun refreshAsync()"))
        assertFalse(changeSourceVm.contains("getBookSourcePart(origin)!!"))
        assertTrue(changeSourceDialog.contains("viewModel.refreshAsync()"))
        assertTrue(changeChapterDialog.contains("viewModel.refreshAsync()"))
        assertTrue(sourceEditVm.contains("depth: Int = 0"))
        assertTrue(sourceEditVm.contains(".firstOrNull()"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
