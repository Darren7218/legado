package io.legado.app.model.webBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.TocRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookChapterListAnalyzeTest {

    private inline fun <T> withPureJvmTocSeams(block: () -> T): T {
        val prevCountWords = BookChapterList.tocCountWordsProvider
        val prevReplaceRules = BookChapterList.titleReplaceRulesProvider
        val prevChineseConvert = BookChapterList.chineseConvertProvider
        BookChapterList.tocCountWordsProvider = { false }
        BookChapterList.titleReplaceRulesProvider = { emptyList() }
        BookChapterList.chineseConvertProvider = { false }
        return try {
            block()
        } finally {
            BookChapterList.tocCountWordsProvider = prevCountWords
            BookChapterList.titleReplaceRulesProvider = prevReplaceRules
            BookChapterList.chineseConvertProvider = prevChineseConvert
        }
    }

    @Test
    fun analyzeChapterList_parsesHtmlTocFlagsDeduplicatesAndAppliesFormatJs() = withPureJvmTocSeams {
        val baseUrl = "https://example.com/book/1/toc"
        val source = BookSource(
            bookSourceUrl = "https://example.com",
            bookSourceName = "HTML TOC",
            ruleToc = TocRule(
                chapterList = "ul.toc li",
                chapterName = "a@text",
                chapterUrl = "a@href",
                updateTime = ".time@text",
                isVip = "@data-vip",
                isPay = "@data-pay",
                isVolume = "@data-vol",
                formatJs = "index + '. ' + title",
            ),
        )
        val book = Book(
            bookUrl = "https://example.com/book/1",
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        ).apply { setUseReplaceRule(false) }
        val html = """
            <html><body>
              <ul class="toc">
                <li data-vol="1"><a href="/vol/1">Volume One</a></li>
                <li data-vip="true" data-pay="false"><a href="/ch/1">Chapter 1</a><span class="time">2026-01-01</span></li>
                <li data-vip="true" data-pay="false"><a href="/ch/1">Chapter 1 Dup</a><span class="time">2026-01-01</span></li>
                <li data-vip="false" data-pay="true"><a href="/ch/2">Chapter 2</a><span class="time">2026-01-02</span></li>
              </ul>
            </body></html>
        """.trimIndent()

        val chapters = runBlocking {
            BookChapterList.analyzeChapterList(
                bookSource = source,
                book = book,
                baseUrl = baseUrl,
                redirectUrl = baseUrl,
                body = html,
                isFromBookInfo = true,
            )
        }

        assertEquals(3, chapters.size)
        assertTrue(chapters[0].isVolume)
        assertEquals("1. Volume One", chapters[0].title)
        assertEquals("/vol/1", chapters[0].url)

        assertTrue(chapters[1].isVip)
        assertFalse(chapters[1].isPay)
        // BookChapterList reverses, deduplicates via LinkedHashSet, then reverses back -> keeps last duplicate
        assertEquals("2. Chapter 1 Dup", chapters[1].title)
        assertEquals("2026-01-01", chapters[1].tag)

        assertTrue(chapters[2].isPay)
        assertEquals("3. Chapter 2", chapters[2].title)
        assertEquals(3, book.totalChapterNum)
        assertEquals("3. Chapter 2", book.latestChapterTitle)
    }

    @Test
    fun analyzeChapterList_supportsReversePrefixAndJsonToc() = withPureJvmTocSeams {
        val baseUrl = "https://api.example.com/book/2/chapters"
        val source = BookSource(
            bookSourceUrl = "https://api.example.com",
            bookSourceName = "JSON TOC",
            ruleToc = TocRule(
                chapterList = "-$.chapters[*]",
                chapterName = "$.name",
                chapterUrl = "$.path",
            ),
        )
        val book = Book(
            bookUrl = "https://api.example.com/book/2",
            origin = source.bookSourceUrl,
            originName = source.bookSourceName,
        ).apply { setUseReplaceRule(false) }
        val json = """
            {
              "chapters": [
                {"name": "Newest", "path": "/c/2"},
                {"name": "Oldest", "path": "/c/1"}
              ]
            }
        """.trimIndent()

        val chapters = runBlocking {
            BookChapterList.analyzeChapterList(
                bookSource = source,
                book = book,
                baseUrl = baseUrl,
                redirectUrl = baseUrl,
                body = json,
                isFromBookInfo = false,
            )
        }

        assertEquals(2, chapters.size)
        assertEquals("Oldest", chapters[0].title)
        assertEquals(0, chapters[0].index)
        assertEquals("Newest", chapters[1].title)
        assertEquals(1, chapters[1].index)
    }
}
