package io.legado.app.ui.book.read

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave46ReaderMediaFixesTest {

    private fun readRepo(path: String): String {
        val root = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .first { File(it, "settings.gradle").isFile }
        return File(root, path).readText().replace("\r\n", "\n")
    }

    @Test
    fun `TextLine uses locked CanvasRecorder and copy-on-write columnsSnapshot`() {
        val src = readRepo("app/src/main/java/io/legado/app/ui/book/read/page/entities/TextLine.kt")
        assertTrue(src.contains("CanvasRecorderFactory.create(locked = true)"))
        assertTrue(src.contains("private var columnsSnapshot: List<BaseColumn>"))
        assertTrue(src.contains("synchronized(textColumns)"))
    }

    @Test
    fun `CanvasRecorderApi29Impl avoids double-bang assertions`() {
        val src = readRepo("app/src/main/java/io/legado/app/utils/canvasrecorder/CanvasRecorderApi29Impl.kt")
        assertFalse(src.contains("!!"))
    }

    @Test
    fun `ReadBookActivity guards lazy popup dismissal and checks TTS chapter match`() {
        val src = readRepo("app/src/main/java/io/legado/app/ui/book/read/ReadBookActivity.kt")
        assertTrue(src.contains("if (textActionMenuLazy.isInitialized()) textActionMenu.dismiss()"))
        assertTrue(src.contains("if (popupActionLazy.isInitialized()) popupAction.dismiss()"))
        assertTrue(src.contains("if (ReadAloud.readAloudChapterIndex != textChapter.chapter.index)"))
    }

    @Test
    fun `MangaAdapter copies color filter config and GrayscaleTransformation clears pooled bitmap`() {
        val adapter = readRepo("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/MangaAdapter.kt")
        val activity = readRepo("app/src/main/java/io/legado/app/ui/book/manga/ReadMangaActivity.kt")
        val gray = readRepo("app/src/main/java/io/legado/app/ui/book/manga/entities/GrayscaleTransformation.kt")
        assertTrue(adapter.contains("mConfig = config.copy()"))
        assertTrue(adapter.contains("cachedColorFilterConfig = mConfig.copy()"))
        assertTrue(activity.contains("BRIGHTNESS_OVERRIDE_NONE"))
        assertTrue(gray.contains("resultBitmap.eraseColor(Color.WHITE)"))
        assertTrue(gray.contains("Rect(0, 0, outWidth, outHeight)"))
    }

    @Test
    fun `VideoPlayService uses unique Media3 ID and avoids BAL permission launches`() {
        val videoService = readRepo("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        val readAloudService = readRepo("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        val videoActivity = readRepo("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(videoService.contains("id = \"videoPlayService:\${videoSessionIdSeq.incrementAndGet()}\""))
        assertFalse(videoService.contains("checkFloatPermission()"))
        assertFalse(readAloudService.contains("Permissions.READ_PHONE_STATE"))
        assertTrue(videoActivity.contains("VideoPlay.initSource(sourceKey, sourceType, bookUrl, record)"))
        assertTrue(videoActivity.contains("super.finish() // 避免未加书架的视频被 finish()"))
    }

    @Test
    fun `AudioPlay source change forces reset and MediaButtonReceiver routes Bluetooth skip to AudioPlay`() {
        val audioPlay = readRepo("app/src/main/java/io/legado/app/model/AudioPlay.kt")
        val receiver = readRepo("app/src/main/java/io/legado/app/receiver/MediaButtonReceiver.kt")
        val tts = readRepo("app/src/main/java/io/legado/app/help/TTS.kt")
        assertTrue(audioPlay.contains("val changed = !preserveProgress || AudioPlay.book?.bookUrl != book.bookUrl"))
        assertTrue(receiver.contains("if (AudioPlayService.isRun)"))
        assertTrue(receiver.contains("AudioPlay.prev()"))
        assertTrue(receiver.contains("AudioPlay.next()"))
        assertTrue(tts.contains("synchronized(this@TTS)"))
    }
}
