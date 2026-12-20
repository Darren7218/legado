package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ForegroundServicesHardeningTest {

    @Test
    fun exportBookQueueMaintainsFifoDeduplicationAndDraining() {
        val queue = ExportBookQueue<String>()
        assertNull(queue.pollFirst())
        assertEquals(0, queue.size())

        assertTrue(queue.enqueueIfAbsent("book-1", "epub"))
        assertTrue(queue.enqueueIfAbsent("book-2", "pdf"))
        assertFalse(queue.enqueueIfAbsent("book-1", "txt"))
        assertEquals(2, queue.size())

        assertEquals("book-1" to "epub", queue.pollFirst())
        assertEquals(1, queue.size())
        assertTrue(queue.enqueueIfAbsent("book-1", "txt"))
        assertEquals(listOf("book-2", "book-1"), queue.drainKeys())
        assertEquals(0, queue.size())
        assertNull(queue.pollFirst())
    }

    @Test
    fun normalizeServiceThreadCountAndResolveCacheChapterRangeClampSafely() {
        assertEquals(1, normalizeServiceThreadCount(0, maxThreads = 16))
        assertEquals(1, normalizeServiceThreadCount(-5, maxThreads = 16))
        assertEquals(8, normalizeServiceThreadCount(8, maxThreads = 16))
        assertEquals(16, normalizeServiceThreadCount(100, maxThreads = 16))
        assertEquals(1, normalizeServiceThreadCount(5, maxThreads = 0))

        assertEquals(0..9, resolveCacheChapterRange(0, -1, 9))
        assertEquals(2..9, resolveCacheChapterRange(2, 50, 9))
        assertEquals(0..4, resolveCacheChapterRange(-3, 4, 9))
        assertNull(resolveCacheChapterRange(0, 5, -1))
        assertNull(resolveCacheChapterRange(6, 4, 9))
    }

    @Test
    fun foregroundServicesEnforceLifecycleConcurrencyAndSafetyContracts() {
        val audioSource = projectFile("src/main/java/io/legado/app/service/AudioPlayService.kt")
            .readText()
            .replace("\r\n", "\n")
        val audioOnDestroy = audioSource.substringAfter("override fun onDestroy()")
            .substringBefore("private fun play(")
        assertTrue(
            audioOnDestroy.indexOf("upMediaSessionPlaybackState(MediaPlaybackState.STOPPED)") in
                0 until audioOnDestroy.indexOf("mediaSession.release()")
        )
        assertTrue(audioSource.contains("wakeLockDelegate.isInitialized()"))
        assertTrue(audioSource.contains("if (wakeLock.isHeld) wakeLock.release()"))
        assertTrue(audioOnDestroy.contains("unregisterReceiver(receiver)"))
        assertTrue(audioOnDestroy.contains("if (notificationJob == null)"))

        val exportSource = projectFile("src/main/java/io/legado/app/service/ExportBookService.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(exportSource.contains("ExportBookQueue<ExportConfig>()"))
        assertFalse(exportSource.contains("intent.getStringExtra(\"bookUrl\")!!"))
        assertTrue(exportSource.contains("exportJob?.cancel()"))

        val cacheSource = projectFile("src/main/java/io/legado/app/service/CacheBookService.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(cacheSource.contains("normalizeServiceThreadCount("))
        assertTrue(cacheSource.contains("resolveCacheChapterRange("))
        assertTrue(cacheSource.contains("downloadJob?.isActive != true"))
        val cacheOnDestroy = cacheSource.substringAfter("override fun onDestroy()")
            .substringBefore("private fun addDownloadData(")
        assertTrue(cacheOnDestroy.contains("CacheBook.close()"))
        assertTrue(cacheSource.contains("IO.limitedParallelism(threadCount)"))
        assertFalse(cacheOnDestroy.contains("cachePool.close()"))

        val checkSource = projectFile("src/main/java/io/legado/app/service/CheckSourceService.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(checkSource.contains("normalizeServiceThreadCount("))
        assertTrue(checkSource.contains("runInterruptible"))
        assertTrue(checkSource.contains("socket.close()"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
