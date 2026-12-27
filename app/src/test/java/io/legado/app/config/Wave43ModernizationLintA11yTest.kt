package io.legado.app.config

import io.legado.app.help.storage.BackupConfig
import io.legado.app.lib.prefs.resolveLauncherMipmapRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave43ModernizationLintA11yTest {

    private fun readRepo(path: String): String {
        val root = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .first { File(it, "settings.gradle").isFile }
        return File(root, path).readText().replace("\r\n", "\n")
    }

    @Test
    fun `resolveLauncherMipmapRes maps all bundled launcher icons statically`() {
        listOf(
            "ic_launcher",
            "launcher1",
            "launcher2",
            "launcher3",
            "launcher4",
            "launcher5",
            "launcher6",
        ).forEach { name ->
            assertTrue("Expected non-zero mipmap id for $name", resolveLauncherMipmapRes(name) != 0)
        }
        assertEquals(0, resolveLauncherMipmapRes("nonexistent_icon"))
    }

    @Test
    fun `BackupConfig title resource arrays match key arrays`() {
        assertEquals(BackupConfig.contentKeys.size, BackupConfig.contentTitleResIds.size)
        assertEquals(BackupConfig.ignoreKeys.size, BackupConfig.ignoreTitleResIds.size)
    }

    @Test
    fun `MainActivity uses NavigationBarView listeners and findTabFragment`() {
        val main = readRepo("app/src/main/java/io/legado/app/ui/main/MainActivity.kt")
        assertFalse(main.contains("@file:Suppress(\"DEPRECATION\")"))
        assertTrue(main.contains("NavigationBarView.OnItemSelectedListener"))
        assertTrue(main.contains("NavigationBarView.OnItemReselectedListener"))
        assertTrue(main.contains("(findTabFragment(getFragmentId(0)) as? BaseBookshelfFragment)?.gotoTop()"))
    }

    @Test
    fun `AndroidManifest adds foldable configChanges to ReadManga and AudioPlay`() {
        val manifest = readRepo("app/src/main/AndroidManifest.xml")
        listOf(".ui.book.manga.ReadMangaActivity", "io.legado.app.ui.book.audio.AudioPlayActivity").forEach { name ->
            val block = manifest.substringAfter("android:name=\"$name\"").substringBefore("/>")
            assertTrue("$name missing smallestScreenSize", block.contains("smallestScreenSize"))
            assertTrue("$name missing screenLayout", block.contains("screenLayout"))
        }
    }

    @Test
    fun `lint ratchet promotes Recycle, DiscouragedApi, ObsoleteSdkInt, ContentDescription, and KeyboardInaccessibleWidget`() {
        val lint = readRepo("app/lint.xml")
        listOf(
            "Recycle",
            "StaticFieldLeak",
            "NewApi",
            "MissingSuperCall",
            "ObsoleteSdkInt",
            "DiscouragedApi",
            "ContentDescription",
            "KeyboardInaccessibleWidget",
        ).forEach { id ->
            assertTrue("Missing error ratchet for $id", lint.contains("id=\"$id\" severity=\"error\""))
        }
    }
}
