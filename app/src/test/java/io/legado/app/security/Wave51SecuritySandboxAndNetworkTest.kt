package io.legado.app.security

import com.script.rhino.RhinoClassShutter
import io.legado.app.api.controller.HEAD_TAG_REGEX
import io.legado.app.api.controller.isSafeResolvedAddress
import io.legado.app.help.http.injectRuleHtmlCsp
import io.legado.app.lib.webdav.resolveWebDavHttpUrl
import io.legado.app.model.analyzeRule.QueryTTF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress

class Wave51SecuritySandboxAndNetworkTest {

    @Test
    fun `RhinoClassShutter blocks FileDoc, internal file helpers, WebKit CookieManager, OkHttp, and Jsoup helper`() {
        val blocked = listOf(
            "io.legado.app.utils.FileDoc",
            "io.legado.app.utils.FileDocExtensionsKt",
            "io.legado.app.utils.DocumentUtils",
            "io.legado.app.utils.UriExtensionsKt",
            "io.legado.app.utils.PreferencesExtensionsKt",
            "io.legado.app.utils.AsyncFileHandler",
            "io.legado.app.help.RuleBigDataHelp",
            "io.legado.app.help.book.BookHelp",
            "io.legado.app.help.http.HttpHelperKt",
            "io.legado.app.model.localBook.LocalBook",
            "java.util.logging.FileHandler",
            "android.webkit.CookieManager",
            "okhttp3.OkHttpClient",
            "org.jsoup.helper.HttpConnection",
        )
        for (cls in blocked) {
            assertFalse("Expected blocked: $cls", RhinoClassShutter.visibleToScripts(cls))
        }
        // Source JS parsing still needs org.jsoup.Jsoup.parse(...)
        assertTrue(RhinoClassShutter.visibleToScripts("org.jsoup.Jsoup"))
    }

    @Test
    fun `isSafeResolvedAddress blocks IPv6 ULA, NAT64, and reserved IPv4 ranges`() {
        val blockedIps = listOf(
            "0.1.2.3",
            "100.64.0.1",
            "192.0.0.1",
            "198.18.0.1",
            "198.19.255.254",
            "240.0.0.1",
            "fc00::1",
            "fd12:3456:789a::1",
            "64:ff9b::127.0.0.1",
        )
        for (ip in blockedIps) {
            assertFalse("Expected blocked IP: $ip", isSafeResolvedAddress(InetAddress.getByName(ip)))
        }
        assertTrue(isSafeResolvedAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun `injectRuleHtmlCsp targets head tag without matching header element`() {
        val withHead = "<html><head><title>x</title></head><body><script>evil()</script></body></html>"
        val injected = injectRuleHtmlCsp(withHead)
        assertTrue(injected.contains("<head><meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'\"><title>x</title>"))

        val headerOnly = "<body><header>nav</header><div>body</div></body>"
        val prepended = injectRuleHtmlCsp(headerOnly)
        assertTrue(prepended.startsWith("<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'\"><body><header>"))
        assertNull(HEAD_TAG_REGEX.find("<header>nav</header>"))
    }

    @Test
    fun `resolveWebDavHttpUrl only rewrites leading scheme prefix`() {
        assertEquals(
            "https://dav.example.com/dav://nested/path",
            resolveWebDavHttpUrl("davs://dav.example.com/dav://nested/path"),
        )
        assertEquals(
            "http://dav.example.com/davs://nested",
            resolveWebDavHttpUrl("dav://dav.example.com/davs://nested"),
        )
        assertNull(resolveWebDavHttpUrl("file:///etc/passwd"))
    }

    @Test
    fun `QueryTTF rejects oversized name table count before allocation storm`() {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeInt(0x00010000) // sfntVersion
            out.writeShort(1) // numTables
            out.writeShort(0); out.writeShort(0); out.writeShort(0)
            // Table directory: "name", checksum, offset=28, length=12
            out.writeBytes("name")
            out.writeInt(0)
            out.writeInt(28)
            out.writeInt(12)
            // name table claiming 1000 records inside 12 bytes
            out.writeShort(0) // format
            out.writeShort(1000) // count
            out.writeShort(6) // stringOffset
            out.writeShort(0); out.writeShort(0); out.writeShort(0)
        }
        val fontBytes = baos.toByteArray()
        var threw = false
        try {
            QueryTTF(fontBytes)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected QueryTTF to reject malformed name record count", threw)
    }
}
