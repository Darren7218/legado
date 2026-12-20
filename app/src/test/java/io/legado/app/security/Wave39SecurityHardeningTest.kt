package io.legado.app.security

import cn.hutool.crypto.symmetric.AES
import com.script.rhino.ClassNameMatcher
import com.script.rhino.RhinoClassShutter
import com.script.rhino.RhinoWrapFactory
import io.legado.app.api.controller.isSafeResolvedAddress
import io.legado.app.api.controller.isSafeWebImageSrc
import io.legado.app.help.CacheManager
import io.legado.app.help.ScriptCacheManager
import io.legado.app.help.WebCacheManager
import io.legado.app.help.isReservedCacheKey
import io.legado.app.help.storage.BackupAES
import io.legado.app.model.analyzeRule.QueryTTF
import io.legado.app.utils.MD5Utils
import org.htmlunit.corejs.javascript.Context
import org.htmlunit.corejs.javascript.Scriptable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.URL
import java.nio.ByteBuffer

class Wave39SecurityHardeningTest {

    @Test
    fun `ClassNameMatcher blocks shadowed package descendants and inner classes`() {
        val matcher = ClassNameMatcher(
            listOf(
                "java.lang.Class",
                "java.lang.ClassLoader",
                "java.nio.file",
                "java.nio.file.Paths",
                "sun",
                "sun.misc.Unsafe",
                "android.provider.Settings",
            )
        )
        assertTrue(matcher.match("java.nio.file.spi.FileSystemProvider"))
        assertTrue(matcher.match("java.nio.file.StandardOpenOption"))
        assertTrue(matcher.match("sun.nio.fs.UnixFileSystem"))
        assertTrue(matcher.match("sun.reflect.UnsafeAccessor"))
        assertTrue(matcher.match("android.provider.Settings\$Secure"))
        assertTrue(matcher.match("android.provider.Settings\$Global"))
        assertTrue(matcher.match("java.lang.Class\$Nested"))
        assertTrue(matcher.match("java.lang.ClassLoader"))
        assertFalse(matcher.match("java.lang.String"))
    }

    @Test
    fun `RhinoClassShutter blocks System property mutators and URL stream methods`() {
        assertFalse(RhinoClassShutter.visibleToScripts("java.nio.file.spi.FileSystemProvider"))
        assertFalse(RhinoClassShutter.visibleToScripts("java.lang.ProcessBuilder\$Redirect"))
        assertFalse(RhinoClassShutter.visibleToScripts("io.legado.app.data.AppDatabase\$Companion"))
        assertTrue(RhinoClassShutter.visibleToScripts("java.net.URL"))

        val cx = Context.enter()
        try {
            val scope = cx.initStandardObjects()
            val wrappedUrl = RhinoWrapFactory.wrapAsJavaObject(
                cx,
                scope,
                URL("https://example.com/a/b"),
                null as org.htmlunit.corejs.javascript.lc.type.TypeInfo?,
            ) as Scriptable
            assertEquals(Scriptable.NOT_FOUND, wrappedUrl.get("openStream", wrappedUrl))
            assertEquals(Scriptable.NOT_FOUND, wrappedUrl.get("openConnection", wrappedUrl))
            assertEquals(Scriptable.NOT_FOUND, wrappedUrl.get("getContent", wrappedUrl))
            assertFalse(wrappedUrl.has("openStream", wrappedUrl))
            assertTrue(wrappedUrl.has("getHost", wrappedUrl))

            val sysClass = RhinoWrapFactory.wrapJavaClass(cx, scope, System::class.java)
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("getProperties", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("setProperties", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("clearProperty", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("console", sysClass))
            assertEquals(Scriptable.NOT_FOUND, sysClass.get("setOut", sysClass))
        } finally {
            Context.exit()
        }
    }

    @Test
    fun `ScriptCacheManager and WebCacheManager block reserved internal keys`() {
        val reservedKeys = listOf(
            "loginHeader_src1",
            "userInfo_src1",
            "sourceVariable_src1",
            "webview_result_abc",
            "webReadConfig",
            "example.com_cookie",
            "example.com_session_cookie",
        )
        for (key in reservedKeys) {
            assertTrue("Expected reserved: $key", isReservedCacheKey(key))
            CacheManager.putMemory(key, "secret")
            try {
                assertNull(ScriptCacheManager.getFromMemory(key))
                assertNull(WebCacheManager.getFromMemory(key))
                ScriptCacheManager.putMemory(key, "tampered")
                WebCacheManager.deleteMemory(key)
                assertEquals("secret", CacheManager.getFromMemory(key))
            } finally {
                CacheManager.deleteMemory(key)
            }
        }

        assertFalse(isReservedCacheKey("custom_script_key"))
        ScriptCacheManager.putMemory("custom_script_key", "ok")
        try {
            assertEquals("ok", ScriptCacheManager.getFromMemory("custom_script_key"))
            assertEquals("ok", WebCacheManager.getFromMemory("custom_script_key"))
        } finally {
            ScriptCacheManager.deleteMemory("custom_script_key")
        }
    }

    @Test
    fun `isSafeWebImageSrc rejects Rhino JS syntax and non-public addresses`() {
        assertFalse(isSafeWebImageSrc("https://example.com/x.jpg@js:java.log(1)"))
        assertFalse(isSafeWebImageSrc("https://example.com/x.jpg<js>1</js>"))
        assertFalse(isSafeWebImageSrc("https://example.com/{{1}}"))
        assertFalse(isSafeWebImageSrc("https://example.com/x.jpg,{\"headers\":{}}"))
        assertTrue(isSafeWebImageSrc("https://cdn.example.com/cover.jpg"))

        assertFalse(isSafeResolvedAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("10.0.0.1")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("192.168.1.5")))
        assertFalse(isSafeResolvedAddress(InetAddress.getByName("100.64.0.1")))
        assertTrue(isSafeResolvedAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun `QueryTTF rejects forged table bounds without allocating huge arrays`() {
        val buf = ByteBuffer.allocate(28)
        buf.putInt(0x00010000) // sfntVersion
        buf.putShort(1)        // numTables
        buf.putShort(0)
        buf.putShort(0)
        buf.putShort(0)
        buf.put("loca".toByteArray(Charsets.US_ASCII))
        buf.putInt(0)          // checkSum
        buf.putInt(28)         // offset
        buf.putInt(0x7FFF0000) // bogus length
        try {
            QueryTTF(buf.array())
            fail("Expected IllegalArgumentException for forged TTF table bounds")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `BackupAES encrypts with v2 GCM, fails on wrong password, and still reads legacy v1`() {
        val aes = BackupAES("hunter2")
        val cipher1 = aes.encryptBase64("{\"servers\":[]}")
        val cipher2 = aes.encryptBase64("{\"servers\":[]}")
        assertTrue(cipher1.startsWith(BackupAES.V2_PREFIX))
        assertTrue(cipher2.startsWith(BackupAES.V2_PREFIX))
        assertTrue("Expected random salt/IV", cipher1 != cipher2)
        assertEquals("{\"servers\":[]}", aes.decryptStr(cipher1))

        val wrong = BackupAES("wrong-password")
        try {
            wrong.decryptStr(cipher1)
            fail("Expected GCM authentication failure for wrong password")
        } catch (_: Exception) {
            // expected
        }

        // Legacy AES-128-ECB/MD5 fallback
        val legacyCipher = AES(MD5Utils.md5Encode("hunter2").encodeToByteArray(0, 16))
            .encryptBase64("legacy-secret")
        assertFalse(legacyCipher.startsWith(BackupAES.V2_PREFIX))
        assertEquals("legacy-secret", aes.decryptStr(legacyCipher))
    }
}
