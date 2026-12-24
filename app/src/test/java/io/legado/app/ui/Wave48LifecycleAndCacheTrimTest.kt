package io.legado.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave48LifecycleAndCacheTrimTest {

    private fun readMain(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `cache trimMemory uses non-deprecated monotonic Android 15+ levels`() {
        val targets = listOf(
            "io/legado/app/help/CacheManager.kt",
            "io/legado/app/model/ImageProvider.kt",
            "io/legado/app/ui/widget/image/CoverImageView.kt",
        )
        for (path in targets) {
            val src = readMain(path)
            assertFalse("$path must not use inverted/deprecated TRIM_MEMORY_RUNNING_CRITICAL", src.contains("TRIM_MEMORY_RUNNING_CRITICAL"))
            val bgIdx = src.indexOf("TRIM_MEMORY_BACKGROUND")
            val uiIdx = src.indexOf("TRIM_MEMORY_UI_HIDDEN")
            assertTrue("$path must check TRIM_MEMORY_BACKGROUND before TRIM_MEMORY_UI_HIDDEN", bgIdx > 0 && uiIdx > bgIdx)
        }
    }

    @Test
    fun `BaseDialogFragment VariableDialog ToastUtils FragmentExtensions and ActivityExtensions are lifecycle-safe`() {
        val baseDialog = readMain("io/legado/app/base/BaseDialogFragment.kt")
        assertTrue(baseDialog.contains("viewLifecycleOwnerLiveData.value?.lifecycleScope ?: lifecycleScope"))

        val fragExt = readMain("io/legado/app/utils/FragmentExtensions.kt")
        assertTrue(fragExt.contains("viewLifecycleOwnerLiveData.value?.lifecycleScope ?: lifecycleScope"))
        assertTrue(fragExt.contains("if (!isAdded || isStateSaved) return@launch"))

        val variableDialog = readMain("io/legado/app/ui/widget/dialog/VariableDialog.kt")
        assertTrue(variableDialog.contains("getView() == null"))

        val toastUtils = readMain("io/legado/app/utils/ToastUtils.kt")
        assertTrue(toastUtils.contains("WeakReference<Toast>"))
        assertTrue(toastUtils.contains("fun Fragment.toastOnUi(message: CharSequence?)"))
        assertTrue(toastUtils.contains("activity?.toastOnUi(message)"))

        val activityExt = readMain("io/legado/app/utils/ActivityExtensions.kt")
        assertTrue(activityExt.contains("isAppearanceLightStatusBars = isLightBar"))
        assertTrue(activityExt.contains("isAppearanceLightNavigationBars = isLightBar"))
    }

    @Test
    fun `migrated Fragments and Dialogs bind coroutines to viewLifecycleOwner`() {
        val files = listOf(
            "io/legado/app/ui/book/changecover/ChangeCoverDialog.kt",
            "io/legado/app/ui/book/group/GroupManageDialog.kt",
            "io/legado/app/ui/book/source/manage/GroupManageDialog.kt",
            "io/legado/app/ui/replace/GroupManageDialog.kt",
            "io/legado/app/ui/rss/source/manage/GroupManageDialog.kt",
            "io/legado/app/ui/book/group/GroupSelectDialog.kt",
            "io/legado/app/ui/book/import/remote/ServersDialog.kt",
            "io/legado/app/ui/book/manage/SourcePickerDialog.kt",
            "io/legado/app/ui/book/read/config/SpeakEngineDialog.kt",
            "io/legado/app/ui/book/toc/rule/TxtTocRuleDialog.kt",
            "io/legado/app/ui/highlight/HighlightGroupManageDialog.kt",
            "io/legado/app/ui/book/read/ReviewDetailDialog.kt",
            "io/legado/app/ui/widget/dialog/BottomWebViewDialog.kt",
            "io/legado/app/ui/about/CrashLogsDialog.kt",
        )
        for (path in files) {
            val src = readMain(path)
            assertTrue(
                "$path should bind coroutines to viewLifecycleOwner",
                src.contains("viewLifecycleOwner.lifecycleScope") ||
                    src.contains("viewLifecycleOwnerLiveData.value")
            )
        }
    }

    @Test
    fun `Wave 48 hotspot classes eliminate force-unwraps`() {
        val cleanFiles = listOf(
            "io/legado/app/utils/canvasrecorder/CanvasRecorderImpl.kt",
            "io/legado/app/utils/canvasrecorder/CanvasRecorderApi29Impl.kt",
            "io/legado/app/help/gsyVideo/ChoiceSpeedDialog.kt",
            "io/legado/app/utils/StringUtils.kt",
            "io/legado/app/lib/mobi/KF8Book.kt",
            "io/legado/app/ui/book/changesource/ChangeBookSourceViewModel.kt",
        )
        for (path in cleanFiles) {
            val src = readMain(path)
            assertFalse("$path must not contain !! force-unwraps", src.contains("!!"))
        }
    }
}
