package io.legado.app.ui.main.bookshelf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookshelfClickResponsivenessTest {

    private fun readRoot(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun `BaseBooksAdapter preserves click listeners across recycling and routes via owner tag`() {
        val base = readRoot("app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BaseBooksAdapter.kt")
        assertFalse(
            "onViewRecycled must not wipe click listeners registered in onCreateViewHolder",
            base.contains("holder.itemView.setOnClickListener(null)")
        )
        assertFalse(
            "onViewRecycled must not wipe long-click listeners registered in onCreateViewHolder",
            base.contains("holder.itemView.setOnLongClickListener(null)")
        )
        assertTrue(base.contains("holder.itemView.setTag(R.id.tag_bookshelf_adapter, this)"))
        assertTrue(base.contains("holder.itemView.setTag(R.id.tag_bookshelf_adapter, null)"))
        assertTrue(base.contains("holder.bindingAdapterPosition"))

        listOf(
            "app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterList.kt",
            "app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterList2.kt",
            "app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BooksAdapterGrid.kt",
        ).forEach { path ->
            val src = readRoot(path)
            assertTrue("$path must update click owner tag on every bind", src.contains("bindClickOwner(holder)"))
            assertTrue("$path must register pooled click listeners", src.contains("registerBookClickListeners(holder)"))
            assertFalse("$path must not use unchecked Bundle cast", src.contains("payloads[i] as Bundle"))
        }
    }

    @Test
    fun `BooksFragment refreshes adapter viewLifecycle and MainActivity resolves bookshelf tab fragment id`() {
        val booksFragment = readRoot("app/src/main/java/io/legado/app/ui/main/bookshelf/style1/books/BooksFragment.kt")
        assertTrue(booksFragment.contains("booksAdapter.viewLifecycle = viewLifecycleOwner.lifecycle"))
        assertTrue(booksFragment.contains("booksAdapter.viewLifecycle = null"))

        val mainActivity = readRoot("app/src/main/java/io/legado/app/ui/main/MainActivity.kt")
        assertFalse(mainActivity.contains("(findTabFragment(0) as? BaseBookshelfFragment)"))
        assertTrue(mainActivity.contains("(findTabFragment(getFragmentId(0)) as? BaseBookshelfFragment)?.gotoTop()"))
        assertTrue(mainActivity.contains("(findTabFragment(getFragmentId(0)) as? BookshelfFragment2)"))
    }
}
