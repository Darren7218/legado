package io.legado.app.security

import com.script.rhino.RhinoClassShutter
import com.script.rhino.RhinoWrapFactory
import io.legado.app.api.controller.isSafeResolvedAddress
import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.help.SafeJsoupResponse
import io.legado.app.help.http.RULE_HTML_CSP_META
import io.legado.app.help.http.injectRuleHtmlCsp
import io.legado.app.model.analyzeRule.AnalyzeByJSonPath
import org.htmlunit.corejs.javascript.Context
import org.htmlunit.corejs.javascript.Function
import org.htmlunit.corejs.javascript.Scriptable
import org.htmlunit.corejs.javascript.lc.type.TypeInfo
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.URL

class Wave57RegressionsAndSecurityTest {

    @Test
    fun `RhinoClassShutter blocks newly identified classpath escapes and allows SafeJsoupResponse`() {
        val blocked = listOf(
            "org.apache.commons.text.lookup.StringLookupFactory",
            "cn.hutool.core.util.URLUtil",
            "cn.hutool.core.util.ZipUtil",
            "cn.hutool.core.util.SystemPropsUtil",
            "cn.hutool.core.thread.ThreadUtil",
            "cn.hutool.core.net.NetUtil",
            "cn.hutool.core.compiler.CompilerUtil",
            "kotlin.io.FilesKt",
            "kotlin.concurrent.ThreadsKt",
            "kotlinx.coroutines.GlobalScope",
            "org.nanohttpd.protocols.http.NanoHTTPD",
            "io.ktor.server.engine.EmbeddedServer",
            "me.zhanghai.android.libarchive.Archive",
            "org.jsoup.helper.HttpConnection",
        )
        blocked.forEach { cls ->
            assertFalse("Expected blocked: $cls", RhinoClassShutter.visibleToScripts(cls))
        }
        assertTrue(RhinoClassShutter.visibleToScripts(SafeJsoupResponse::class.java.name))
    }

    @Test
    fun `Rhino blocks URL content System properties Jsoup connect and URL parse overloads`() {
        val cx = Context.enter()
        try {
            val scope = cx.initStandardObjects()
            val wrappedUrl = RhinoWrapFactory.wrapAsJavaObject(
                cx,
                scope,
                URL("https://example.com"),
                null as TypeInfo?,
            ) as Scriptable
            assertEquals(Scriptable.NOT_FOUND, wrappedUrl.get("content", wrappedUrl))
            assertFalse(wrappedUrl.has("content", wrappedUrl))

            val sysClass = RhinoWrapFactory.wrapJavaClass(cx, scope, System::class.java)
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("properties", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("inheritedChannel", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("securityManager", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("getSecurityManager", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("setSecurityManager", sysClass))

            val jsoupClass = RhinoWrapFactory.wrapJavaClass(cx, scope, Jsoup::class.java)
            assertEquals(Scriptable.NOT_FOUND, jsoupClass.get("connect", jsoupClass))
            assertEquals(Scriptable.NOT_FOUND, jsoupClass.get("newSession", jsoupClass))
            val parseFn = jsoupClass.get("parse", jsoupClass) as Function
            assertThrows(SecurityException::class.java) {
                parseFn.call(cx, scope, jsoupClass, arrayOf(URL("https://example.com"), 1000))
            }
            val parsed = parseFn.call(cx, scope, jsoupClass, arrayOf("<p>ok</p>"))
            val doc = Context.jsToJava(parsed, Document::class.java) as Document
            assertEquals("ok", doc.text())
        } finally {
            Context.exit()
        }
    }

    @Test
    fun `injectRuleHtmlCsp skips HTML comments and strengthens CSP directives`() {
        val commented = "<!-- <head>fake</head> --><html><head><title>real</title></head><body></body></html>"
        val out = injectRuleHtmlCsp(commented)
        assertTrue(out.startsWith("<!-- <head>fake</head> --><html><head>$RULE_HTML_CSP_META<title>real</title>"))
        assertTrue(RULE_HTML_CSP_META.contains("frame-src 'none'"))
        assertTrue(RULE_HTML_CSP_META.contains("object-src 'none'"))
        assertTrue(RULE_HTML_CSP_META.contains("base-uri 'none'"))
    }

    @Test
    fun `isSafeWebImageSrc allows fc and fd domains while blocking IPv6 transition ranges`() {
        assertTrue(isSafeWebImageSrc("https://fc2.com/cover.jpg"))
        assertTrue(isSafeWebImageSrc("https://fcdn.example.com/a.png"))
        assertFalse(isSafeWebImageSrc("http://[fc00::1]/a.png"))
        assertFalse(isSafeWebImageSrc("http://[fd12::1]/a.png"))
        for (ip in listOf("::127.0.0.1", "::ffff:0:127.0.0.1", "64:ff9b:1::1", "2002:7f00:0001::1", "2001:0000:4136:e378::1")) {
            assertFalse("Expected blocked IPv6 transition: $ip", isSafeResolvedAddress(InetAddress.getByName(ip)))
        }
    }

    @Test
    fun `AnalyzeByJSonPath does not stringify JSON null to literal null`() {
        val analyzer = AnalyzeByJSonPath("""{"a":null,"b":[1,null,2],"c":"fallback"}""")
        assertEquals("", analyzer.getString("$.a"))
        assertEquals("fallback", analyzer.getString("$.a||$.c"))
        assertEquals("1\n2", analyzer.getString("$.b"))
        assertEquals(emptyList<String>(), analyzer.getStringList("$.a"))
        assertEquals(listOf("1", "2"), analyzer.getStringList("$.b"))
    }
}
