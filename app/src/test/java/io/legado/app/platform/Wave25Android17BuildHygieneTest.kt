package io.legado.app.platform

import io.legado.app.constant.BookType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave25Android17BuildHygieneTest {

    private fun readRootFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("../$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `AndroidManifest uses specialUse for WebService and removes legacy restrictions`() {
        val manifest = readRootFile("app/src/main/AndroidManifest.xml")
        assertFalse(manifest.contains("""android:screenOrientation="behind""""))
        assertTrue(manifest.contains("""android:name="android.permission.READ_EXTERNAL_STORAGE""""))
        assertTrue(manifest.contains("""android:maxSdkVersion="32""""))
        assertTrue(manifest.contains("""android:maxSdkVersion="29""""))
        val webServiceSection = manifest.substringAfter("""android:name=".service.WebService"""")
            .substringBefore("</service>")
        assertTrue(webServiceSection.contains("""android:foregroundServiceType="specialUse""""))
        assertTrue(webServiceSection.contains("PROPERTY_SPECIAL_USE_FGS_SUBTYPE"))
    }

    @Test
    fun `edge-to-edge and receiver hygiene across reader and activity helpers`() {
        val actExt = readRootFile("app/src/main/java/io/legado/app/utils/ActivityExtensions.kt")
        assertFalse(actExt.contains("val tmp = insetsWidth"))
        assertTrue(actExt.contains("getDeclaredConstructor().newInstance()"))
        assertTrue(actExt.contains("WindowCompat.setDecorFitsSystemWindows(window, true)"))

        val baseRead = readRootFile("app/src/main/java/io/legado/app/ui/book/read/BaseReadBookActivity.kt")
        assertTrue(baseRead.contains("} else {\n            upSystemUiVisibilityO(isInMultiWindow, toolBarHide)"))

        val infoBar = readRootFile("app/src/main/java/io/legado/app/ui/widget/ReaderInfoBarView.kt")
        assertTrue(infoBar.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))
        assertFalse(infoBar.contains("ContextCompat.RECEIVER_EXPORTED"))
    }

    @Test
    fun `Wi-Fi locks and network capabilities use modern APIs`() {
        listOf(
            "app/src/main/java/io/legado/app/service/AudioPlayService.kt",
            "app/src/main/java/io/legado/app/service/BaseReadAloudService.kt",
            "app/src/main/java/io/legado/app/service/WebService.kt",
        ).forEach { path ->
            val src = readRootFile(path)
            assertTrue("Expected WIFI_MODE_FULL_LOW_LATENCY in $path", src.contains("WIFI_MODE_FULL_LOW_LATENCY"))
        }
        val readAloud = readRootFile("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        assertTrue(readAloud.contains("legado:ReadAloudService"))

        val ctxExt = readRootFile("app/src/main/java/io/legado/app/utils/ContextExtensions.kt")
        assertTrue(ctxExt.contains("NetworkCapabilities.TRANSPORT_WIFI"))

        val appConst = readRootFile("app/src/main/java/io/legado/app/constant/AppConst.kt")
        assertFalse(appConst.contains("PackageManager.GET_ACTIVITIES"))
    }

    @Test
    fun `BookType bitmask constants remain bit-exact after shift-flag refactor`() {
        assertEquals(4, BookType.video)
        assertEquals(8, BookType.text)
        assertEquals(16, BookType.updateError)
        assertEquals(32, BookType.audio)
        assertEquals(64, BookType.image)
        assertEquals(128, BookType.webFile)
        assertEquals(256, BookType.local)
        assertEquals(512, BookType.archive)
        assertEquals(1024, BookType.notShelf)
    }

    @Test
    fun `dead submodule artifacts and stale packaging rules are removed`() {
        val repoRoot = if (File("app").isDirectory) File(".") else File("..")
        assertFalse(File(repoRoot, "modules/rhino/lib/rhino-1.7.14.jar").exists())
        assertFalse(File(repoRoot, "modules/book/src/main/resources/log4j.properties").exists())

        val appGradle = readRootFile("app/build.gradle")
        assertFalse(appGradle.contains("libandroidx.graphics.path.so"))

        val proguard = readRootFile("app/proguard-rules.pro")
        assertFalse(proguard.contains("-keep public class * extends android.view.View"))
    }
}
