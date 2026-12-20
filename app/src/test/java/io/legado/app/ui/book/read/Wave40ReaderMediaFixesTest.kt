package io.legado.app.ui.book.read

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave40ReaderMediaFixesTest {

    private fun readRepo(path: String): String {
        val root = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .first { File(it, "settings.gradle").isFile }
        return File(root, path).readText().replace("\r\n", "\n")
    }

    @Test
    fun `Media3 MediaSession IDs are unique per service and instance`() {
        val readAloud = readRepo("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        val audioPlay = readRepo("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        assertTrue(readAloud.contains("id = \"readAloud:\${this::class.simpleName}:\${mediaSessionIdSeq.incrementAndGet()}\""))
        assertTrue(audioPlay.contains("id = \"audioPlay:\${audioSessionIdSeq.incrementAndGet()}\""))
        assertFalse(audioPlay.contains("id = \"readAloud\""))
    }

    @Test
    fun `video Activity and FloatingWindow handoff preserves active player`() {
        val activity = readRepo("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        val service = readRepo("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        val startFloating = activity.substringAfter("private fun startFloatingWindow()")
            .substringBefore("override fun observeLiveBus()")
        assertTrue(startFloating.contains("forwardedToFloatingWindow = true"))
        assertTrue(service.contains("handingOffToActivity = true"))
        assertTrue(service.contains("if (playerInitialized && !handingOffToActivity)"))
    }

    @Test
    fun `HTTP danmaku loads off Main and FileInputStream uses try-with-resources`() {
        val videoPlay = readRepo("app/src/main/java/io/legado/app/model/VideoPlay.kt")
        val videoPlayer = readRepo("app/src/main/java/io/legado/app/help/gsyVideo/VideoPlayer.kt")
        assertTrue(videoPlay.contains("danmaku.startsWith(\"http\", ignoreCase = true)"))
        assertTrue(videoPlayer.contains("FileInputStream(danmakuFile).use"))
    }

    @Test
    fun `HttpReadAloudService prefetch does not pause playback and ReadAloudDialog avoids triple intent`() {
        val httpTts = readRepo("app/src/main/java/io/legado/app/service/HttpReadAloudService.kt")
        val dialog = readRepo("app/src/main/java/io/legado/app/ui/book/read/config/ReadAloudDialog.kt")
        assertTrue(httpTts.contains("if (!isPrefetch && isSessionActive(sessionId))"))
        assertTrue(httpTts.contains("if (!prefetch && isSessionActive(sessionId))"))
        val rateFn = dialog.substringAfter("private fun upTtsSpeechRate()")
            .substringBefore("private fun upEngineName()")
        assertFalse(rateFn.contains("ReadAloud.pause("))
        assertFalse(rateFn.contains("ReadAloud.resume("))
    }

    @Test
    fun `SimulationPageDelegate drops nested SDK O check and guards empty bitmaps`() {
        val sim = readRepo("app/src/main/java/io/legado/app/ui/book/read/page/delegate/SimulationPageDelegate.kt")
        assertTrue(sim.contains("if (curBitmap == null && prevBitmap == null && nextBitmap == null) return"))
        assertTrue(sim.contains("if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)"))
        assertFalse(sim.contains("} else {\n            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)"))
    }

    @Test
    fun `ReadMenu unregisters prior ContentObserver and AudioPlayActivity honors config change`() {
        val readMenu = readRepo("app/src/main/java/io/legado/app/ui/book/read/ReadMenu.kt")
        val audioActivity = readRepo("app/src/main/java/io/legado/app/ui/book/audio/AudioPlayActivity.kt")
        assertTrue(readMenu.contains("contentObserver?.let {\n                context.contentResolver.unregisterContentObserver(it)"))
        assertTrue(audioActivity.contains("if (!isChangingConfigurations && AudioPlay.status != Status.PLAY)"))
    }
}
