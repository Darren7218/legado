package io.legado.app

import io.legado.app.data.entities.ReplaceRule
import io.legado.app.service.computeEpubPartCount
import io.legado.app.utils.EncoderUtils
import io.legado.app.utils.FileUtils
import io.legado.app.utils.IntentType
import io.legado.app.utils.compress.prepareArchiveEntryFile
import io.legado.app.utils.isTrue
import io.legado.app.utils.toDurationTime
import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.Resources
import me.ag2s.epublib.util.commons.io.BOMInputStream
import me.ag2s.epublib.util.commons.io.ByteOrderMark
import me.ag2s.umdlib.domain.UmdChapters
import me.ag2s.umdlib.tool.StreamReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.nio.file.Files

class Wave59DbFormatsServicesAndUtilsTest {

    @Test
    fun intentTypeMapsAudioAndVideoCorrectly() {
        assertEquals("audio/*", IntentType.from("/music/track.mp3"))
        assertEquals("audio/*", IntentType.from("/music/voice.m4a"))
        assertEquals("audio/*", IntentType.from("/music/song.ogg"))
        assertEquals("audio/*", IntentType.from("/music/clip.wav"))
        assertEquals("video/*", IntentType.from("/movies/film.mp4"))
        assertEquals("video/*", IntentType.from("/movies/clip.3gp"))
    }

    @Test
    fun replaceRuleIsValidCountsConsecutiveBackslashes() {
        assertFalse(ReplaceRule(pattern = "abc|", isRegex = true).isValid())
        assertTrue(ReplaceRule(pattern = "abc\\|", isRegex = true).isValid())
        assertFalse(ReplaceRule(pattern = "abc\\\\|", isRegex = true).isValid())
        assertTrue(ReplaceRule(pattern = "abc\\\\\\|", isRegex = true).isValid())
    }

    @Test
    fun computeEpubPartCountDoesNotOverflow() {
        assertEquals(0, computeEpubPartCount(0, 10))
        assertEquals(1, computeEpubPartCount(1, 10))
        assertEquals(2, computeEpubPartCount(11, 10))
        assertEquals(Int.MAX_VALUE, computeEpubPartCount(Int.MAX_VALUE, 1))
        assertEquals(1073741824, computeEpubPartCount(Int.MAX_VALUE, 2))
    }

    @Test
    fun utilityFixesBehaveCorrectly() {
        assertTrue("010".isTrue())
        assertTrue("0a0".isTrue())
        assertFalse("0.0".isTrue())
        assertEquals("%u0100", EncoderUtils.escape("\u0100"))
        assertEquals("%0a", EncoderUtils.escape("\n"))
        assertEquals("00:00", (-5000).toDurationTime())
        assertEquals("1:01:01", 3_661_000.toDurationTime())
        assertEquals("ext", FileUtils.getExtension("/dir.with.dot/readme"))
        assertEquals("txt", FileUtils.getExtension("/dir.with.dot/readme.txt"))
        assertEquals(0, FileUtils.SortByExtension().compare(null, null))
        assertEquals(0, FileUtils.SortByName().compare(null, null))
        assertTrue(FileUtils.SortByExtension().compare(File("a.epub"), File("b.txt")) < 0)
        assertEquals("", FileUtils.readText("/nonexistent/file.txt", "NOT_A_CHARSET"))
        assertFalse(FileUtils.writeText("/nonexistent/file.txt", "hi", "NOT_A_CHARSET"))
    }

    @Test
    fun archiveRejectsDestDirAsFileEntry() {
        val dir = Files.createTempDirectory("wave59_archive").toFile()
        try {
            assertThrows(SecurityException::class.java) {
                prepareArchiveEntryFile(dir, ".", isDirectory = false)
            }
            assertThrows(SecurityException::class.java) {
                prepareArchiveEntryFile(dir, "sub/..", isDirectory = false)
            }
            assertTrue(prepareArchiveEntryFile(dir, ".", isDirectory = true).isDirectory)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun epubResourcesAndBomAndUmdFixesWork() {
        val resources = Resources()
        val res = Resource("id1", byteArrayOf(1, 2), "ch1.xhtml", MediaTypes.XHTML)
        resources.add(res)
        assertEquals(res, resources.remove("ch1.xhtml"))
        assertNull(resources.getById("id1"))

        val bomStream = BOMInputStream(
            ByteArrayInputStream(byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte(), 'A'.code.toByte())),
            false,
            ByteOrderMark.UTF_16BE,
            ByteOrderMark.UTF_32BE,
        )
        assertEquals(ByteOrderMark.UTF_32BE, bomStream.bom)
        assertEquals('A'.code, bomStream.read())

        val umdChapters = UmdChapters()
        assertEquals("", umdChapters.getTitle(-1))
        assertEquals("", umdChapters.getTitle(5))

        val shortReader = StreamReader(ByteArrayInputStream(byteArrayOf(1, 2)))
        assertThrows(EOFException::class.java) {
            shortReader.read(ByteArray(4), 0, 4)
        }
    }

    @Test
    fun daoServiceAndLocalFormatSourceContractsMatch() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val bookSourceDao = File(root, "io/legado/app/data/dao/BookSourceDao.kt").readText()
        val replaceRuleDao = File(root, "io/legado/app/data/dao/ReplaceRuleDao.kt").readText()
        val bookDao = File(root, "io/legado/app/data/dao/BookDao.kt").readText()
        val cacheService = File(root, "io/legado/app/service/CacheBookService.kt").readText()
        val downloadService = File(root, "io/legado/app/service/DownloadService.kt").readText()
        val mcpService = File(root, "io/legado/app/service/McpService.kt").readText()
        val pdfOutline = File(root, "io/legado/app/model/localBook/PdfOutline.kt").readText()
        val encodingDetect = File(root, "io/legado/app/utils/EncodingDetect.kt").readText()

        assertTrue(bookSourceDao.contains("enabled = 1 and coalesce(bookUrlPattern, '') != 'NONE'"))
        assertTrue(bookSourceDao.contains("book_source_groups"))
        assertTrue(replaceRuleDao.contains("excludeScope = ''"))
        assertTrue(bookDao.contains("((`group` & (~:oldGroupId)) | :newGroupId)"))
        assertTrue(cacheService.contains("pendingAddCount"))
        assertTrue(cacheService.contains("stopSelfResult(latestStartId)"))
        assertTrue(downloadService.contains("stopSelfResult(latestStartId)"))
        assertFalse(mcpService.contains("private val serverDispatcher"))
        assertTrue(pdfOutline.contains("LocalBook.getBookInputStream(book).use(::read)"))
        assertTrue(encodingDetect.contains("it.read(byteArray, pos, byteArray.size - pos)"))
    }
}
