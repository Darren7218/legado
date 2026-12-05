package io.legado.app.model

import io.legado.app.data.entities.BookChapter
import io.legado.app.ui.book.read.page.entities.TextChapter
import io.legado.app.ui.book.read.page.entities.buildTextParagraphs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase12ReaderMediaStabilityTest {

    @Test
    fun `empty or image-only TextPage and TextChapter handle paragraph access safely`() {
        assertTrue(buildTextParagraphs(emptyList()).isEmpty())

        val emptyChapter = TextChapter(
            chapter = BookChapter(),
            position = 0,
            title = "Empty",
            chaptersSize = 1,
            sameTitleRemoved = false,
            isVip = false,
            isPay = false,
            effectiveReplaceRules = null,
        )
        assertEquals(0, emptyChapter.getLastParagraphPosition())
    }

    @Test
    fun `BaseReadAloudService and TTSReadAloudService contracts prevent crashes and FGS timeouts`() {
        val baseAloud = projectFile("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        val ttsService = projectFile("app/src/main/java/io/legado/app/service/TTSReadAloudService.kt")

        val startFgBody = baseAloud
            .substringAfter("override fun startForegroundNotification()")
            .substringBefore("abstract fun aloudServicePendingIntent")
        assertFalse(startFgBody.trimStart().startsWith("execute {"))
        assertTrue(startFgBody.contains("startForeground(NotificationId.ReadAloudService, notification.build())"))
        assertTrue(startFgBody.contains("if (e.isForegroundServiceStartDenied())"))

        val prevPBody = baseAloud.substringAfter("private fun prevP()").substringBefore("private fun nextP()")
        assertTrue(prevPBody.contains("while (nowSpeak > 0)"))
        assertTrue(prevPBody.contains("paragraphs.getOrNull(nowSpeak)?.isParagraphEnd == false"))

        val nextPBody = baseAloud.substringAfter("private fun nextP()").substringBefore("private fun setTimer")
        assertTrue(nextPBody.contains("nowSpeak in 0 until contentList.size - 1"))
        assertTrue(nextPBody.contains("paragraphs.getOrNull(nowSpeak)?.isParagraphEnd == false"))

        val upNotifBody = baseAloud
            .substringAfter("private fun upReadAloudNotification()")
            .substringBefore("private fun createNotification()")
        assertTrue(upNotifBody.contains("if (isDestroyed) return"))
        assertTrue(upNotifBody.contains("upNotificationJob?.cancel()"))

        assertTrue(ttsService.contains("private fun rawUtteranceIndex(id: String?)"))
        assertTrue(ttsService.contains("val paragraph = paragraphs.getOrNull(i) ?: continue"))
        assertTrue(ttsService.contains(".coerceIn(0, paragraphText.length)"))
        val onStartBody = ttsService.substringAfter("override fun onStart(s: String)").substringBefore("override fun onDone")
        assertTrue(onStartBody.contains("rawUtteranceIndex(s)?.takeIf"))
        val onDoneBody = ttsService.substringAfter("override fun onDone(s: String)").substringBefore("override fun onRangeStart")
        assertTrue(onDoneBody.contains("rawUtteranceIndex(s)?.takeIf"))
    }

    @Test
    fun `ReadBook, ReadManga, AudioPlay, VideoPlay and ViewModel concurrency and safety contracts`() {
        val readBook = projectFile("app/src/main/java/io/legado/app/model/ReadBook.kt")
        val readManga = projectFile("app/src/main/java/io/legado/app/model/ReadManga.kt")
        val audioPlay = projectFile("app/src/main/java/io/legado/app/model/AudioPlay.kt")
        val audioVm = projectFile("app/src/main/java/io/legado/app/ui/book/audio/AudioPlayViewModel.kt")
        val videoPlay = projectFile("app/src/main/java/io/legado/app/model/VideoPlay.kt")
        val readBookVm = projectFile("app/src/main/java/io/legado/app/ui/book/read/ReadBookViewModel.kt")
        val readMangaVm = projectFile("app/src/main/java/io/legado/app/ui/book/manga/ReadMangaViewModel.kt")
        val mangaAdapter = projectFile("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/MangaAdapter.kt")
        val mangaVh = projectFile("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/MangaVH.kt")
        val sourceDao = projectFile("app/src/main/java/io/legado/app/data/dao/BookSourceDao.kt")

        assertTrue(readBook.contains("val downloadedChapters: MutableSet<Int> = ConcurrentHashMap.newKeySet()"))
        assertTrue(readBook.contains("val downloadFailChapters = ConcurrentHashMap<Int, Int>()"))
        assertFalse(readBook.contains("val book = book!!"))
        val loadFinishAwait = readBook.substringAfter("suspend fun contentLoadFinishAwait(")
            .substringBefore("private suspend fun publishTextChapterReady")
        assertTrue(loadFinishAwait.contains("curChapterLoadingLock.withLock"))
        assertTrue(loadFinishAwait.contains("catch (e: CancellationException) {\n            throw e"))

        assertTrue(readManga.contains("val downloadedChapters: MutableSet<Int> = ConcurrentHashMap.newKeySet()"))
        assertTrue(readManga.contains("val downloadFailChapters = ConcurrentHashMap<Int, Int>()"))
        assertTrue(readManga.contains("val requestBook = book ?: return"))
        assertTrue(readManga.contains("chapter.bookUrl != book?.bookUrl"))

        val audioNext = audioPlay.substringAfter("fun next()").substringBefore("fun setTimer")
        assertTrue(audioNext.contains("if (simulatedChapterSize <= 0) return"))
        assertTrue(audioNext.contains("loadPlayUrlWhenCurrent(generation)"))
        val audioUnregister = audioPlay.substringAfter("fun unregister(context: Context)").substringBefore("fun registerService")
        assertTrue(audioUnregister.contains("if (!AudioPlayService.isRun)"))

        assertTrue(audioVm.contains("catch (e: CancellationException) {\n            throw e"))

        assertTrue(videoPlay.contains("?.findViewById<View?>(Window.ID_ANDROID_CONTENT) as? ViewGroup"))
        assertTrue(videoPlay.contains("val from = (startInt + 1).coerceIn(0, toc.size)"))
        assertTrue(videoPlay.contains(".invokeOnCompletion {\n                isLoading = false"))

        assertTrue(sourceDao.contains("val allImageEnabledPart: List<BookSourcePart>"))
        assertTrue(readMangaVm.contains("appDb.bookSourceDao.allImageEnabledPart"))
        assertTrue(readMangaVm.contains("toc.getOrElse(chapter.index + 1)"))
        assertTrue(readBookVm.contains("toc.getOrElse(chapter.index + 1)"))
        val searchPosBody = readBookVm.substringAfter("fun searchResultPositions(")
            .substringBefore("fun reverseRemoveSameTitle")
        assertTrue(searchPosBody.contains("if (pages.isEmpty()) throw ContentSearchAnchorException()"))
        assertTrue(searchPosBody.contains("index >= 0"))
        assertTrue(searchPosBody.contains("if (curTextLines.isEmpty()) throw ContentSearchAnchorException()"))

        assertTrue(mangaAdapter.contains("mDiffer.currentList.getOrNull(bindingAdapterPosition)"))
        assertTrue(mangaAdapter.contains("override fun onViewDetachedFromWindow"))
        assertTrue(mangaVh.contains("fun clearProgressListener()"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
