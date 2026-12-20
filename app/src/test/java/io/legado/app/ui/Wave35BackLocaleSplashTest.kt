package io.legado.app.ui

import io.legado.app.base.AppContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave35BackLocaleSplashTest {

    private fun readFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("../$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `toLocaleListCompat maps all shipped translations cleanly`() {
        assertTrue(AppContextWrapper.toLocaleListCompat("auto").isEmpty)
        assertTrue(AppContextWrapper.toLocaleListCompat(null).isEmpty)
        assertEquals("zh-CN", AppContextWrapper.toLocaleListCompat("zh").toLanguageTags())
        assertEquals("zh-TW", AppContextWrapper.toLocaleListCompat("tw").toLanguageTags())
        assertEquals("zh-HK", AppContextWrapper.toLocaleListCompat("hk").toLanguageTags())
        assertEquals("en", AppContextWrapper.toLocaleListCompat("en").toLanguageTags())
        assertEquals("es-ES", AppContextWrapper.toLocaleListCompat("es").toLanguageTags())
        assertEquals("ja-JP", AppContextWrapper.toLocaleListCompat("ja").toLanguageTags())
        assertEquals("pt-BR", AppContextWrapper.toLocaleListCompat("pt").toLanguageTags())
        assertEquals("vi", AppContextWrapper.toLocaleListCompat("vi").toLanguageTags())
    }

    @Test
    fun `all language string-arrays match language_value count`() {
        val valuesXml = readFile("app/src/main/res/values/array_values.xml")
        val valueCount = Regex("<item>").findAll(
            valuesXml.substringAfter("name=\"language_value\"").substringBefore("</string-array>")
        ).count()
        assertEquals(9, valueCount)

        listOf(
            "app/src/main/res/values/arrays.xml",
            "app/src/main/res/values-es-rES/arrays.xml",
            "app/src/main/res/values-pt-rBR/arrays.xml",
            "app/src/main/res/values-vi/arrays.xml",
            "app/src/main/res/values-zh/arrays.xml",
            "app/src/main/res/values-zh-rHK/arrays.xml",
            "app/src/main/res/values-zh-rTW/arrays.xml",
        ).forEach { path ->
            val xml = readFile(path)
            val count = Regex("<item>").findAll(
                xml.substringAfter("name=\"language\"").substringBefore("</string-array>")
            ).count()
            assertEquals("Mismatched language array length in $path", valueCount, count)
        }
    }

    @Test
    fun `predictive back cleanup, SplashScreen, and per-app locale contracts hold`() {
        val base = readFile("app/src/main/java/io/legado/app/base/BaseActivity.kt")
        assertTrue(base.contains("unregisterOnBackInvokedCallback"))

        val video = readFile("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertFalse(video.contains("FLAG_FULLSCREEN"))
        assertFalse(video.contains("FLAG_FORCE_NOT_FULLSCREEN"))

        val bookCover = readFile("app/src/main/java/io/legado/app/model/BookCover.kt")
        assertFalse(bookCover.contains("getDrawable(R.drawable.image_cover_default, null)"))

        val photoView = readFile("app/src/main/java/io/legado/app/ui/widget/image/PhotoView.kt")
        assertFalse(photoView.contains("resources.getDrawable(resId, null)"))

        val otherConfig = readFile("app/src/main/java/io/legado/app/ui/config/OtherConfigFragment.kt")
        assertTrue(otherConfig.contains("AppCompatDelegate.setApplicationLocales"))
        assertFalse(otherConfig.contains("appCtx.restart()"))

        val gradle = readFile("app/build.gradle")
        assertTrue(gradle.contains("generateLocaleConfig = true"))
        assertTrue(gradle.contains("implementation(libs.androidx.core.splashscreen)"))

        val welcome = readFile("app/src/main/java/io/legado/app/ui/welcome/WelcomeActivity.kt")
        assertTrue(welcome.contains("installSplashScreen()"))

        val styles = readFile("app/src/main/res/values/styles.xml")
        assertTrue(styles.contains("parent=\"Theme.SplashScreen\""))
    }
}
