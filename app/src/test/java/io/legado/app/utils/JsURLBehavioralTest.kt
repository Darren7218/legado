package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.net.MalformedURLException

class JsURLBehavioralTest {

    @Test
    fun `resolves relative path and explicit port and decodes query parameters`() {
        val url = JsURL(
            url = "../chapter/42.html?name=hello+world&token=a%3Db%26c&empty=",
            baseUrl = "https://example.org:8443/books/intro/index.html",
        )
        assertEquals("example.org", url.host)
        assertEquals("https://example.org:8443", url.origin)
        assertEquals("/books/chapter/42.html", url.pathname)
        assertEquals(
            mapOf(
                "name" to "hello world",
                "token" to "a=b&c",
                "empty" to "",
            ),
            url.searchParams,
        )
    }

    @Test
    fun `omits default negative port in origin and handles absent query string`() {
        val url = JsURL("https://reader.legado.local/api/shelf")
        assertEquals("reader.legado.local", url.host)
        assertEquals("https://reader.legado.local", url.origin)
        assertEquals("/api/shelf", url.pathname)
        assertNull(url.searchParams)
    }

    @Test
    fun `ignores malformed query pair without equals sign and throws on invalid standalone url`() {
        val withFlag = JsURL("http://localhost:8080/search?q=test&flagOnly")
        assertEquals("http://localhost:8080", withFlag.origin)
        assertEquals(mapOf("q" to "test"), withFlag.searchParams)

        try {
            JsURL("not a valid url")
            fail("Expected MalformedURLException for invalid standalone URL")
        } catch (_: MalformedURLException) {
            // expected
        }
    }
}
