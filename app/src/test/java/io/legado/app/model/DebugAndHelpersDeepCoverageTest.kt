package io.legado.app.model

import io.legado.app.data.entities.BaseSource
import io.legado.app.help.JsExtensions
import io.legado.app.utils.EncoderUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugAndHelpersDeepCoverageTest {

    @Test
    fun debug_managesCallbackSessionCheckingAndFormatsHtmlAndTime() {
        val captured = ArrayList<Pair<Int, String>>()
        val owner = object : Debug.Callback {
            override fun printLog(state: Int, msg: String) {
                captured.add(state to msg)
            }
        }
        val rival = object : Debug.Callback {
            override fun printLog(state: Int, msg: String) = Unit
        }
        val sourceUrl = "https://debug.example.com"

        assertTrue(Debug.startSimpleDebug(owner, sourceUrl))
        assertFalse(Debug.tryAcquireCallback(rival))
        assertTrue(Debug.isDebugging(sourceUrl))
        assertFalse(Debug.isDebugging("https://other.example.com"))

        Debug.log(sourceUrl, "<p>line1</p><p>line2</p>", print = true, isHtml = true, showTime = true, state = 42)
        Debug.log(sourceUrl, "hidden", print = false, state = 1)
        Debug.log("shorthand log")

        assertEquals(2, captured.size)
        assertEquals(42, captured[0].first)
        assertTrue(captured[0].second.contains("line1"))
        assertTrue(captured[1].second.contains("shorthand log"))

        assertFalse(Debug.cancelDebug(rival))
        assertTrue(Debug.cancelDebug(owner))
        assertFalse(Debug.isDebugging(sourceUrl))
    }

    @Test
    fun jsExtensions_pureEncodingTimeHtmlAndCryptoHelpersWorkOnJvm() {
        val ext = object : JsExtensions {
            override fun getSource(): BaseSource? = null
            override fun getTag(): String? = "test-tag"
        }

        val rawBytes = ext.strToBytes("Hello 世界")
        assertEquals("Hello 世界", ext.bytesToStr(rawBytes))
        assertEquals("48656c6c6f", ext.hexEncodeToString("Hello")?.lowercase())
        assertEquals("Hello", ext.hexDecodeToString("48656c6c6f"))
        assertArrayEquals(byteArrayOf(0x48, 0x65), ext.hexDecodeToByteArray("4865"))

        val b64 = EncoderUtils.base64Encode("Legado")
        assertEquals("Legado", ext.base64Decode(b64))
        assertEquals(b64, ext.base64Encode("Legado"))
        assertNotNull(ext.base64DecodeToByteArray(b64))

        val formattedUtc = ext.timeFormatUTC(0L, "yyyy-MM-dd", 0)
        assertEquals("1970-01-01", formattedUtc)
        assertEquals("a+b", ext.encodeURI("a b"))
        assertTrue(ext.htmlFormat("<p>First</p><p>Second</p>").contains("First"))
        assertTrue(ext.s2t("图书馆").isNotEmpty())
        assertTrue(ext.t2s("圖書館").isNotEmpty())
    }
}
