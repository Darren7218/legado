package io.legado.app.ui.about

import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReadRecord
import io.legado.app.data.entities.ReadRecordAuthors
import io.legado.app.data.entities.ReadRecordShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReadRecordNavigationTest {

    @Test
    fun sortReadRecordsOrdersByLastReadDurationAndNameWithTieBreakers() {
        val alphaOld = ReadRecordShow(
            bookName = "Alpha",
            readTime = 500L,
            lastRead = 100L,
            author = "Author A",
        )
        val betaTieMoreTime = ReadRecordShow(
            bookName = "Beta",
            readTime = 900L,
            lastRead = 200L,
            author = "Author B",
        )
        val alphaTieLessTime = ReadRecordShow(
            bookName = "Alpha Tie",
            readTime = 300L,
            lastRead = 200L,
            author = "Author C",
        )
        val gammaNewest = ReadRecordShow(
            bookName = "Gamma",
            readTime = 100L,
            lastRead = 300L,
            author = "Author D",
        )
        val input = listOf(alphaOld, alphaTieLessTime, betaTieMoreTime, gammaNewest)

        assertEquals(
            listOf(gammaNewest, betaTieMoreTime, alphaTieLessTime, alphaOld),
            sortReadRecords(input, READ_RECORD_SORT_LAST_READ),
        )
        assertEquals(
            listOf(betaTieMoreTime, alphaOld, alphaTieLessTime, gammaNewest),
            sortReadRecords(input, READ_RECORD_SORT_DURATION),
        )
        assertEquals(
            listOf(alphaOld, alphaTieLessTime, betaTieMoreTime, gammaNewest),
            sortReadRecords(input, READ_RECORD_SORT_NAME),
        )
    }

    @Test
    fun findBookForReadRecordMatchesExactRenamedCombinedAndBlankAuthorBooks() {
        val exactBook = Book(
            bookUrl = "url:exact",
            name = "Shared Title",
            author = "Author One",
            durChapterTime = 100L,
        )
        val otherAuthorBook = Book(
            bookUrl = "url:other",
            name = "Shared Title",
            author = "Author Two",
            durChapterTime = 500L,
        )
        assertEquals(
            exactBook,
            findBookForReadRecord(
                item = ReadRecordShow("Shared Title", 10L, 10L, author = "Author One"),
                physicalRecords = emptyList(),
                candidates = listOf(otherAuthorBook, exactBook),
            ),
        )

        val renamedOriginal = Book(
            bookUrl = "url:orig",
            name = "Original Book",
            author = "Real Author",
            durChapterTime = 250L,
        )
        val physicalRenamed = ReadRecord(
            deviceId = "d1",
            bookName = "Original Book",
            author = "Real Author",
            displayBookName = "Custom Name",
            displayAuthor = "Custom Author",
            metadataEditedAt = 1000L,
        )
        assertEquals(
            renamedOriginal,
            findBookForReadRecord(
                item = ReadRecordShow("Custom Name", 10L, 10L, author = "Custom Author"),
                physicalRecords = listOf(physicalRenamed),
                candidates = listOf(renamedOriginal),
            ),
        )

        val combined = ReadRecordAuthors.merge("Author Alpha", "Author Beta")
        val combinedMatch = Book(
            bookUrl = "url:combined",
            name = "Combined Book",
            author = "Author Beta",
            durChapterTime = 300L,
        )
        assertEquals(
            combinedMatch,
            findBookForReadRecord(
                item = ReadRecordShow("Combined Book", 10L, 10L, author = combined),
                physicalRecords = emptyList(),
                candidates = listOf(combinedMatch),
            ),
        )

        val notShelfBook = Book(
            bookUrl = "url:notshelf",
            name = "Blank Author Book",
            author = "Discovered Author",
            type = BookType.text or BookType.notShelf,
            durChapterTime = 999L,
        )
        val shelfOlder = Book(
            bookUrl = "url:shelf-old",
            name = "Blank Author Book",
            author = "Author X",
            durChapterTime = 100L,
        )
        val shelfNewer = Book(
            bookUrl = "url:shelf-new",
            name = "Blank Author Book",
            author = "Author Y",
            durChapterTime = 400L,
        )
        assertEquals(
            shelfNewer,
            findBookForReadRecord(
                item = ReadRecordShow("Blank Author Book", 10L, 10L, author = ""),
                physicalRecords = listOf(ReadRecord(deviceId = "d1", bookName = "Blank Author Book", author = "")),
                candidates = listOf(notShelfBook, shelfOlder, shelfNewer),
            ),
        )
    }

    @Test
    fun resolveReadRecordRestoreTargetRestoresReAddedAndNewerSnapshotsOnly() {
        val reAddedBook = Book(
            bookUrl = "url:1",
            name = "Book",
            author = "Author",
            durChapterIndex = 0,
            durChapterPos = 0,
            durChapterTime = 5000L,
        )
        val snapshot = ReadRecordShow(
            bookName = "Book",
            readTime = 60_000L,
            lastRead = 2000L,
            author = "Author",
            lastChapterTitle = "第42章",
            lastChapterIndex = 41,
            lastChapterPos = 512,
        )
        assertEquals(
            ReadRecordRestoreTarget(41, 512, "第42章"),
            resolveReadRecordRestoreTarget(reAddedBook, snapshot),
        )

        val staleBook = reAddedBook.copy(
            durChapterIndex = 10,
            durChapterPos = 12,
            durChapterTime = 1000L,
        )
        assertEquals(
            ReadRecordRestoreTarget(41, 512, "第42章"),
            resolveReadRecordRestoreTarget(staleBook, snapshot),
        )

        val upToDateBook = reAddedBook.copy(
            durChapterIndex = 41,
            durChapterPos = 512,
            durChapterTime = 2000L,
        )
        assertNull(resolveReadRecordRestoreTarget(upToDateBook, snapshot))

        val emptySnapshot = ReadRecordShow(
            bookName = "Book",
            readTime = 60_000L,
            lastRead = 9000L,
            author = "Author",
            lastChapterTitle = null,
            lastChapterIndex = -1,
            lastChapterPos = 0,
        )
        assertNull(resolveReadRecordRestoreTarget(reAddedBook, emptySnapshot))
    }

    @Test
    fun resolveChapterPositionFromReadRecordHandlesMatchesShiftsBoundsAndEmptyLists() {
        val chapters = listOf(
            BookChapter(index = 0, title = "序章", url = "c0"),
            BookChapter(index = 1, title = "第1章 开始", url = "c1"),
            BookChapter(index = 2, title = "第2章 重逢", url = "c2"),
            BookChapter(index = 3, title = "第3章 终局", url = "c3"),
        )

        assertEquals(
            2 to 345,
            resolveChapterPositionFromReadRecord(
                ReadRecordRestoreTarget(2, 345, "第2章 重逢"),
                chapters,
            ),
        )

        // Shifted chapter list (e.g., an extra preface inserted): matches by title and resets offset.
        assertEquals(
            2 to 0,
            resolveChapterPositionFromReadRecord(
                ReadRecordRestoreTarget(1, 200, "第2章 重逢"),
                chapters,
            ),
        )

        // Zero-index chapter shifted by 1 should still locate the exact title match.
        assertEquals(
            1 to 0,
            resolveChapterPositionFromReadRecord(
                ReadRecordRestoreTarget(0, 88, "第1章 开始"),
                chapters,
            ),
        )

        // Out-of-bounds index with no title match clamps safely to lastIndex with pos 0.
        assertEquals(
            3 to 0,
            resolveChapterPositionFromReadRecord(
                ReadRecordRestoreTarget(99, 777, "不存在的章节"),
                chapters,
            ),
        )

        // Empty chapters list keeps clamped non-negative index and position.
        assertEquals(
            5 to 42,
            resolveChapterPositionFromReadRecord(
                ReadRecordRestoreTarget(5, 42, "第6章"),
                emptyList(),
            ),
        )
    }

    @Test
    fun readRecordMenuActivityAndReaderPauseContractsHold() {
        val menuXml = projectFile("src/main/res/menu/book_read_record.xml")
            .readText()
            .replace("\r\n", "\n")
        val sortNameItem = menuXml.substringAfter("menu_sort_name").substringBefore("/>")
        val sortReadTimeItem = menuXml.substringAfter("menu_sort_read_time").substringBefore("/>")
        assertFalse(sortNameItem.contains("android:checked=\"true\""))
        assertTrue(sortReadTimeItem.contains("android:checked=\"true\""))

        val activitySrc = projectFile("src/main/java/io/legado/app/ui/about/ReadRecordActivity.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(activitySrc.contains("LocalConfig.getInt(\"readRecordSort\", READ_RECORD_SORT_LAST_READ)"))
        assertTrue(activitySrc.contains("override fun onPrepareOptionsMenu(menu: Menu)"))
        assertTrue(activitySrc.contains("syncMenuState(menu)"))
        assertTrue(activitySrc.contains("findBookForReadRecord("))
        assertTrue(activitySrc.contains("resolveReadRecordRestoreTarget("))
        assertTrue(activitySrc.contains("SimpleDateFormat(\"yyyy-MM-dd HH:mm\""))

        val readBookActivitySrc = projectFile("src/main/java/io/legado/app/ui/book/read/ReadBookActivity.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(readBookActivitySrc.contains("ReadBook.upReadTime()"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
