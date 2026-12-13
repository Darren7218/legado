package io.legado.app.model.webBook

import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ExploreRule
import io.legado.app.data.entities.rule.SearchRule
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.RuleData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookListAnalyzeTest {

    @Test
    fun analyzeBookList_parsesHtmlSearchResultsAndDeduplicates() = runBlocking {
        val baseUrl = "https://example.com/search?q=test"
        val source = BookSource(
            bookSourceUrl = "https://example.com",
            bookSourceName = "HTML BookSource",
            ruleSearch = SearchRule(
                bookList = ".book-item",
                name = ".title@text",
                author = ".author@text",
                kind = ".tags@text",
                wordCount = ".words@text",
                lastChapter = ".latest@text",
                intro = ".intro@text",
                coverUrl = "img@src",
                bookUrl = "a.link@href",
            )
        )
        val html = """
            <html><body>
              <div class="book-item">
                <a class="link" href="/book/1"><span class="title">Alpha Blade</span></a>
                <span class="author">Alice</span>
                <span class="tags">Fantasy,Action</span>
                <span class="words">120000</span>
                <span class="latest">Ch 99</span>
                <p class="intro">Hero story</p>
                <img src="/cover/1.jpg" />
              </div>
              <div class="book-item">
                <a class="link" href="/book/1"><span class="title">Alpha Duplicate</span></a>
                <span class="author">Alice</span>
              </div>
              <div class="book-item">
                <a class="link" href="/book/2"><span class="title"></span></a>
                <span class="author">NoName</span>
              </div>
              <div class="book-item">
                <a class="link" href="/book/3"><span class="title">Beta Star</span></a>
                <span class="author">Bob</span>
                <span class="words">5万字</span>
                <img src="/cover/3.jpg" />
              </div>
            </body></html>
        """.trimIndent()

        val ruleData = RuleData()
        val analyzeUrl = AnalyzeUrl(
            mUrl = baseUrl,
            source = source,
            ruleData = ruleData,
            headerMapF = mapOf("User-Agent" to "TestUA"),
        )
        val books = BookList.analyzeBookList(
            bookSource = source,
            ruleData = ruleData,
            analyzeUrl = analyzeUrl,
            baseUrl = baseUrl,
            body = html,
            isSearch = true,
        )

        assertEquals(2, books.size)
        assertEquals("Alpha Blade", books[0].name)
        assertEquals("Alice", books[0].author)
        assertEquals("Fantasy,Action", books[0].kind)
        assertEquals("Ch 99", books[0].latestChapterTitle)
        assertEquals("Hero story", books[0].intro)
        assertEquals("https://example.com/book/1", books[0].bookUrl)
        assertEquals("https://example.com/cover/1.jpg", books[0].coverUrl)

        assertEquals("Beta Star", books[1].name)
        assertEquals("https://example.com/book/3", books[1].bookUrl)
    }

    @Test
    fun analyzeBookList_supportsReversePrefixFilterShouldBreakAndJson() = runBlocking {
        val baseUrl = "https://api.example.com/list"
        val source = BookSource(
            bookSourceUrl = "https://api.example.com",
            bookSourceName = "JSON Source",
            ruleSearch = SearchRule(
                bookList = "-$.books[*]",
                name = "$.title",
                author = "$.author",
                bookUrl = "$.url",
                kind = "$.kind",
            ),
            ruleExplore = ExploreRule(
                bookList = "",
            ),
        )
        val json = """
            {
              "books": [
                {"title": "First", "author": "A", "url": "/b/1", "kind": "SciFi"},
                {"title": "SkipMe", "author": "B", "url": "/b/2", "kind": "Skip"},
                {"title": "Third", "author": "C", "url": "/b/3", "kind": "Lit"},
                {"title": "Fourth", "author": "D", "url": "/b/4", "kind": "Lit"}
              ]
            }
        """.trimIndent()

        val ruleData = RuleData()
        val analyzeUrl = AnalyzeUrl(
            mUrl = baseUrl,
            source = source,
            ruleData = ruleData,
            headerMapF = emptyMap(),
        )
        val books = BookList.analyzeBookList(
            bookSource = source,
            ruleData = ruleData,
            analyzeUrl = analyzeUrl,
            baseUrl = baseUrl,
            body = json,
            isSearch = false,
            filter = { name, _, kind -> name != "SkipMe" && kind != "Skip" },
            shouldBreak = { size -> size >= 2 },
        )

        // First passes, SkipMe filtered, Third hits shouldBreak(2), then '-' reverses [Third, First]
        assertEquals(2, books.size)
        assertEquals("Third", books[0].name)
        assertEquals("First", books[1].name)
        assertEquals("https://api.example.com/b/3", books[0].bookUrl)
    }

    @Test
    fun analyzeBookList_fallsBackToDetailPageWhenBookUrlPatternMatches() = runBlocking {
        val baseUrl = "https://example.com/detail/77"
        val source = BookSource(
            bookSourceUrl = "https://example.com",
            bookSourceName = "Detail Match Source",
            bookUrlPattern = "https://example\\.com/detail/\\d+",
            ruleBookInfo = BookInfoRule(
                name = "h1@text",
                author = ".author@text",
                intro = ".desc@text",
                tocUrl = ".toc@href",
            ),
        )
        val html = """
            <html><body>
              <h1>Solo Detail</h1>
              <span class="author">Zed</span>
              <div class="desc">Full detail</div>
              <a class="toc" href="/detail/77/toc">TOC</a>
            </body></html>
        """.trimIndent()

        val ruleData = RuleData()
        val analyzeUrl = AnalyzeUrl(
            mUrl = baseUrl,
            source = source,
            ruleData = ruleData,
            headerMapF = emptyMap(),
        )
        val books = BookList.analyzeBookList(
            bookSource = source,
            ruleData = ruleData,
            analyzeUrl = analyzeUrl,
            baseUrl = baseUrl,
            body = html,
            isSearch = true,
            isRedirect = true,
        )

        assertEquals(1, books.size)
        assertEquals("Solo Detail", books[0].name)
        assertEquals("Zed", books[0].author)
        assertEquals(baseUrl, books[0].bookUrl)
        assertTrue(books[0].infoHtml == html)
    }
}
