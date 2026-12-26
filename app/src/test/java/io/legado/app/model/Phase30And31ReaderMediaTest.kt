package io.legado.app.model

import io.legado.app.data.entities.BookChapter
import io.legado.app.model.localBook.computePdfPageBitmapSize
import io.legado.app.ui.book.read.page.entities.TextChapter
import io.legado.app.ui.book.read.page.provider.scaleImageSizeToWidth
import me.ag2s.umdlib.domain.UmdChapters
import me.ag2s.umdlib.tool.StreamReader
import me.ag2s.umdlib.tool.UmdUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.zip.Deflater

class Phase30And31ReaderMediaTest {

    @Test
    fun `UmdUtils decompress handles valid truncated empty and oversized zlib payloads safely`() {
        val sample = "UMD chapter content 测试内容".toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        val compressedOut = ByteArrayOutputStream()
        try {
            deflater.setInput(sample)
            deflater.finish()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                compressedOut.write(buf, 0, n)
            }
        } finally {
            deflater.end()
        }
        val compressed = compressedOut.toByteArray()
        assertArrayEquals(sample, UmdUtils.decompress(compressed))

        assertArrayEquals(ByteArray(0), UmdUtils.decompress(null))
        assertArrayEquals(ByteArray(0), UmdUtils.decompress(ByteArray(0)))

        val truncated = compressed.copyOf(maxOf(1, compressed.size - 4))
        try {
            UmdUtils.decompress(truncated)
            fail("Expected IOException for truncated zlib stream")
        } catch (_: Exception) {
            // expected IOException / DataFormatException without infinite loop
        }

        val largeZeros = ByteArray(17 * 1024 * 1024)
        val bombDeflater = Deflater(Deflater.BEST_SPEED)
        val bombOut = ByteArrayOutputStream()
        try {
            bombDeflater.setInput(largeZeros)
            bombDeflater.finish()
            val buf = ByteArray(4096)
            while (!bombDeflater.finished()) {
                val n = bombDeflater.deflate(buf)
                bombOut.write(buf, 0, n)
            }
        } finally {
            bombDeflater.end()
        }
        try {
            UmdUtils.decompress(bombOut.toByteArray())
            fail("Expected IOException when UMD chunk exceeds max size limit")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun `StreamReader enforces EOF empty and section size bounds`() {
        val emptyReader = StreamReader(ByteArrayInputStream(ByteArray(0)))
        assertEquals(-1, emptyReader.readByteOrEof())
        try {
            emptyReader.readIntLe()
            fail("Expected EOFException on empty stream")
        } catch (_: EOFException) {
            // expected
        }

        val zeroReader = StreamReader(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)))
        assertArrayEquals(ByteArray(0), zeroReader.readBytes(0))
        try {
            zeroReader.readBytes(32 * 1024 * 1024)
            fail("Expected IOException on oversized section allocation")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun `UmdChapters getContent validates indices and offset bounds`() {
        val chapters = UmdChapters()
        chapters.contents.write("HelloWorld".toByteArray(Charsets.US_ASCII))
        chapters.addContentLength(0)
        chapters.addContentLength(5)
        chapters.setTotalContentLen(10)

        assertArrayEquals("Hello".toByteArray(Charsets.US_ASCII), chapters.getContent(0))
        assertArrayEquals("World".toByteArray(Charsets.US_ASCII), chapters.getContent(1))
        assertArrayEquals(ByteArray(0), chapters.getContent(-1))
        assertArrayEquals(ByteArray(0), chapters.getContent(99))

        chapters.addContentLength(999)
        assertArrayEquals(ByteArray(0), chapters.getContent(2))
    }

    @Test
    fun `computePdfPageBitmapSize caps extreme dimensions and total pixel budget`() {
        assertEquals(1080 to 1920, computePdfPageBitmapSize(1080, 900, 1600))

        val extremeTall = computePdfPageBitmapSize(1080, 10, 10_000)
        assertNotNull(extremeTall)
        val (w, h) = extremeTall!!
        assertTrue(w in 1..4096)
        assertTrue(h in 1..4096)
        assertTrue(w.toLong() * h <= 4_000_000L)

        assertNull(computePdfPageBitmapSize(0, 100, 100))
        assertNull(computePdfPageBitmapSize(1080, 0, 100))
        assertNull(computePdfPageBitmapSize(1080, 100, -5))
    }

    @Test
    fun `scaleImageSizeToWidth preserves orientation and guards zero dimensions`() {
        assertEquals(500 to 250, scaleImageSizeToWidth(1000, 500, 500))
        assertEquals(200 to 400, scaleImageSizeToWidth(100, 200, 200))
        assertEquals(1 to 100, scaleImageSizeToWidth(0, 100, 500))
        assertEquals(100 to 1, scaleImageSizeToWidth(100, 0, 500))
    }

    @Test
    fun `TextChapter getNeedReadAloud handles empty and out of range bounds`() {
        val chapter = TextChapter(
            chapter = BookChapter(),
            position = 0,
            title = "Empty",
            chaptersSize = 1,
            sameTitleRemoved = false,
            isVip = false,
            isPay = false,
            effectiveReplaceRules = null,
        )
        assertEquals("", chapter.getNeedReadAloud(0, false, -10))
        assertEquals("", chapter.getNeedReadAloud(0, false, 9999))
    }

    @Test
    fun `Wave 10 reader and media service source contracts hold`() {
        val imageProvider = projectFile("app/src/main/java/io/legado/app/model/ImageProvider.kt")
        val canvasLocked = projectFile("app/src/main/java/io/legado/app/utils/canvasrecorder/CanvasRecorderLocked.kt")
        val textLine = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/entities/TextLine.kt")
        val reviewColumn = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/entities/column/ReviewColumn.kt")
        val zhLayout = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/provider/ZhLayout.kt")
        val simDelegate = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/delegate/SimulationPageDelegate.kt")
        val readView = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/ReadView.kt")
        val autoPager = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/AutoPager.kt")
        val httpAloud = projectFile("app/src/main/java/io/legado/app/service/HttpReadAloudService.kt")
        val audioService = projectFile("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        val videoPlay = projectFile("app/src/main/java/io/legado/app/model/VideoPlay.kt")
        val textPage = projectFile("app/src/main/java/io/legado/app/ui/book/read/page/entities/TextPage.kt")

        val upRenderHeight = textPage.substringAfter("fun upRenderHeight()").substringBefore("}")
        assertTrue(upRenderHeight.contains("if (lines.isEmpty())"))

        val entryRemoved = imageProvider.substringAfter("override fun entryRemoved(").substringBefore("fun put(")
        assertFalse(entryRemoved.contains("oldValue.recycle()"))
        assertTrue(imageProvider.contains("localImageLockFor("))

        assertTrue(canvasLocked.contains("private val lock = ReentrantLock()"))
        assertFalse(canvasLocked.contains("lock = null"))

        val fastDraw = textLine.substringAfter("private fun fastDrawTextLine(").substringBefore("private fun activeUnderlineMode(")
        assertFalse(fastDraw.contains("basePaint.color = drawColor"))

        val drawToCanvas = reviewColumn.substringAfter("fun drawToCanvas(")
        assertTrue(drawToCanvas.contains("PaintPool.obtain()"))
        assertTrue(drawToCanvas.contains("PaintPool.recycle(reviewPaint)"))

        assertTrue(zhLayout.contains("synchronized(cnCharWidthCache)"))
        assertTrue(zhLayout.contains("lineStartWordIndex"))

        assertTrue(simDelegate.contains("override fun onDestroy()"))
        assertTrue(simDelegate.contains("canvas.setBitmap(null)"))

        assertTrue(readView.contains("trRect.set(width * 0.66f"))
        assertTrue(readView.contains("getInsetsIgnoringVisibility("))
        assertTrue(readView.contains("autoPager.onDestroy()"))
        assertTrue(autoPager.contains("fun onDestroy()"))

        assertTrue(httpAloud.contains("private val sharedCache: SimpleCache by lazy"))
        assertFalse(httpAloud.contains("cache.release()"))
        assertTrue(httpAloud.contains("text.substring(paragraphStartPos.coerceIn(0, text.length))"))

        assertTrue(audioService.contains("MediaHelp.abandonFocus(mFocusRequest)"))
        assertTrue(audioService.contains("if (!requestFocus()) {"))
        assertTrue(audioService.contains("pause(abandonFocus = false)"))
        assertTrue(audioService.contains("if (isDestroyed) return"))

        assertTrue(videoPlay.contains("loadScope.coroutineContext.cancelChildren()"))
        assertFalse(videoPlay.contains("source as BookSource"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
}
