package io.legado.app.model.analyzeRule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RuleEngineAndWebHardeningTest {

    @Test
    fun analyzeByRegexHandlesOptionalAlternationGroupsAndInvalidIndexes() {
        val result = AnalyzeByRegex.getElement(
            "prefix id=42 suffix",
            arrayOf("(?:id=(\\d+)|slug=([a-z]+))"),
        )
        assertEquals(listOf("id=42", "42", ""), result)

        val multi = AnalyzeByRegex.getElements(
            "id=1 slug=abc",
            arrayOf("(?:id=(\\d+)|slug=([a-z]+))"),
        )
        assertEquals(
            listOf(
                listOf("id=1", "1", ""),
                listOf("slug=abc", "", "abc"),
            ),
            multi,
        )

        assertNull(AnalyzeByRegex.getElement("text", emptyArray()))
        assertNull(AnalyzeByRegex.getElement("text", arrayOf("text"), index = -1))
        assertTrue(AnalyzeByRegex.getElements("text", emptyArray()).isEmpty())
        assertTrue(AnalyzeByRegex.getElements("text", arrayOf("text"), index = 2).isEmpty())
    }

    @Test
    fun resolvePagePlaceholderClampsPageIndexesAndTrimsWhitespace() {
        val pages = listOf(" first ", " second ", " third ")
        assertEquals("first", resolvePagePlaceholder(pages, 1))
        assertEquals("second", resolvePagePlaceholder(pages, 2))
        assertEquals("third", resolvePagePlaceholder(pages, 10))
        assertEquals("first", resolvePagePlaceholder(pages, 0))
        assertEquals("first", resolvePagePlaceholder(pages, -3))
        assertEquals("", resolvePagePlaceholder(emptyList(), 1))
    }

    @Test
    fun ruleEngineWebServerAndBookshelfDialogContractsHold() {
        val analyzeUrlSrc = projectFile("src/main/java/io/legado/app/model/analyzeRule/AnalyzeUrl.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(analyzeUrlSrc.contains("resolvePagePlaceholder("))
        assertFalse(analyzeUrlSrc.contains("fromJsonObject<HashMap<String, Any>>(body).getOrNull()!!"))
        assertTrue(analyzeUrlSrc.contains("NoStackTraceException(\"上传请求体不是有效的JSON格式\")"))

        val webServiceSrc = projectFile("src/main/java/io/legado/app/service/WebService.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(webServiceSrc.contains("@Volatile\n    private var notificationList: List<String>"))
        assertTrue(webServiceSrc.contains("stopServers()"))
        assertTrue(webServiceSrc.contains("wakeLockDelegate.isInitialized()"))
        assertTrue(webServiceSrc.contains("if (wakeLock.isHeld) wakeLock.release()"))

        val httpServerSrc = projectFile("src/main/java/io/legado/app/web/HttpServer.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(httpServerSrc.contains("pipe.cancel()"))

        val dialogSrc = projectFile("src/main/java/io/legado/app/ui/association/AddToBookshelfDialog.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(dialogSrc.contains("observe(viewLifecycleOwner)"))
        assertTrue(dialogSrc.contains("matchesBookUrlPattern("))
        assertTrue(dialogSrc.contains("runCatchingCancellable"))
        assertTrue(dialogSrc.contains("currentCoroutineContext().ensureActive()"))
        assertFalse(dialogSrc.contains("source.getBookSource()!!"))
        assertFalse(dialogSrc.contains("bookUrlPattern!!"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
