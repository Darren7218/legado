package io.legado.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave60AdaptersUiAndAndroid17Test {

    private fun readRepoFile(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun recyclerAdaptersFixLateListenersAndIndexMath() {
        val recycler = readRepoFile("app/src/main/java/io/legado/app/base/adapter/RecyclerAdapter.kt")
        val diffRecycler = readRepoFile("app/src/main/java/io/legado/app/base/adapter/DiffRecyclerAdapter.kt")

        assertTrue(recycler.contains("val index = this.items.indexOf(item)"))
        assertTrue(recycler.contains("this.items.removeAt(index)"))
        assertTrue(recycler.contains("Collections.swap(this.items, oldPosition, newPosition)"))
        assertTrue(recycler.contains("notifyItemChanged(index + getHeaderCount())"))
        assertTrue(recycler.contains("val listener = itemClickListener ?: return@setOnClickListener"))
        assertTrue(recycler.contains("val listener = itemLongClickListener ?: return@setOnLongClickListener false"))
        assertTrue(diffRecycler.contains("val listener = itemClickListener ?: return@setOnClickListener"))
        assertTrue(diffRecycler.contains("val listener = itemLongClickListener ?: return@setOnLongClickListener false"))
        assertTrue(
            "RecyclerAdapter must register default item listener before subclass registerListener",
            recycler.indexOf("registerItemListener(holder)") < recycler.indexOf("registerListener(holder, binding)")
        )
        assertTrue(
            "DiffRecyclerAdapter must register default item listener before subclass registerListener",
            diffRecycler.indexOf("registerItemListener(holder)") < diffRecycler.indexOf("registerListener(holder, binding)")
        )
    }

    @Test
    fun uiOffloadingBundleCastsAndNullSafetyAreApplied() {
        val bookshelf1 = readRepoFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style1/BookshelfFragment1.kt")
        val bookInfoVm = readRepoFile("app/src/main/java/io/legado/app/ui/book/info/BookInfoViewModel.kt")
        val list2 = readRepoFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style2/BooksAdapterList.kt")
        val grid2 = readRepoFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style2/BooksAdapterGrid.kt")
        val search = readRepoFile("app/src/main/java/io/legado/app/ui/book/search/SearchAdapter.kt")
        val explore = readRepoFile("app/src/main/java/io/legado/app/ui/book/explore/ExploreShowAdapter.kt")
        val ruleSub = readRepoFile("app/src/main/java/io/legado/app/ui/rss/subscription/RuleSubAdapter.kt")
        val servers = readRepoFile("app/src/main/java/io/legado/app/ui/book/import/remote/ServersDialog.kt")
        val textFile = readRepoFile("app/src/main/java/io/legado/app/model/localBook/TextFile.kt")

        assertTrue(bookshelf1.contains("onlyUpdateRead = selectedGroup?.onlyUpdateRead == true"))
        assertTrue(bookInfoVm.contains("val currentBookUrl = bookData.value?.bookUrl ?: return"))
        assertFalse(list2.contains("payloads[i] as Bundle"))
        assertFalse(grid2.contains("payloads[i] as Bundle"))
        assertFalse(search.contains("payloads[i] as Bundle"))
        assertFalse(explore.contains("payloads[i] as Bundle"))
        assertFalse(ruleSub.contains("getItem(holder.layoutPosition)!!"))
        assertFalse(servers.contains("getItemByLayoutPosition(holder.layoutPosition)!!.id"))
        assertFalse(textFile.contains("textFile!!"))
        assertFalse(textFile.contains("chapter.end!!"))
    }

    @Test
    fun android17InsetsForegroundCompatAndManifestConfigChangesAreApplied() {
        val insets = readRepoFile("app/src/main/java/io/legado/app/utils/WindowInsetsExtensions.kt")
        val viewExt = readRepoFile("app/src/main/java/io/legado/app/utils/ViewExtensions.kt")
        val sourceHelp = readRepoFile("app/src/main/java/io/legado/app/help/source/SourceHelp.kt")
        val audioService = readRepoFile("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        val videoActivity = readRepoFile("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        val baseService = readRepoFile("app/src/main/java/io/legado/app/base/BaseService.kt")
        val manifest = readRepoFile("app/src/main/AndroidManifest.xml")

        assertTrue(insets.contains("displayCutout()"))
        assertTrue(viewExt.contains("horizontalSafeInsets"))
        assertFalse(sourceHelp.contains("ContextCompat.startForegroundService("))
        assertFalse(audioService.contains("ContextCompat.startForegroundService("))
        assertFalse(videoActivity.contains("ContextCompat.startForegroundService("))
        assertFalse(baseService.contains("fun checkFloatPermission()"))

        val statefulActivities = listOf(
            ".ui.book.info.BookInfoActivity",
            ".ui.config.ConfigActivity",
            ".ui.book.search.SearchActivity",
            ".ui.book.source.manage.BookSourceActivity",
            ".ui.rss.source.manage.RssSourceActivity",
            ".ui.book.manage.BookshelfManageActivity",
            ".ui.book.toc.TocActivity",
            ".ui.book.explore.ExploreShowActivity",
            ".ui.book.cache.CacheActivity",
        )
        for (name in statefulActivities) {
            val block = manifest.substringAfter("android:name=\"$name\"").substringBefore("/>")
            assertTrue("$name missing configChanges", block.contains("orientation|screenSize|screenLayout|smallestScreenSize"))
        }
    }
}
