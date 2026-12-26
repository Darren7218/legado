package io.legado.app.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave54UiInsetsAndAndroidTestHygieneTest {

    private fun readRoot(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun `MainActivity and BaseImportBookActivity load markdown assets on IO dispatcher`() {
        val mainActivity = readRoot("app/src/main/java/io/legado/app/ui/main/MainActivity.kt")
        assertTrue(mainActivity.indexOf("assets.open(\"privacyPolicy.md\")") > mainActivity.indexOf("withContext(IO)"))
        assertTrue(mainActivity.contains("assets.open(assetPath)"))
        assertFalse(mainActivity.contains("suspendCancellableCoroutine sc@{ block ->\r\n        if (LocalConfig.privacyPolicyOk)"))
        assertFalse(mainActivity.contains("suspendCancellableCoroutine sc@{ block ->\n        if (LocalConfig.privacyPolicyOk)"))

        val importActivity = readRoot("app/src/main/java/io/legado/app/ui/book/import/BaseImportBookActivity.kt")
        assertTrue(importActivity.contains("withContext(Dispatchers.IO) {\r\n            assets.open(\"storageHelp.md\")") ||
            importActivity.contains("withContext(Dispatchers.IO) {\n            assets.open(\"storageHelp.md\")"))
    }

    @Test
    fun `UI crash hotspots avoid unsafe double-bang assertions`() {
        val bookInfoVm = readRoot("app/src/main/java/io/legado/app/ui/book/info/BookInfoViewModel.kt")
        assertFalse(bookInfoVm.contains("book.downloadUrls!!"))
        assertFalse(bookInfoVm.contains("bookData.value!!"))

        val manualDialog = readRoot("app/src/main/java/io/legado/app/ui/book/read/ManualReplaceRulesDialog.kt")
        assertFalse(manualDialog.contains("book!!.config"))
        assertFalse(manualDialog.contains("getItem(position)!!"))

        val dragHelper = readRoot("app/src/main/java/io/legado/app/ui/widget/recycler/DragSelectTouchHelper.kt")
        assertFalse(dragHelper.contains("mRecyclerView!!"))

        val readManga = readRoot("app/src/main/java/io/legado/app/ui/book/manga/ReadMangaActivity.kt")
        assertFalse(readManga.contains("mRecyclerViewPreloader!!"))
    }

    @Test
    fun `Android 15 to 17 insets predictive back and manifest configChanges are configured`() {
        val titleBar = readRoot("app/src/main/java/io/legado/app/ui/widget/TitleBar.kt")
        assertTrue(titleBar.contains("WindowInsetsCompat.Type.displayCutout()"))
        assertTrue(titleBar.contains("left = initialLeft + insets.left"))
        assertTrue(titleBar.contains("right = initialRight + insets.right"))

        val autoDebug = readRoot("app/src/main/java/io/legado/app/ui/autoTask/AutoTaskDebugActivity.kt")
        assertTrue(autoDebug.contains("setOnApplyWindowInsetsListenerCompat"))
        assertTrue(autoDebug.contains("bottom = initialBottom + insets.bottom"))

        val autoEdit = readRoot("app/src/main/java/io/legado/app/ui/autoTask/AutoTaskEditActivity.kt")
        assertTrue(autoEdit.contains("onBackPressedDispatcher.addCallback(this) { finish() }"))
        assertTrue(autoEdit.contains("WindowInsetsCompat.Type.ime()"))

        val codeActions = readRoot("app/src/main/java/io/legado/app/ui/code/CodeTextActions.kt")
        assertTrue(codeActions.contains("OnBackPressedCallback(false)"))
        assertTrue(codeActions.contains("backCallback.isEnabled = actionMode != null"))
        assertTrue(codeActions.contains("backCallback.isEnabled = false"))

        val manifest = readRoot("app/src/main/AndroidManifest.xml")
        for (activity in listOf(".ui.book.read.ReadBookActivity", ".ui.book.manga.ReadMangaActivity", "io.legado.app.ui.book.audio.AudioPlayActivity")) {
            val section = manifest.substringAfter("android:name=\"$activity\"").substringBefore(">")
            assertTrue("Expected uiMode in configChanges for $activity", section.contains("|uiMode"))
        }
    }

    @Test
    fun `androidTest suite eliminates deprecated MigrationTestHelper and adapter position lookups`() {
        val androidTestRoot = listOf(File("app/src/androidTest"), File("src/androidTest")).first { it.isDirectory }
        val ktFiles = androidTestRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty())
        ktFiles.forEach { file ->
            val text = file.readText()
            assertFalse("Unexpected FrameworkSQLiteOpenHelperFactory in ${file.name}", text.contains("FrameworkSQLiteOpenHelperFactory"))
            assertFalse("Unexpected findViewHolderForAdapterPosition in ${file.name}", text.contains("findViewHolderForAdapterPosition"))
            assertFalse("Unexpected getParcelableExtra< in ${file.name}", text.contains("getParcelableExtra<"))
        }
    }
}
