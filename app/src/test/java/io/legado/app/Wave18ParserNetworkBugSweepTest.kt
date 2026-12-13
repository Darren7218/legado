package io.legado.app

import io.legado.app.help.http.text
import io.legado.app.lib.mobi.KF6Book
import io.legado.app.lib.mobi.MobiReader
import io.legado.app.lib.mobi.PDBFile
import io.legado.app.model.analyzeRule.AnalyzeRule
import io.legado.app.model.analyzeRule.QueryTTF
import io.legado.app.utils.EncodingDetect
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Wave18ParserNetworkBugSweepTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun analyzeRule_splitSourceRulePreservesWebJsBeforeJsOrder() {
        val rule = AnalyzeRule()
        val rules = rule.splitSourceRule("title@text@webjs:window.x=1<js>result + '_ok'</js>")
        assertEquals(2, rules.size)
        assertEquals(AnalyzeRule.Mode.Default, rules[0].mode)
        assertEquals("title@text", rules[0].rule)
        assertEquals(AnalyzeRule.Mode.WebJs, rules[1].mode)
        assertEquals("window.x=1<js>result + '_ok'</js>", rules[1].rule)

        val chained = rule.splitSourceRule("title@text<js>'1'</js>@webjs:window.y=2")
        assertEquals(3, chained.size)
        assertEquals(AnalyzeRule.Mode.Default, chained[0].mode)
        assertEquals(AnalyzeRule.Mode.Js, chained[1].mode)
        assertEquals("'1'", chained[1].rule)
        assertEquals(AnalyzeRule.Mode.WebJs, chained[2].mode)
        assertEquals("window.y=2", chained[2].rule)
    }

    @Test
    fun encodingDetectAndOkHttpUtils_handleInvalidOrMissingMetaCharsetSafely() {
        val noCharsetMeta = """<html><head><meta http-equiv="Content-Type" content="text/html"></head><body>Hello</body></html>""".toByteArray()
        assertTrue(EncodingDetect.getHtmlEncode(noCharsetMeta).isNotBlank())

        val quotedGbk = """<html><head><meta charset=" 'GBK' "></head><body>Hello</body></html>""".toByteArray()
        assertEquals("GBK", EncodingDetect.getHtmlEncode(quotedGbk))

        val unsupportedMeta = """<html><head><meta charset="not-a-real-charset-999"></head><body>Hello</body></html>""".toByteArray()
        assertTrue(EncodingDetect.getHtmlEncode(unsupportedMeta).isNotBlank())

        val utf8Body = "UTF8 Text".toByteArray(Charsets.UTF_8)
        assertEquals("UTF8 Text", utf8Body.toResponseBody().text(""))
        assertEquals("UTF8 Text", utf8Body.toResponseBody().text("not-a-real-charset-999"))
    }

    @Test
    fun mobiBook_getTextRecordInputStreamSkipsEmptyTextRecord() {
        fun ByteArrayOutputStream.u16(v: Int) {
            write((v ushr 8) and 0xFF); write(v and 0xFF)
        }
        fun ByteArrayOutputStream.u32(v: Int) {
            write((v ushr 24) and 0xFF); write((v ushr 16) and 0xFF); write((v ushr 8) and 0xFF); write(v and 0xFF)
        }

        val emptyRec = ByteArray(0)
        val rec2 = "AfterEmptyRecord".toByteArray(Charsets.UTF_8)
        val title = "EmptyMid".toByteArray(Charsets.UTF_8)
        val mobiLen = 232
        val rec0 = ByteArrayOutputStream().apply {
            u16(1) // Plain compression
            u16(0)
            u32(rec2.size)
            u16(2) // numTextRecords = 2 (rec1 empty, rec2 non-empty)
            u16(4096)
            u16(0); u16(0)
            val mobi = ByteBuffer.allocate(mobiLen).order(ByteOrder.BIG_ENDIAN)
            "MOBI".toByteArray(Charsets.US_ASCII).copyInto(mobi.array(), 0)
            mobi.putInt(4, mobiLen)
            mobi.putInt(8, 2)
            mobi.putInt(12, 65001)
            mobi.putInt(16, 1)
            mobi.putInt(20, 6)
            mobi.putInt(84 - 16, 16 + mobiLen)
            mobi.putInt(88 - 16, title.size)
            mobi.put(94 - 16, 4.toByte())
            mobi.put(95 - 16, 9.toByte())
            mobi.putInt(108 - 16, 3)
            mobi.putInt(128 - 16, 0)
            mobi.putInt(240 - 16, 0)
            mobi.putInt(244 - 16, -1)
            write(mobi.array())
            write(title)
        }.toByteArray()

        val records = listOf(rec0, emptyRec, rec2)
        val pdbBytes = ByteArrayOutputStream().apply {
            val header = ByteArray(78)
            "EmptyMid".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
            "BOOK".toByteArray(Charsets.US_ASCII).copyInto(header, 60)
            "MOBI".toByteArray(Charsets.US_ASCII).copyInto(header, 64)
            header[76] = 0; header[77] = records.size.toByte()
            write(header)
            var offset = 78 + records.size * 8
            for (r in records) {
                u32(offset); u32(0)
                offset += r.size
            }
            for (r in records) write(r)
        }.toByteArray()

        val mobiFile = tempFolder.newFile("empty_mid.mobi").apply { writeBytes(pdbBytes) }
        RandomAccessFile(mobiFile, "r").use { raf ->
            val pdb = PDBFile(raf.channel, raf)
            val book = MobiReader().readMobi(pdb) as KF6Book
            val fullText = book.getTextRecordInputStream().use { String(it.readBytes(), Charsets.UTF_8) }
            assertEquals("AfterEmptyRecord", fullText)
            book.close()
        }
    }

    @Test
    fun queryTtf_throwsIllegalArgumentOnMissingTables() {
        // Minimal 12-byte sfnt header with 0 tables (no 'name', 'head', 'loca', 'cmap', 'maxp', 'glyf')
        val emptySfnt = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0x00010000)
            putShort(0) // numTables = 0
            putShort(0)
            putShort(0)
            putShort(0)
        }.array()
        assertThrows(IllegalArgumentException::class.java) {
            QueryTTF(emptySfnt)
        }
    }

    @Test
    fun epubTxtMobiUrlLibArchiveAndNetworkFixesMatchContracts() {
        val pfdHelper = readRepoFile("modules/book/src/main/java/me/ag2s/base/PfdHelper.java")
        assertTrue(pfdHelper.contains("if (count <= 0)"))
        assertFalse(pfdHelper.contains("readBuffer"))

        val zipFile = readRepoFile("modules/book/src/main/java/me/ag2s/epublib/util/zip/AndroidZipFile.java")
        assertTrue(zipFile.contains("filepos += count;"))
        assertTrue(zipFile.contains("inf.end();"))

        val lazyRes = readRepoFile("modules/book/src/main/java/me/ag2s/epublib/domain/LazyResource.java")
        assertTrue(lazyRes.contains("try (InputStream in = resourceProvider.getResourceStream"))

        val textFile = readRepoFile("app/src/main/java/io/legado/app/model/localBook/TextFile.kt")
        assertTrue(textFile.contains("seekPos == 0 && (chapterStart != 0 || toc.isNotEmpty())"))
        assertTrue(textFile.contains("lastChapterWordCount == 0 && chapterContent.isBlank()"))

        val kf8 = readRepoFile("app/src/main/java/io/legado/app/lib/mobi/KF8Book.kt")
        assertTrue(kf8.contains("if (targetSize < skel.length) return \"\""))
        assertTrue(kf8.contains("if (raw.size < skel.length) return \"\""))

        val urlUtil = readRepoFile("app/src/main/java/io/legado/app/utils/UrlUtil.kt")
        assertTrue(urlUtil.contains("conn.disconnect()"))
        assertTrue(urlUtil.contains("fileName.split(\"'\", limit = 3)"))

        val libArchive = readRepoFile("app/src/main/java/io/legado/app/utils/compress/LibArchiveUtils.kt")
        assertTrue(libArchive.contains("MAX_ARCHIVE_ENTRIES"))
        assertTrue(libArchive.contains("MAX_ARCHIVE_TOTAL_BYTES"))
        assertTrue(libArchive.contains("if (!completed) {\n                        entryFile.delete()"))

        val netUtils = readRepoFile("app/src/main/java/io/legado/app/utils/NetworkUtils.kt")
        assertTrue(netUtils.contains("NetworkInterface.getNetworkInterfaces() ?: return emptyList()"))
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
