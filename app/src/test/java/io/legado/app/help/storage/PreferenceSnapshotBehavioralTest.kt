package io.legado.app.help.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.xml.sax.SAXParseException
import java.io.File

class PreferenceSnapshotBehavioralTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writePreferenceMapToXml and readPreferenceMapFromXml round-trip all supported types`() {
        val file = File(tempFolder.root, "prefs.xml")
        val input = linkedMapOf<String, Any?>(
            "strKey" to "hello <world> & \"quotes\"",
            "intKey" to 42,
            "longKey" to 9_000_000_000L,
            "floatKey" to 3.5f,
            "boolKey" to true,
            "setKey" to linkedSetOf("alpha", "beta", "gamma"),
        )
        writePreferenceMapToXml(file, input)
        val restored = readPreferenceMapFromXml(file)

        assertEquals("hello <world> & \"quotes\"", restored?.get("strKey"))
        assertEquals(42, restored?.get("intKey"))
        assertEquals(9_000_000_000L, restored?.get("longKey"))
        assertEquals(3.5f, restored?.get("floatKey"))
        assertEquals(true, restored?.get("boolKey"))
        assertEquals(setOf("alpha", "beta", "gamma"), restored?.get("setKey"))
    }

    @Test
    fun `writePreferenceMapToXml atomically overwrites existing snapshot without leaving temp files`() {
        val file = File(tempFolder.root, "config.xml")
        writePreferenceMapToXml(file, mapOf("version" to 1))
        writePreferenceMapToXml(file, mapOf("version" to 2, "theme" to "dark"))

        val restored = readPreferenceMapFromXml(file)
        assertEquals(2, restored?.get("version"))
        assertEquals("dark", restored?.get("theme"))
        val leftovers = tempFolder.root.listFiles().orEmpty().filter { it.name.contains(".tmp.") || it.name.contains(".bak.") }
        assertEquals(emptyList<File>(), leftovers)
    }

    @Test
    fun `readPreferenceMapFromXml rejects DOCTYPE XXE payloads`() {
        val file = File(tempFolder.root, "xxe.xml")
        file.writeText(
            """<?xml version="1.0" encoding="utf-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <map><string name="a">&xxe;</string></map>""".trimIndent(),
            Charsets.UTF_8,
        )
        assertThrows(SAXParseException::class.java) {
            readPreferenceMapFromXml(file)
        }
    }

    @Test
    fun `readPreferenceMapFromXml returns null for missing file or non-map root`() {
        assertNull(readPreferenceMapFromXml(File(tempFolder.root, "missing.xml")))

        val wrongRoot = File(tempFolder.root, "wrong.xml")
        wrongRoot.writeText("""<?xml version="1.0" encoding="utf-8"?><other/>""", Charsets.UTF_8)
        assertNull(readPreferenceMapFromXml(wrongRoot))
    }
}
