package io.legado.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave49LintRatchetTest {

    private fun resolveAppFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app/$relPath"))
        return candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
    }

    @Test
    fun `lint xml promotes all 19 cleaned Wave 49 categories to error`() {
        val lintXml = resolveAppFile("lint.xml").readText()
        val expectedErrors = listOf(
            "ClickableViewAccessibility",
            "InefficientWeight",
            "MergeRootFrame",
            "NotifyDataSetChanged",
            "TooDeepLayout",
            "NestedWeights",
            "UseCompoundDrawables",
            "TextFields",
            "Autofill",
            "RtlHardcoded",
            "RtlSymmetry",
            "HardcodedText",
            "SetTextI18n",
            "TypographyDashes",
            "TypographyEllipsis",
            "UseKtx",
            "IconLocation",
            "IconDuplicates",
            "AppBundleLocaleChanges",
        )
        for (rule in expectedErrors) {
            assertTrue(
                "lint.xml must promote $rule to error",
                lintXml.contains("""id="$rule" severity="error""""),
            )
        }
    }

    @Test
    fun `densityless drawables moved to drawable-nodpi and duplicate image_legado removed`() {
        val nodpiNames = listOf(
            "ic_close_with__shadow.png",
            "icon_read_book.png",
            "image_cover_default.jpg",
            "image_loading_error.png",
            "image_rss.jpg",
            "image_rss_article.jpg",
        )
        for (name in nodpiNames) {
            assertFalse(
                "src/main/res/drawable/$name must not remain in densityless folder",
                resolveAppFile("src/main/res").resolve("drawable/$name").exists(),
            )
            assertTrue(
                "src/main/res/drawable-nodpi/$name must exist",
                resolveAppFile("src/main/res").resolve("drawable-nodpi/$name").exists(),
            )
        }
        assertFalse(
            "Duplicate drawable/image_legado.png must be removed",
            resolveAppFile("src/main/res").resolve("drawable/image_legado.png").exists(),
        )
        val rssFragment = resolveAppFile("src/main/java/io/legado/app/ui/main/rss/RssFragment.kt").readText()
        assertTrue(rssFragment.contains("R.mipmap.ic_launcher"))
    }
}
