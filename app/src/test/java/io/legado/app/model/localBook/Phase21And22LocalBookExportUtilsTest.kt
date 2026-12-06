package io.legado.app.model.localBook

import io.legado.app.data.entities.Book
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.book.simulatedTotalChapterNum
import io.legado.app.lib.mobi.MobiReader
import io.legado.app.lib.mobi.decompress.HuffcdicDecompressor
import io.legado.app.lib.mobi.decompress.Lz77Decompressor
import io.legado.app.lib.mobi.scanKf6Sections
import io.legado.app.service.computeEpubPartCount
import io.legado.app.service.parseCustomExportScope
import io.legado.app.utils.FileUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.time.LocalDate

class Phase21And22LocalBookExportUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `HuffcdicDecompressor decodes high-bit entries and rejects cyclic CDIC references`() {
        fun buildHuff(): ByteBuffer {
            val offset1 = 24
            val offset2 = offset1 + 256 * 4
            val buf = ByteBuffer.allocate(offset2 + 32 * 8)
            buf.put("HUFF".toByteArray(Charsets.US_ASCII))
            buf.putInt(24)
            buf.putInt(offset1)
            buf.putInt(offset2)
            buf.putInt(0)
            buf.putInt(0)

            // Every top byte maps directly to dictIndex 0 with codelen=1 (bit 0x80 set, value=0)
            // plus test bit-31 mincode/maxcode entries in table2.
            buf.position(offset1)
            for (i in 0 until 256) {
                buf.putInt(0x80 or 1)
            }
            buf.position(offset2)
            for (i in 1..32) {
                if (i == 32) {
                    buf.putInt(0x80000000.toInt())
                    buf.putInt(0xFFFFFFFF.toInt())
                } else {
                    buf.putInt(0)
                    buf.putInt(0)
                }
            }
            buf.rewind()
            return buf
        }

        fun buildCdic(entryBytes: ByteArray, decompressed: Boolean): ByteBuffer {
            val headerLen = 16
            val entryHeader = (entryBytes.size and 0x7FFF) or if (decompressed) 0x8000 else 0
            val buf = ByteBuffer.allocate(headerLen + 4 + entryBytes.size)
            buf.put("CDIC".toByteArray(Charsets.US_ASCII))
            buf.putInt(headerLen)
            buf.putInt(1) // numEntries
            buf.putInt(1) // codeLength
            buf.putShort(2.toShort()) // offset[0] relative to headerLen
            buf.putShort(entryHeader.toShort())
            buf.put(entryBytes)
            buf.rewind()
            return buf
        }

        val okDecompressor = HuffcdicDecompressor(
            huff = buildHuff(),
            cdicRecords = listOf(buildCdic("OK".toByteArray(Charsets.US_ASCII), decompressed = true))
        )
        // Input 1 byte -> 8 bits, codelen=1 repeats '0' bit -> "OK" repeated 8 times
        assertEquals("OK".repeat(8), okDecompressor.decompress(byteArrayOf(0x00)).decodeToString())

        val cyclicDecompressor = HuffcdicDecompressor(
            huff = buildHuff(),
            cdicRecords = listOf(buildCdic(byteArrayOf(0x00), decompressed = false))
        )
        val err = assertThrows(IllegalStateException::class.java) {
            cyclicDecompressor.decompress(byteArrayOf(0x00))
        }
        assertTrue(err.message!!.contains("Cyclic CDIC reference"))
    }

    @Test
    fun `Lz77Decompressor grows buffer dynamically when output exceeds textRecordSize`() {
        val baos = ByteArrayOutputStream()
        // Emit 500 space+char pairs (1000 bytes output) into a decompressor initialized with recordSize=64
        repeat(500) {
            baos.write('A'.code xor 0x80)
        }
        val out = Lz77Decompressor(64).decompress(baos.toByteArray())
        assertEquals(" A".repeat(500), out.decodeToString())
    }

    @Test
    fun `KF6Book scanKf6Sections emits full section without pagebreaks and splits across chunks`() {
        val plain = "Hello ".repeat(1500) // 9000 bytes, zero <mbp:pagebreak> tags
        val plainBytes = plain.toByteArray(Charsets.ISO_8859_1)
        val singleSections = scanKf6Sections(ByteArrayInputStream(plainBytes), plainBytes.size)
        assertEquals(1, singleSections.size)
        assertEquals(0, singleSections[0].start)
        assertEquals(plainBytes.size, singleSections[0].end)
        assertEquals(plainBytes.size, singleSections[0].length)

        val splitText = "A".repeat(4090) + "<mbp:pagebreak/>" + "B".repeat(20)
        val splitBytes = splitText.toByteArray(Charsets.ISO_8859_1)
        val splitSections = scanKf6Sections(ByteArrayInputStream(splitBytes), splitBytes.size)
        assertEquals(2, splitSections.size)
        assertEquals(4090, splitSections[0].length)
        assertEquals(20, splitSections[1].length)
    }

    @Test
    fun `MobiReader readExth handles malformed EXTH record lengths without crash`() {
        val author = "Jane".toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.allocate(12 + (8 + author.size) + 8).apply {
            put("EXTH".toByteArray(Charsets.US_ASCII))
            putInt(32)
            putInt(2) // claims 2 records
            // Record 1: type=100 (author), length=8+4=12
            putInt(100)
            putInt(8 + author.size)
            put(author)
            // Record 2: malformed length=4 (< 8)
            putInt(100)
            putInt(4)
            rewind()
        }
        val exth = MobiReader().readExth(buf)
        assertEquals(listOf("Jane"), exth["creator"])
    }

    @Test
    fun `Book simulatedTotalChapterNum tracks full multi-month spans instead of wrapping mod 31`() {
        val book = Book(bookUrl = "https://example.com/sim").apply {
            totalChapterNum = 500
            setReadSimulating(true)
            setStartDate(LocalDate.of(2026, 1, 1))
            setStartChapter(10)
            setDailyChapters(2)
        }
        // 45 days later -> 46 days inclusive -> 10 + 46*2 = 102
        assertEquals(102, book.simulatedTotalChapterNum(LocalDate.of(2026, 2, 15)))
        // 150 days later -> clamped to totalChapterNum (500)
        assertEquals(312, book.simulatedTotalChapterNum(LocalDate.of(2026, 5, 31)))
    }

    @Test
    fun `ExportBookService parseCustomExportScope and computeEpubPartCount enforce safe bounds`() {
        val parsed = parseCustomExportScope("0, 1-3, 5-2, 4-99999999, abc", maxCount = 5)
        assertEquals(linkedSetOf(0, 1, 2, 3, 4), parsed)
        assertTrue(parseCustomExportScope("0, 99", maxCount = 5).isEmpty())

        assertEquals(3, computeEpubPartCount(total = 5, size = 2))
        assertEquals(0, computeEpubPartCount(total = 0, size = 2))
        assertThrows(NoStackTraceException::class.java) {
            computeEpubPartCount(total = 10, size = 0)
        }
    }

    @Test
    fun `FileUtils listFiles null extension, SortBySize, SortByTime, copy, and delete work cleanly`() {
        val root = tempFolder.newFolder("files_test")
        val files = (1..64).map { idx ->
            File(root, "f_$idx.txt").apply {
                writeText("same")
                setLastModified(1_700_000_000_000L)
            }
        }
        val listed = FileUtils.listFiles(root.absolutePath, null as String?)!!
        assertEquals(64, listed.size)

        // With 64 equal-length/timestamp items, Java TimSort throws if Comparator violates transitivity/antisymmetry
        val bySize = files.sortedWith(FileUtils.SortBySize())
        assertEquals(64, bySize.size)
        val byTime = files.sortedWith(FileUtils.SortByTime())
        assertEquals(64, byTime.size)

        val copyTarget = File(tempFolder.root, "copied.txt")
        assertTrue(FileUtils.copy(files.first(), copyTarget))
        assertEquals("same", copyTarget.readText())
        assertTrue(FileUtils.delete(copyTarget))
        assertFalse(copyTarget.exists())
    }

    @Test
    fun `Phase 21 and 22 contracts remain intact across local book, export, and utils`() {
        val mobiBook = projectFile("app/src/main/java/io/legado/app/lib/mobi/MobiBook.kt")
        val pdbFile = projectFile("app/src/main/java/io/legado/app/lib/mobi/PDBFile.kt")
        val kf8Book = projectFile("app/src/main/java/io/legado/app/lib/mobi/KF8Book.kt")
        val textFile = projectFile("app/src/main/java/io/legado/app/model/localBook/TextFile.kt")
        val epubFile = projectFile("app/src/main/java/io/legado/app/model/localBook/EpubFile.kt")
        val exportService = projectFile("app/src/main/java/io/legado/app/service/ExportBookService.kt")
        val cacheVm = projectFile("app/src/main/java/io/legado/app/ui/book/cache/CacheViewModel.kt")
        val cacheActivity = projectFile("app/src/main/java/io/legado/app/ui/book/cache/CacheActivity.kt")
        val libArchive = projectFile("app/src/main/java/io/legado/app/utils/compress/LibArchiveUtils.kt")
        val fileDocExt = projectFile("app/src/main/java/io/legado/app/utils/FileDocExtensions.kt")
        val documentUtils = projectFile("app/src/main/java/io/legado/app/utils/DocumentUtils.kt")

        assertTrue(mobiBook.contains("if (index < 0 || index >= palmdoc.numTextRecords)"))
        assertTrue(mobiBook.contains("textRecordOffsets.lastOrNull() ?: 0"))
        assertTrue(pdbFile.contains("private fun readFully(dst: ByteBuffer, startPosition: Long)"))
        assertTrue(kf8Book.contains("if (index !in sections.indices) return \"\""))
        assertTrue(kf8Book.contains("if (frags.isEmpty()) return \"\""))

        assertTrue(textFile.contains("@Synchronized\n        @Throws(FileNotFoundException::class)\n        fun getChapterList(book: Book)"))
        assertTrue(textFile.contains("var blockByteOffset = curOffset"))
        assertTrue(epubFile.contains("var title = resource.title.orEmpty()"))
        assertTrue(epubFile.contains("chapter.title = ref.title.orEmpty()"))
        assertTrue(epubFile.contains("inJustDecodeBounds = true"))

        assertTrue(exportService.contains("stopSelfResult(latestStartId)"))
        assertTrue(exportService.contains("appCtx.assets.open(\"epub/fonts.css\").use { it.readBytes() }"))
        assertFalse(exportService.contains("doc.list()!!"))

        assertTrue(cacheVm.contains("ConcurrentHashMap<String, MutableSet<String>>()"))
        assertFalse(cacheActivity.contains("alertDialog.hide()"))
        assertTrue(cacheActivity.contains("alertDialog.dismiss()"))

        assertTrue(libArchive.contains("ParcelFileDescriptor.MODE_TRUNCATE"))
        assertTrue(libArchive.contains("if (filter == null || filter.invoke(fileName))"))
        assertTrue(libArchive.contains("cd.detectAll().firstOrNull()"))

        assertTrue(fileDocExt.contains("uri.lastPathSegment?.toLongOrNull()"))
        assertTrue(fileDocExt.contains("if (ici < 0) return docList"))
        assertTrue(documentUtils.substringAfter("fun delete(").contains("getDirDocument(root, *subDirs)"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
