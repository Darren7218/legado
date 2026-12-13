package io.legado.app

import io.legado.app.help.http.SSLHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave15ModernizationAndLintTest {

    @Test
    fun `SSLHelper exposes unsafeSSLContext backing unsafeSSLSocketFactory`() {
        val context = SSLHelper.unsafeSSLContext
        assertNotNull(context)
        assertNotNull(context.socketFactory)
        assertNotNull(SSLHelper.unsafeSSLSocketFactory)
    }

    @Test
    fun `Phase 39 Kotlin 2_5 and Android deprecation contracts hold`() {
        val bookHelp = readRepoFile("app/src/main/java/io/legado/app/help/book/BookHelp.kt")
        assertTrue(
            bookHelp.contains("@ConsistentCopyVisibility\ndata class ContentSaveToken")
        )

        val searchScope = readRepoFile(
            "app/src/main/java/io/legado/app/ui/book/searchContent/ContentSearchScope.kt"
        )
        assertTrue(
            searchScope.contains("@ConsistentCopyVisibility\ndata class ContentSearchAnchor")
        )

        val readMenu = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/ReadMenu.kt")
        assertTrue(readMenu.contains("TypedValue.applyDimension(\n            TypedValue.COMPLEX_UNIT_SP"))
        assertFalse(readMenu.contains("scaledDensity"))

        val readView = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/page/ReadView.kt")
        assertTrue(readView.contains("Magnifier.Builder(view).build()"))

        val bookMemo = readRepoFile("app/src/main/java/io/legado/app/ui/widget/dialog/BookMemoDialog.kt")
        assertTrue(bookMemo.contains("SOFT_INPUT_ADJUST_PAN"))

        val activityExt = readRepoFile("app/src/main/java/io/legado/app/utils/ActivityExtensions.kt")
        assertTrue(activityExt.contains("VANILLA_ICE_CREAM"))
        assertFalse(activityExt.contains("@SuppressLint(\"ObsoleteSdkInt\")"))

        val jsExt = readRepoFile("app/src/main/java/io/legado/app/help/JsExtensions.kt")
        assertTrue(jsExt.contains(".sslContext(SSLHelper.unsafeSSLContext)"))
        assertFalse(jsExt.contains(".sslSocketFactory(SSLHelper.unsafeSSLSocketFactory)"))

        val pkgReader = readRepoFile(
            "modules/book/src/main/java/me/ag2s/epublib/epub/PackageDocumentReader.java"
        )
        assertTrue(pkgReader.contains("toUpperCase(Locale.ROOT)"))
        assertFalse(pkgReader.contains("toUpperCase()"))

        val umdUtils = readRepoFile(
            "modules/book/src/main/java/me/ag2s/umdlib/tool/UmdUtils.java"
        )
        assertTrue(umdUtils.contains("toUpperCase(Locale.ROOT)"))
        assertFalse(umdUtils.contains("toUpperCase()"))
    }

    @Test
    fun `Phase 40 Gradle ProGuard and Lint modernization contracts hold`() {
        val appGradle = readRepoFile("app/build.gradle")
        assertTrue(appGradle.contains("localeFilters += ["))
        assertFalse(appGradle.contains("resourceConfigurations"))
        assertTrue(appGradle.contains("flavorDimensions += ['mode']"))
        assertTrue(appGradle.contains("'DebugProbesKt.bin'"))

        val proguard = readRepoFile("app/proguard-rules.pro")
        assertFalse(proguard.contains("-verbose"))
        assertFalse(proguard.contains("-optimizations"))

        val gradleProps = readRepoFile("gradle.properties")
        assertFalse(gradleProps.contains("android.enableResourceOptimizations"))

        val simulatedDialog = readRepoFile("app/src/main/res/layout/dialog_simulated_reading.xml")
        assertFalse(
            simulatedDialog.contains("android:id=\"@+id/sr_enabled\"\n                android:layout_weight=\"1\"\n                android:gravity=\"start|center_vertical\"\n                style=\"@style/Widget.AppCompat.CompoundButton.Switch\"\n                android:layout_width=\"match_parent\"")
        )
        assertTrue(readRepoFile("app/src/main/res/layout/view_preference_seekbar.xml").contains("android:baselineAligned=\"false\""))
        assertFalse(readRepoFile("app/src/main/res/layout/item_book_source.xml").contains("10sp"))
        assertFalse(readRepoFile("app/src/main/res/layout/activity_audio_play.xml").contains("android:background=\"@color/background\""))
        assertTrue(readRepoFile("app/src/main/java/io/legado/app/ui/book/read/MangaMenu.kt").contains("withInitialPadding = true"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
            .let { File(it, relativePath) }
            .readText()
            .replace("\r\n", "\n")
    }
}
