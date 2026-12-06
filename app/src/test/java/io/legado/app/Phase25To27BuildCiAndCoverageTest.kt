package io.legado.app

import io.legado.app.help.RuleComplete
import io.legado.app.help.book.ContentHelp
import io.legado.app.help.http.OkHttpExceptionInterceptor
import io.legado.app.help.http.RequestMethod
import io.legado.app.help.http.SSLHelper
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import java.io.File
import java.io.IOException

class Phase25To27BuildCiAndCoverageTest {

    @Test
    fun `ContentHelp reSegment strips duplicate heading and normalizes broken paragraphs and quotes`() {
        val raw = "第一章 初见\n今天天气不错，\n他说：&quot;你好啊。&quot;\n\"谢谢！\"\"不客气。\""
        val out = ContentHelp.reSegment(raw, "第一章 初见")

        assertFalse(out.startsWith("第一章"))
        assertFalse(out.contains("&quot;"))
        assertTrue(out.contains("今天天气不错，他说：“你好啊。”"))
        assertTrue(out.contains("”\n“"))
    }

    @Test
    fun `ContentHelp reSegment handles empty and whitespace inputs safely`() {
        assertEquals("", ContentHelp.reSegment("", ""))
        assertEquals("", ContentHelp.reSegment("   \n  \t  ", "标题"))
    }

    @Test
    fun `RuleComplete autoComplete completes CSS and XPath selectors and preserves regex or option tails`() {
        assertEquals("div.content@text", RuleComplete.autoComplete("div.content", type = 1))
        assertEquals("a.next@href", RuleComplete.autoComplete("a.next", type = 2))
        assertEquals("img.cover@src", RuleComplete.autoComplete("img.cover", type = 3))

        assertEquals("div.item@text##广告", RuleComplete.autoComplete("div.item##广告", type = 1))
        assertEquals("a.next@href,{\"webView\":true}", RuleComplete.autoComplete("a.next,{\"webView\":true}", type = 2))

        assertEquals("//div[@id='main']//text()", RuleComplete.autoComplete("//div[@id='main']", type = 1))
        assertEquals("//a//@href", RuleComplete.autoComplete("//a", type = 2))
        assertEquals("//img//@src", RuleComplete.autoComplete("//img", type = 3))

        assertEquals(null, RuleComplete.autoComplete(null))
        assertEquals("", RuleComplete.autoComplete(""))
        assertEquals("$.data.title", RuleComplete.autoComplete("$.data.title"))
        assertEquals("@js:result", RuleComplete.autoComplete("@js:result"))
        assertEquals("{{java.get('x')}}", RuleComplete.autoComplete("{{java.get('x')}}"))
        assertEquals("div.title", RuleComplete.autoComplete("div.title", preRule = "@js:true"))
        assertEquals("div.title", RuleComplete.autoComplete("div.title", type = 99))
    }

    @Test
    fun `OkHttpExceptionInterceptor passes through responses and wraps non-IOException Throwables`() {
        val request = Request.Builder().url("https://example.com").build()
        val expected = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()

        val okChain = Mockito.mock(Interceptor.Chain::class.java)
        Mockito.`when`(okChain.request()).thenReturn(request)
        Mockito.`when`(okChain.proceed(request)).thenReturn(expected)
        assertSame(expected, OkHttpExceptionInterceptor.intercept(okChain))

        val ioChain = Mockito.mock(Interceptor.Chain::class.java)
        Mockito.`when`(ioChain.request()).thenReturn(request)
        val ioEx = IOException("network timeout")
        Mockito.`when`(ioChain.proceed(request)).thenThrow(ioEx)
        val thrownIo = assertThrows(IOException::class.java) {
            OkHttpExceptionInterceptor.intercept(ioChain)
        }
        assertSame(ioEx, thrownIo)

        val runtimeChain = Mockito.mock(Interceptor.Chain::class.java)
        Mockito.`when`(runtimeChain.request()).thenReturn(request)
        val npe = IllegalStateException("unexpected state")
        Mockito.`when`(runtimeChain.proceed(request)).thenThrow(npe)
        val wrapped = assertThrows(IOException::class.java) {
            OkHttpExceptionInterceptor.intercept(runtimeChain)
        }
        assertSame(npe, wrapped.cause)
    }

    @Test
    fun `RequestMethod and SSLHelper provide expected HTTP and TLS helpers`() {
        assertEquals(listOf(RequestMethod.GET, RequestMethod.POST, RequestMethod.HEAD), RequestMethod.entries)
        assertTrue(SSLHelper.unsafeHostnameVerifier.verify("any.example.com", Mockito.mock(javax.net.ssl.SSLSession::class.java)))
        assertEquals(0, SSLHelper.unsafeTrustManager.acceptedIssuers.size)
        assertNotNull(SSLHelper.unsafeSSLSocketFactory)
        val params = SSLHelper.getSslSocketFactory(SSLHelper.unsafeTrustManager)
        assertNotNull(params)
        assertSame(SSLHelper.unsafeTrustManager, params!!.trustManager)
        val emptyParams = SSLHelper.getSslSocketFactory()
        assertNotNull(emptyParams)
        assertEquals(0, emptyParams!!.trustManager.acceptedIssuers.size)
    }

    @Test
    fun `Gradle catalog, build scripts, and CI workflows reflect Wave 8 hardening`() {
        val toml = readProjectFile("gradle/libs.versions.toml")
        assertTrue(toml.contains("compileSdk = \"36\""))
        assertFalse(toml.contains("protobuf-javalite"))
        assertFalse(toml.contains("glide-okhttp"))
        assertFalse(toml.contains("lifecycle-common-java8"))

        val props = readProjectFile("gradle.properties")
        assertTrue(props.contains("org.gradle.configuration-cache=false"))
        assertFalse(props.contains("org.gradle.unsafe.configuration-cache"))

        val appGradle = readProjectFile("app/build.gradle")
        assertTrue(appGradle.contains("id 'jacoco'"))
        assertTrue(appGradle.contains("base.archivesName ="))
        assertFalse(appGradle.contains("archivesBaseName"))
        assertFalse(appGradle.contains("libs.protobuf.javalite"))
        assertFalse(appGradle.contains("libs.glide.okhttp"))
        assertTrue(appGradle.contains("jacocoTestAppDebugUnitTestReport"))

        val testWf = readProjectFile(".github/workflows/test.yml")
        assertTrue(testWf.contains(":app:compileAppDebugAndroidTestKotlin"))
        assertTrue(testWf.contains(":app:lintAppDebug"))

        val betaWf = readProjectFile(".github/workflows/BetaRelease.yml")
        assertTrue(betaWf.contains(":${'$'}product:testAppReleaseUnitTest"))
        assertFalse(betaWf.contains("easingthemes/ssh-deploy@main"))
        assertTrue(betaWf.contains("easingthemes/ssh-deploy@v6.0.3"))

        val testReleaseWf = readProjectFile(".github/workflows/TestRelease.yml")
        assertTrue(testReleaseWf.contains(":${'$'}product:testAppReleaseUnitTest"))

        val releaseWf = readProjectFile(".github/workflows/release.yml")
        assertTrue(releaseWf.contains(":app:testAppReleaseUnitTest"))
    }

    private fun readProjectFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        val root = generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
        return File(root, relativePath).readText().replace("\r\n", "\n")
    }
}
