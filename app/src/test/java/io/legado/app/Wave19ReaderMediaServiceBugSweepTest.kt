package io.legado.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave19ReaderMediaServiceBugSweepTest {

    @Test
    fun readerLayoutAndSelectionFixesMatchContracts() {
        val textPage = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/entities/TextPage.kt")
        assertTrue(textPage.contains("textLines.firstOrNull()?.chapterPosition ?: 0"))
        assertTrue(textPage.contains("lines.firstOrNull() ?: return false"))
        assertTrue(textPage.contains("if (textLines.isEmpty() || lineIndex < 0) return 0"))
        assertTrue(textPage.contains("columnIndex.coerceIn(0, columns.size)"))

        val layout = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/provider/TextChapterLayout.kt")
        assertTrue(layout.contains("if (textPage.lines.isEmpty())"))
        assertTrue(layout.contains("if (textPage.lines.isNotEmpty() || textPages.isEmpty())"))

        val zhLayout = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/provider/ZhLayout.kt")
        assertTrue(zhLayout.contains("index > lineStartWordIndex + 1"))
        assertTrue(zhLayout.contains("if (index == lineStartWordIndex)"))

        val contentTextView = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/ContentTextView.kt")
        assertTrue(contentTextView.contains("lines.getOrNull("))
        assertTrue(contentTextView.contains("columns.isEmpty()"))

        val readMenu = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/ReadMenu.kt")
        assertTrue(readMenu.contains("unregisterContentObserver"))
    }

    @Test
    fun mediaServiceAndReaderModelFixesMatchContracts() {
        val audioService = readRepoFile("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        assertTrue(audioService.contains("loaded.config == Bitmap.Config.HARDWARE"))
        assertTrue(audioService.contains("loaded.copy(config, false)"))
        assertTrue(audioService.contains("Glide.with(this@AudioPlayService).clear(target)"))

        val videoService = readRepoFile("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        assertTrue(videoService.contains("if (playerInitialized) playerView.getCurrentPositionWhenPlaying() else 0L"))
        assertTrue(videoService.contains("Glide.with(this@VideoPlayService).clear(target)"))

        val audioPlay = readRepoFile("app/src/main/java/io/legado/app/model/AudioPlay.kt")
        assertTrue(audioPlay.contains("private fun startServiceCompat("))
        assertTrue(audioPlay.contains("targetContext.startForegroundServiceCompat(intent)"))
        assertTrue(audioPlay.contains("runCatching { targetContext.stopService(Intent(targetContext, AudioPlayService::class.java)) }"))

        val readAloud = readRepoFile("app/src/main/java/io/legado/app/model/ReadAloud.kt")
        assertTrue(readAloud.contains("private fun dispatchServiceCommand("))
        assertTrue(readAloud.contains("context.startForegroundServiceCompat(intent)"))
        assertTrue(readAloud.contains("runCatching { context.stopService(Intent(context, aloudClass)) }"))

        val ttsService = readRepoFile("app/src/main/java/io/legado/app/service/TTSReadAloudService.kt")
        assertTrue(ttsService.contains("if (pause) return"))
        assertFalse(ttsService.contains("if (paragraphMode && pause) return"))

        val httpTtsService = readRepoFile("app/src/main/java/io/legado/app/service/HttpReadAloudService.kt")
        assertTrue(httpTtsService.contains("val worker = launch {"))
        assertTrue(httpTtsService.contains("worker.join()"))
        assertTrue(httpTtsService.contains("NonCancellable"))

        val readManga = readRepoFile("app/src/main/java/io/legado/app/model/ReadManga.kt")
        assertTrue(readManga.contains("if (mCallback !== cb) return"))
        assertTrue(readManga.contains("var handedOff = false"))

        val readBook = readRepoFile("app/src/main/java/io/legado/app/model/ReadBook.kt")
        assertTrue(readBook.contains("var handedOff = false"))

        val mangaMenu = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/MangaMenu.kt")
        assertTrue(mangaMenu.contains("val bookSource = ReadManga.bookSource"))
        assertFalse(mangaMenu.contains("ReadBook"))

        val videoPlay = readRepoFile("app/src/main/java/io/legado/app/model/VideoPlay.kt")
        val cloneBlock = videoPlay.substringAfter("fun clonePlayState(").substringBefore("fun release(")
        assertTrue(cloneBlock.contains("sSwitchVideo = null"))
        assertTrue(cloneBlock.contains("sMediaPlayerListener = null"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
            .let { File(it, relativePath) }
            .readText()
            .replace("\r\n", "\n")
    }
}
