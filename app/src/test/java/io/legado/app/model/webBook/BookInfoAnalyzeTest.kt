package io.legado.app.model.webBook

import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.exception.NoStackTraceException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BookInfoAnalyzeTest {

    @Test
    fun analyzeBookInfo_populatesMetadataAndInlineTocHtml() = runBlocking {
        val baseUrl = "https://example.com/book/42"
        val source = BookSource(
            bookSourceUrl = "https://example.com",
            bookSourceName = "Detail Source",
            ruleBookInfo = BookInfoRule(
                init = ".card",
                name = "h1@text",
                author = ".author@text",
                kind = ".genre@text",
                wordCount = ".words@text",
                lastChapter = ".last@text",
                intro = ".intro@html",
                coverUrl = "img@src",
                tocUrl = ".toc@href",
                canReName = "false",
            ),
        )
        val html = """
            <html><body>
              <div class="card">
                <h1>Chronicle</h1>
                <span class="author">Author X</span>
                <span class="genre">History</span>
                <span class="words">30万字</span>
                <span class="last">Chapter 10</span>
                <div class="intro"><p>Line one</p><p>Line two</p></div>
                <img src="/img/cover.png" />
                <a class="toc" href="">Same Page</a>
              </div>
            </body></html>
        """.trimIndent()
        val book = Book(
            bookUrl = baseUrl,
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        )

        BookInfo.analyzeBookInfo(
            bookSource = source,
            book = book,
            baseUrl = baseUrl,
            redirectUrl = baseUrl,
            body = html,
            canReName = true,
        )

        assertEquals("Chronicle", book.name)
        assertEquals("Author X", book.author)
        assertEquals("History", book.kind)
        assertEquals("Chapter 10", book.latestChapterTitle)
        assertEquals("https://example.com/img/cover.png", book.coverUrl)
        assertEquals(baseUrl, book.tocUrl)
        assertEquals(html, book.tocHtml)
    }

    @Test
    fun analyzeBookInfo_parsesJsonDetailsAndExplicitTocUrl() = runBlocking {
        val baseUrl = "https://api.example.com/book/9"
        val source = BookSource(
            bookSourceUrl = "https://api.example.com",
            bookSourceName = "Json Detail",
            ruleBookInfo = BookInfoRule(
                name = "$.title",
                author = "$.writer",
                intro = "$.summary",
                tocUrl = "$.tocPath",
                canReName = "true",
            ),
        )
        val json = """
            {
              "title": "Renamed Title",
              "writer": "Writer Y",
              "summary": "Brief",
              "tocPath": "/book/9/chapters"
            }
        """.trimIndent()
        val book = Book(
            bookUrl = baseUrl,
            name = "Old Name",
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        )

        BookInfo.analyzeBookInfo(
            bookSource = source,
            book = book,
            baseUrl = baseUrl,
            redirectUrl = baseUrl,
            body = json,
            canReName = true,
        )

        assertEquals("Renamed Title", book.name)
        assertEquals("Writer Y", book.author)
        assertEquals("https://api.example.com/book/9/chapters", book.tocUrl)
    }

    @Test
    fun analyzeBookInfo_extractsDownloadUrlsForWebFileAndRejectsEmpty() {
        val baseUrl = "https://files.example.com/item/1"
        val source = BookSource(
            bookSourceUrl = "https://files.example.com",
            bookSourceName = "File Source",
            bookSourceType = BookType.webFile,
            ruleBookInfo = BookInfoRule(
                name = "h1@text",
                downloadUrls = "a.dl@href",
            ),
        )
        val book = Book(
            bookUrl = baseUrl,
            type = BookType.webFile,
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        )
        val html = """
            <html><body>
              <h1>Epub Pack</h1>
              <a class="dl" href="/files/a.epub">Mirror 1</a>
              <a class="dl" href="/files/b.epub">Mirror 2</a>
            </body></html>
        """.trimIndent()

        runBlocking {
            BookInfo.analyzeBookInfo(source, book, baseUrl, baseUrl, html, canReName = true)
        }
        assertEquals(
            listOf("https://files.example.com/files/a.epub", "https://files.example.com/files/b.epub"),
            book.downloadUrls,
        )

        val emptyBook = Book(
            bookUrl = baseUrl,
            type = BookType.webFile,
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        )
        assertThrows(NoStackTraceException::class.java) {
            runBlocking {
                BookInfo.analyzeBookInfo(
                    source,
                    emptyBook,
                    baseUrl,
                    baseUrl,
                    "<html><body><h1>Empty</h1></body></html>",
                    canReName = true,
                )
            }
        }
    }
}
