package io.legado.app

import io.legado.app.help.ConcurrentRateLimiter
import io.legado.app.help.IntentData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave14PerformanceMemoryDaoTest {

    @Test
    fun `IntentData evicts oldest entries beyond MAX_ENTRIES`() {
        val insertedKeys = ArrayList<String>(IntentData.MAX_ENTRIES + 20)
        repeat(IntentData.MAX_ENTRIES + 10) { idx ->
            insertedKeys.add(IntentData.put("wave14-key-$idx", "val-$idx"))
        }
        // Eldest keys were evicted once size exceeded MAX_ENTRIES
        assertNull(IntentData.get<String>("wave14-key-0"))
        assertNull(IntentData.get<String>("wave14-key-5"))
        // Latest key is retained and removed on consume
        val lastKey = "wave14-key-${IntentData.MAX_ENTRIES + 9}"
        assertEquals("val-${IntentData.MAX_ENTRIES + 9}", IntentData.get<String>(lastKey))
        // Clean up remaining inserted keys
        insertedKeys.forEach { IntentData.get<Any>(it) }
    }

    @Test
    fun `ConcurrentRateLimiter pruneExpiredRecords evicts stale entries while keeping active ones`() {
        val now = System.currentTimeMillis()
        val staleKey = "https://stale.example.com"
        val freshKey = "https://fresh.example.com"
        ConcurrentRateLimiter.updateConcurrentRate(staleKey, "1/100")
        ConcurrentRateLimiter.updateConcurrentRate(freshKey, "1/100")
        try {
            ConcurrentRateLimiter.concurrentRecordMap[staleKey]!!.time = now - 120_000L
            ConcurrentRateLimiter.concurrentRecordMap[freshKey]!!.time = now
            ConcurrentRateLimiter.pruneExpiredRecords(now)

            assertFalse(ConcurrentRateLimiter.concurrentRecordMap.containsKey(staleKey))
            assertTrue(ConcurrentRateLimiter.concurrentRecordMap.containsKey(freshKey))
        } finally {
            ConcurrentRateLimiter.removeConcurrentRate(staleKey)
            ConcurrentRateLimiter.removeConcurrentRate(freshKey)
        }
    }

    @Test
    fun `Phase 37 main-thread IO offloading and lifecycle contracts hold`() {
        val qr = readRepoFile("app/src/main/java/io/legado/app/ui/qrcode/QrCodeActivity.kt")
        assertTrue(qr.contains("withContext(Dispatchers.IO)"))
        assertTrue(qr.contains("decodeSampledBitmap("))

        val baseBookshelf = readRepoFile("app/src/main/java/io/legado/app/ui/main/bookshelf/BaseBookshelfFragment.kt")
        val importSection = baseBookshelf.substringAfter("private val importBookshelf").substringBefore("private val exportResult")
        assertTrue(importSection.contains("withContext(Dispatchers.IO)"))

        val glideGetter = readRepoFile("app/src/main/java/io/legado/app/help/GlideImageGetter.kt")
        assertTrue(glideGetter.contains("lifecycle.coroutineScope.launch(Dispatchers.IO)"))
        assertTrue(glideGetter.contains("Looper.myLooper() == Looper.getMainLooper()"))

        val codeView = readRepoFile("app/src/main/java/io/legado/app/ui/widget/code/CodeView.kt")
        assertTrue(codeView.contains("override fun onDetachedFromWindow()"))
        assertTrue(codeView.contains("cancelHighlighterRender()"))
        assertTrue(codeView.contains("removeCallbacks(selectionVisibilityRunnable)"))

        val assoc = readRepoFile("app/src/main/java/io/legado/app/ui/association/FileAssociationActivity.kt")
        assertTrue(assoc.contains("if (handlerLazy.isInitialized())"))
        assertTrue(assoc.contains("handler.removeCallbacksAndMessages(null)"))

        val uriExt = readRepoFile("app/src/main/java/io/legado/app/utils/UriExtensions.kt")
        assertTrue(uriExt.contains("fun AppCompatActivity.readUriAsync("))
        assertTrue(uriExt.contains("fun Fragment.readUriAsync("))

        listOf(
            "app/src/main/java/io/legado/app/ui/book/info/edit/BookInfoEditActivity.kt",
            "app/src/main/java/io/legado/app/ui/book/group/GroupEditDialog.kt",
            "app/src/main/java/io/legado/app/ui/config/CoverConfigFragment.kt",
        ).forEach { path ->
            assertTrue("$path must use readUriAsync", readRepoFile(path).contains("readUriAsync("))
        }
    }

    @Test
    fun `Phase 38 cache bounds, hot-path jank, and DAO batching contracts hold`() {
        val bookHelp = readRepoFile("app/src/main/java/io/legado/app/help/book/BookHelp.kt")
        assertTrue(bookHelp.contains("epubCopyLocks.clear()"))
        assertTrue(bookHelp.contains("MAX_IMAGE_VERSIONS"))

        val processor = readRepoFile("app/src/main/java/io/legado/app/help/book/ContentProcessor.kt")
        assertTrue(processor.contains("if (processors.size > 64)"))
        assertTrue(processor.contains("pruneCleared()"))

        val explore = readRepoFile("app/src/main/java/io/legado/app/ui/main/explore/ExploreAdapter.kt")
        assertTrue(explore.contains("private val sourceKinds = LruCache<String, List<ExploreKind>>(99)"))
        assertTrue(explore.contains("sourceKinds.evictAll()"))

        val textLine = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/entities/TextLine.kt")
        assertTrue(textLine.contains("if (styledColumnCount == 0) return height"))

        val searchAdapter = readRepoFile("app/src/main/java/io/legado/app/ui/book/search/SearchAdapter.kt")
        val contentsSame = searchAdapter.substringAfter("override fun areContentsTheSame(").substringBefore("override fun getChangePayload(")
        assertFalse(contentsSame.contains("return false"))
        assertTrue(contentsSame.contains("oldItem.origins.size == newItem.origins.size"))

        val mangaAdapter = readRepoFile("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/MangaAdapter.kt")
        assertTrue(mangaAdapter.contains("PAYLOAD_COLOR_FILTER"))
        assertTrue(mangaAdapter.contains("resolveColorFilter()"))

        val gridAdapter = readRepoFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style2/BooksAdapterGrid.kt")
        assertFalse(gridAdapter.contains("holder.registerListener("))
        assertNotNull(gridAdapter)

        val bookSourceDao = readRepoFile("app/src/main/java/io/legado/app/data/dao/BookSourceDao.kt")
        assertTrue(bookSourceDao.contains("fun deleteByUrls(urls: List<String>)"))
        assertTrue(bookSourceDao.contains("fun enableByUrls(urls: List<String>, enable: Boolean)"))
        assertTrue(bookSourceDao.contains("fun enableExploreByUrls(urls: List<String>, enable: Boolean)"))
        assertTrue(bookSourceDao.contains("chunked(900)"))

        val replaceDao = readRepoFile("app/src/main/java/io/legado/app/data/dao/ReplaceRuleDao.kt")
        assertTrue(replaceDao.contains("fun enableByIds(ids: List<Long>, enable: Boolean)"))
        assertTrue(replaceDao.contains("chunked(900)"))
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
