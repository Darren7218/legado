package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RegexJsExtensionsBehavioralTest {

    @Test
    fun `RuleData variables are isolated per RegexJsExtensions instance`() {
        val first = RegexJsExtensions("RuleA")
        val second = RegexJsExtensions("RuleB")

        assertEquals("", first.get("token"))
        assertEquals("abc", first.put("token", "abc"))
        assertEquals("abc", first.get("token"))
        assertEquals("", second.get("token"))
        assertNotEquals(first.get("token"), second.get("token"))
    }

    @Test
    fun `t2s and s2t convert Traditional and Simplified Chinese`() {
        val ext = RegexJsExtensions("Conv")
        assertEquals("阅读书源", ext.t2s("閱讀書源"))
        assertEquals("閱讀書源", ext.s2t("阅读书源"))
    }

    @Test
    fun `inherited JsEncodeUtils helpers hash and create symmetric crypto`() {
        val ext = RegexJsExtensions("Crypto")
        assertEquals(32, ext.md5Encode("legado").length)
        assertEquals(16, ext.md5Encode16("legado").length)
        val crypto = ext.createSymmetricCrypto("AES/ECB/PKCS5Padding", "1234567890123456")
        val cipher = crypto.encryptBase64("payload")
        assertEquals("payload", crypto.decryptStr(cipher))
    }
}
