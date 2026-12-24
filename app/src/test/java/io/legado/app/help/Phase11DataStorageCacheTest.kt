package io.legado.app.help

import io.legado.app.help.book.RefCountedMutexLock
import io.legado.app.help.book.resolveEpubCacheFile
import io.legado.app.help.storage.ImportOldData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class Phase11DataStorageCacheTest {

    @Test
    fun `resolveEpubCacheFile blocks path traversal and falls back safely`() {
        val epubDir = Files.createTempDirectory("epub-cache").toFile()
        try {
            val safe = resolveEpubCacheFile(epubDir, "novel.epub", "content://book/1")
            assertTrue(safe.name.startsWith("novel_") && safe.name.endsWith(".epub"))
            assertEquals(epubDir.canonicalFile, safe.parentFile?.canonicalFile)

            val traversal = resolveEpubCacheFile(epubDir, "../../secret/novel.epub", "content://book/2")
            assertTrue(traversal.name.startsWith("novel_") && traversal.name.endsWith(".epub"))
            assertTrue(safe.name != traversal.name)
            assertEquals(epubDir.canonicalFile, traversal.parentFile?.canonicalFile)

            val dotDot = resolveEpubCacheFile(epubDir, "..", "content://book/3")
            assertTrue(dotDot.name.endsWith(".epub"))
            assertEquals(epubDir.canonicalFile, dotDot.parentFile?.canonicalFile)

            val blank = resolveEpubCacheFile(epubDir, "   ", "content://book/4")
            assertTrue(blank.name.endsWith(".epub"))
        } finally {
            epubDir.deleteRecursively()
        }
    }

    @Test
    fun `sanitizeUploadFileName strips paths and control characters`() {
        assertEquals("backup.zip", sanitizeUploadFileName("folder/../sub/backup.zip"))
        assertEquals("rules.json", sanitizeUploadFileName("C:\\temp\\rules.json"))
        assertEquals("upload.bin", sanitizeUploadFileName(".."))
        assertEquals("upload.bin", sanitizeUploadFileName("   "))
    }

    @Test
    fun `RefCountedMutexLock serializes concurrent waiters without premature eviction`() = runBlocking {
        val lock = RefCountedMutexLock()
        val inFlight = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)

        val jobs = (1..24).map {
            async(Dispatchers.Default) {
                lock.withLock("same-image-path") {
                    val current = inFlight.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
                    delay(5)
                    inFlight.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()

        assertEquals(1, maxConcurrent.get())
        assertEquals(0, lock.activeCount())
    }

    @Test
    fun `ReplaceAnalyzer assigns zero id when missing so multiple rules do not collide`() {
        val rules = listOf(
            """{"regex":"foo","replacement":"bar","replaceSummary":"rule1","isRegex":false,"enable":true}""",
            """{"regex":"baz","replacement":"qux","replaceSummary":"rule2","isRegex":false,"enable":true}""",
            """{"regex":"abc","replacement":"def","replaceSummary":"rule3","isRegex":false,"enable":true}""",
        ).map { ReplaceAnalyzer.jsonToReplaceRule(it).getOrThrow() }

        assertEquals(3, rules.size)
        assertTrue(rules.all { it.id == 0L })
    }

    @Test
    fun `ImportOldData fixes rule prefix duplication and malformed charset url`() {
        assertEquals("-class.a##foo", ImportOldData.toNewRule("-class.a#foo"))
        assertEquals("+class.a##foo", ImportOldData.toNewRule("+class.a#foo"))
        assertEquals("https://example.com/s", ImportOldData.toNewUrls("https://example.com/s|gbk"))
        assertEquals(
            "https://example.com/s,{\n  \"charset\": \"gbk\"\n}",
            ImportOldData.toNewUrls("https://example.com/s|char=gbk")
        )
    }

    @Test
    fun `ConcurrentRateLimiter trims updates safely and supports removal`() {
        assertEquals(2 to 500, ConcurrentRateLimiter.parseConcurrentRate(" 2 / 500 "))
        assertEquals(1 to 200, ConcurrentRateLimiter.parseConcurrentRate(" 200 "))
        assertNull(ConcurrentRateLimiter.parseConcurrentRate("0"))
        assertNull(ConcurrentRateLimiter.parseConcurrentRate("0/1000"))
        assertNull(ConcurrentRateLimiter.parseConcurrentRate("-1/100"))
        assertNull(ConcurrentRateLimiter.parseConcurrentRate("  "))

        val key = "phase11-test-source"
        try {
            ConcurrentRateLimiter.updateConcurrentRate(key, " 3 / 750 ")
            val record = ConcurrentRateLimiter.concurrentRecordMap[key]!!
            assertEquals(3, record.accessLimit)
            assertEquals(750, record.interval)
        } finally {
            ConcurrentRateLimiter.removeConcurrentRate(key)
        }
        assertFalse(ConcurrentRateLimiter.concurrentRecordMap.containsKey(key))
    }

    @Test
    fun `Phase 11 persistence and cache hardening contracts remain intact`() {
        val bookHelp = projectFile("app/src/main/java/io/legado/app/help/book/BookHelp.kt")
        val directUpload = projectFile("app/src/main/java/io/legado/app/help/DirectLinkUpload.kt")
        val bookDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookDao.kt")
        val bookSourceDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookSourceDao.kt")
        val contentProcessor = projectFile("app/src/main/java/io/legado/app/help/book/ContentProcessor.kt")

        val hasImageFn = bookHelp.substringAfter("fun hasImageContent(").substringBefore("internal fun checkImage")
        assertTrue(hasImageFn.contains("NetworkUtils.getAbsoluteURL(bookChapter.url, rawSrc)"))
        assertTrue(bookHelp.contains("tempFile.renameTo(file)"))
        assertTrue(bookHelp.contains("contentSaveFence.clear()"))
        assertTrue(bookHelp.contains("contentSaveFence.clearBook(book.bookUrl)"))

        assertTrue(directUpload.contains("tempZipFile?.delete()"))
        assertTrue(directUpload.contains("appCtx.assets.open(\"defaultData\${File.separator}directLinkUpload.json\").use"))
        assertFalse(directUpload.contains("if (mFile is File) {\n            mFile.delete()"))

        assertTrue(bookDao.contains("fun upsert(book: Book)"))
        assertTrue(bookDao.contains("fun upsertPreservingCustomCoverUrl(book: Book)"))
        assertTrue(bookSourceDao.substringAfter("fun insert(vararg bookSource: BookSource)").contains("updateSources(source)"))

        assertTrue(contentProcessor.contains("!item.isEnabled || item.pattern.isEmpty()"))
        assertTrue(contentProcessor.contains("contentReplaceRules = contentReplaceRules.filter { it.isEnabled }"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
