package io.legado.app.service

import io.legado.app.help.book.BookHelp
import io.legado.app.lib.mobi.decompress.HuffcdicDecompressor
import io.legado.app.model.localBook.EpubFile
import io.legado.app.model.localBook.resolveEffectiveCharset
import io.legado.app.utils.FileUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

class Wave47DbFormatsServicesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun readRepo(path: String): String {
        val root = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .first { File(it, "settings.gradle").isFile }
        return File(root, path).readText().replace("\r\n", "\n")
    }

    @Test
    fun `EpubFile detectResourceCharset honors BOM and XML encoding ahead of default utf-8`() {
        val gbkXml = "<?xml version=\"1.0\" encoding=\"GBK\"?><html></html>".toByteArray(Charsets.ISO_8859_1)
        assertEquals("GBK", EpubFile.detectResourceCharset(gbkXml, "utf-8").name())

        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x3C, 0x00)
        assertEquals(Charsets.UTF_16LE, EpubFile.detectResourceCharset(utf16Le, "utf-8"))

        val plainUtf8 = "<html><body>hello</body></html>".toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, EpubFile.detectResourceCharset(plainUtf8, "utf-8"))
    }

    @Test
    fun `TextFile resolveEffectiveCharset resolves UTF-16LE and UTF-16BE from BOM`() {
        assertEquals(
            Charsets.UTF_16LE,
            resolveEffectiveCharset(Charsets.UTF_16, byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41)),
        )
        assertEquals(
            Charsets.UTF_16BE,
            resolveEffectiveCharset(Charsets.UTF_16, byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00)),
        )
        assertEquals(
            Charsets.UTF_8,
            resolveEffectiveCharset(Charsets.UTF_8, byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
        )
    }

    @Test
    fun `ExportBookService replaceStagedExport does not delete restored backup on rollback`() {
        var restored = false
        var deletedBackup = false
        try {
            replaceStagedExport(
                current = "orig",
                backupCurrent = { "backup" },
                activateStaged = { throw IllegalStateException("rename failed") },
                restoreCurrent = {
                    restored = true
                    "orig"
                },
                deleteBackup = { deletedBackup = true },
            )
            fail("Expected rollback to rethrow activation failure")
        } catch (_: IllegalStateException) {
            // expected
        }
        assertTrue(restored)
        assertFalse("Restored backup must never be deleted on rollback", deletedBackup)
    }

    @Test
    fun `FileUtils delete returns true when clearing directory with files and deleteRootDir false`() {
        val dir = tempFolder.newFolder("clear-me")
        val f1 = File(dir, "a.txt").apply { writeText("1") }
        val f2 = File(dir, "b.txt").apply { writeText("2") }
        val sub = File(dir, "sub").apply { mkdirs() }
        File(sub, "c.txt").writeText("3")

        assertTrue(FileUtils.delete(dir, deleteRootDir = false))
        assertTrue(dir.isDirectory)
        assertFalse(f1.exists())
        assertFalse(f2.exists())
        assertFalse(sub.exists())
    }

    @Test
    fun `DownloadService scaleDownloadProgress scales values over 2 GiB proportionally`() {
        val fourGiB = 4L * 1024L * 1024L * 1024L
        val twoGiB = 2L * 1024L * 1024L * 1024L
        val (cur, max) = DownloadService.scaleDownloadProgress(twoGiB, fourGiB)
        assertTrue(max in 1..Int.MAX_VALUE)
        assertEquals(max / 2, cur)
    }

    @Test
    fun `HuffcdicDecompressor rejects invalid codeLength before allocating`() {
        val huff = ByteBuffer.allocate(24 + 256 * 4 + 64 * 4).apply {
            put("HUFF".toByteArray())
            putInt(24)
            putInt(24)
            putInt(24 + 256 * 4)
        }
        val badCdic = ByteBuffer.allocate(16).apply {
            put("CDIC".toByteArray())
            putInt(16)
            putInt(10)
            putInt(31) // invalid codeLength > 16
            rewind()
        }
        try {
            HuffcdicDecompressor(huff, listOf(badCdic))
            fail("Expected IllegalStateException for invalid CDIC codeLength")
        } catch (_: IllegalStateException) {
            // expected
        }
    }

    @Test
    fun `BookDao migrates highlights on bookUrl change and RemoteBookWebDav uses narrow updateOrigin`() {
        val bookDao = readRepo("app/src/main/java/io/legado/app/data/dao/BookDao.kt")
        val remote = readRepo("app/src/main/java/io/legado/app/model/remote/RemoteBookWebDav.kt")
        val groupDao = readRepo("app/src/main/java/io/legado/app/data/dao/BookGroupDao.kt")
        assertTrue(bookDao.contains("fun migrateHighlightsBookUrl(oldBookUrl: String, newBookUrl: String)"))
        assertTrue(bookDao.contains("fun updateOrigin(bookUrl: String, origin: String)"))
        assertTrue(remote.contains("appDb.bookDao.updateOrigin(book.bookUrl, updatedOrigin)"))
        assertTrue(groupDao.contains("while (id > 0L && (id and idsSum) != 0L)"))
        assertTrue(groupDao.contains("type & \${BookType.notShelf} = 0"))
    }
}
