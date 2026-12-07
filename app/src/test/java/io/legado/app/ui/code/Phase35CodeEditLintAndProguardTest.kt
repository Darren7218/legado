package io.legado.app.ui.code

import io.legado.app.ui.code.config.SettingsDialog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase35CodeEditLintAndProguardTest {

    @Test
    fun `formatJsScriptBlocks handles unclosed js tag and all rule prefixes safely`() = runBlocking {
        // Unclosed <js> must not throw StringIndexOutOfBoundsException
        val unclosed = "<js>var x = 1;"
        val formattedUnclosed = formatJsScriptBlocks(unclosed) { "formatted:$it" }
        assertEquals("formatted:<js>var x = 1;", formattedUnclosed)

        val wrappedJs = "prefix<js>var a=1;</js>suffix"
        assertEquals(
            "prefix<js>\nFMT(var a=1;)\n</js>suffix",
            formatJsScriptBlocks(wrappedJs) { "FMT($it)" }
        )

        val atJs = "div.title@text\n@js:result.trim()"
        assertEquals(
            "div.title@text@js:\nFMT(result.trim())",
            formatJsScriptBlocks(atJs) { "FMT($it)" }
        )

        val atWebJs = "url@webjs:document.title"
        assertEquals(
            "url@webjs:\nFMT(document.title)",
            formatJsScriptBlocks(atWebJs) { "FMT($it)" }
        )

        // Null formatter fallback never emits literal "null"
        assertEquals("<js>\nvar b=2;\n</js>", formatJsScriptBlocks("<js>var b=2;</js>") { null })
        assertEquals("plain()", formatJsScriptBlocks("plain()") { null })
    }

    @Test
    fun `formatRuleExpression and scriptSourceIndex compute valid offsets`() = runBlocking {
        assertNull(formatRuleExpression("plain rule") { it })
        assertEquals("{{}}", formatRuleExpression("{{   }}") { "unused" })
        assertEquals("{{fmt}}", formatRuleExpression("  {{ x }}  ") { "fmt" })

        val src = "line1\nline2\nline3"
        assertEquals(0, scriptSourceIndex(src, 0, 1))
        assertEquals(6, scriptSourceIndex(src, 2, 1))
        assertEquals(8, scriptSourceIndex(src, 2, 3))
        assertEquals(11, scriptSourceIndex(src, 2, 99))
        assertEquals(src.length, scriptSourceIndex(src, 99, 1))
    }

    @Test
    fun `code edit settings dialog, activity, and transfer enforce lifecycle and bounds contracts`() {
        assertNotNull(SettingsDialog::class.java.getConstructor())

        val settings = readRepoFile("app/src/main/java/io/legado/app/ui/code/config/SettingsDialog.kt")
        assertTrue(settings.contains("class SettingsDialog :"))
        assertTrue(settings.contains("(parentFragment as? CallBack) ?: (activity as? CallBack)"))
        assertTrue(settings.contains("requireContext().getString(R.string.font_size, this)"))
        assertTrue(settings.contains("if (view == null) return"))

        val activity = readRepoFile("app/src/main/java/io/legado/app/ui/code/CodeEditActivity.kt")
        assertTrue(activity.contains("showDialogFragment<SettingsDialog>()"))
        assertTrue(activity.contains("removeJavascriptInterface(\"EditorDraft\")"))
        assertTrue(activity.contains("private fun detachSearchListeners()"))
        assertTrue(activity.contains("findTextWatcher?.let(binding.etFind::removeTextChangedListener)"))
        assertTrue(activity.contains("replaceTextWatcher?.let(binding.etReplace::removeTextChangedListener)"))

        val transfer = readRepoFile("app/src/main/java/io/legado/app/ui/code/CodeTextTransfer.kt")
        assertTrue(transfer.contains("MAX_TRANSFER_BYTES"))
        assertTrue(transfer.contains("file.length() > MAX_TRANSFER_BYTES"))
    }

    @Test
    fun `proguard rules, rhino shutter, xpath, and lint fix contracts hold`() {
        val proguard = readRepoFile("app/proguard-rules.pro")
        listOf(
            "!cn.hutool.core.util.ObjectUtil,",
            "!cn.hutool.core.util.JNDIUtil,",
            "!cn.hutool.core.util.ServiceLoaderUtil,",
            "!cn.hutool.core.util.XmlUtil,",
            "!cn.hutool.core.util.ModifierUtil,",
        ).forEach { exclusion ->
            assertTrue("Missing ProGuard exclusion $exclusion", proguard.contains(exclusion))
        }

        val shutter = readRepoFile("modules/rhino/src/main/java/com/script/rhino/RhinoClassShutter.kt")
        listOf(
            "cn.hutool.core.util.ObjectUtil",
            "cn.hutool.core.util.JNDIUtil",
            "cn.hutool.core.util.ServiceLoaderUtil",
            "cn.hutool.core.util.XmlUtil",
            "cn.hutool.core.util.ModifierUtil",
        ).forEach { blocked ->
            assertTrue("Missing RhinoClassShutter rule $blocked", shutter.contains("\"$blocked\""))
        }

        val xpath = readRepoFile("app/src/main/java/io/legado/app/model/analyzeRule/AnalyzeByXPath.kt")
        assertFalse(xpath.contains("android.text.TextUtils"))
        assertTrue(xpath.contains("joinToString(\"\\n\")"))

        val notifExt = readRepoFile("app/src/main/java/io/legado/app/utils/NotificationExtensions.kt")
        assertTrue(notifExt.contains("NotificationManagerCompat.IMPORTANCE_MIN"))

        val otherConfig = readRepoFile("app/src/main/java/io/legado/app/ui/config/OtherConfigFragment.kt")
        assertTrue(otherConfig.contains("@SuppressLint(\"InlinedApi\")"))

        val reviewDialog = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/ReviewDetailDialog.kt")
        assertTrue(reviewDialog.contains("Player.STATE_IDLE ->"))

        val videoControl = readRepoFile("app/src/main/res/layout/video_player_control.xml")
        assertFalse(videoControl.contains("exo_icon_"))
        assertTrue(videoControl.contains("@drawable/ic_play_24dp"))
        assertTrue(videoControl.contains("@drawable/ic_fullscreen"))

        val floatingVideo = readRepoFile("app/src/main/res/layout/video_layout_floating.xml")
        assertTrue(floatingVideo.contains("tools:targetApi=\"s\""))
        assertFalse(floatingVideo.contains("layout_alignParentTop"))

        val contentText = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/ContentTextView.kt")
        assertTrue(contentText.contains("obtainPdfRenderer()"))

        val readAloudControls = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/ReadAloudControls.kt")
        assertTrue(readAloudControls.contains("finally {\n                        cancelEvent.recycle()\n                    }"))

        val recyclerPager2 = readRepoFile("app/src/main/java/io/legado/app/ui/widget/recycler/RecyclerViewAtPager2.kt")
        assertTrue(recyclerPager2.contains("finally {\n                            cancelEvent.recycle()\n                        }"))

        val readRecordDisplay = readRepoFile("app/src/main/res/layout/item_read_record_display.xml")
        assertTrue(readRecordDisplay.contains("DuplicateIncludedIds"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .map { File(it, relativePath) }
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
    }
}
