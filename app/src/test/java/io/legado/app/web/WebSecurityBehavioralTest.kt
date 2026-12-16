package io.legado.app.web

import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.web.utils.resolveSafeAssetPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSecurityBehavioralTest {

    @Test
    fun `resolveSafeAssetPath allows clean relative paths and blocks traversal attacks`() {
        assertEquals("web/index.html", resolveSafeAssetPath("web", "/index.html"))
        assertEquals("web/assets/app.js", resolveSafeAssetPath("/web/", "/assets/app.js"))
        assertNull(resolveSafeAssetPath("web", ""))
        assertNull(resolveSafeAssetPath("web", "/"))
        assertNull(resolveSafeAssetPath("web", "/../secret.txt"))
        assertNull(resolveSafeAssetPath("web", "/assets/../../etc/passwd"))
        assertNull(resolveSafeAssetPath("web", "/./index.html"))
        assertNull(resolveSafeAssetPath("web", "/assets\\app.js"))
        assertNull(resolveSafeAssetPath("web", "/index.html\u0000.png"))
    }

    @Test
    fun `HttpServer validatePostBodySize enforces limits and rejects chunked or invalid Content-Length`() {
        assertNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "1024")))
        assertNull(HttpServer.validatePostBodySize("/saveBookSource", emptyMap()))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to (11L * 1024 * 1024).toString())))
        assertNull(HttpServer.validatePostBodySize("/addLocalBook", mapOf("content-length" to (50L * 1024 * 1024).toString())))
        assertNotNull(HttpServer.validatePostBodySize("/addLocalBook", mapOf("content-length" to (300L * 1024 * 1024).toString())))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "-5")))
        assertNotNull(HttpServer.validatePostBodySize("/saveBookSource", mapOf("content-length" to "abc")))
        assertNotNull(
            HttpServer.validatePostBodySize(
                "/saveBookSource",
                mapOf("content-length" to "128", "transfer-encoding" to "chunked"),
            ),
        )
    }

    @Test
    fun `isSafeWebImageSrc allows safe relative and public URLs and blocks SSRF targets`() {
        assertTrue(isSafeWebImageSrc("images/cover.jpg"))
        assertTrue(isSafeWebImageSrc("https://cdn.example.com/cover.png"))
        assertFalse(isSafeWebImageSrc(""))
        assertFalse(isSafeWebImageSrc("//evil.example.com/a.png"))
        assertFalse(isSafeWebImageSrc("file:///etc/passwd"))
        assertFalse(isSafeWebImageSrc("javascript:alert(1)"))
        assertFalse(isSafeWebImageSrc("http://127.0.0.1/secret.png"))
        assertFalse(isSafeWebImageSrc("http://0x7f000001/secret.png"))
        assertFalse(isSafeWebImageSrc("http://169.254.169.254/latest/meta-data/"))
        assertFalse(isSafeWebImageSrc("http://[::1]/secret.png"))
        assertFalse(isSafeWebImageSrc("http://localhost:8080/a.png"))
    }
}
