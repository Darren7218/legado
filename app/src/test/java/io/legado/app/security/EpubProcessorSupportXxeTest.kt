package io.legado.app.security

import me.ag2s.epublib.epub.EpubProcessorSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.xml.sax.InputSource
import java.io.StringReader

class EpubProcessorSupportXxeTest {

    @Test
    fun `createDocumentBuilder parses safe xml and does not expand external entities`() {
        val builder = EpubProcessorSupport.createDocumentBuilder()
        val safeDoc = builder.parse(InputSource(StringReader("<root><item>ok</item></root>")))
        assertEquals("ok", safeDoc.getElementsByTagName("item").item(0).textContent)

        val xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [
              <!ENTITY xxe SYSTEM "file:///etc/hosts">
            ]>
            <root><data>&xxe;</data></root>
        """.trimIndent()
        val resultText = runCatching {
            val doc = builder.parse(InputSource(StringReader(xxeXml)))
            doc.getElementsByTagName("data").item(0).textContent.orEmpty()
        }.getOrElse { "" }
        assertFalse("XXE must not leak host file contents", resultText.contains("localhost"))
        assertFalse("XXE must not leak IP entries", resultText.contains("127.0.0.1"))
    }

    @Test
    fun `entity resolver rejects null, relative without base, traversal, and uncached urls`() {
        val resolver = EpubProcessorSupport.getEntityResolver()
        listOf(
            null,
            "relative.dtd",
            "http://example.com/../secret.dtd",
            "http://example.com/a\\b.dtd",
            "http://example.com/uncached.dtd",
        ).forEach { systemId ->
            try {
                resolver.resolveEntity(null, systemId)
                fail("Expected RuntimeException for systemId=$systemId")
            } catch (e: RuntimeException) {
                val msg = e.message.orEmpty()
                assertTrue(
                    "Unexpected exception message for $systemId: $msg",
                    msg.contains("invalid resource path") ||
                        msg.contains("not cached") ||
                        msg.contains("Illegal character in path"),
                )
            }
        }
    }
}
