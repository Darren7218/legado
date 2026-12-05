package io.legado.app.help.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ContentProcessorSafetyTest {

    @Test
    fun contentProcessorCacheKeyAvoidsAdjacentConcatenationCollisions() {
        assertNotEquals(
            contentProcessorCacheKey("ab", "c"),
            contentProcessorCacheKey("a", "bc"),
        )
        assertEquals(
            contentProcessorCacheKey("Book", "https://example.com"),
            contentProcessorCacheKey("Book", "https://example.com"),
        )
    }

    @Test
    fun processBookParagraphsFormatsTitleIndentsBodyAndClampsTitleLength() {
        val processed = processBookParagraphs(
            content = "Chapter 1\n\n  First paragraph  \n　　Second paragraph",
            includeTitle = true,
            titleLineCount = 1,
            paragraphIndent = "  ",
        )

        assertEquals(
            listOf("Chapter 1", "  First paragraph", "  Second paragraph"),
            processed.textList,
        )
        assertEquals("Chapter 1\n".length, processed.titleLength)

        val emptyProcessed = processBookParagraphs(
            content = "   \n　\n",
            includeTitle = true,
            titleLineCount = 1,
            paragraphIndent = "  ",
        )
        assertTrue(emptyProcessed.textList.isEmpty())
        assertEquals(0, emptyProcessed.titleLength)
    }

    @Test
    fun contentProcessorContractsProtectConcurrencyAndChapterText() {
        val source = projectFile("src/main/java/io/legado/app/help/book/ContentProcessor.kt")
            .readText()
            .replace("\r\n", "\n")

        assertTrue(source.contains("ConcurrentHashMap<Pair<String, String>, WeakReference<ContentProcessor>>()"))
        assertTrue(source.contains("ConcurrentHashMap.newKeySet()"))
        assertTrue(source.contains("@Volatile"))
        assertFalse(source.contains("mContent = item.name + e.stackTraceStr"))
        assertTrue(source.contains("catch (e: CancellationException) {\n                        throw e"))
        assertFalse(source.contains("替换出错.\\n\${mContent}"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
