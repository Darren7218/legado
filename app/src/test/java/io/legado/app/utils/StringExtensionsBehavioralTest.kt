package io.legado.app.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StringExtensionsBehavioralTest {

    @Test
    fun booleanUrlFormatAndHelperExtensionsBehaveCorrectly() {
        assertTrue("010".isTrue())
        assertTrue("yes".isTrue())
        assertFalse("0.0".isTrue())
        assertFalse("FALSE".isTrue())
        assertFalse("no".isTrue())
        assertFalse("not".isTrue())
        assertTrue((null as String?).isTrue(nullIsTrue = true))
        assertFalse("null".isTrue())

        assertTrue("https://example.com".isAbsUrl())
        assertFalse("/relative/path".isAbsUrl())
        assertTrue("data:image/png;base64,abc".isDataUrl())
        assertTrue("{\"a\":1}".isJson())
        assertTrue("[1,2]".isJsonArray())
        assertFalse("{bad".isJsonObject())
        assertTrue("<p>hi</p>".isXml())
        assertTrue("0a9F".isHex())
        assertFalse("0g".isHex())

        assertArrayEquals(arrayOf("a", "📖", "中"), "a📖中".toStringArray())
        assertEquals("a\\.b\\+c\\?", "a.b+c?".escapeRegex())
        assertEquals("a_b_c", "a/b:c".normalizeFileName())
        assertEquals("foo\\\\bar", "foo\\bar".quoteReplacementJs())
        assertEquals(0, (null as String?).memorySize())
        assertEquals(46, "abc".memorySize())
        assertEquals("a,b", "a; b, c".renameGroupExact("c", null))
    }
}
