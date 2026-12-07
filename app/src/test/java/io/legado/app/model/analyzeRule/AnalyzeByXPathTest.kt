package io.legado.app.model.analyzeRule

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.seimicrawler.xpath.JXDocument

class AnalyzeByXPathTest {

    private val sampleHtml = """
        <html>
          <body>
            <div class="list">
              <div class="item"><a href="/b/1">Book One</a><span class="author">Alice</span></div>
              <div class="item"><a href="/b/2">Book Two</a><span class="author">Bob</span></div>
            </div>
            <div class="alt">Fallback Text</div>
          </body>
        </html>
    """.trimIndent()

    @Test
    fun `parses html, xml, table fragments, and dom constructors`() {
        val fromHtml = AnalyzeByXPath(sampleHtml)
        assertEquals(listOf("Book One", "Book Two"), fromHtml.getStringList("//div[@class='item']/a/text()"))

        val xmlDoc = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed><entry><title>Entry A</title></entry><entry><title>Entry B</title></entry></feed>
        """.trimIndent()
        val fromXml = AnalyzeByXPath(xmlDoc)
        assertEquals(listOf("Entry A", "Entry B"), fromXml.getStringList("//entry/title/text()"))

        assertEquals(listOf("Cell 1"), AnalyzeByXPath("<td>Cell 1</td>").getStringList("//td/text()"))
        assertEquals(listOf("Cell 2"), AnalyzeByXPath("<tr><td>Cell 2</td></tr>").getStringList("//td/text()"))
        assertEquals(listOf("Cell 3"), AnalyzeByXPath("<tbody><tr><td>Cell 3</td></tr></tbody>").getStringList("//td/text()"))

        val jsoupDoc: Document = Jsoup.parse(sampleHtml)
        val firstItem: Element = jsoupDoc.selectFirst(".item")!!
        val allItems: Elements = jsoupDoc.select(".item")
        val jxNode = JXDocument.create(jsoupDoc).selNOne("//div[@class='item']")!!
        val textJxNode = JXDocument.create(jsoupDoc).selNOne("//div[@class='alt']/text()")!!

        assertEquals("Book One\nBook Two", AnalyzeByXPath(jsoupDoc).getString("//div[@class='item']/a/text()"))
        assertEquals(listOf("Book One"), AnalyzeByXPath(firstItem).getStringList("//a/text()"))
        assertEquals(listOf("Alice", "Bob"), AnalyzeByXPath(allItems).getStringList("//span/text()"))
        assertEquals(listOf("Alice"), AnalyzeByXPath(jxNode).getStringList("//span/text()"))
        assertEquals(listOf("Fallback Text"), AnalyzeByXPath(textJxNode).getStringList("//text()"))
    }

    @Test
    fun `supports getElements and rule combinators`() {
        val analyzer = AnalyzeByXPath(sampleHtml)

        assertNull(analyzer.getElements(""))
        assertEquals(2, analyzer.getElements("//div[@class='item']")?.size)

        // && concatenates results in order
        assertEquals(
            listOf("Book One", "Book Two", "Alice", "Bob"),
            analyzer.getStringList("//div[@class='item']/a/text()&&//div[@class='item']/span/text()")
        )
        assertEquals(
            "Book One\nBook Two\nAlice\nBob",
            analyzer.getString("//div[@class='item']/a/text()&&//div[@class='item']/span/text()")
        )

        // || short-circuits on first non-empty rule
        assertEquals(
            listOf("Book One", "Book Two"),
            analyzer.getStringList("//div[@class='item']/a/text()||//div[@class='alt']/text()")
        )
        assertEquals(
            listOf("Fallback Text"),
            analyzer.getStringList("//div[@class='missing']/text()||//div[@class='alt']/text()")
        )
        assertEquals(
            "Fallback Text",
            analyzer.getString("//div[@class='missing']/text()||//div[@class='alt']/text()")
        )

        // %% interleaves results row by row
        assertEquals(
            listOf("Book One", "Alice", "Book Two", "Bob"),
            analyzer.getStringList("//div[@class='item']/a/text()%%//div[@class='item']/span/text()")
        )
        val interleavedElements = analyzer.getElements("//div[@class='item']/a%%//div[@class='item']/span")
        assertEquals(4, interleavedElements?.size)
        assertEquals("Book One", interleavedElements?.get(0)?.asElement()?.text())
        assertEquals("Alice", interleavedElements?.get(1)?.asElement()?.text())

        // No match returns empty / blank
        assertTrue(analyzer.getStringList("//div[@class='none']").isEmpty())
        assertEquals("", analyzer.getString("//div[@class='none']"))
    }
}
