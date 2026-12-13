package io.legado.app.model.webBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.exception.ContentEmptyException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BookContentAnalyzeTest {

    @Test
    fun analyzeContent_extractsFormatsReplaceRegexAndTitle() {
        val originalProvider = BookContent.adaptSpecialStyleProvider
        BookContent.adaptSpecialStyleProvider = { true }
        try {
            val baseUrl = "https://example.com/book/ch1"
            val source = BookSource(
                bookSourceUrl = "https://example.com",
                bookSourceName = "Content Source",
                ruleContent = ContentRule(
                    content = "#content@html",
                    title = "h1@text",
                    replaceRegex = "##[Aa]d\\s*line##",
                ),
            )
            val book = Book(
                bookUrl = "https://example.com/book",
                origin = source.bookSourceUrl,
                originName = source.bookSourceName,
            )
            val chapter = BookChapter(
                url = baseUrl,
                title = "Initial",
                bookUrl = book.bookUrl,
                index = 0,
            )
            val html = """
                <html><body>
                  <h1>Updated Title</h1>
                  <div id="content">
                    <p>First &amp; foremost</p>
                    <p>Ad line</p>
                    <p>Second paragraph</p>
                  </div>
                </body></html>
            """.trimIndent()

            val content = runBlocking {
                BookContent.analyzeContent(
                    bookSource = source,
                    book = book,
                    bookChapter = chapter,
                    baseUrl = baseUrl,
                    redirectUrl = baseUrl,
                    body = html,
                    nextChapterUrl = "https://example.com/book/ch2",
                    needSave = false,
                )
            }

            assertEquals("Updated Title", chapter.title)
            assertTrue(content.contains("First & foremost"))
            assertTrue(content.contains("Second paragraph"))
            assertFalse(content.contains("Ad line"))
        } finally {
            BookContent.adaptSpecialStyleProvider = originalProvider
        }
    }

    @Test
    fun analyzeContent_withAdaptSpecialStyleDisabledFormatsImagesAndNextUrls() {
        val originalProvider = BookContent.adaptSpecialStyleProvider
        BookContent.adaptSpecialStyleProvider = { false }
        try {
            val baseUrl = "https://example.com/book/ch2"
            val source = BookSource(
                bookSourceUrl = "https://example.com",
                bookSourceName = "Content Source",
                ruleContent = ContentRule(
                    content = ".body@html",
                ),
            )
            val book = Book(
                bookUrl = "https://example.com/book",
                origin = source.bookSourceUrl,
                originName = source.bookSourceName,
            )
            val chapter = BookChapter(
                url = baseUrl,
                title = "Ch 2",
                bookUrl = book.bookUrl,
                index = 1,
            )
            val html = """
                <div class="body">
                  <p>Para A &lt;tag&gt;</p>
                  <img src="/pics/1.png"/>
                </div>
            """.trimIndent()

            val content = runBlocking {
                BookContent.analyzeContent(
                    bookSource = source,
                    book = book,
                    bookChapter = chapter,
                    baseUrl = baseUrl,
                    redirectUrl = baseUrl,
                    body = html,
                    nextChapterUrl = "https://example.com/book/ch3",
                    needSave = false,
                )
            }

            assertTrue(content.contains("Para A <tag>"))
            assertTrue(content.contains("https://example.com/pics/1.png"))
        } finally {
            BookContent.adaptSpecialStyleProvider = originalProvider
        }
    }

    @Test
    fun analyzeContent_throwsContentEmptyExceptionForBlankNonVolume() {
        val originalProvider = BookContent.adaptSpecialStyleProvider
        BookContent.adaptSpecialStyleProvider = { false }
        try {
            val baseUrl = "https://example.com/book/ch3"
            val source = BookSource(
                bookSourceUrl = "https://example.com",
                bookSourceName = "Content Source",
                ruleContent = ContentRule(content = ".missing@text"),
            )
            val book = Book(bookUrl = "https://example.com/book", origin = source.bookSourceUrl)
            val chapter = BookChapter(url = baseUrl, title = "Empty", bookUrl = book.bookUrl, index = 2)

            assertThrows(ContentEmptyException::class.java) {
                runBlocking {
                    BookContent.analyzeContent(
                        bookSource = source,
                        book = book,
                        bookChapter = chapter,
                        baseUrl = baseUrl,
                        redirectUrl = baseUrl,
                        body = "<div>No matching content</div>",
                        nextChapterUrl = "https://example.com/book/ch4",
                        needSave = false,
                    )
                }
            }
        } finally {
            BookContent.adaptSpecialStyleProvider = originalProvider
        }
    }
}
