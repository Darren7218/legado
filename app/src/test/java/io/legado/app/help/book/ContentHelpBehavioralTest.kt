package io.legado.app.help.book

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentHelpBehavioralTest {

    @Test
    fun `reSegment strips duplicated chapter title on first line`() {
        val raw = "第一章 初见\n\u3000\u3000窗外细雨绵绵。\n他推开了木门。"
        val result = ContentHelp.reSegment(raw, "第一章 初见")
        assertFalse("Duplicated chapter title should be stripped", result.startsWith("第一章"))
        assertTrue(result.contains("窗外细雨绵绵。"))
        assertTrue(result.contains("他推开了木门。"))
    }

    @Test
    fun `reSegment glues broken mid-sentence line breaks and strips full-width spaces`() {
        val raw = "今天天气\n很好，我们\u3000一起去散步。\n明天再去爬山。"
        val result = ContentHelp.reSegment(raw, "第二章")
        assertTrue("Broken sentence should be joined", result.contains("今天天气很好，我们一起去散步。"))
        assertFalse("Full-width spaces inside paragraphs should be removed", result.contains("\u3000"))
        assertTrue(result.contains("明天再去爬山。"))
    }

    @Test
    fun `reSegment normalizes HTML quotes and splits adjacent dialogue quotes`() {
        val raw = "他说:&quot;你好！&quot;&quot;欢迎回来。&quot;"
        val result = ContentHelp.reSegment(raw, "第三章")
        assertFalse("HTML &quot; entity should be replaced", result.contains("&quot;"))
        assertTrue("Adjacent quotes should split onto new lines", result.contains("”\n“"))
        assertTrue("Colon before quote should normalize to CJK colon + open quote", result.contains("：“"))
    }

    @Test
    fun `reSegment breaks after dialogue verbs followed by period`() {
        val raw = "他大声说道。今天一定要出发！大家齐声答。好！"
        val result = ContentHelp.reSegment(raw, "第四章")
        val lines = result.lines().filter { it.isNotBlank() }
        assertTrue("Expected multiple paragraphs after dialogue verbs, got: $lines", lines.size >= 2)
    }

    @Test
    fun `reSegment handles multi-turn dialogue without losing text`() {
        val raw = "“你去哪里？”\n“我去书店。”\n“买什么书？”\n“一本小说。”"
        val result = ContentHelp.reSegment(raw, "第五章")
        assertTrue(result.contains("你去哪里？"))
        assertTrue(result.contains("我去书店。"))
        assertTrue(result.contains("买什么书？"))
        assertTrue(result.contains("一本小说。"))
    }
}
