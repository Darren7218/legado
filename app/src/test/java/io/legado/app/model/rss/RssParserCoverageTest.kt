package io.legado.app.model.rss

import io.legado.app.data.entities.RssSource
import io.legado.app.model.analyzeRule.RuleData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.Reader

class RssParserCoverageTest {

    @Test
    fun rssParserDefault_parsesRss20ItemsEnclosuresThumbnailsAndImgTags() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>Test Feed</title>
                <item>
                  <title>Article One</title>
                  <link>https://rss.example.com/1</link>
                  <pubDate>Mon, 01 Dec 2025 10:00:00 GMT</pubDate>
                  <enclosure url="https://rss.example.com/img1.jpg" type="image/jpeg" />
                  <description>Summary one</description>
                </item>
                <item>
                  <title>Article Two</title>
                  <link>https://rss.example.com/2</link>
                  <time>2025-12-02</time>
                  <media:thumbnail url="https://rss.example.com/thumb2.png" />
                  <description><![CDATA[<p>Body</p>]]></description>
                </item>
                <item>
                  <title>Article Three</title>
                  <link>https://rss.example.com/3</link>
                  <content:encoded><![CDATA[<p>Rich <img src="https://rss.example.com/embedded.webp" alt="x"/></p>]]></content:encoded>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val (articles, nextUrl) = RssParserDefault.parseWithParser(
            xmlPullParser = SimpleRssXmlPullParser(xml),
            sortName = "Latest",
            sourceUrl = "https://rss.example.com",
        )

        assertNull(nextUrl)
        assertEquals(3, articles.size)
        assertEquals("Article One", articles[0].title)
        assertEquals("https://rss.example.com/img1.jpg", articles[0].image)
        assertEquals("Latest", articles[0].sort)
        assertEquals("https://rss.example.com", articles[0].origin)

        assertEquals("Article Two", articles[1].title)
        assertEquals("2025-12-02", articles[1].pubDate)
        assertEquals("https://rss.example.com/thumb2.png", articles[1].image)

        assertEquals("Article Three", articles[2].title)
        assertEquals("https://rss.example.com/embedded.webp", articles[2].image)
    }

    @Test
    fun rssParserByRule_parsesHtmlWithReverseAndNextPage() = runBlocking {
        val rssSource = RssSource(
            sourceUrl = "https://news.example.com",
            sourceName = "News",
            ruleArticles = "-article.post",
            ruleTitle = "h2@text",
            ruleLink = "a@href",
            rulePubDate = ".date@text",
            ruleDescription = ".summary@text",
            ruleImage = "img@src",
            ruleNextPage = "a.next@href",
        )
        val html = """
            <html><body>
              <article class="post">
                <h2>First Post</h2>
                <span class="date">2026-01-01</span>
                <p class="summary">First summary</p>
                <img src="/imgs/1.jpg" />
                <a href="/posts/1">Read</a>
              </article>
              <article class="post">
                <h2></h2>
                <a href="/posts/empty">Skip</a>
              </article>
              <article class="post">
                <h2>Second Post</h2>
                <span class="date">2026-01-02</span>
                <p class="summary">Second summary</p>
                <img src="/imgs/2.jpg" />
                <a href="/posts/2">Read</a>
              </article>
              <a class="next" href="/page/2">Next</a>
            </body></html>
        """.trimIndent()

        val (articles, nextUrl) = RssParserByRule.parseXML(
            sortName = "Tech",
            sortUrl = "https://news.example.com/page/1",
            redirectUrl = "https://news.example.com/page/1",
            body = html,
            rssSource = rssSource,
            ruleData = RuleData(),
        )

        assertEquals("https://news.example.com/page/2", nextUrl)
        assertEquals(2, articles.size)
        // '-' reverses order
        assertEquals("Second Post", articles[0].title)
        assertEquals("https://news.example.com/posts/2", articles[0].link)
        assertEquals("https://news.example.com/imgs/2.jpg", articles[0].image)
        assertEquals("First Post", articles[1].title)
        assertTrue(articles[0].sort == "Tech")
    }

    @Test
    fun rssParserByRule_parsesJsonFeedAndHandlesPageKeyword() = runBlocking {
        val jsonSource = RssSource(
            sourceUrl = "https://jsonrss.example.com",
            sourceName = "JSON RSS",
            ruleArticles = "$.items[*]",
            ruleTitle = "$.t",
            ruleLink = "$.u",
            ruleNextPage = "page",
        )
        val sortUrl = "https://jsonrss.example.com/list?p=1"
        val (jsonArticles, pageNext) = RssParserByRule.parseXML(
            sortName = "Json",
            sortUrl = sortUrl,
            redirectUrl = sortUrl,
            body = """{"items":[{"t":"Item A","u":"/a"}]}""",
            rssSource = jsonSource,
            ruleData = RuleData(),
        )
        assertEquals(sortUrl, pageNext)
        assertEquals("Item A", jsonArticles[0].title)
        assertEquals("https://jsonrss.example.com/a", jsonArticles[0].link)
    }

    private class SimpleRssXmlPullParser(xml: String) : XmlPullParser {
        private data class Event(
            val type: Int,
            val name: String? = null,
            val text: String? = null,
            val attrs: Map<String, String> = emptyMap(),
        )

        private val events: List<Event> = buildList {
            add(Event(XmlPullParser.START_DOCUMENT))
            val tokenRegex = Regex(
                """<!\[CDATA\[(.*?)]]>\s*|<(/?)([A-Za-z0-9:_-]+)([^>]*)>""",
                setOf(RegexOption.DOT_MATCHES_ALL),
            )
            val attrRegex = Regex("""([A-Za-z0-9:_-]+)="([^"]*)"""")
            val stripped = xml.replaceFirst(Regex("""^\s*<\?xml[^>]*\?>\s*"""), "")
            var cursor = 0
            for (match in tokenRegex.findAll(stripped)) {
                if (match.range.first > cursor) {
                    add(Event(XmlPullParser.TEXT, text = stripped.substring(cursor, match.range.first)))
                }
                if (match.groups[1] != null) {
                    add(Event(XmlPullParser.TEXT, text = match.groupValues[1]))
                } else {
                    val isClosing = match.groupValues[2] == "/"
                    val tagName = match.groupValues[3]
                    val body = match.groupValues[4]
                    if (isClosing) {
                        add(Event(XmlPullParser.END_TAG, name = tagName))
                    } else {
                        val selfClosing = body.trimEnd().endsWith("/")
                        val attrs = attrRegex.findAll(body)
                            .associate { it.groupValues[1] to it.groupValues[2] }
                        add(Event(XmlPullParser.START_TAG, name = tagName, attrs = attrs))
                        if (selfClosing) {
                            add(Event(XmlPullParser.END_TAG, name = tagName))
                        }
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < stripped.length) {
                add(Event(XmlPullParser.TEXT, text = stripped.substring(cursor)))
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
