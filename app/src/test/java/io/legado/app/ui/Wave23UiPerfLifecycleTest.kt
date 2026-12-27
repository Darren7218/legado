package io.legado.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave23UiPerfLifecycleTest {

    private fun readSource(relPath: String): String {
        val candidates = listOf(
            File("src/main/java/$relPath"),
            File("app/src/main/java/$relPath"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText()
    }

    @Test
    fun `FontAdapter loads typefaces asynchronously with LruCache and reuses card background`() {
        val src = readSource("io/legado/app/ui/font/FontAdapter.kt")
        assertTrue(src.contains("LruCache<String, Typeface>"))
        assertTrue(src.contains("withContext(Dispatchers.IO)"))
        assertTrue(src.contains("onDetachedFromRecyclerView"))
        assertFalse(src.contains("root.setOnClickListener { callBack.onFontSelect(doc) }"))
    }

    @Test
    fun `image pickers migrate from synchronous readUri to readUriAsync`() {
        listOf(
            "io/legado/app/ui/config/ThemeConfigFragment.kt",
            "io/legado/app/ui/config/WelcomeConfigFragment.kt",
            "io/legado/app/ui/book/read/config/BgTextConfigDialog.kt",
        ).forEach { path ->
            val src = readSource(path)
            assertTrue("Expected readUriAsync in $path", src.contains("readUriAsync(uri"))
            assertFalse("Unexpected synchronous readUri(uri) in $path", src.contains("readUri(uri)"))
        }
    }

    @Test
    fun `ExploreAdapter upKindList avoids main-thread bookSourceDao fallback`() {
        val src = readSource("io/legado/app/ui/main/explore/ExploreAdapter.kt")
        assertFalse(src.contains("cachedSources[sourceUrl] ?: appDb.bookSourceDao.getBookSource(sourceUrl)"))
    }

    @Test
    fun `CoverImageView replaces 1ms busy-spin loop with OnLayoutChangeListener`() {
        val src = readSource("io/legado/app/ui/widget/image/CoverImageView.kt")
        assertTrue(src.contains("addOnLayoutChangeListener"))
        assertTrue(src.contains("clearPendingLayoutListener()"))
        assertFalse(src.contains("while (width == 0 && attempts < 2000)"))
    }

    @Test
    fun `ChapterListAdapter skips unchanged display titles and coalesces updates`() {
        val src = readSource("io/legado/app/ui/book/toc/ChapterListAdapter.kt")
        assertTrue(src.contains("if (displayTitle == item.chapter.title) return"))
        assertTrue(src.contains("pendingDisplayTitleUpdates"))
        assertTrue(src.contains("displayTitleFlushScheduled.compareAndSet(false, true)"))
    }

    @Test
    fun `ReadMenu starts WebViewActivity on main thread without Coroutine async`() {
        val src = readSource("io/legado/app/ui/book/read/ReadMenu.kt")
        assertFalse(src.contains("Coroutine.async {\n                    context.startActivity<WebViewActivity>"))
    }

    @Test
    fun `RecyclerAdapter and DiffRecyclerAdapter register listeners in onCreateViewHolder`() {
        val recyclerSrc = readSource("io/legado/app/base/adapter/RecyclerAdapter.kt")
        assertTrue(recyclerSrc.contains("override fun onDetachedFromRecyclerView"))
        assertTrue(recyclerSrc.contains("diffJob?.cancel()"))
        val recyclerCreate = recyclerSrc.substringAfter("ItemViewHolder(binding).also").substringBefore("override fun onDetachedFromRecyclerView")
        assertTrue(recyclerCreate.contains("registerListener(holder, binding)"))
        assertTrue(recyclerCreate.contains("registerItemListener(holder)"))

        val diffSrc = readSource("io/legado/app/base/adapter/DiffRecyclerAdapter.kt")
        val diffCreate = diffSrc.substringAfter("override fun onCreateViewHolder").substringBefore("protected abstract fun getViewBinding")
        assertTrue(diffCreate.contains("registerListener(holder, binding)"))
        assertTrue(diffCreate.contains("registerItemListener(holder)"))
    }

    @Test
    fun `lifecycle cleanup in SearchActivity SourceLoginDialog ReadRecordActivity and editors`() {
        val searchSrc = readSource("io/legado/app/ui/book/search/SearchActivity.kt")
        assertTrue(searchSrc.contains("unregisterAdapterDataObserver(adapterDataObserver)"))

        val loginSrc = readSource("io/legado/app/ui/login/SourceLoginDialog.kt")
        assertTrue(loginSrc.contains("override fun onDestroyView()"))

        val recordSrc = readSource("io/legado/app/ui/about/ReadRecordActivity.kt")
        assertTrue(recordSrc.contains("debounceMs = 200L"))
        assertFalse(recordSrc.contains("appDb.readRecordDao.search(searchKey)"))

        val bookEditSrc = readSource("io/legado/app/ui/book/source/edit/BookSourceEditActivity.kt")
        assertTrue(bookEditSrc.contains("removeOnGlobalFocusChangeListener(listener)"))

        val rssEditSrc = readSource("io/legado/app/ui/rss/source/edit/RssSourceEditActivity.kt")
        assertTrue(rssEditSrc.contains("removeOnGlobalFocusChangeListener(listener)"))
    }

    @Test
    fun `bookshelf adapters pass fragment and lifecycle to ivCover load`() {
        listOf(
            "io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterList.kt",
            "io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterList2.kt",
            "io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterGrid.kt",
        ).forEach { path ->
            val src = readSource(path)
            assertTrue("Expected lifecycle-bound ivCover.load in $path", src.contains("ivCover.load(item, false, fragment, viewLifecycle)"))
        }
    }
}
