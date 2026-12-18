package io.legado.app.model.localBook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalBookParsersSafetyTest {

    @Test
    fun computePdfPageBitmapHeightValidatesDimensionsAndClampsTinyHeights() {
        assertEquals(1920, computePdfPageBitmapHeight(1080, 900, 1600))
        assertEquals(1, computePdfPageBitmapHeight(10, 10000, 1))
        assertNull(computePdfPageBitmapHeight(0, 100, 100))
        assertNull(computePdfPageBitmapHeight(1080, 0, 100))
        assertNull(computePdfPageBitmapHeight(1080, 100, 0))
        assertNull(computePdfPageBitmapHeight(1080, -10, 100))
    }

    @Test
    fun pdfMobiAndUmdContractsGuardNullsAndRecycleBitmaps() {
        val pdfSource = projectFile("src/main/java/io/legado/app/model/localBook/PdfFile.kt")
            .readText()
            .replace("\r\n", "\n")
        assertFalse(pdfSource.contains("uri.path!!"))
        assertFalse(pdfSource.contains("pdfRenderer!!"))
        assertTrue(pdfSource.contains("if (index !in 0 until renderer.pageCount)"))
        assertTrue(pdfSource.contains("computePdfPageBitmapHeight("))
        assertTrue(pdfSource.contains("bitmap.recycle()"))
        assertTrue(pdfSource.contains("if (!saved)"))

        val mobiSource = projectFile("src/main/java/io/legado/app/model/localBook/MobiFile.kt")
            .readText()
            .replace("\r\n", "\n")
        assertFalse(mobiSource.contains("error(\"impossible condition\")"))
        assertTrue(mobiSource.contains("inJustDecodeBounds = true"))
        assertTrue(mobiSource.contains("BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return@let"))
        assertTrue(mobiSource.contains("bitmap.recycle()"))
        assertTrue(mobiSource.contains("if (!saved)"))

        val umdSource = projectFile("src/main/java/io/legado/app/model/localBook/UmdFile.kt")
            .readText()
            .replace("\r\n", "\n")
        assertFalse(umdSource.contains("umdBook!!"))
        assertFalse(umdSource.contains("book.coverUrl!!"))
        assertTrue(umdSource.contains("it.cover?.coverData?.takeIf"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
