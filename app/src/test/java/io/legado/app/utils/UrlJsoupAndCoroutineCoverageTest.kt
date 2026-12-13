package io.legado.app.utils

import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.analyzeRule.CustomUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import org.jsoup.Jsoup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class UrlJsoupAndCoroutineCoverageTest {

    @Test
    fun `UrlUtil and CustomUrl handle reserved chars, options, and suffixes`() {
        val escaped = UrlUtil.replaceReservedChar("a b#c?d=e&f/g:h%i")
        assertEquals("a%20b%23c%3Fd%3De%26f%2Fg%3Ah%25i", escaped)

        assertEquals("epub", UrlUtil.getSuffix("https://example.com/books/test.epub?dl=1#top", "bin"))
        assertEquals("txt", UrlUtil.getSuffix("https://example.com/books/novel.txt,{\"method\":\"GET\"}", "bin"))
        assertEquals("fallback", UrlUtil.getSuffix("https://example.com/noext", "fallback"))
        assertEquals("fallback", UrlUtil.getSuffix("https://example.com/file.toolongext", "fallback"))

        val customUrl = CustomUrl("https://example.com/api,{\"method\":\"POST\",\"retry\":2}")
        assertEquals("https://example.com/api", customUrl.getUrl())
        assertEquals("POST", customUrl.getAttr()["method"])
        customUrl.putAttribute("extra", "ok")
        assertTrue(customUrl.toString().contains("extra"))
        customUrl.putAttribute("extra", null)
        assertFalse(customUrl.getAttr().containsKey("extra"))
    }

    @Test
    fun `JsoupExtensions extract textArray and XML namespaces cleanly`() {
        val htmlDoc = Jsoup.parse(
            "<div><p>First line</p>Inline<br>Break<pre>  keep   spaces  </pre></div>"
        )
        val lines = htmlDoc.body().selectFirst("div")!!.textArray()
        assertArrayEquals(arrayOf("First line", "Inline", "Break", "keep   spaces"), lines)

        val davXml = Jsoup.parse(
            """
            <d:multistatus xmlns:d="DAV:" xmlns="urn:default">
              <d:response><d:href>/books/a.epub</d:href></d:response>
              <extra>default-ns</extra>
            </d:multistatus>
            """.trimIndent()
        )
        val prefixes = davXml.findNSPrefix("DAV:")
        assertTrue(prefixes.contains("d"))
        assertTrue(davXml.findNSPrefix("urn:default").contains(""))
        val hrefs = davXml.findNS("href", prefixes)
        assertEquals(1, hrefs.size)
        assertEquals("/books/a.epub", hrefs.first()!!.text())
        assertEquals(1, listOf(hrefs.first()!!).toElements().size)
    }

    @Test
    fun `Coroutine runs start, success, error, fallback, timeout, lazy start, and semaphore cleanly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val latch1 = CountDownLatch(1)
        val started = AtomicBoolean(false)
        val finallyCalled = AtomicBoolean(false)
        val resultRef = AtomicReference<String>()
        Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default
        ) {
            "ok"
        }.onStart(Dispatchers.Default) {
            started.set(true)
        }.onSuccess(Dispatchers.Default) {
            resultRef.set(it)
        }.onFinally(Dispatchers.Default) {
            finallyCalled.set(true)
            latch1.countDown()
        }.start()
        assertTrue(latch1.await(5, TimeUnit.SECONDS))
        assertTrue(started.get())
        assertTrue(finallyCalled.get())
        assertEquals("ok", resultRef.get())

        val latch2 = CountDownLatch(1)
        val errorRef = AtomicReference<Throwable>()
        Coroutine.async<String>(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default
        ) {
            error("boom")
        }.onError {
            errorRef.set(it)
            latch2.countDown()
        }.start()
        assertTrue(latch2.await(5, TimeUnit.SECONDS))
        assertEquals("boom", errorRef.get()?.message)

        val latch3 = CountDownLatch(1)
        val fallbackRef = AtomicReference<String>()
        Coroutine.async<String>(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default
        ) {
            error("recoverable")
        }.onErrorReturn {
            "recovered"
        }.onSuccess {
            fallbackRef.set(it)
            latch3.countDown()
        }.start()
        assertTrue(latch3.await(5, TimeUnit.SECONDS))
        assertEquals("recovered", fallbackRef.get())

        val latch4 = CountDownLatch(1)
        val timeoutError = AtomicReference<Throwable>()
        Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default
        ) {
            delay(500)
            "late"
        }.timeout { 30L }.onError {
            timeoutError.set(it)
            latch4.countDown()
        }.start()
        assertTrue(latch4.await(5, TimeUnit.SECONDS))
        assertTrue(timeoutError.get() != null)

        val latch5 = CountDownLatch(1)
        val lazyRan = AtomicInteger(0)
        val lazyJob = Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default,
            semaphore = Semaphore(1)
        ) {
            lazyRan.incrementAndGet()
        }.onSuccess {
            assertEquals(1, lazyRan.get())
        }
        lazyJob.invokeOnCompletion { latch5.countDown() }
        lazyJob.start()
        assertTrue(latch5.await(5, TimeUnit.SECONDS))
        assertEquals(1, lazyRan.get())
        assertTrue(lazyJob.isCompleted)
    }
}
