package io.legado.app.model.localBook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave28FormatsExportRenderTest {

    private fun readSource(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `stripTextBom handles UTF-8, UTF-16LE, UTF-16BE, and BOM-less headers`() {
        assertEquals(3, stripTextBom(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), Charsets.UTF_8))
        assertEquals(2, stripTextBom(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41), Charsets.UTF_16LE))
        assertEquals(2, stripTextBom(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00), Charsets.UTF_16BE))
        assertEquals(0, stripTextBom(byteArrayOf(0x41, 0x42, 0x43), Charsets.UTF_8))
        assertEquals(0, stripTextBom(byteArrayOf(0x41, 0x00), Charsets.UTF_16LE))
    }

    @Test
    fun `findSafeChunkEnd respects UTF-16 code units and avoids splitting UTF-8 characters`() {
        val utf16Le = "A\nB".toByteArray(Charsets.UTF_16LE)
        assertEquals(4, findSafeChunkEnd(utf16Le, utf16Le.size, Charsets.UTF_16LE))

        val utf16Be = "A\nB".toByteArray(Charsets.UTF_16BE)
        assertEquals(4, findSafeChunkEnd(utf16Be, utf16Be.size, Charsets.UTF_16BE))

        val utf8Bytes = "中".toByteArray(Charsets.UTF_8)
        val truncated = utf8Bytes.copyOf(2)
        assertEquals(1, findSafeChunkEnd(truncated, truncated.size, Charsets.UTF_8))
    }

    @Test
    fun `EpubFile MobiFile UmdFile BookHelp ExportBookService hardening contracts hold`() {
        val textFile = readSource("io/legado/app/model/localBook/TextFile.kt")
        assertFalse(textFile.contains("System.gc()"))
        assertFalse(textFile.contains("System.runFinalization()"))

        val epubFile = readSource("io/legado/app/model/localBook/EpubFile.kt")
        assertTrue(epubFile.contains("COVER_PAGE_REGEX"))
        assertTrue(epubFile.contains("readResourceText(res, mCharset)"))
        assertTrue(epubFile.contains("detectResourceCharset("))
        assertFalse(epubFile.contains("""res.href.contains("cover")"""))

        val mobiFile = readSource("io/legado/app/model/localBook/MobiFile.kt")
        assertTrue(mobiFile.contains("inJustDecodeBounds = true"))
        assertTrue(mobiFile.contains("catch (e: OutOfMemoryError)"))

        val umdFile = readSource("io/legado/app/model/localBook/UmdFile.kt")
        assertTrue(umdFile.contains("fun clear()"))

        val bookHelp = readSource("io/legado/app/help/book/BookHelp.kt")
        assertTrue(bookHelp.contains("resolveEpubCacheFile(epubDir, it.originName, it.bookUrl).name"))

        val exportSvc = readSource("io/legado/app/service/ExportBookService.kt")
        assertTrue(exportSvc.contains("it.chapterTitle.normalizeFileName()"))
        assertTrue(exportSvc.contains("val stagingName = \".\$fileStem.\$nonce.pending.txt\""))
        assertTrue(exportSvc.contains("val stagingName = \".\$fileStem.\$nonce.pending.epub\""))
        assertTrue(exportSvc.contains("lineBuilder.append(text, lastEnd, start)"))
    }

    @Test
    fun `SimulationPageDelegate HorizontalPageDelegate and TextLine avoid allocations and NaN`() {
        val sim = readSource("io/legado/app/ui/book/read/page/delegate/SimulationPageDelegate.kt")
        assertTrue(sim.contains("releaseBitmaps()"))
        assertTrue(sim.contains("private val mTouchPoint = PointF()"))
        assertTrue(sim.contains("if (abs(d) < 1e-4f)"))
        assertTrue(sim.contains("canvas.clipPath(mPath1)"))

        val horiz = readSource("io/legado/app/ui/book/read/page/delegate/HorizontalPageDelegate.kt")
        assertTrue(horiz.contains("when (event.actionMasked)"))
        assertTrue(horiz.contains("if (div <= 0) return"))

        val textLine = readSource("io/legado/app/ui/book/read/page/entities/TextLine.kt")
        assertTrue(textLine.contains("private val scratchPath"))
        assertTrue(textLine.contains("private val scratchRect"))
        assertFalse(textLine.contains("columns.filterIsInstance<TextBaseColumn>()"))
        assertFalse(textLine.contains("val path = Path()"))
    }
}
