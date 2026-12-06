package io.legado.app.ui

import io.legado.app.ui.rss.read.safeDecodeDownloadFileName
import io.legado.app.ui.widget.recycler.scroller.computeFastScrollerTargetPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase23And24UiAndMainThreadDbTest {

    @Test
    fun `computeFastScrollerTargetPosition handles empty lists, normal, and reversed bounds`() {
        assertEquals(-1, computeFastScrollerTargetPosition(0, 0.5f, reversed = false))
        assertEquals(-1, computeFastScrollerTargetPosition(-3, 0.5f, reversed = true))
        assertEquals(0, computeFastScrollerTargetPosition(10, 0f, reversed = false))
        assertEquals(9, computeFastScrollerTargetPosition(10, 1f, reversed = false))
        assertEquals(9, computeFastScrollerTargetPosition(10, 0f, reversed = true))
        assertEquals(0, computeFastScrollerTargetPosition(10, 1f, reversed = true))
        assertEquals(5, computeFastScrollerTargetPosition(10, 0.5f, reversed = false))
        assertEquals(0, computeFastScrollerTargetPosition(10, Float.NaN, reversed = false))
        assertEquals(9, computeFastScrollerTargetPosition(10, 2.5f, reversed = false))
    }

    @Test
    fun `safeDecodeDownloadFileName preserves filenames containing invalid percent sequences`() {
        assertEquals("hello world.epub", safeDecodeDownloadFileName("hello%20world.epub"))
        assertEquals("100%小说.txt", safeDecodeDownloadFileName("100%小说.txt"))
        assertEquals("bad%ZZname.zip", safeDecodeDownloadFileName("bad%ZZname.zip"))
    }

    @Test
    fun `network image downloads move off main thread`() {
        listOf(
            "app/src/main/java/io/legado/app/ui/config/ThemeConfigFragment.kt",
            "app/src/main/java/io/legado/app/ui/config/WelcomeConfigFragment.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/BgTextConfigDialog.kt",
        ).forEach { path ->
            val src = readSource(path)
            val fn = src.substringAfter("private fun setBgFromUri")
                .let { if (it == src) src.substringAfter("private fun setCoverFromUri") else it }
            assertTrue("$path should use withContext(IO)", fn.contains("withContext(IO)"))
        }
    }

    @Test
    fun `SettingsDialog and ReadRecordDialog expose zero-arg constructors`() {
        val settings = readSource("app/src/main/java/io/legado/app/ui/video/config/SettingsDialog.kt")
        assertTrue(settings.contains("class SettingsDialog : BaseDialogFragment"))
        assertFalse(settings.contains("private val context: Context"))

        val otherCfg = readSource("app/src/main/java/io/legado/app/ui/config/OtherConfigFragment.kt")
        assertTrue(otherCfg.contains("showDialogFragment<SettingsDialog>()"))

        val videoAct = readSource("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(videoAct.contains("showDialogFragment<SettingsDialog>()"))

        val recordDlg = readSource("app/src/main/java/io/legado/app/ui/rss/article/ReadRecordDialog.kt")
        assertTrue(recordDlg.contains("class ReadRecordDialog() : BaseDialogFragment"))
        assertTrue(recordDlg.contains("constructor(origin: String?) : this()"))
        assertTrue(recordDlg.contains("withContext(IO) { viewModel.getRecords(origin) }"))
    }

    @Test
    fun `file pickers guard against finishing activity before export completes`() {
        val picker = readSource("app/src/main/java/io/legado/app/ui/file/FilePickerDialog.kt")
        assertTrue(picker.contains("private var hasResult = false"))
        assertTrue(picker.contains("if (!hasResult)"))

        val handleFile = readSource("app/src/main/java/io/legado/app/ui/file/HandleFileActivity.kt")
        assertTrue(handleFile.contains("var submitted = false"))
        assertTrue(handleFile.contains("if (!submitted)"))
    }

    @Test
    fun `BottomWebViewDialog JSInterface and RssSourceEditViewModel dispatch UI safely`() {
        val bottom = readSource("app/src/main/java/io/legado/app/ui/widget/dialog/BottomWebViewDialog.kt")
        val js = bottom.substringAfter("private class JSInterface")
        assertFalse(js.contains("requireActivity()"))
        assertTrue(js.contains("dismissAllowingStateLoss()"))

        val rssEditVm = readSource("app/src/main/java/io/legado/app/ui/rss/source/edit/RssSourceEditViewModel.kt")
        val importSource = rssEditVm.substringAfter("fun importSource")
        assertTrue(importSource.contains(".onSuccess {"))
        assertTrue(importSource.indexOf(".onSuccess {") < importSource.indexOf("finally.invoke(it)"))
    }

    @Test
    fun `dialog and widget lifecycle regressions remain fixed`() {
        val speakEngine = readSource("app/src/main/java/io/legado/app/ui/book/read/config/SpeakEngineDialog.kt")
        assertTrue(speakEngine.contains("adapter.getActualItemCount()"))
        assertTrue(speakEngine.contains("?.id ?: return@setOnClickListener"))
        assertTrue(speakEngine.contains("lifecycleScope.launch(IO)"))

        val readAloud = readSource("app/src/main/java/io/legado/app/ui/book/read/config/ReadAloudDialog.kt")
        assertTrue(readAloud.contains(".coerceIn(0, seekTtsSpeechRate.max)"))

        val keyboard = readSource("app/src/main/java/io/legado/app/ui/widget/keyboard/KeyboardToolPop.kt")
        assertTrue(keyboard.contains("fun detachFromWindow()"))
        assertTrue(keyboard.contains("removeOnGlobalLayoutListener(this)"))

        val app = readSource("app/src/main/java/io/legado/app/App.kt")
        assertTrue(app.contains("if (BuildConfig.DEBUG)"))
        assertTrue(app.contains("StrictMode.setThreadPolicy"))

        val bgDialog = readSource("app/src/main/java/io/legado/app/ui/book/read/config/BgTextConfigDialog.kt")
        val initEvent = bgDialog.substringAfter("private fun initEvent()")
            .substringBefore("private fun showReviewIconTemplates()")
        assertFalse(initEvent.contains("with(ReadBookConfig.durConfig)"))
        assertTrue(bgDialog.substringAfter("private fun importConfig(byteArray: ByteArray)").contains("initData()"))
    }

    private fun readSource(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        val root = generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
        return File(root, relativePath).readText().replace("\r\n", "\n")
    }
}
