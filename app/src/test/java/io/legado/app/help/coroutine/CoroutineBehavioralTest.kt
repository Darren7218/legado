package io.legado.app.help.coroutine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CoroutineBehavioralTest {

    @Test
    fun `semaphore is released after error and after external cancellation`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val semaphore = Semaphore(1)

        val errDone = CountDownLatch(1)
        Coroutine.async<String>(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default,
            semaphore = semaphore,
        ) {
            throw IllegalStateException("boom")
        }.onError {
            errDone.countDown()
        }.start()
        assertTrue(errDone.await(2, TimeUnit.SECONDS))
        assertEquals(1, semaphore.availablePermits)

        val started = CountDownLatch(1)
        val cancelledDone = CountDownLatch(1)
        val cancelTask = Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default,
            semaphore = semaphore,
        ) {
            started.countDown()
            delay(5_000)
        }
        cancelTask.invokeOnCompletion { cancelledDone.countDown() }
        cancelTask.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        cancelTask.cancel()
        assertTrue(cancelledDone.await(2, TimeUnit.SECONDS))
        assertEquals(1, semaphore.availablePermits)
    }

    @Test
    fun `timeout triggers onErrorReturn fallback when configured`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val done = CountDownLatch(1)
        val result = AtomicReference<String>()
        val errorHit = AtomicBoolean(false)

        Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default,
        ) {
            delay(500)
            "late"
        }.timeout(25L).onErrorReturn {
            "timed-out-fallback"
        }.onError {
            errorHit.set(true)
            done.countDown()
        }.onSuccess {
            result.set(it)
            done.countDown()
        }.start()

        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertFalse(errorHit.get())
        assertEquals("timed-out-fallback", result.get())
    }

    @Test
    fun `concurrent tasks execute callbacks safely`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val count = 20
        val latch = CountDownLatch(count)
        val sum = AtomicInteger(0)

        repeat(count) { i ->
            Coroutine.async(
                scope = scope,
                context = Dispatchers.Default,
                start = CoroutineStart.LAZY,
                executeContext = Dispatchers.Default,
            ) {
                i + 1
            }.onSuccess {
                sum.addAndGet(it)
                latch.countDown()
            }.start()
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(count * (count + 1) / 2, sum.get())
    }
}
