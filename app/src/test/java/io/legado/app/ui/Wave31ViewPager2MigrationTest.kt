package io.legado.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave31ViewPager2MigrationTest {

    private fun readAppFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("app/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `all 5 layouts migrate from ViewPager to ViewPager2 with valid height`() {
        listOf(
            "src/main/res/layout/activity_chapter_list.xml",
            "src/main/res/layout/activity_rss_artivles.xml",
            "src/main/res/layout/activity_rss_favorites.xml",
            "src/main/res/layout/activity_main.xml",
            "src/main/res/layout/fragment_bookshelf1.xml",
        ).forEach { path ->
            val xml = readAppFile(path)
            assertTrue("Expected ViewPager2 in $path", xml.contains("androidx.viewpager2.widget.ViewPager2"))
            assertFalse("Unexpected legacy ViewPager in $path", xml.contains("androidx.viewpager.widget.ViewPager\""))
            val pagerBlock = xml.substringAfter("androidx.viewpager2.widget.ViewPager2").substringBefore("/>")
            assertFalse("Unexpected wrap_content height on ViewPager2 in $path", pagerBlock.contains("""android:layout_height="wrap_content""""))
        }
    }

    @Test
    fun `all 5 screens use FragmentStateAdapter and ViewExtensions removes ViewPager reflection`() {
        listOf(
            "src/main/java/io/legado/app/ui/book/toc/TocActivity.kt",
            "src/main/java/io/legado/app/ui/rss/article/RssSortActivity.kt",
            "src/main/java/io/legado/app/ui/rss/favorites/RssFavoritesActivity.kt",
            "src/main/java/io/legado/app/ui/main/MainActivity.kt",
            "src/main/java/io/legado/app/ui/main/bookshelf/style1/BookshelfFragment1.kt",
        ).forEach { path ->
            val src = readAppFile(path)
            assertTrue("Expected FragmentStateAdapter in $path", src.contains("FragmentStateAdapter"))
            assertFalse("Unexpected FragmentStatePagerAdapter in $path", src.contains("FragmentStatePagerAdapter"))
            assertFalse("Unexpected FragmentPagerAdapter in $path", src.contains("FragmentPagerAdapter"))
            assertFalse("Unexpected setupWithViewPager in $path", src.contains("setupWithViewPager"))
        }

        val viewExt = readAppFile("src/main/java/io/legado/app/utils/ViewExtensions.kt")
        assertTrue(viewExt.contains("fun ViewPager2.setEdgeEffectColor"))
        assertFalse(viewExt.contains("ViewPager::class.java"))
    }
}
