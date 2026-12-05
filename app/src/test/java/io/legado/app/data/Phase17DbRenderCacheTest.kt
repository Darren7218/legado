package io.legado.app.data

import androidx.sqlite.db.SupportSQLiteDatabase
import io.legado.app.help.CacheManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.io.File

class Phase17DbRenderCacheTest {

    @Test
    fun `Room schema 114 drops redundant PK indexes and adds hot query indexes`() {
        val schemaJson = projectFile("app/schemas/io.legado.app.data.AppDatabase/114.json")
        assertTrue(schemaJson.contains("\"version\": 114"))

        val dropped = listOf(
            "index_book_sources_bookSourceUrl",
            "index_replace_rules_id",
            "index_searchBooks_bookUrl",
            "index_search_keywords_word",
            "index_cookies_url",
            "index_rssSources_sourceUrl",
            "index_caches_key"
        )
        dropped.forEach { name ->
            assertFalse("Dropped index still present in 114.json: $name", schemaJson.contains("\"$name\""))
        }

        val added = listOf(
            "index_book_sources_enabled_customOrder",
            "index_replace_rules_isEnabled_sortOrder",
            "index_searchBooks_name_author",
            "index_rssArticles_origin_sort_order",
            "index_caches_deadline"
        )
        added.forEach { name ->
            assertTrue("Expected index missing in 114.json: $name", schemaJson.contains("\"$name\""))
        }
    }

    @Test
    fun `migration_113_114 issues exact DROP and CREATE INDEX SQL statements`() {
        val db = mock(SupportSQLiteDatabase::class.java)
        DatabaseMigrations.migration_113_114.migrate(db)

        verify(db).execSQL("DROP INDEX IF EXISTS `index_book_sources_bookSourceUrl`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_replace_rules_id`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_searchBooks_bookUrl`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_search_keywords_word`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_cookies_url`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_rssSources_sourceUrl`")
        verify(db).execSQL("DROP INDEX IF EXISTS `index_caches_key`")

        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_book_sources_enabled_customOrder` ON `book_sources` (`enabled`, `customOrder`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_replace_rules_isEnabled_sortOrder` ON `replace_rules` (`isEnabled`, `sortOrder`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_searchBooks_name_author` ON `searchBooks` (`name`, `author`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rssArticles_origin_sort_order` ON `rssArticles` (`origin`, `sort`, `order`)"
        )
        verify(db).execSQL(
            "CREATE INDEX IF NOT EXISTS `index_caches_deadline` ON `caches` (`deadline`)"
        )
    }

    @Test
    fun `CacheManager primitive getters hit memory cache for both String and Number values`() {
        CacheManager.putMemory("p17_str", "42")
        assertEquals(42, CacheManager.getInt("p17_str"))
        assertEquals(42L, CacheManager.getLong("p17_str"))
        assertEquals(42.0, CacheManager.getDouble("p17_str")!!, 0.0001)
        assertEquals(42f, CacheManager.getFloat("p17_str")!!, 0.0001f)

        CacheManager.putMemory("p17_num", 99)
        assertEquals(99, CacheManager.getInt("p17_num"))
        assertEquals(99L, CacheManager.getLong("p17_num"))

        CacheManager.deleteMemory("p17_str")
        CacheManager.deleteMemory("p17_num")
    }

    @Test
    fun `reader rendering and paint snapshot contracts remain intact`() {
        val readActivity = projectFile("app/src/main/java/io/legado/app/ui/book/read/ReadBookActivity.kt")
        val contentView = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/ContentTextView.kt")
        val chapterProvider = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/provider/ChapterProvider.kt")
        val chapterLayout = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/provider/TextChapterLayout.kt")

        assertTrue(readActivity.contains("if (readView.curPage.textPage === page)"))
        assertTrue(contentView.contains("private var isViewAttached = false"))
        assertTrue(contentView.contains("if (!isViewAttached) return"))
        assertTrue(contentView.contains("if (ranges.isEmpty())"))
        assertTrue(
            chapterProvider.indexOf("upViewSizeRunnable?.let") <
                chapterProvider.indexOf("if (width != viewWidth || height != viewHeight)")
        )
        assertTrue(chapterLayout.contains("private val titlePaint = TextPaint(ChapterProvider.titlePaint)"))
        assertTrue(chapterLayout.contains("private val contentPaint = TextPaint(ChapterProvider.contentPaint)"))
        assertTrue(chapterLayout.contains("private fun copyFontMetrics("))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
