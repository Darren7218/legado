package io.legado.app

import io.legado.app.help.ConcurrentRateLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave22CoreEngineResilienceTest {

    @Test
    fun concurrentRateLimiterUsesMonotonicClockAndParsesRates() {
        assertEquals(3 to 1000, ConcurrentRateLimiter.parseConcurrentRate("3/1000"))
        assertEquals(1 to 500, ConcurrentRateLimiter.parseConcurrentRate("500"))
        assertEquals(null, ConcurrentRateLimiter.parseConcurrentRate("0"))
        assertEquals(null, ConcurrentRateLimiter.parseConcurrentRate("-1/100"))
        val t1 = ConcurrentRateLimiter.monotonicNowMs()
        val t2 = ConcurrentRateLimiter.monotonicNowMs()
        assertTrue(t2 >= t1)
    }

    @Test
    fun wave22NetworkCachePaginationAndExecutorContractsHold() {
        val backstage = readRepoFile("app/src/main/java/io/legado/app/help/http/BackstageWebView.kt")
        assertTrue(backstage.contains("withContext(kotlinx.coroutines.Dispatchers.IO)"))
        assertTrue(backstage.contains("preloadedSource"))

        val analyzeUrl = readRepoFile("app/src/main/java/io/legado/app/model/analyzeRule/AnalyzeUrl.kt")
        assertTrue(analyzeUrl.contains("e is kotlinx.coroutines.CancellationException || !isTest"))
        assertTrue(analyzeUrl.contains("if (!response.isSuccessful)"))

        val bookHelp = readRepoFile("app/src/main/java/io/legado/app/help/book/BookHelp.kt")
        assertTrue(bookHelp.contains("private fun writeFileAtomically(targetFile: File, bytes: ByteArray)"))

        val okHttpUtils = readRepoFile("app/src/main/java/io/legado/app/help/http/OkHttpUtils.kt")
        assertTrue(okHttpUtils.contains("initialRequest.body?.isOneShot() == true"))
        assertTrue(okHttpUtils.contains("retry.coerceIn(0, 5)"))

        val httpHelper = readRepoFile("app/src/main/java/io/legado/app/help/http/HttpHelper.kt")
        assertTrue(httpHelper.contains("androidx.collection.LruCache(16)"))
        assertFalse(httpHelper.contains("if (AppConfig.addressCache.isNotEmpty())"))

        val rateLimiter = readRepoFile("app/src/main/java/io/legado/app/help/ConcurrentRateLimiter.kt")
        assertTrue(rateLimiter.contains("System.nanoTime() / 1_000_000L"))

        val cacheManager = readRepoFile("app/src/main/java/io/legado/app/help/CacheManager.kt")
        assertTrue(cacheManager.contains("is ByteArray -> value.size + 24"))
        assertTrue(cacheManager.contains("is Collection<*>"))

        val cookieStore = readRepoFile("app/src/main/java/io/legado/app/help/http/CookieStore.kt")
        assertTrue(cookieStore.contains("Array(64) { Any() }"))

        val bookContent = readRepoFile("app/src/main/java/io/legado/app/model/webBook/BookContent.kt")
        assertTrue(bookContent.contains("visitedUrls.size < 100"))
        assertTrue(bookContent.contains("baseUrl = currentRedirectUrl"))

        val bookChapterList = readRepoFile("app/src/main/java/io/legado/app/model/webBook/BookChapterList.kt")
        assertTrue(bookChapterList.contains("visitedUrls.size < 500"))
        assertTrue(bookChapterList.contains("baseUrl = currentRedirectUrl"))

        val rss = readRepoFile("app/src/main/java/io/legado/app/model/rss/Rss.kt")
        assertTrue(rss.contains("visitedUrls.size < 100"))

        val searchModel = readRepoFile("app/src/main/java/io/legado/app/model/webBook/SearchModel.kt")
        assertTrue(searchModel.contains("Dispatchers.IO.limitedParallelism("))

        val cacheBookService = readRepoFile("app/src/main/java/io/legado/app/service/CacheBookService.kt")
        assertTrue(cacheBookService.contains("tocLocks.withLock(bookUrl)"))

        val checkSourceService = readRepoFile("app/src/main/java/io/legado/app/service/CheckSourceService.kt")
        assertTrue(checkSourceService.contains("Dispatchers.IO.limitedParallelism(threadCount)"))

        val downloadService = readRepoFile("app/src/main/java/io/legado/app/service/DownloadService.kt")
        assertTrue(downloadService.contains("fileName.normalizeFileName()"))
        assertFalse(downloadService.contains("@Synchronized\n    private fun queryState()"))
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
