package io.legado.app.help.coroutine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class Wave34CoroutineNullSafetyTest {

    private fun readSource(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `external cancellation does not trigger errorReturn or onError`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val errorCalled = AtomicBoolean(false)
        val successCalled = AtomicBoolean(false)

        val task = Coroutine.async(
            scope = scope,
            context = Dispatchers.Default,
            start = CoroutineStart.LAZY,
            executeContext = Dispatchers.Default,
        ) {
            started.countDown()
            delay(5_000)
            "never"
        }.onErrorReturn {
            "fallback"
        }.onSuccess {
            successCalled.set(true)
        }.onError {
            errorCalled.set(true)
        }
        task.invokeOnCompletion { completed.countDown() }
        task.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        task.cancel()
        assertTrue(completed.await(2, TimeUnit.SECONDS))
        assertFalse("External cancel must not hit onError", errorCalled.get())
        assertFalse("External cancel must not hit onSuccess/errorReturn", successCalled.get())
    }

    @Test
    fun `Wave 34 zero double-bang hotspots and CacheBookService shared dispatcher`() {
        val targets = listOf(
            "io/legado/app/help/gsyVideo/BiliDanmukuParser.kt",
            "io/legado/app/help/gsyVideo/ExoPlayerManager.kt",
            "io/legado/app/help/gsyVideo/VideoPlayer.kt",
            "io/legado/app/help/gsyVideo/ChoiceEpisodeDialog.kt",
            "io/legado/app/utils/FileDocExtensions.kt",
            "io/legado/app/utils/UriExtensions.kt",
            "io/legado/app/utils/HtmlFormatter.kt",
            "io/legado/app/ui/widget/recycler/DividerNoLast.kt",
            "io/legado/app/ui/widget/recycler/ViewPager2Container.kt",
            "io/legado/app/ui/widget/recycler/scroller/FastScroller.kt",
            "io/legado/app/ui/widget/SearchView.kt",
        )
        targets.forEach { path ->
            val src = readSource(path)
            assertFalse("Unexpected !! remaining in $path", src.contains("!!"))
        }

        val cacheService = readSource("io/legado/app/service/CacheBookService.kt")
        assertTrue(cacheService.contains("IO.limitedParallelism(threadCount)"))
        assertFalse(cacheService.contains("Executors.newFixedThreadPool"))

        val readConfig = readSource("io/legado/app/help/config/ReadBookConfig.kt")
        assertTrue(readConfig.contains("styleSelect.coerceIn(0, configList.lastIndex)"))
        assertEquals(true, readConfig.contains("configList.firstOrNull() ?: Config()"))
    }
}
