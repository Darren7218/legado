package io.legado.app.model

import io.legado.app.help.readZipEntryBytes
import io.legado.app.model.analyzeRule.AnalyzeByJSoup
import io.legado.app.model.analyzeRule.RuleAnalyzer
import io.legado.app.model.rss.RssParserDefault
import org.jsoup.select.Selector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Phase14RuleJsRssHardeningTest {

    @Test
    fun `RuleAnalyzer handles edge inputs safely and throws IllegalArgumentException instead of Error`() {
        assertEquals(listOf(""), RuleAnalyzer("").apply { trim() }.splitRule("&&"))
        assertEquals(listOf(""), RuleAnalyzer("@@@   ").apply { trim() }.splitRule("&&"))
        assertEquals(listOf("div", "p"), RuleAnalyzer("@@@  div&&p").apply { trim() }.splitRule("&&"))

        val trailingEscape = RuleAnalyzer("""div[&&p\""")
        assertThrows(IllegalArgumentException::class.java) {
            trailingEscape.splitRule("&&")
        }

        val unbalanced = RuleAnalyzer("div[abc&&p")
        assertThrows(IllegalArgumentException::class.java) {
            unbalanced.splitRule("&&")
        }
    }

    @Test
    fun `AnalyzeByJSoup handles malformed selectors and does not mutate DOM on html rule`() {
        val html = """
            <div class="wrap">
                <p>Hello</p>
                <script>window.__TOKEN__ = "secret-123";</script>
                <style>.x { color: red; }</style>
            </div>
        """.trimIndent()
        val parser = AnalyzeByJSoup(html)

        // @html must strip scripts/styles on a clone without mutating live DOM
        val cleanHtml = parser.getString(".wrap@html")
        assertTrue(cleanHtml!!.contains("<p>Hello</p>"))
        assertTrue(!cleanHtml.contains("secret-123"))
        assertTrue(parser.getString("script@all")!!.contains("secret-123"))

        // Malformed selectors should degrade safely without OOB / NPE / NumberFormatException
        assertEquals(listOf("Hello"), parser.getStringList("@CSS:div.wrap p"))
        assertTrue(parser.getElements("class").isEmpty())
        assertTrue(parser.getElements("tag").isEmpty())
        assertTrue(parser.getElements("id").isEmpty())
        assertTrue(parser.getElements("text").isEmpty())
        assertTrue(parser.getElements("").isEmpty())
        assertThrows(Selector.SelectorParseException::class.java) {
            parser.getElements("div..")
        }
        assertThrows(Selector.SelectorParseException::class.java) {
            parser.getElements("div.!")
        }
        val listParser = AnalyzeByJSoup("<p><i>a</i><i>b</i><i>c</i></p>")
        assertEquals(listOf("a", "b"), listParser.getStringList("i[0:1:]@text"))
        assertEquals(listOf("a", "b", "c"), listParser.getStringList("i[::]@text"))
        assertEquals(listOf("b", "c"), listParser.getStringList("i[!0]@text"))
        assertTrue(listParser.getElements("[!0]").isEmpty())
    }

    @Test
    fun `readZipEntryBytes finds both even and odd entries and returns null when absent`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            listOf("zero.txt", "one.txt", "two.txt", "three.txt").forEach { name ->
                zos.putNextEntry(ZipEntry(name))
                zos.write("content:$name".toByteArray())
                zos.closeEntry()
            }
        }
        val zipBytes = baos.toByteArray()

        assertArrayEquals("content:zero.txt".toByteArray(), readZipEntryBytes(zipBytes, "zero.txt"))
        assertArrayEquals("content:one.txt".toByteArray(), readZipEntryBytes(zipBytes, "one.txt"))
        assertArrayEquals("content:two.txt".toByteArray(), readZipEntryBytes(zipBytes, "two.txt"))
        assertArrayEquals("content:three.txt".toByteArray(), readZipEntryBytes(zipBytes, "three.txt"))
        assertNull(readZipEntryBytes(zipBytes, "missing.txt"))
    }

    @Test
    fun `RssParserDefault handles empty pubDate, nested tags, and adjacent items cleanly`() {
        val xml = """
            <rss version="2.0">
              <channel>
                <item>
                  <title>First</title>
                  <pubDate/>
                  <link>https://example.com/1</link>
                  <description>Desc <b>1</b></description>
                </item>
                <item>
                  <title>Second</title>
                  <pubDate><tag>2026-12-05</tag></pubDate>
                  <link>https://example.com/2</link>
                  <description>Desc 2</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val (articles, next) = RssParserDefault.parseWithParser(
            SimpleXmlPullParser(xml),
            "news",
            "https://example.com/rss"
        )
        assertNull(next)
        assertEquals(2, articles.size)
        assertEquals("First", articles[0].title)
        assertEquals("https://example.com/1", articles[0].link)
        assertEquals("Desc 1", articles[0].description)
        assertEquals("Second", articles[1].title)
        assertEquals("2026-12-05", articles[1].pubDate)
        assertEquals("https://example.com/2", articles[1].link)
        assertEquals("Desc 2", articles[1].description)
    }

    @Test
    fun `Phase 14 rule, JS, RSS, and WebBook contracts remain intact`() {
        val analyzeRule = projectFile("app/src/main/java/io/legado/app/model/analyzeRule/AnalyzeRule.kt")
        val bookInfo = projectFile("app/src/main/java/io/legado/app/model/webBook/BookInfo.kt")
        val webBook = projectFile("app/src/main/java/io/legado/app/model/webBook/WebBook.kt")
        val rss = projectFile("app/src/main/java/io/legado/app/model/rss/Rss.kt")
        val bookContent = projectFile("app/src/main/java/io/legado/app/model/webBook/BookContent.kt")
        val sharedJs = projectFile("app/src/main/java/io/legado/app/model/SharedJsScope.kt")
        val chapterList = projectFile("app/src/main/java/io/legado/app/model/webBook/BookChapterList.kt")

        assertTrue(analyzeRule.contains("if (content == null) throw NoStackTraceException("))
        assertTrue(bookInfo.contains("val initElement = analyzeRule.getElement(it)"))
        assertTrue(webBook.contains("internal suspend inline fun executeWithLoginCheckJs("))
        assertTrue(rss.contains("executeWithLoginCheckJs(analyzeUrl, checkJs)"))
        assertTrue(bookContent.contains("if (e is CancellationException) throw e"))
        assertTrue(bookContent.contains("if (it is CancellationException) throw it"))

        assertTrue(sharedJs.contains("private val ownerRef = WeakReference(owner)"))
        assertTrue(sharedJs.contains("private val threadRef = WeakReference(thread)"))
        assertTrue(sharedJs.contains("if (response.raw.isSuccessful && body != null)"))

        assertTrue(chapterList.contains("val compiledScript = RhinoScriptEngine.compile(formatJs)"))
        assertTrue(chapterList.contains("coroutineCtx.ensureActive()"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")

    private class SimpleXmlPullParser(xml: String) : XmlPullParser {
        private data class Event(
            val type: Int,
            val name: String? = null,
            val text: String? = null,
            val attrs: Map<String, String> = emptyMap()
        )

        private val events: List<Event> = buildList {
            add(Event(XmlPullParser.START_DOCUMENT))
            val tagRegex = Regex("""<(/?)([A-Za-z0-9:_-]+)([^>]*)>""")
            val attrRegex = Regex("""([A-Za-z0-9:_-]+)="([^"]*)"""")
            var cursor = 0
            for (match in tagRegex.findAll(xml)) {
                if (match.range.first > cursor) {
                    add(Event(XmlPullParser.TEXT, text = xml.substring(cursor, match.range.first)))
                }
                val isClosing = match.groupValues[1] == "/"
                val tagName = match.groupValues[2]
                val body = match.groupValues[3]
                if (isClosing) {
                    add(Event(XmlPullParser.END_TAG, name = tagName))
                } else {
                    val selfClosing = body.trimEnd().endsWith("/")
                    val attrs = attrRegex.findAll(body).associate { it.groupValues[1] to it.groupValues[2] }
                    add(Event(XmlPullParser.START_TAG, name = tagName, attrs = attrs))
                    if (selfClosing) {
                        add(Event(XmlPullParser.END_TAG, name = tagName))
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < xml.length) {
                add(Event(XmlPullParser.TEXT, text = xml.substring(cursor)))
            }
            add(Event(XmlPullParser.END_DOCUMENT))
        }

        private var index = 0

        override fun getEventType(): Int = events[index].type

        override fun next(): Int {
            if (index < events.lastIndex) index++
            return events[index].type
        }

        override fun getName(): String? = events[index].name

        override fun getText(): String? = events[index].text

        override fun getAttributeValue(namespace: String?, name: String?): String? =
            if (name != null) events[index].attrs[name] else null

        override fun setFeature(name: String?, state: Boolean) = Unit
        override fun getFeature(name: String?): Boolean = false
        override fun setProperty(name: String?, value: Any?) = Unit
        override fun getProperty(name: String?): Any? = null
        override fun setInput(reader: Reader?) = Unit
        override fun setInput(inputStream: InputStream?, inputEncoding: String?) = Unit
        override fun getInputEncoding(): String? = null
        override fun defineEntityReplacementText(entityName: String?, replacementText: String?) = Unit
        override fun getNamespaceCount(depth: Int): Int = 0
        override fun getNamespacePrefix(pos: Int): String? = null
        override fun getNamespaceUri(pos: Int): String? = null
        override fun getNamespace(prefix: String?): String? = null
        override fun getDepth(): Int = 0
        override fun getPositionDescription(): String = ""
        override fun getLineNumber(): Int = -1
        override fun getColumnNumber(): Int = -1
        override fun isWhitespace(): Boolean = events[index].text?.isBlank() == true
        override fun getTextCharacters(holderForStartAndLength: IntArray?): CharArray = CharArray(0)
        override fun getNamespace(): String? = null
        override fun getPrefix(): String? = null
        override fun isEmptyElementTag(): Boolean = false
        override fun getAttributeCount(): Int = events[index].attrs.size
        override fun getAttributeNamespace(index: Int): String = ""
        override fun getAttributeName(index: Int): String = events[this.index].attrs.keys.elementAt(index)
        override fun getAttributePrefix(index: Int): String? = null
        override fun getAttributeType(index: Int): String = "CDATA"
        override fun isAttributeDefault(index: Int): Boolean = false
        override fun getAttributeValue(index: Int): String = events[this.index].attrs.values.elementAt(index)
        override fun nextToken(): Int = next()
        override fun require(type: Int, namespace: String?, name: String?) = Unit
        override fun nextText(): String = ""
        override fun nextTag(): Int = next()
    }
}
