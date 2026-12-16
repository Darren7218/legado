package io.legado.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave24RoomV116DbOptimizationTest {

    private fun readProjectFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("app/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText()
    }

    @Test
    fun `Room schema 116 exports all new indexes and migration_115_116 matches`() {
        val schema116 = readProjectFile("schemas/io.legado.app.data.AppDatabase/116.json")
        val migrations = readProjectFile("src/main/java/io/legado/app/data/DatabaseMigrations.kt")

        val expectedIndexes = listOf(
            "index_book_sources_enabledExplore_customOrder",
            "index_book_sources_customOrder",
            "index_books_durChapterTime",
            "index_books_originName",
            "index_books_origin",
            "index_books_order",
            "index_highlights_bookUrl_chapterIndex_chapterPos_time",
            "index_bookmarks_bookName_bookAuthor_chapterIndex_chapterPos",
            "index_highlightRules_isEnabled_sortOrder",
            "index_highlightRules_sortOrder",
            "index_search_keywords_lastUseTime",
            "index_search_keywords_usage",
        )
        expectedIndexes.forEach { indexName ->
            assertTrue("Expected $indexName in 116.json", schema116.contains(indexName))
            assertTrue("Expected $indexName in migration_115_116", migrations.contains(indexName))
        }
        assertTrue(migrations.contains("migration_115_116"))
        assertTrue(migrations.contains("DROP INDEX IF EXISTS `index_highlights_bookUrl`"))
        assertTrue(migrations.contains("DROP INDEX IF EXISTS `index_bookmarks_bookName_bookAuthor`"))
    }

    @Test
    fun `AppDatabase onOpen uses single transaction and avoids per-launch full-table updates`() {
        val dbSrc = readProjectFile("src/main/java/io/legado/app/data/AppDatabase.kt")
        val onOpen = dbSrc.substringAfter("override fun onOpen(")
        assertTrue(onOpen.contains("db.beginTransaction()"))
        assertTrue(onOpen.contains("db.setTransactionSuccessful()"))
        assertTrue(onOpen.contains("select 1 from keyboardAssists limit 1"))
        assertFalse(onOpen.contains("select * from keyboardAssists order by serialNo"))
        assertFalse(onOpen.contains("update book_sources set loginUi = null"))
        assertFalse(onOpen.contains("update httpTTS set concurrentRate = '0'"))
    }

    @Test
    fun `DAO SQL rewrites remove redundant self-joins and push filters into WHERE`() {
        val bookSourceDao = readProjectFile("src/main/java/io/legado/app/data/dao/BookSourceDao.kt")
        val textEnabled = bookSourceDao.substringAfter("val allLogin").substringBefore("val allGroupsUnProcessed")
        assertFalse(textEnabled.contains("from book_sources b join book_sources_part bp"))

        val readRecordDao = readProjectFile("src/main/java/io/legado/app/data/dao/ReadRecordDao.kt")
        val searchFn = readRecordDao.substringAfter("val allTime").substringBefore("fun getReadTime")
        assertTrue(searchFn.contains("where history.displayBookName like"))
        assertFalse(searchFn.contains("having history.displayBookName like"))

        val bookDao = readProjectFile("src/main/java/io/legado/app/data/dao/BookDao.kt")
        assertTrue(bookDao.contains("SELECT * FROM books WHERE type & \${BookType.notShelf} = 0 order by durChapterTime desc"))
    }

    @Test
    fun `N+1 loops are replaced with chunked batch queries across controllers and models`() {
        val checkController = readProjectFile("src/main/java/io/legado/app/api/controller/BookSourceCheckController.kt")
        assertTrue(checkController.contains("getCheckStates(it)"))
        assertTrue(checkController.contains("getBookSourceParts(it)"))

        val cacheBook = readProjectFile("src/main/java/io/legado/app/model/CacheBook.kt")
        assertTrue(cacheBook.contains("appDb.bookChapterDao.getChapters(requestBook.bookUrl"))

        val ruleUpdate = readProjectFile("src/main/java/io/legado/app/model/RuleUpdate.kt")
        assertTrue(ruleUpdate.contains("getBookSourceParts(chunk)"))
        assertTrue(ruleUpdate.contains("appDb.rssSourceDao.all.associateBy"))
        assertTrue(ruleUpdate.contains("appDb.replaceRuleDao.all.associateBy"))

        val rssDao = readProjectFile("src/main/java/io/legado/app/data/dao/RssSourceDao.kt")
        assertTrue(rssDao.contains("enableByUrls(it, enable)"))

        val manageVm = readProjectFile("src/main/java/io/legado/app/ui/book/manage/BookshelfManageViewModel.kt")
        assertTrue(manageVm.contains("appDb.bookSourceDao.getBookSources(it)"))
    }
}
