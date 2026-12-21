package io.legado.app.help.storage

import cn.hutool.core.codec.Base64
import cn.hutool.crypto.symmetric.AES
import io.legado.app.constant.PreferKey
import io.legado.app.utils.MD5Utils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupConfigAndAesBehavioralTest {

    @Test
    fun keyAndContentArraysMatchTitleArraysAndRespectDefaults() {
        assertEquals(BackupConfig.contentKeys.size, BackupConfig.contentTitleResIds.size)
        assertEquals(BackupConfig.ignoreKeys.size, BackupConfig.ignoreTitleResIds.size)

        // Opt-in keys default to false; opt-out keys default to true
        assertFalse(BackupConfig.contentIsEnabled(BackupConfig.cookieContentKey, emptyMap()))
        assertFalse(BackupConfig.contentIsEnabled(BackupConfig.runtimeSourceCacheContentKey, emptyMap()))
        assertFalse(BackupConfig.contentIsEnabled(BackupConfig.readRecordCoverContentKey, emptyMap()))
        assertTrue(BackupConfig.contentIsEnabled(BackupConfig.bookshelfContentKey, emptyMap()))

        val enabledCookies = mapOf(BackupConfig.cookieContentKey to false)
        assertTrue(BackupConfig.contentIsEnabled(BackupConfig.cookieContentKey, enabledCookies))
        val disabledShelf = mapOf(BackupConfig.bookshelfContentKey to true)
        assertFalse(BackupConfig.contentIsEnabled(BackupConfig.bookshelfContentKey, disabledShelf))
    }

    @Test
    fun keyIsNotIgnoreFiltersDeviceSpecificAndToggledGroups() {
        val empty = emptyMap<String, Boolean>()
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.jsSourceApiToken, empty))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.jsSourceApiTokenRequired, empty))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.backupPath, empty))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.webDavDeviceName, empty))
        assertTrue(BackupConfig.keyIsNotIgnore(PreferKey.autoReadSpeed, empty))
        assertTrue(BackupConfig.keyIsNotIgnore(PreferKey.cPrimary, empty))
        assertTrue(BackupConfig.keyIsNotIgnore(PreferKey.coverFont, empty))
        assertTrue(BackupConfig.keyIsNotIgnore(PreferKey.themeMode, empty))

        val ignored = mapOf(
            "readConfig" to true,
            "themeConfig" to true,
            "coverConfig" to true,
            PreferKey.themeMode to true,
            PreferKey.bookshelfLayout to true,
            PreferKey.showRss to true,
            PreferKey.threadCount to true,
        )
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.autoReadSpeed, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.cPrimary, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.coverFont, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.themeMode, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.bookshelfLayout, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.showRss, ignored))
        assertFalse(BackupConfig.keyIsNotIgnore(PreferKey.threadCount, ignored))
        assertTrue(BackupConfig.keyIsNotIgnore("unrelatedCustomKey", ignored))
    }

    @Test
    fun pbkdf2HmacSha256MatchesKnownVector() {
        // RFC 6070-equivalent test vector for HMAC-SHA256 (password="password", salt="salt", c=1, dkLen=32)
        val derived = BackupAES.pbkdf2HmacSha256(
            password = "password".toByteArray(Charsets.UTF_8),
            salt = "salt".toByteArray(Charsets.UTF_8),
            iterations = 1,
            keyLength = 32,
        )
        val hex = derived.joinToString("") { "%02x".format(it) }
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b", hex)
    }

    @Test
    fun backupAesHandlesEmptyPasswordTamperingTruncationAndLegacyFallback() {
        val emptyPw = BackupAES("")
        val encrypted = emptyPw.encryptBase64("payload-empty-pw")
        assertTrue(encrypted.startsWith(BackupAES.V2_PREFIX))
        assertEquals("payload-empty-pw", emptyPw.decryptStr(encrypted))

        // Tamper a byte in ciphertext envelope -> GCM authentication must fail
        val raw = Base64.decode(encrypted.removePrefix(BackupAES.V2_PREFIX))
        raw[raw.lastIndex] = (raw[raw.lastIndex].toInt() xor 0xFF).toByte()
        val tampered = BackupAES.V2_PREFIX + Base64.encode(raw)
        try {
            emptyPw.decryptStr(tampered)
            fail("Expected tampered v2 payload to fail authentication")
        } catch (_: Exception) {
            // expected
        }

        // Truncated envelope must fail cleanly
        val truncated = BackupAES.V2_PREFIX + Base64.encode(ByteArray(10))
        try {
            emptyPw.decryptStr(truncated)
            fail("Expected truncated v2 payload to be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Legacy AES-128-ECB/MD5 fallback still decrypts
        val legacyKey = MD5Utils.md5Encode("pw123").encodeToByteArray(0, 16)
        val legacyCipher = AES(legacyKey).encryptBase64("legacy-data")
        assertEquals("legacy-data", BackupAES("pw123").decryptStr(legacyCipher))
    }
}
