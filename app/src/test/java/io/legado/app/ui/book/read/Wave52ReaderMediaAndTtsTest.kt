package io.legado.app.ui.book.read

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave52ReaderMediaAndTtsTest {

    private fun readAppFile(path: String): String {
        val candidates = listOf(File(path), File("app/$path"))
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("File not found: $path")
    }

    @Test
    fun `ReadBook and ReadManga validate live chapter offset before assigning slots`() {
        val readBook = readAppFile("src/main/java/io/legado/app/model/ReadBook.kt")
        assertTrue(readBook.contains("if (chapter.index - durChapterIndex != offset)"))
        assertTrue(readBook.contains("chapterAwaitLoadingJobs.iterator()"))

        val readManga = readAppFile("src/main/java/io/legado/app/model/ReadManga.kt")
        assertTrue(readManga.contains("0 -> curMangaChapter = mangaChapter"))
    }

    @Test
    fun `TextColumn and TextLine avoid mutating shared paints and recycle pooled paints safely`() {
        val textColumn = readAppFile("src/main/java/io/legado/app/ui/book/read/page/entities/column/TextColumn.kt")
        assertTrue(textColumn.contains("PaintPool.obtain()"))
        assertTrue(textColumn.contains("PaintPool.recycle(basePaint)"))
        assertFalse(textColumn.contains("if (textPaint.color != baseTextColor)"))

        val textLine = readAppFile("src/main/java/io/legado/app/ui/book/read/page/entities/TextLine.kt")
        assertTrue(textLine.contains("if (index < 0) return snapshot.first()"))
        assertTrue(textLine.contains("val columnStyle = column.highlightStyle ?: continue"))
        assertFalse(textLine.contains("column.highlightStyle!!"))
    }

    @Test
    fun `ContentTextView, ParagraphReadView, PageDelegate and ScrollPageDelegate guard edge cases`() {
        val contentTextView = readAppFile("src/main/java/io/legado/app/ui/book/read/page/ContentTextView.kt")
        assertTrue(contentTextView.contains("MotionEvent.ACTION_CANCEL ->"))
        assertTrue(contentTextView.contains("val textColumn = textLine.getColumn(clampedIndex)"))

        val paragraph = readAppFile("src/main/java/io/legado/app/ui/book/read/paragraph/ParagraphReadView.kt")
        assertTrue(paragraph.contains("list.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels"))

        val pageDelegate = readAppFile("src/main/java/io/legado/app/ui/book/read/page/delegate/PageDelegate.kt")
        assertTrue(pageDelegate.contains("if (generation != stopScrollGeneration || isStarted || readView.isTouching) return@post"))

        val scrollDelegate = readAppFile("src/main/java/io/legado/app/ui/book/read/page/delegate/ScrollPageDelegate.kt")
        assertTrue(scrollDelegate.contains("if (offset <= 0) -visibleHeight else -offset"))
        assertTrue(scrollDelegate.contains("if (offset <= 0) visibleHeight else offset"))
    }

    @Test
    fun `Video, Audio and ReadAloud services enforce focus, overlay permission, TTS rate and bitmap ownership`() {
        val videoActivity = readAppFile("src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(videoActivity.contains("Settings.canDrawOverlays(this)"))
        assertTrue(videoActivity.contains("VideoPlay.source as? BookSource"))
        assertTrue(videoActivity.contains("VideoPlay.releaseAllVideos()"))

        val audioPlay = readAppFile("src/main/java/io/legado/app/model/AudioPlay.kt")
        assertTrue(audioPlay.contains("coroutineContext.cancelChildren()"))
        assertTrue(audioPlay.contains("bookUrl == book?.bookUrl && chapter.index == durChapterIndex"))

        val audioService = readAppFile("src/main/java/io/legado/app/service/AudioPlayService.kt")
        assertTrue(audioService.contains("pause(abandonFocus = false)"))

        val tts = readAppFile("src/main/java/io/legado/app/service/TTSReadAloudService.kt")
        val initIdx = tts.indexOf("ttsInitFinish = true")
        val rateIdx = tts.indexOf("upSpeechRate(reset = false)", initIdx)
        assertTrue("Expected upSpeechRate(reset = false) after ttsInitFinish = true", rateIdx > initIdx)

        val baseAloud = readAppFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        assertFalse(baseAloud.contains("?: loaded"))
        assertTrue(baseAloud.contains("loadSpeechChapterOnly(speechChapterIndex() - 1)"))
    }
}
