package io.legado.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Phase16UiLifecycleConcurrencyTest {

    @Test
    fun `synchronized snapshot emission prevents ConcurrentModificationException across threads`() {
        val backingList = ArrayList<Int>()
        val snapshots = mutableListOf<List<Int>>()
        val executor = Executors.newFixedThreadPool(2)
        val latch = CountDownLatch(2)

        val writer = Runnable {
            try {
                for (i in 0 until 1_000) {
                    val snapshot = synchronized(backingList) {
                        if (i % 50 == 0) backingList.clear()
                        backingList.add(i)
                        backingList.toList()
                    }
                    synchronized(snapshots) {
                        snapshots.add(snapshot)
                    }
                }
            } finally {
                latch.countDown()
            }
        }
        val reader = Runnable {
            try {
                repeat(1_000) {
                    val latest = synchronized(snapshots) { snapshots.lastOrNull() } ?: emptyList()
                    // Reading an immutable snapshot while writer mutates backingList must never throw
                    latest.sortedDescending().size
                }
            } finally {
                latch.countDown()
            }
        }

        executor.execute(writer)
        executor.execute(reader)
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        executor.shutdownNow()
        assertEquals(1_000, snapshots.size)
    }

    @Test
    fun `MainActivity, MainViewModel, import and Fragment lifecycle leak fixes remain intact`() {
        val mainVm = projectFile("app/src/main/java/io/legado/app/ui/main/MainViewModel.kt")
        val mainActivity = projectFile("app/src/main/java/io/legado/app/ui/main/MainActivity.kt")
        val importVm = projectFile("app/src/main/java/io/legado/app/ui/book/import/local/ImportBookViewModel.kt")
        val remoteVm = projectFile("app/src/main/java/io/legado/app/ui/book/import/remote/RemoteBookViewModel.kt")
        val importActivity = projectFile("app/src/main/java/io/legado/app/ui/book/import/local/ImportBookActivity.kt")
        val baseImportActivity = projectFile("app/src/main/java/io/legado/app/ui/book/import/BaseImportBookActivity.kt")

        assertFalse(mainVm.contains("interface CallBack"))
        assertTrue(mainVm.contains("val importUiEvents = _importUiChannel.receiveAsFlow()"))
        assertTrue(mainVm.contains("@Synchronized\n    fun upPool()"))
        assertTrue(mainVm.contains("val pool = synchronized(this) { upTocPool }"))

        assertFalse(mainActivity.contains("MainViewModel.CallBack"))
        assertTrue(mainActivity.contains("viewModel.importUiEvents.collect"))
        assertTrue(mainActivity.contains("onCancelled {\n                    finish()\n                    if (block.isActive) block.resume(false)"))
        assertTrue(mainActivity.contains("override fun containsItem(itemId: Long): Boolean"))
        assertTrue(mainActivity.contains("override fun getItemId(position: Int): Long"))

        assertTrue(importVm.contains("val snapshot = synchronized(list)"))
        assertTrue(importVm.contains("dataFlowStart = null"))
        assertFalse(importVm.contains("docList!!"))
        assertFalse(importVm.contains("fileDoc.list()!!"))

        assertTrue(remoteVm.contains("val snapshot = synchronized(list)"))
        assertTrue(importActivity.contains("viewModel.dataFlowStart = null"))
        assertTrue(baseImportActivity.contains("lifecycleScope.launch(Dispatchers.IO)"))
        assertTrue(baseImportActivity.contains("block.invokeOnCancellation {"))

        val baseFrag = projectFile("app/src/main/java/io/legado/app/base/BaseFragment.kt")
        val baseDialog = projectFile("app/src/main/java/io/legado/app/base/BaseDialogFragment.kt")
        val basePrefDialog = projectFile("app/src/main/java/io/legado/app/base/BasePrefDialogFragment.kt")
        val baseShelfFrag = projectFile("app/src/main/java/io/legado/app/ui/main/bookshelf/BaseBookshelfFragment.kt")
        val shelfFrag1 = projectFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style1/BookshelfFragment1.kt")
        val booksFrag = projectFile("app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BooksFragment.kt")
        val exploreFrag = projectFile("app/src/main/java/io/legado/app/ui/main/explore/ExploreFragment.kt")
        val rssFrag = projectFile("app/src/main/java/io/legado/app/ui/main/rss/RssFragment.kt")

        assertTrue(baseFrag.contains("override fun onDestroyView() {\n        supportToolbar = null"))
        assertTrue(baseDialog.contains("source.lifecycle.removeObserver(this)"))
        assertTrue(basePrefDialog.contains("source.lifecycle.removeObserver(this)"))
        assertTrue(baseShelfFrag.contains("waitDialog?.dismiss()\n        waitDialog = null"))
        assertTrue(baseShelfFrag.contains("viewModel.addBookProgressLiveData.observe(viewLifecycleOwner)"))
        assertTrue(shelfFrag1.contains("tabLayout.removeOnTabSelectedListener(this)"))
        assertTrue(shelfFrag1.contains("fragmentMap.clear()"))
        assertTrue(booksFrag.indexOf("booksFlowJob?.cancel()") < booksFrag.indexOf("super.onDestroyView()"))
        assertTrue(exploreFrag.contains("unregisterAdapterDataObserver"))
        assertTrue(rssFrag.contains("if (adapter.getHeaderCount() == 0)"))
        assertTrue(rssFrag.contains("binding.recyclerView.adapter = null"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
