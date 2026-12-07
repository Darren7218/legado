package io.legado.app.lib.icu4j

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

class CharsetDetectorCoverageTest {

    @Test
    fun `detects Unicode BOM encodings and UTF-8`() {
        val sample = "Hello Legado 世界! こんにちは 안녕하세요.".repeat(4)

        val utf8 = CharsetDetector().setText(sample.toByteArray(Charsets.UTF_8)).detect()
        assertEquals("UTF-8", utf8?.name)

        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            sample.toByteArray(Charsets.UTF_16BE)
        assertEquals("UTF-16BE", CharsetDetector().setText(utf16Be).detect()?.name)

        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            sample.toByteArray(Charsets.UTF_16LE)
        assertEquals("UTF-16LE", CharsetDetector().setText(utf16Le).detect()?.name)

        val utf32Be = byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte()) +
            sample.toByteArray(Charset.forName("UTF-32BE"))
        assertEquals("UTF-32BE", CharsetDetector().setText(utf32Be).detect()?.name)

        val utf32Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00) +
            sample.toByteArray(Charset.forName("UTF-32LE"))
        assertEquals("UTF-32LE", CharsetDetector().setText(utf32Le).detect()?.name)
    }

    @Test
    fun `detects CJK, Cyrillic, Western charsets and supports streams and input filtering`() {
        val simplifiedChinese = (
            "这是一段用于字符集检测的简体中文长文本内容，包含常见的汉字和标点符号。" +
                "我们需要足够多不同的高频汉字以确保统计学检测模型能够准确识别出正确的编码格式。"
            ).repeat(3)
        val gbBytes = simplifiedChinese.toByteArray(Charset.forName("GB18030"))
        val gbDetector = CharsetDetector().setDeclaredEncoding("GB18030")
        val gbMatch = gbDetector.setText(gbBytes).detect()
        assertNotNull(gbMatch)
        assertTrue(gbMatch!!.name in setOf("GB18030", "GBK", "EUC-CN"))
        assertTrue(gbMatch.confidence > 0)
        assertEquals(simplifiedChinese, gbMatch.string)
        assertEquals(simplifiedChinese, gbDetector.getString(gbBytes, "GB18030"))

        val traditionalChinese = (
            "這是一段用於字符集檢測的繁體中文長文本內容，包含常見的繁體漢字與標點符號。" +
                "請準備足夠多不同的詞彙以讓統計模型識別編碼，例如閱讀書籍與章節目錄下載。"
            ).repeat(3)
        val big5Matches = CharsetDetector().setText(traditionalChinese.toByteArray(Charset.forName("Big5"))).detectAll()
        assertTrue(big5Matches.any { it.name == "Big5" })

        val japanese = (
            "これは文字コード判定のための日本語の長い文章です。漢字とひらがなとカタカナが含まれています。" +
                "書籍の検索やダウンロード機能のためのテストデータを十分に用意します。"
            ).repeat(3)
        val sjisMatch = CharsetDetector().setText(japanese.toByteArray(Charset.forName("Shift_JIS"))).detect()
        assertNotNull(sjisMatch)
        assertTrue(CharsetDetector().setText(japanese.toByteArray(Charset.forName("EUC-JP"))).detectAll().isNotEmpty())
        assertTrue(CharsetDetector().setText(japanese.toByteArray(Charset.forName("ISO-2022-JP"))).detectAll().isNotEmpty())

        val korean = (
            "이것은 문자 인코딩 감지를 위한 한국어 긴 문장입니다. 자주 쓰이는 한글 음절과 공백이 포함되어 있습니다."
            ).repeat(3)
        val eucKrMatches = CharsetDetector().setText(korean.toByteArray(Charset.forName("EUC-KR"))).detectAll()
        assertTrue(eucKrMatches.any { it.name == "EUC-KR" })

        val french = (
            "Voici un texte suffisamment long en français pour tester la détection d'encodage avec des accents: " +
                "é, è, ê, à, ç, ô, ù et les guillemets typographiques. Il doit contenir assez d'octets."
            ).repeat(3)
        val latinBytes = french.toByteArray(Charset.forName("ISO-8859-1"))
        val latinReader = CharsetDetector().getReader(ByteArrayInputStream(latinBytes), "ISO-8859-1")
        assertNotNull(latinReader)
        assertEquals(french, latinReader.readText())

        val russian = (
            "Это достаточно длинный текст на русском языке для проверки определения кодировки символов кириллицы " +
                "с использованием частотных триграмм и байтовой статистики в тестовом наборе."
            ).repeat(3)
        assertTrue(CharsetDetector().setText(russian.toByteArray(Charset.forName("KOI8-R"))).detectAll().isNotEmpty())
        assertTrue(CharsetDetector().setText(russian.toByteArray(Charset.forName("ISO-8859-5"))).detectAll().isNotEmpty())

        // Input filtering strips markup tags when enough tags are present
        val htmlText = (1..8).joinToString("") { "<div class='p'><span>Paragraph $it with text content.</span></div>" } +
            "Extra readable body text outside tags so filtered input remains substantive. ".repeat(4)
        val filterDetector = CharsetDetector()
        assertFalse(filterDetector.inputFilterEnabled())
        assertFalse(filterDetector.enableInputFilter(true))
        assertTrue(filterDetector.inputFilterEnabled())
        val detectedHtml = filterDetector.setText(ByteArrayInputStream(htmlText.toByteArray(Charsets.UTF_8))).detect()
        assertNotNull(detectedHtml)

        val detectable = CharsetDetector.getAllDetectableCharsets()
        assertTrue(detectable.contains("UTF-8"))
        assertTrue(detectable.contains("GB18030"))
    }
}
