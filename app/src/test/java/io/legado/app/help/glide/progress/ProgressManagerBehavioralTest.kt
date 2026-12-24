package io.legado.app.help.glide.progress

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressManagerBehavioralTest {

    private val registeredUrls = mutableListOf<String>()

    @After
    fun cleanListeners() {
        registeredUrls.forEach { ProgressManager.removeListener(it) }
        registeredUrls.clear()
    }

    @Test
    fun `addListener strips url options notifies initial progress and auto-removes on completion`() {
        val rawUrl = "https://img.example.com/cover.jpg,{\"headers\":{\"Referer\":\"https://example.com\"}}"
        val bareUrl = "https://img.example.com/cover.jpg"
        registeredUrls += rawUrl

        val events = mutableListOf<Triple<Boolean, Int, Long>>()
        ProgressManager.addListener(rawUrl) { isComplete, percentage, bytesRead, _ ->
            events += Triple(isComplete, percentage, bytesRead)
        }

        // Initial listener call reports 1% started; registered under bare optionless URL
        assertEquals(listOf(Triple(false, 1, 0L)), events)
        assertNotNull(ProgressManager.getProgressListener(bareUrl))
        assertNull(ProgressManager.getProgressListener(rawUrl))

        ProgressManager.LISTENER.onProgress(bareUrl, 250L, 1000L)
        ProgressManager.LISTENER.onProgress(bareUrl, 254L, 1000L)
        ProgressManager.LISTENER.onProgress(bareUrl, 1000L, 1000L)

        assertEquals(
            listOf(
                Triple(false, 1, 0L),
                Triple(false, 25, 250L),
                Triple(false, 25, 254L),
                Triple(true, 100, 1000L),
            ),
            events,
        )
        assertNull(ProgressManager.getProgressListener(bareUrl))
    }

    @Test
    fun `unknown totalBytes does not mark chunked response as complete`() {
        val url = "https://cdn.example.com/chunked.png"
        registeredUrls += url

        val completions = mutableListOf<Boolean>()
        ProgressManager.addListener(url) { isComplete, _, _, _ ->
            completions += isComplete
        }

        ProgressManager.LISTENER.onProgress(url, 4096L, -1L)
        assertNotNull(ProgressManager.getProgressListener(url))
        assertEquals(listOf(false, false), completions)

        ProgressManager.removeListener(url)
        assertNull(ProgressManager.getProgressListener(url))
    }
}
