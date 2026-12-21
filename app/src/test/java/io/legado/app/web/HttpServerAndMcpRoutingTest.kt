package io.legado.app.web

import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeStringUtf8
import io.legado.app.api.controller.isSafeResolvedAddress
import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.web.mcp.McpAccess
import io.legado.app.web.mcp.configureMcp
import io.legado.app.web.mcp.validateMcpContentLength
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class HttpServerAndMcpRoutingTest {

    @Test
    fun httpServerGatesAllSensitiveWriteAndSourceReadRoutes() {
        val expectedWrites = setOf(
            "/saveBook",
            "/deleteBook",
            "/saveBookProgress",
            "/addLocalBook",
            "/saveReadConfig",
            "/saveBookSource",
            "/saveBookSources",
            "/deleteBookSources",
            "/saveRssSource",
            "/saveRssSources",
            "/deleteRssSources",
        )
        assertTrue(HttpServer.PROTECTED_SOURCE_WRITE_ROUTES.containsAll(expectedWrites))
        assertTrue(HttpServer.KNOWN_POST_ROUTES.containsAll(expectedWrites))
        assertTrue(HttpServer.KNOWN_POST_ROUTES.contains("/saveJsSource"))

        val expectedReads = setOf(
            "/getBookSource",
            "/getBookSources",
            "/getRssSource",
            "/getRssSources",
            "/getHttpLogs",
            "/getHttpLog",
            "/image",
        )
        assertTrue(HttpServer.PROTECTED_HTTP_LOG_READ_ROUTES.containsAll(expectedReads))
    }

    @Test
    fun httpServerValidatePostBodySizeChecksExactBoundaries() {
        val tenMiB = 10L * 1024L * 1024L
        val twoHundredMiB = 200L * 1024L * 1024L
        assertNull(HttpServer.validatePostBodySize("/saveBook", mapOf("content-length" to tenMiB.toString())))
        assertNotNull(HttpServer.validatePostBodySize("/saveBook", mapOf("content-length" to (tenMiB + 1).toString())))
        assertNull(HttpServer.validatePostBodySize("/addLocalBook", mapOf("content-length" to twoHundredMiB.toString())))
        assertNotNull(HttpServer.validatePostBodySize("/addLocalBook", mapOf("content-length" to (twoHundredMiB + 1).toString())))
    }

    @Test
    fun mcpEnforcesContentLengthAndAuthPrecedence() = testApplication {
        application {
            configureMcp(
                tokenRequiredProvider = { true },
                tokenProvider = { "tok-123" },
                unauthorizedMessage = { "denied" },
                allowedHosts = listOf("localhost"),
                allowedOrigins = listOf("http://localhost"),
            ) {
                Server(
                    serverInfo = Implementation(name = "test", version = "1"),
                    options = ServerOptions(capabilities = ServerCapabilities()),
                )
            }
        }

        // Auth failure (401) must precede oversized Content-Length (413)
        val unauthTooLarge = client.request(McpAccess.PATH) {
            method = HttpMethod.Post
            header(HttpHeaders.Host, "localhost")
            contentType(ContentType.Application.Json)
            setBody(ByteArray(2 * 1024 * 1024 + 1))
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthTooLarge.status)

        // Ktor's test client overwrites raw Content-Length headers, so verify header parsing directly too
        assertEquals(
            HttpStatusCode.BadRequest to "Invalid Content-Length header",
            validateMcpContentLength("abc", isPost = true),
        )
        assertEquals(
            HttpStatusCode.LengthRequired to "Content-Length header is required",
            validateMcpContentLength(null, isPost = true),
        )
        assertNull(validateMcpContentLength(null, isPost = false))
        assertEquals(
            HttpStatusCode.PayloadTooLarge to "Request body too large",
            validateMcpContentLength("-1", isPost = true),
        )
        assertNull(validateMcpContentLength((2L * 1024L * 1024L).toString(), isPost = true))
        assertEquals(
            HttpStatusCode.PayloadTooLarge to "Request body too large",
            validateMcpContentLength((2L * 1024L * 1024L + 1L).toString(), isPost = true),
        )

        // Valid token with oversized body -> 413 Payload Too Large
        val tooLarge = client.request(McpAccess.PATH) {
            method = HttpMethod.Post
            header(HttpHeaders.Host, "localhost")
            header(McpAccess.TOKEN_HEADER, "tok-123")
            contentType(ContentType.Application.Json)
            setBody(ByteArray(2 * 1024 * 1024 + 1))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, tooLarge.status)
        assertEquals("Request body too large", tooLarge.bodyAsText())

        // Valid token with streaming body (no Content-Length) -> 411 Length Required
        val streaming = client.request(McpAccess.PATH) {
            method = HttpMethod.Post
            header(HttpHeaders.Host, "localhost")
            header(McpAccess.TOKEN_HEADER, "tok-123")
            setBody(object : OutgoingContent.WriteChannelContent() {
                override val contentType: ContentType = ContentType.Application.Json
                override suspend fun writeTo(channel: ByteWriteChannel) {
                    channel.writeStringUtf8("{}")
                }
            })
        }
        assertEquals(HttpStatusCode.LengthRequired, streaming.status)
    }

    @Test
    fun webImageSsrfAndJsGuardsBlockDangerousUrlsAndAddresses() {
        assertFalse(isSafeWebImageSrc("https://example.com/a.jpg@js:1"))
        assertFalse(isSafeWebImageSrc("https://example.com/a.jpg<js>1</js>"))
        assertFalse(isSafeWebImageSrc("https://example.com/{{expr}}"))
        assertFalse(isSafeWebImageSrc("https://example.com/a.jpg,{\"x\":1}"))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("0.0.0.0")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("169.254.1.1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("224.0.0.1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("100.64.0.5")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("::1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("fe80::1")))
        assertTrue(isSafeResolvedAddress(InetAddress.getByName("93.184.216.34")))
    }
}
