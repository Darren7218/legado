package io.legado.app.model.webBook

import io.legado.app.data.entities.SearchBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultMergerTest {

    private fun book(
        origin: String,
        name: String,
        author: String = "Author",
        kind: String? = null,
    ) = SearchBook(
        bookUrl = "https://$origin/book/$name-$author",
        origin = origin,
        originName = origin,
        name = name,
        author = author,
        kind = kind,
    )

    @Test
    fun mergeOrdersExactTagsContainsThenOtherAndSortsEachTierByOriginsCount() {
        val merger = SearchResultMerger()

        // First batch seeds single-origin books in each tier.
        val firstBatch = listOf(
            book("s1", "Random Tale", "Other", kind = "Fantasy"),
            book("s1", "Alpha Edge", "Writer"),
            book("s1", "Other", "Writer", kind = "Alpha Tag"),
            book("s1", "Alpha", "Writer"),
        )
        val firstSnapshot = merger.merge(firstBatch, precision = false, key = "Alpha")
        assertEquals(
            listOf("Alpha", "Other", "Alpha Edge", "Random Tale"),
            firstSnapshot.map { it.name },
        )

        // Second batch boosts "Alpha Contains Two" above single-origin "Alpha Edge", and merges origin on exact match.
        val secondBatch = listOf(
            book("s2", "Alpha", "Writer"),
            book("s1", "Alpha Multi", "Writer"),
            book("s2", "Alpha Multi", "Writer"),
            book("s2", "Alpha", "Author B"),
        )
        val secondSnapshot = merger.merge(secondBatch, precision = false, key = "Alpha")

        // Existing snapshot was not mutated when second batch ran.
        assertNotSame(firstSnapshot, secondSnapshot)
        assertEquals(4, firstSnapshot.size)

        // Verify origins deduplicated and sorted descending within tiers, with Other preserved at end.
        assertEquals(
            listOf("Alpha", "Alpha", "Other", "Alpha Multi", "Alpha Edge", "Random Tale"),
            secondSnapshot.map { it.name },
        )
        assertEquals(setOf("s1", "s2"), secondSnapshot.first().origins)
        assertEquals(setOf("s1", "s2"), secondSnapshot[3].origins)
    }

    @Test
    fun mergeWithPrecisionFiltersOutOtherTierAndClearResetsState() {
        val merger = SearchResultMerger()
        val batch = listOf(
            book("s1", "Alpha", "Someone"),
            book("s1", "Unrelated Title", "Someone", kind = "Misc"),
            book("s1", "Author Match", "Alpha"),
        )

        val precisionResults = merger.merge(batch, precision = true, key = "Alpha")
        assertEquals(listOf("Alpha", "Author Match"), precisionResults.map { it.name })

        merger.clear()
        val afterClear = merger.merge(
            listOf(book("s2", "Beta", "Other")),
            precision = false,
            key = "Alpha",
        )
        assertEquals(1, afterClear.size)
        assertTrue(afterClear.single().origins == setOf("s2"))
    }
}
