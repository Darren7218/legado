package io.legado.app.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FlowExtensionsBehavioralTest {

    @Test
    fun `onEachParallel and mapParallel respect concurrency bound`() = runBlocking {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)

        val result = (1..8).asFlow()
            .onEachParallel(concurrency = 3) {
                val current = active.incrementAndGet()
                peak.accumulateAndGet(current, ::maxOf)
                delay(20)
                active.decrementAndGet()
            }
            .mapParallel(concurrency = 3) { it * 10 }
            .toList()

        assertTrue("Expected bounded concurrency <= 3, saw ${peak.get()}", peak.get() in 1..3)
        assertEquals(setOf(10, 20, 30, 40, 50, 60, 70, 80), result.toSet())
    }

    @Test
    fun `safe parallel operators absorb non-cancellation errors and propagate CancellationException`() = runBlocking {
        val mapped = listOf(1, 2, 3, 4).asFlow()
            .mapParallelSafe(concurrency = 2) { v ->
                if (v == 2) error("skip item 2")
                v * 2
            }
            .toList()
        assertEquals(setOf(2, 6, 8), mapped.toSet())

        val onEachSeen = mutableListOf<Int>()
        val afterSafe = listOf(1, 2, 3).asFlow()
            .onEachParallelSafe(concurrency = 2) { v ->
                if (v == 2) throw IllegalArgumentException("ignore")
            }
            .toList()
        onEachSeen.addAll(afterSafe)
        assertEquals(setOf(1, 2, 3), onEachSeen.toSet())

        // Per-item exceptions must not cancel sibling items;
        // collector scope cancellation must propagate via ensureActive().
        try {
            coroutineScope {
                val scope = this
                flow {
                    emit(1)
                    emit(2)
                }.mapParallelSafe(concurrency = 2) { v ->
                    if (v == 2) {
                        scope.cancel()
                        throw IllegalStateException("after cancel")
                    }
                    v
                }.toList()
            }
            fail("Expected collector CancellationException to propagate")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `mapNotNullParallel filters null results and async helpers preserve order`() = runBlocking {
        val nonNulls = listOf(1, 2, 3, 4, 5).asFlow()
            .mapNotNullParallel(concurrency = 2) { v ->
                if (v % 2 == 0) v.toString() else null
            }
            .toList()
        assertEquals(setOf("2", "4"), nonNulls.toSet())

        val sequential = listOf("a", "b", "c").asFlow()
            .mapAsync(concurrency = 1) { it.uppercase() }
            .toList()
        assertEquals(listOf("A", "B", "C"), sequential)

        val parallelIndexed = listOf("x", "y", "z").asFlow()
            .mapAsyncIndexed(concurrency = 2) { idx, value ->
                delay((3 - idx) * 10L)
                "$idx:$value"
            }
            .toList()
        assertEquals(listOf("0:x", "1:y", "2:z"), parallelIndexed)

        val indexedValues = mutableListOf<Pair<Int, String>>()
        val mapped = listOf("m", "n").asFlow()
            .onEachIndexed { index, value -> indexedValues += index to value }
            .mapIndexed { index, value -> "$value#$index" }
            .toList()
        assertEquals(listOf(0 to "m", 1 to "n"), indexedValues)
        assertEquals(listOf("m#0", "n#1"), mapped)
    }
}
