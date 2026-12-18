package io.legado.app.lifecycle

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave30LifecycleDeprecatedApiTest {

    private fun readSource(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `EventBus Fragment observeEventSticky uses viewLifecycleOwner`() {
        val src = readSource("io/legado/app/utils/EventBusExtensions.kt")
        val fragSection = src.substringAfter("fun <reified EVENT> Fragment.observeEventSticky")
            .substringBefore("fun <reified EVENT> LifecycleService.observeEvent")
        assertTrue(fragSection.contains("observeSticky(viewLifecycleOwner, o)"))
        assertFalse(fragSection.contains("observeSticky(this, o)"))

        val actSection = src.substringAfter("fun <reified EVENT> AppCompatActivity.observeEventSticky")
            .substringBefore("fun <reified EVENT> Fragment.observeEvent(")
        assertTrue(actSection.contains("observeSticky(this, o)"))
    }

    @Test
    fun `AudioPlay VideoPlayerViewModel SearchViewModel Exo2MediaPlayer and McpToolServer avoid leaks`() {
        val audioPlay = readSource("io/legado/app/model/AudioPlay.kt")
        assertTrue(audioPlay.contains("WeakReference<Context>"))

        val videoVm = readSource("io/legado/app/ui/video/VideoPlayerViewModel.kt")
        assertTrue(videoVm.contains("WeakReference(activity)"))

        val searchVm = readSource("io/legado/app/ui/book/search/SearchViewModel.kt")
        assertFalse(searchVm.contains("val handler = Handler("))

        val exo2 = readSource("io/legado/app/help/gsyVideo/Exo2MediaPlayer.kt")
        assertFalse(exo2.contains("Looper.myLooper()!!"))

        val mcpTool = readSource("io/legado/app/web/mcp/McpToolServer.kt")
        assertTrue(mcpTool.contains("fun cancelDebugScope()"))
        val mcpSvc = readSource("io/legado/app/service/McpService.kt")
        assertTrue(mcpSvc.contains("McpToolServer.cancelDebugScope()"))
    }

    @Test
    fun `deprecated Android APIs are replaced with compat and modern equivalents`() {
        val mediaBtn = readSource("io/legado/app/receiver/MediaButtonReceiver.kt")
        assertTrue(mediaBtn.contains("IntentCompat.getParcelableExtra"))

        val groupEdit = readSource("io/legado/app/ui/book/group/GroupEditDialog.kt")
        assertTrue(groupEdit.contains("BundleCompat.getParcelable"))

        val readBook = readSource("io/legado/app/ui/book/read/ReadBookActivity.kt")
        assertTrue(readBook.contains("BundleCompat.getParcelable"))
        assertFalse(readBook.contains("savedInstanceState?.getParcelable("))

        val handleFile = readSource("io/legado/app/ui/file/HandleFileActivity.kt")
        assertFalse(handleFile.contains("launchWhenResumed"))
        assertTrue(handleFile.contains("lifecycle.withResumed"))

        val textPage = readSource("io/legado/app/ui/book/read/page/entities/TextPage.kt")
        assertTrue(textPage.contains("StaticLayout.Builder"))
        assertFalse(textPage.contains("StaticLayout("))

        val layout = readSource("io/legado/app/ui/book/read/page/provider/TextChapterLayout.kt")
        assertFalse(layout.contains("StaticLayout("))

        val network = readSource("io/legado/app/utils/NetworkUtils.kt")
        assertFalse(network.contains("activeNetworkInfo"))

        val perm = readSource("io/legado/app/lib/permission/PermissionActivity.kt")
        assertTrue(perm.contains("overrideActivityTransition"))

        val dialogs = readSource("io/legado/app/lib/dialogs/AndroidDialogs.kt")
        assertFalse(dialogs.contains("ProgressDialog"))

        listOf(
            "io/legado/app/ui/widget/recycler/scroller/FastScroller.kt",
            "io/legado/app/ui/widget/seekbar/VerticalSeekBarWrapper.kt",
            "io/legado/app/ui/widget/recycler/DragSelectTouchHelper.kt",
            "io/legado/app/ui/widget/text/ScrollMultiAutoCompleteTextView.kt",
            "io/legado/app/ui/widget/text/ScrollTextView.kt",
        ).forEach { path ->
            val src = readSource(path)
            assertFalse("Unexpected ViewCompat shim in $path", src.contains("ViewCompat.getPaddingStart") || src.contains("ViewCompat.setLayoutDirection") || src.contains("ViewCompat.postOnAnimation"))
        }
    }
}
