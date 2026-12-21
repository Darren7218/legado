package io.legado.app.help.http

import io.legado.app.help.CacheManager
import io.legado.app.help.http.CookieManager.getString
import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CookieManagerBehavioralTest {

    @Test
    fun mergeCookiesPreservesOrderOverridesDuplicatesAndSkipsBlanks() {
        assertNull(CookieManager.mergeCookies(null, "", "   "))
        assertEquals(
            "a=1; b=override; c=3",
            CookieManager.mergeCookies("a=1; b=old", null, "  ", "b=override; c=3"),
        )
        val map = CookieManager.mergeCookiesToMap("sid=one; theme=light", "sid=two; lang=en")
        assertEquals(listOf("sid", "theme", "lang"), map.keys.toList())
        assertEquals("two", map["sid"])
        assertEquals("light", map["theme"])
        assertEquals("en", map["lang"])
    }

    @Test
    fun pruneCookieKeysRemovesTargetedEntriesAndReturnsNullWhenEmpty() {
        assertNull(CookieManager.pruneCookieKeys(null, setOf("a")))
        assertNull(CookieManager.pruneCookieKeys("   ", setOf("a")))
        assertEquals("a=1; b=2", CookieManager.pruneCookieKeys("a=1; b=2", emptySet()))
        assertEquals("b=2", CookieManager.pruneCookieKeys("a=1; b=2; c=3", setOf("a", "c")))
        assertNull(CookieManager.pruneCookieKeys("a=1; b=2", setOf("a", "b")))
    }

    @Test
    fun sessionCookieKeysCanBePrunedAndClearedInMemory() {
        val domain = "behavioral-cookie-test.example"
        try {
            CacheManager.putMemory("${domain}_session_cookie", "session=abc; csrf=xyz; keep=1")
            assertEquals("session=abc; csrf=xyz; keep=1", CookieManager.getSessionCookie(domain))

            CookieManager.removeSessionCookieKeys(domain, listOf("session", "missing"))
            assertEquals("csrf=xyz; keep=1", CookieManager.getSessionCookie(domain))

            CookieManager.removeSessionCookieKeys(domain, listOf("csrf", "keep"))
            assertNull(CookieManager.getSessionCookie(domain))
        } finally {
            CacheManager.deleteMemory("${domain}_session_cookie")
        }
    }

    @Test
    fun cookieListGetStringFormatsOkHttpCookiesAndStoreHelpersRoundTrip() {
        val cookies = listOf(
            Cookie.Builder().name("token").value("t1").domain("example.com").build(),
            Cookie.Builder().name("mode").value("dark").domain("example.com").build(),
        )
        assertEquals("token=t1; mode=dark", cookies.getString())
        assertEquals("", emptyList<Cookie>().getString())

        val parsed = CookieStore.cookieToMap("a=1; flag; b = val=2 ; c=null; empty= ")
        assertEquals(mapOf("a" to "1", "b" to "val=2", "c" to "null"), parsed)
        assertEquals("a=1; b=2", CookieStore.mergeCookieValues("a=0; b=2", "a=1"))
        assertEquals("a=1", CookieStore.mergeCookieValues("", "a=1"))
    }
}
