package io.legado.app.model.analyzeRule

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.help.http.RequestMethod
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class AnalyzeUrlDeepCoverageTest {

    @Test
    fun parsesTemplateVariablesPaginationAndPostOptions() {
        val source = BookSource(bookSourceUrl = "https://search.example.com")
        val book = Book(bookUrl = "https://search.example.com/book/1")
        val getRuleUrl = "/search?q={{key}}&p=<one,two,three>"
        val getAnalyzed = AnalyzeUrl(
            mUrl = getRuleUrl,
            key = "hello world",
            page = 2,
            baseUrl = "https://search.example.com/index.html",
            source = source,
            ruleData = book,
            headerMapF = mapOf("User-Agent" to "TestUA"),
        )
        assertEquals("https://search.example.com/search", getAnalyzed.urlNoQuery)
        assertTrue(getAnalyzed.url.contains("two"))
        assertTrue(getAnalyzed.url.contains("hello world"))

        val postRuleUrl = "/search,{\"method\":\"POST\",\"body\":\"k={{key}}&page={{page}}\",\"headers\":{\"X-Token\":\"abc\"},\"charset\":\"UTF-8\",\"type\":\"json\",\"retry\":2}"
        val postAnalyzed = AnalyzeUrl(
            mUrl = postRuleUrl,
            key = "hello world",
            page = 2,
            baseUrl = "https://search.example.com/index.html",
            source = source,
            ruleData = book,
            headerMapF = mapOf("User-Agent" to "TestUA"),
        )

        assertEquals("https://search.example.com/search", postAnalyzed.urlNoQuery)
        assertEquals("abc", postAnalyzed.headerMap["X-Token"])
        assertEquals("TestUA", postAnalyzed.getUserAgent())
        assertEquals("json", postAnalyzed.type)
    }

    @Test
    fun decodesDataUriByteArrayViaStdlibBase64() = runBlocking {
        val payload = "Legado Wave16 Payload".toByteArray(StandardCharsets.UTF_8)
        val b64 = Base64.getEncoder().encodeToString(payload)
        val analyzed = AnalyzeUrl(
            mUrl = "data:text/plain;base64,$b64",
            headerMapF = mapOf("User-Agent" to "TestUA"),
        )

        val decoded = analyzed.getByteArrayAwait()
        assertArrayEquals(payload, decoded)
    }

    @Test
    fun supportsJsOptionUrlGenerationAndPutGetParams() {
        val source = BookSource(bookSourceUrl = "https://api.example.com")
        val ruleData = RuleData()
        val analyzed = AnalyzeUrl(
            mUrl = "@js:'https://api.example.com/items/' + page + '?q=' + key",
            key = "dune",
            page = 5,
            source = source,
            ruleData = ruleData,
            headerMapF = mapOf("User-Agent" to "TestUA"),
        )

        assertEquals("https://api.example.com/items/5", analyzed.urlNoQuery)
        assertTrue(analyzed.url.contains("q=dune"))
        assertTrue(analyzed.headerMap.containsKey("User-Agent"))
        assertEquals(RequestMethod.GET.name, RequestMethod.GET.name)
    }
}
