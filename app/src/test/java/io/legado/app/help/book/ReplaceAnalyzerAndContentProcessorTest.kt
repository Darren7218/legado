package io.legado.app.help.book

import io.legado.app.help.ReplaceAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

class ReplaceAnalyzerAndContentProcessorTest {

    @Test
    fun `ReplaceAnalyzer parses v3 and legacy JSON rules and rejects empty pattern`() {
        val v3Json = """
            {"id":10,"name":"Clean","pattern":"foo","replacement":"bar","isRegex":false,"isEnabled":true}
        """.trimIndent()
        val v3Rule = ReplaceAnalyzer.jsonToReplaceRule(v3Json).getOrThrow()
        assertEquals("Clean", v3Rule.name)
        assertEquals("foo", v3Rule.pattern)
        assertEquals("bar", v3Rule.replacement)
        assertTrue(v3Rule.isEnabled)

        val legacyJson = """
            {"id":20,"replaceSummary":"Legacy","regex":"\\s+","replacement":" ","isRegex":true,"useTo":"书名","enable":true,"serialNumber":5}
        """.trimIndent()
        val legacyRule = ReplaceAnalyzer.jsonToReplaceRule(legacyJson).getOrThrow()
        assertEquals(20L, legacyRule.id)
        assertEquals("Legacy", legacyRule.name)
        assertEquals("\\s+", legacyRule.pattern)
        assertEquals("书名", legacyRule.scope)
        assertEquals(5, legacyRule.order)
        assertTrue(legacyRule.isRegex)

        val invalidJson = """{"name":"Empty","pattern":""}"""
        assertTrue(ReplaceAnalyzer.jsonToReplaceRule(invalidJson).isFailure)

        val listJson = "[$v3Json,$legacyJson]"
        val list = ReplaceAnalyzer.jsonToReplaceRules(listJson).getOrThrow()
        assertEquals(2, list.size)
    }

    @Test
    fun `sameTitleLineMatcher escapes metacharacters and handles blank book names`() {
        val blankBook = sameTitleLineMatcher(
            content = "第一章 开始\n正文内容",
            namePattern = Pattern.quote("   "),
            titlePattern = Pattern.quote("第一章 开始"),
        )
        assertTrue(blankBook.find())

        val metacharBook = sameTitleLineMatcher(
            content = "A+B (Test) 第1章\n正文内容",
            namePattern = Pattern.quote("A+B (Test)"),
            titlePattern = Pattern.quote("第1章"),
        )
        assertTrue(metacharBook.find())

        val noMatch = sameTitleLineMatcher(
            content = "完全不同的正文内容",
            namePattern = Pattern.quote("书名"),
            titlePattern = Pattern.quote("第一章"),
        )
        assertFalse(noMatch.find())
    }

    @Test
    fun `processBookParagraphs applies indentation and clamps titleLength`() {
        val result = processBookParagraphs(
            content = "第一章\n\n  第一段　\n第二段",
            includeTitle = true,
            titleLineCount = 1,
            paragraphIndent = "　　",
        )
        assertEquals(listOf("第一章", "　　第一段", "　　第二段"), result.textList)
        assertEquals(4, result.titleLength)

        val clamped = processBookParagraphs(
            content = "单行",
            includeTitle = false,
            titleLineCount = 99,
            paragraphIndent = "  ",
        )
        assertEquals(listOf("  单行"), clamped.textList)
        assertEquals(4, clamped.titleLength)
    }
}
