package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HttpReadAloudSafetyTest {

    @Test
    fun computeHttpTtsProgressLoopClampsBoundsAndPreventsZeroDelaySpin() {
        assertEquals(
            HttpTtsProgressLoop(startCharIndex = 5, stepDelayMs = 100L),
            computeHttpTtsProgressLoop(durationMs = 1_000L, currentPositionMs = 500L, textLength = 10),
        )
        assertEquals(
            HttpTtsProgressLoop(startCharIndex = 0, stepDelayMs = 1L),
            computeHttpTtsProgressLoop(durationMs = 20L, currentPositionMs = -50L, textLength = 100),
        )
        assertEquals(
            HttpTtsProgressLoop(startCharIndex = 100, stepDelayMs = 1L),
            computeHttpTtsProgressLoop(durationMs = 20L, currentPositionMs = 999L, textLength = 100),
        )
        assertNull(computeHttpTtsProgressLoop(durationMs = 0L, currentPositionMs = 0L, textLength = 10))
        assertNull(computeHttpTtsProgressLoop(durationMs = -1L, currentPositionMs = 0L, textLength = 10))
        assertNull(computeHttpTtsProgressLoop(durationMs = 100L, currentPositionMs = 0L, textLength = 0))
    }

    @Test
    fun httpReadAloudServiceGuardsContentAccessProgressLoopAndMediaCleanup() {
        val source = projectFile("src/main/java/io/legado/app/service/HttpReadAloudService.kt")
            .readText()
            .replace("\r\n", "\n")

        assertTrue(source.contains("contentList.getOrNull(nowSpeak)"))
        assertTrue(source.contains("computeHttpTtsProgressLoop("))
        assertTrue(source.contains("exoPlayer.currentMediaItem?.localConfiguration?.uri?.path ?: return"))
        assertFalse(source.contains("mediaItem.localConfiguration!!.uri.path!!"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
