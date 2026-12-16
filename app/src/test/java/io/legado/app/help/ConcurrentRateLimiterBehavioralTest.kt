package io.legado.app.help

import io.legado.app.data.entities.BookSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConcurrentRateLimiterBehavioralTest {

    @Test
    fun `withLimit passes through immediately when concurrentRate is blank or zero`() = runBlocking {
        val source = BookSource(bookSourceUrl = "https://example.com/nolimit", concurrentRate = "")
        val limiter = ConcurrentRateLimiter(source)
        val result = limiter.withLimit { "ok" }
        assertEquals("ok", result)
    }

    @Test
    fun `withLimit paces consecutive calls when interval rate is configured`() = runBlocking {
        val source = BookSource(
            bookSourceUrl = "https://example.com/paced-${System.nanoTime()}",
            concurrentRate = "1/40",
        )
        val limiter = ConcurrentRateLimiter(source)
        val startMs = System.nanoTime() / 1_000_000L
        assertEquals(1, limiter.withLimit { 1 })
        assertEquals(2, limiter.withLimit { 2 })
        val elapsedMs = (System.nanoTime() / 1_000_000L) - startMs
        assertTrue("Expected at least ~30ms pacing between calls, got ${elapsedMs}ms", elapsedMs >= 25L)
    }

    @Test
    fun `withLimit handles malformed concurrentRate without crashing`() = runBlocking {
        val source = BookSource(
            bookSourceUrl = "https://example.com/malformed-${System.nanoTime()}",
            concurrentRate = "not-a-rate",
        )
        val limiter = ConcurrentRateLimiter(source)
        assertEquals("safe", limiter.withLimit { "safe" })
    }
}
