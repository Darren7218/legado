package me.ag2s.epublib.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class DOMUtilBehavioralTest {

    private fun parse(xml: String, namespaceAware: Boolean = true) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = namespaceAware }
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))

    @Test
    fun isolatesDirectChildrenHandlesNamespacesAndFragmentedText() {
        val doc = parse(
            """
            <root xmlns:opf="http://www.idpf.org/2007/opf">
                <li id="outer">
                    <span>Outer</span>
                    <ol><li><a href="nested.xhtml">Nested</a></li></ol>
                </li>
                <opf:meta opf:name="cover" name="cover" content="img1" />
                <text>Hello<![CDATA[ ]]>World</text>
            </root>
            """.trimIndent(),
        )
        val li = doc.getElementsByTagName("li").item(0) as org.w3c.dom.Element
        assertNull(DOMUtil.getFirstChildElementByTagName(li, "a"))
        assertEquals("Outer", DOMUtil.getFirstChildElementByTagName(li, "span")?.textContent)

        val meta = DOMUtil.getFirstElementByTagNameNS(doc.documentElement, "http://www.idpf.org/2007/opf", "meta")
        assertEquals("cover", DOMUtil.getAttribute(meta, "http://www.idpf.org/2007/opf", "name"))
        assertEquals("img1", DOMUtil.getAttribute(meta, "http://www.idpf.org/2007/opf", "content"))
        assertEquals(
            "img1",
            DOMUtil.getFindAttributeValue(doc, "http://www.idpf.org/2007/opf", "meta", "name", "COVER", "content"),
        )
        assertNull(
            DOMUtil.getFindAttributeValue(doc, "http://www.idpf.org/2007/opf", "meta", "name", "missing", "content"),
        )

        val textEl = doc.getElementsByTagName("text").item(0) as org.w3c.dom.Element
        assertEquals("HelloWorld", DOMUtil.getTextChildrenContent(textEl))
        assertEquals(listOf("HelloWorld"), DOMUtil.getElementsTextChild(doc.documentElement, "*", "text"))
    }
}
