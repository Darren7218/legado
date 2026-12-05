package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TtsRetryPolicyTest {

    @Test
    fun shouldRetryTtsInitCapsConsecutiveAutoReinits() {
        assertTrue(shouldRetryTtsInit(0))
        assertFalse(shouldRetryTtsInit(1))
        assertFalse(shouldRetryTtsInit(2))

        assertTrue(shouldRetryTtsInit(1, maxAttempts = 2))
        assertFalse(shouldRetryTtsInit(2, maxAttempts = 2))
    }

    @Test
    fun speechChunkEndRespectsSentenceBoundariesAndSurrogates() {
        val text = "Hello world. Next sentence follows soon."
        assertEquals("Hello world. Next ".length, speechChunkEnd(text, 0, 20))
        assertEquals("第一句。".length, speechChunkEnd("第一句。第二句非常非常长", 0, 8))
        assertEquals(text.length, speechChunkEnd(text, 0, 100))

        val emoji = "\uD83D\uDE00\uD83D\uDE01"
        assertEquals(2, speechChunkEnd(emoji, 0, 3))
        assertEquals(0, pendingSpeechPageMoves(3, 1))
        assertEquals(2, pendingSpeechPageMoves(1, 3))
    }

    @Test
    fun ttsReadAloudServiceContractsProtectCallbacksAndCleanup() {
        val source = projectFile("src/main/java/io/legado/app/service/TTSReadAloudService.kt").readText()

        assertTrue(source.contains("shouldRetryTtsInit(ttsReinitAttempts)"))
        assertTrue(source.contains("callbackHandler.removeCallbacksAndMessages(null)"))
        assertTrue(source.contains("contentList.getOrNull(nowSpeak)"))
        assertTrue(source.contains("paragraphSpeechItems.getOrNull(index)"))
        assertTrue(source.contains("textChapter?.getParagraphs(readAloudByPage)?.getOrNull(nowSpeak)"))
        assertFalse(source.contains("checkNotNull(textChapter)"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
