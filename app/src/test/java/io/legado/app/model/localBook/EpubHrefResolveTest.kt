package io.legado.app.model.localBook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpubHrefResolveTest {

    @Test
    fun decodeEpubHrefPreservesPlusAndMalformedPercents() {
        assertEquals(
            "OEBPS/Images/c++_cover+1.png",
            decodeEpubHref("OEBPS/Images/c++_cover+1.png"),
        )
        assertEquals(
            "OEBPS/Images/中文 1.jpg",
            decodeEpubHref("OEBPS/Images/%E4%B8%AD%E6%96%87%201.jpg"),
        )
        assertEquals(
            "100%_ok%2.png",
            decodeEpubHref("100%_ok%2.png"),
        )
        assertEquals(
            "trailing%",
            decodeEpubHref("trailing%"),
        )
    }

    @Test
    fun resolveEpubImageHrefResolvesRelativeAndSpecialCharactersSafely() {
        assertEquals(
            "OEBPS/Images/fig 1 [a]+b.jpg",
            resolveEpubImageHref("OEBPS/Text/ch1.xhtml", "../Images/fig 1 [a]+b.jpg"),
        )
        assertEquals(
            "OEBPS/Images/100%_pic.jpg",
            resolveEpubImageHref("OEBPS/Text/ch1.xhtml", "../Images/100%_pic.jpg"),
        )
        assertEquals(
            "OEBPS/Images/中文 图.png",
            resolveEpubImageHref("OEBPS/Text/ch 1.xhtml", "..\\Images\\中文 图.png"),
        )
        assertEquals(
            "data:image/png;base64,AAA+BBB/CCC=",
            resolveEpubImageHref("OEBPS/Text/ch1.xhtml", "  data:image/png;base64,AAA+BBB/CCC= "),
        )
        assertEquals(
            "https://example.com/a+b.png",
            resolveEpubImageHref("OEBPS/Text/ch1.xhtml", "https://example.com/a+b.png"),
        )
        assertEquals(
            "",
            resolveEpubImageHref("OEBPS/Text/ch1.xhtml", "   "),
        )
    }

    @Test
    fun epubFileContractsAvoidUnsafeUrlDecoderAndLeakGuardsExist() {
        val source = projectFile("src/main/java/io/legado/app/model/localBook/EpubFile.kt")
            .readText()
            .replace("\r\n", "\n")

        assertFalse(source.contains("URLDecoder.decode"))
        assertTrue(source.contains("resolveEpubImageHref(res.href, it.attr(\"src\"))"))
        assertTrue(source.contains("decodeEpubHref(href)"))
        assertTrue(source.contains("cover.recycle()"))
        assertTrue(source.contains("FileOutputStream(coverFile).use"))
        assertTrue(source.contains("epubBook?.resources?.getByHref(content.href) ?: content"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
