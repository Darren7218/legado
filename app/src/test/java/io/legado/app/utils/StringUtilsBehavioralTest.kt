package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StringUtilsBehavioralTest {

    @Test
    fun `halfToFull and fullToHalf round trip ASCII and spaces`() {
        val half = "Hello World 123!"
        val full = StringUtils.halfToFull(half)
        assertEquals("Ｈｅｌｌｏ　Ｗｏｒｌｄ　１２３！", full)
        assertEquals(half, StringUtils.fullToHalf(full))
    }

    @Test
    fun `chineseNumToInt and stringToInt handle Arabic fullwidth and Chinese numbers`() {
        assertEquals(42, StringUtils.stringToInt("42"))
        assertEquals(42, StringUtils.stringToInt("４２"))
        assertEquals(1025, StringUtils.chineseNumToInt("一千零二十五"))
        assertEquals(1200, StringUtils.chineseNumToInt("一千二"))
        assertEquals(15, StringUtils.chineseNumToInt("十五"))
        assertEquals(-1, StringUtils.stringToInt(null))
        assertEquals(-1, StringUtils.stringToInt("invalid"))
    }

    @Test
    fun `wordCountFormat formats integer and string counts`() {
        assertEquals("", StringUtils.wordCountFormat(0))
        assertEquals("", StringUtils.wordCountFormat(-10))
        assertEquals("10000字", StringUtils.wordCountFormat(10000))
        assertEquals("1.5万字", StringUtils.wordCountFormat(15000))
        assertEquals("2万字", StringUtils.wordCountFormat(20000))
        assertEquals("", StringUtils.wordCountFormat(null))
        assertEquals("500字", StringUtils.wordCountFormat("500"))
        assertEquals("约3万字", StringUtils.wordCountFormat("约3万字"))
    }

    @Test
    fun `numeric checks trim repeat and unicode unescape behave accurately`() {
        assertTrue(StringUtils.isContainNumber("ch12"))
        assertFalse(StringUtils.isContainNumber("intro"))
        assertTrue(StringUtils.isNumeric("-42"))
        assertFalse(StringUtils.isNumeric("42a"))
        assertEquals("hello", StringUtils.trim("　 \t hello \n　"))
        assertEquals("", StringUtils.trim(""))
        assertEquals("ababab", StringUtils.repeat("ab", 3))
        assertEquals("", StringUtils.repeat("ab", 0))
        assertNull(StringUtils.removeUTFCharacters(null))
        assertEquals("A中", StringUtils.removeUTFCharacters("\\u0041\\u4e2d"))
    }

    @Test
    fun `compress and unCompress round trip strings and reject invalid payloads`() {
        assertEquals("", StringUtils.compress("").getOrThrow())
        val original = "LegadoFork compression round-trip 测试文本 ".repeat(50)
        val compressed = StringUtils.compress(original).getOrThrow()
        assertTrue(compressed.isNotEmpty())
        assertEquals(original, StringUtils.unCompress(compressed).getOrThrow())
        assertTrue(StringUtils.unCompress("not-valid-gzip!!!").isFailure)
    }
}
