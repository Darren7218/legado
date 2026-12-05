package io.legado.app.model.webBook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookListHelperTest {

    @Test
    fun matchesBookUrlPatternHandlesValidInvalidAndBlankPatternsSafely() {
        assertTrue(
            matchesBookUrlPattern(
                "https://example.com/book/12345",
                "https://example\\.com/book/\\d+",
            )
        )
        assertFalse(
            matchesBookUrlPattern(
                "https://example.com/search?q=abc",
                "https://example\\.com/book/\\d+",
            )
        )
        assertFalse(matchesBookUrlPattern("https://example.com/book/1", null))
        assertFalse(matchesBookUrlPattern("https://example.com/book/1", "   "))

        var reportedMessage: String? = null
        assertFalse(
            matchesBookUrlPattern("https://example.com/book/1", "[unclosed") { e ->
                reportedMessage = e.javaClass.simpleName
            }
        )
        assertEquals("PatternSyntaxException", reportedMessage)
    }

    @Test
    fun bookListUsesSafePatternHelperAndIncrementalDeduplication() {
        val source = projectFile("src/main/java/io/legado/app/model/webBook/BookList.kt").readText()

        assertTrue(source.contains("matchesBookUrlPattern("))
        assertTrue(source.contains("seenUrls.add(searchBook.bookUrl)"))
        assertFalse(source.contains("val lh = LinkedHashSet(bookList)"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
