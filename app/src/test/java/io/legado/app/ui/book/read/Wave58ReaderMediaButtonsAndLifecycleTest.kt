package io.legado.app.ui.book.read

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave58ReaderMediaButtonsAndLifecycleTest {

    private fun readRoot(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun `MangaMenu ReadMenu and SearchMenu guard animation races and wire source actions`() {
        val mangaMenu = readRoot("app/src/main/java/io/legado/app/ui/book/read/MangaMenu.kt")
        assertTrue(mangaMenu.contains("tvSourceAction.setOnClickListener"))
        assertTrue(mangaMenu.contains("fun upBookView()"))
        assertTrue(mangaMenu.contains("menuAnimGeneration"))
        assertFalse(mangaMenu.contains("upBrightnessVwPos"))

        val readMenu = readRoot("app/src/main/java/io/legado/app/ui/book/read/ReadMenu.kt")
        assertTrue(readMenu.contains("binding.tvCustomBtn.isVisible = ReadBook.bookSource?.customButton == true"))
        assertTrue(readMenu.contains("menuAnimGeneration"))

        val searchMenu = readRoot("app/src/main/java/io/legado/app/ui/book/read/SearchMenu.kt")
        assertTrue(searchMenu.contains("callBack.onMenuShow()"))
        assertTrue(searchMenu.contains("callBack.onMenuHide()"))
        assertTrue(searchMenu.contains("this@SearchMenu.invisible()"))
        assertTrue(searchMenu.contains("menuAnimGeneration"))

        val readView = readRoot("app/src/main/java/io/legado/app/ui/book/read/page/ReadView.kt")
        assertTrue(readView.contains("callBack.onClickReadAloud()"))
    }

    @Test
    fun `Manga loading propagates next-chapter failures and supports local TOC`() {
        val readManga = readRoot("app/src/main/java/io/legado/app/model/ReadManga.kt")
        assertTrue(readManga.contains("initialOffset == 0 || initialOffset == 1"))
        assertTrue(readManga.contains("rateLimiter = ConcurrentRateLimiter(null)"))

        val vm = readRoot("app/src/main/java/io/legado/app/ui/book/manga/ReadMangaViewModel.kt")
        assertTrue(vm.contains("LocalBook.getChapterList(book)"))
        assertTrue(vm.contains("ReadManga.loadFail(msg)"))

        val activity = readRoot("app/src/main/java/io/legado/app/ui/book/manga/ReadMangaActivity.kt")
        assertTrue(activity.contains("binding.llRetry.isGone = true"))
        assertTrue(activity.contains("override fun showLogin()"))
        assertTrue(activity.contains("override fun openSourceEditActivity()"))
        assertTrue(activity.contains("override fun disableSource()"))
    }

    @Test
    fun `Video Audio and ReadAloud fixes stay intact`() {
        val videoAct = readRoot("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(videoAct.contains("?: sendToClip(url)"))
        assertTrue(videoAct.contains("VideoPlay.singleUrl = videoUrl != null"))
        assertTrue(videoAct.contains("if (!isFinishing && !isDestroyed) {\n                    playerView.backFromFull(this)") ||
            videoAct.contains("if (!isFinishing && !isDestroyed) {\r\n                    playerView.backFromFull(this)"))

        val videoSvc = readRoot("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        assertTrue(videoSvc.contains("VideoPlay.stopLoading()"))
        assertTrue(videoSvc.contains("Bitmap.Config.HARDWARE"))
        assertTrue(videoSvc.contains("MotionEvent.ACTION_CANCEL"))

        val audioAct = readRoot("app/src/main/java/io/legado/app/ui/book/audio/AudioPlayActivity.kt")
        assertTrue(audioAct.contains("fun updateSkipButtonsEnabled()"))
        assertTrue(audioAct.contains("if (noLyr) AudioPlay.pause(this)"))

        val audioSvc = readRoot("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        assertTrue(audioSvc.contains("savePosition: Boolean = true"))
        assertTrue(audioSvc.contains("Bitmap.Config.HARDWARE"))

        val ttsSvc = readRoot("app/src/main/java/io/legado/app/service/TTSReadAloudService.kt")
        assertTrue(ttsSvc.contains("if (pause) return"))
        assertTrue(ttsSvc.contains("if (!added && isCurrentPlayback(sessionId))"))

        val httpAloud = readRoot("app/src/main/java/io/legado/app/service/HttpReadAloudService.kt")
        assertTrue(httpAloud.contains("withContext(NonCancellable) {"))
    }
}
