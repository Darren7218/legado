package io.legado.app.help.gsyVideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.xml.sax.helpers.AttributesImpl

class BiliDanmukuParserBehavioralTest {

    @Test
    fun `malformed startElement and endElement inputs do not throw NPE or parse errors`() {
        val parser = BiliDanmukuParser()
        val handler = parser.XmlContentHandler()

        // Null qName and empty localName
        handler.startElement(null, "", null, AttributesImpl())
        assertNull(handler.item)

        // <d> missing p attribute
        handler.startElement(null, "d", "d", AttributesImpl())
        assertNull(handler.item)

        // <d> truncated p attribute (< 4 fields)
        val truncatedAttrs = AttributesImpl().apply {
            addAttribute("", "p", "p", "CDATA", "1.5,1,25")
        }
        handler.startElement(null, "d", "d", truncatedAttrs)
        assertNull(handler.item)

        // <d> non-numeric fields
        val badNumAttrs = AttributesImpl().apply {
            addAttribute("", "p", "p", "CDATA", "abc,1,25,16777215")
        }
        handler.startElement(null, "d", "d", badNumAttrs)
        assertNull(handler.item)

        // Characters and endElement with null item are safe no-ops
        val text = "hello".toCharArray()
        handler.characters(text, 0, text.size)
        handler.endElement(null, "d", "d")
        handler.endDocument()
        assertEquals(true, handler.completed)
    }
}
