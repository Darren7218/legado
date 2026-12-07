package io.legado.app.data

import androidx.sqlite.db.SupportSQLiteDatabase
import io.legado.app.help.glide.BlurTransformation
import io.legado.app.help.glide.OkHttpStreamFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Phase32To34ServicesUiDbTest {

    @Test
    fun `Room schema 115 drops redundant or superseded indexes and adds hot query indexes`() {
        val schemaJson = projectFile("app/schemas/io.legado.app.data.AppDatabase/115.json")
        assertTrue(schemaJson.contains("\"version\": 115"))

        listOf(
            "\"index_chapters_bookUrl\"",
            "\"index_rssReadRecords_origin\"",
        ).forEach { dropped ->
            assertFalse("Unexpected index $dropped in 115.json", schemaJson.contains(dropped))
        }

        listOf(
            "index_chapters_bookUrl_index",
            "index_searchBooks_time",
            "index_rssStars_group_starTime",
            "index_rssStars_starTime",
            "index_rssReadRecords_origin_readTime",
            "index_rssReadRecords_readTime",
            "index_rssSources_enabled_customOrder",
        ).forEach { expected ->
            assertTrue("Missing index $expected in 115.json", schemaJson.contains("\"$expected\""))
        }
    }

    @Test
    fun `migration_114_115 issues exact DROP and CREATE INDEX SQL statements`() {
        val db = mock(SupportSQLiteDatabase::class.java)
        DatabaseMigrations.migration_114_115.migrate(db)

        verify(db).execSQL("DROP INDEX IF EXISTS `index_chapters_bookUrl`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_rssReadRecords_origin`")
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_searchBooks_time` ON `searchBooks` (`time`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssStars_group_starTime` ON `rssStars` (`group`, `starTime`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssStars_starTime` ON `rssStars` (`starTime`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssReadRecords_origin_readTime` ON `rssReadRecords` (`origin`, `readTime`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssReadRecords_readTime` ON `rssReadRecords` (`readTime`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssSources_enabled_customOrder` ON `rssSources` (`enabled`, `customOrder`)"
        )
    }

    @Test
    fun `BlurTransformation implements Glide cache key equality and clamps radius`() {
        val a = BlurTransformation(8)
        val b = BlurTransformation(8)
        val c = BlurTransformation(12)
        val low = BlurTransformation(-5)
        val zero = BlurTransformation(0)
        val high = BlurTransformation(99)
        val max = BlurTransformation(25)

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertEquals(low, zero)
        assertEquals(high, max)

        fun digestOf(t: BlurTransformation): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            t.updateDiskCacheKey(md)
            return md.digest()
        }
        assertTrue(digestOf(a).contentEquals(digestOf(b)))
        assertFalse(digestOf(a).contentEquals(digestOf(c)))
    }

    @Test
    fun `OkHttpStreamFetcher failUrl cache expires by TTL and stays thread safe`() {
        OkHttpStreamFetcher.clearFailedUrlsForTest()
        try {
            val baseTime = 1_000_000L
            val url = "https://example.com/cover.jpg"
            assertFalse(OkHttpStreamFetcher.isFailedUrl(url, baseTime))

            OkHttpStreamFetcher.recordFailedUrl(url, baseTime)
            assertTrue(OkHttpStreamFetcher.isFailedUrl(url, baseTime + 1_000L))
            assertFalse(
                OkHttpStreamFetcher.isFailedUrl(url, baseTime + OkHttpStreamFetcher.FAIL_URL_TTL_MS)
            )
            assertFalse(OkHttpStreamFetcher.isFailedUrl(url, baseTime + OkHttpStreamFetcher.FAIL_URL_TTL_MS))

            val pool = Executors.newFixedThreadPool(4)
            try {
                val futures = (0 until 200).map { i ->
                    pool.submit {
                        val u = "https://example.com/$i.jpg"
                        OkHttpStreamFetcher.recordFailedUrl(u, baseTime + i)
                        OkHttpStreamFetcher.isFailedUrl(u, baseTime + i + 10)
                    }
                }
                futures.forEach { it.get(5, TimeUnit.SECONDS) }
            } finally {
                pool.shutdownNow()
            }
        } finally {
            OkHttpStreamFetcher.clearFailedUrlsForTest()
        }
    }

    @Test
    fun `Wave 11 services UI DB offload and batch DAO contracts hold`() {
        val downloadService = projectFile("app/src/main/java/io/legado/app/service/DownloadService.kt")
        val cacheService = projectFile("app/src/main/java/io/legado/app/service/CacheBookService.kt")
        val cacheBook = projectFile("app/src/main/java/io/legado/app/model/CacheBook.kt")
        val webService = projectFile("app/src/main/java/io/legado/app/service/WebService.kt")
        val webTile = projectFile("app/src/main/java/io/legado/app/service/WebTileService.kt")
        val baseAloud = projectFile("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        val rssAdapter3 = projectFile("app/src/main/java/io/legado/app/ui/rss/article/RssArticlesAdapter3.kt")
        val exploreAdapter = projectFile("app/src/main/java/io/legado/app/ui/main/explore/ExploreAdapter.kt")
        val chapterDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookChapterDao.kt")
        val autoTask = projectFile("app/src/main/java/io/legado/app/model/AutoTask.kt")
        val readBook = projectFile("app/src/main/java/io/legado/app/model/ReadBook.kt")
        val effectiveReplaces = projectFile("app/src/main/java/io/legado/app/ui/book/read/EffectiveReplacesDialog.kt")
        val sourceDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookSourceDao.kt")
        val bookDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookDao.kt")

        assertTrue(downloadService.contains("ConcurrentHashMap<Long, DownloadInfo>()"))
        assertTrue(downloadService.contains("lifecycleScope.launch(Dispatchers.IO)"))
        assertTrue(downloadService.contains("downloads.clear()"))

        assertTrue(cacheService.contains("@Volatile\n    private var downloadJob: Job? = null"))
        assertTrue(cacheService.contains("synchronized(notificationBuilder)"))
        assertTrue(cacheBook.contains("normalizeServiceThreadCount(AppConfig.threadCount)"))

        assertTrue(webService.contains("TileService.requestListeningState("))
        assertFalse(webTile.contains("override fun onStartCommand("))

        assertTrue(baseAloud.contains("wakeLockDelegate.isInitialized()"))
        assertTrue(baseAloud.contains("Glide.with(this@BaseReadAloudService).clear(target)"))
        val unregisterListener = baseAloud
            .substringAfter("private fun unregisterPhoneStateListener(")
            .substringBefore("private fun registerPhoneStateListener(")
        assertFalse(unregisterListener.contains("withReadPhoneStatePermission"))

        val aspectRatioBody = rssAdapter3
            .substringAfter("private fun getImageAspectRatio(")
            .substringBefore("private fun putImageAspectRatio(")
        assertFalse(aspectRatioBody.contains("CacheManager.getFloat(KEY_NAME + url)\n"))
        assertTrue(exploreAdapter.contains("private val cachedSources = LruCache<String, BookSource>(99)"))

        assertTrue(chapterDao.contains("fun replaceByBook(bookUrl: String, chapters: List<BookChapter>)"))
        assertTrue(autoTask.contains("ids.chunked(900).forEach { appDb.autoTaskRuleDao.deleteByIds(it) }"))
        assertTrue(readBook.contains("ids.chunked(900).flatMap { appDb.replaceRuleDao.findByIds(*it.toLongArray()) }"))
        assertTrue(readBook.contains("legacyTimes.chunked(900).forEach"))
        assertTrue(effectiveReplaces.contains("ids.toList().chunked(900).flatMap"))

        assertTrue(sourceDao.contains("fun getCheckStates(urls: List<String>)"))
        assertTrue(sourceDao.contains("fun getBookSourceParts(urls: List<String>)"))
        assertFalse(bookDao.contains("noGroupSize"))
        assertTrue(bookDao.contains("fun getCoverUrls(bookUrls: List<String>)"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
