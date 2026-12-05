package io.legado.app.help.http

import android.webkit.CookieManager as AndroidCookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.iki.elonen.NanoHTTPD
import io.legado.app.data.appDb
import io.legado.app.help.CacheManager
import io.legado.app.utils.NetworkUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import kotlin.system.measureTimeMillis

@RunWith(AndroidJUnit4::class)
class BackstageWebViewUiTest {

    @Test
    fun getStrResponseAwaitsCookieSyncBeforeReturning() = runBlocking {
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val html = "<html><head><title>Cookie Page</title></head><body>COOKIE_BODY</body></html>"
                return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html).apply {
                    addHeader("Set-Cookie", "cf_clearance=synced_before_return; Path=/")
                }
            }
        }
        server.start()
        val url = "http://127.0.0.1:${server.listeningPort}/cookie-page"
        val domain = NetworkUtils.getSubDomain(url)
        try {
            clearCookies(url, domain)
            val response = BackstageWebView(
                url = url,
                tag = domain,
                timeout = 30_000L,
            ).getStrResponse()

            assertTrue(response.body.orEmpty().contains("COOKIE_BODY"))
            assertEquals("synced_before_return", CookieStore.getKey(url, "cf_clearance"))
        } finally {
            clearCookies(url, domain)
            server.stop()
        }
    }

    @Test
    fun concurrentResultInjectionsStayIsolatedPerInstance() = runBlocking {
        val html = "<html><body><div>rule host</div></body></html>"
        val results = listOf(
            async {
                BackstageWebView(
                    url = "https://example.com/a",
                    html = html,
                    result = "alpha-payload",
                    javaScript = "window.result",
                    isRule = true,
                    delayTime = 100L,
                    timeout = 30_000L,
                ).getStrResponse().body
            },
            async {
                BackstageWebView(
                    url = "https://example.com/b",
                    html = html,
                    result = "beta-payload",
                    javaScript = "window.result",
                    isRule = true,
                    delayTime = 100L,
                    timeout = 30_000L,
                ).getStrResponse().body
            },
        ).awaitAll()

        assertEquals(listOf("alpha-payload", "beta-payload"), results)
    }

    @Test
    fun getStrResponseTracksFinalUrlAfterRedirect() = runBlocking {
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                if (session.uri == "/start") {
                    return newFixedLengthResponse(Response.Status.REDIRECT, "text/plain", "").apply {
                        addHeader("Location", "/landing")
                    }
                }
                return newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    "<html><body>LANDED_OK</body></html>"
                )
            }
        }
        server.start()
        val startUrl = "http://127.0.0.1:${server.listeningPort}/start"
        try {
            val response = BackstageWebView(
                url = startUrl,
                timeout = 30_000L,
            ).getStrResponse()

            assertTrue("Expected redirected URL ending with /landing but was ${response.url}", response.url.endsWith("/landing"))
            assertTrue(response.body.orEmpty().contains("LANDED_OK"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun getStrResponseFailsFastOnMainFrameErrorInsteadOfTimingOut() = runBlocking {
        val closedSocket = ServerSocket(0)
        val deadPort = closedSocket.localPort
        closedSocket.close()
        val deadUrl = "http://127.0.0.1:$deadPort/unreachable"

        val elapsed = measureTimeMillis {
            try {
                BackstageWebView(
                    url = deadUrl,
                    timeout = 30_000L,
                ).getStrResponse()
                fail("Expected BackstageWebView to fail on main-frame error")
            } catch (_: Throwable) {
                // Expected fast failure before 30s timeout
            }
        }

        assertTrue("Expected fast failure (<15000ms) instead of waiting for 30s timeout, took ${elapsed}ms", elapsed < 15_000L)
    }

    private fun clearCookies(url: String, domain: String) {
        CookieStore.removeCookie(url)
        CacheManager.deleteMemory("${domain}_cookie")
        CacheManager.deleteMemory("${domain}_session_cookie")
        appDb.cookieDao.delete(domain)
        runCatching {
            val cm = AndroidCookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
    }
}
