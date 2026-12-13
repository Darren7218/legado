package io.legado.app.model.analyzeRule

import com.google.gson.internal.LinkedTreeMap
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyzeRuleDeepCoverageTest {

    private fun sampleHtml(): String = """
        <html><body>
          <div class="card">
            <h1 id="title">Mystery &amp; Magic</h1>
            <a class="author" href="/authors/42">Jane Doe</a>
            <ul class="tags">
              <li>Fantasy</li>
              <li>Mystery</li>
            </ul>
            <div class="notes">prefix-[AD]-suffix-[AD]-end</div>
          </div>
        </body></html>
    """.trimIndent()

    @Test
    fun getStringAndGetStringList_coverCssXpathJsonRegexCombinatorsAndUnescape() {
        val source = BookSource(bookSourceUrl = "https://example.com")
        val book = Book(bookUrl = "https://example.com/b/1")
        val rule = AnalyzeRule(book, source)
            .setContent(sampleHtml(), "https://example.com/books/1")
        rule.setRedirectUrl("https://example.com/books/1")

        // CSS + regex raw text check (unescape=true vs unescape=false)
        assertEquals("Mystery & Magic", rule.getString("#title@text"))
        val rawRule = AnalyzeRule(book, source).setContent("""{"t":"Mystery &amp; Magic"}""", "https://example.com")
        assertEquals("Mystery &amp; Magic", rawRule.getString("$.t", unescape = false))
        assertEquals("Mystery & Magic", rawRule.getString("$.t", unescape = true))

        // isUrl resolution
        assertEquals("https://example.com/authors/42", rule.getString("a.author@href", isUrl = true))

        // XPath
        assertEquals("Jane Doe", rule.getString("//a[@class='author']/text()"))

        // Combinators: || picks first non-empty, && joins all, %% interleaves
        assertEquals("Mystery & Magic", rule.getString(".missing@text||#title@text"))
        assertEquals("Mystery & Magic\nJane Doe", rule.getString("#title@text&&.author@text"))
        assertEquals(listOf("Fantasy", "Mystery"), rule.getStringList(".tags li@text"))

        // Regex replacement: all ('##regex##rep') vs extract-first ('##regex##rep###')
        assertEquals("prefix-suffix-end", rule.getString(".notes@text##\\[AD\\]-##"))
        assertEquals("X", rule.getString(".notes@text##\\[AD\\]##X###"))

        // Empty / null edge cases
        assertEquals("", rule.getString(null as String?))
        assertEquals("", rule.getString("", unescape = false))
        assertNull(rule.getStringList(""))
        assertNull(rule.getElement(""))
    }

    @Test
    fun putAndGetVariablesJsInlineAndObjectContentModesWork() {
        val source = BookSource(bookSourceUrl = "https://api.example.com")
        val ruleData = RuleData()
        val json = """
            {
              "book": {
                "name": "Cyber Tide",
                "chapters": ["Ch1", "Ch2"],
                "code": 77
              }
            }
        """.trimIndent()
        val rule = AnalyzeRule(ruleData, source).setContent(json, "https://api.example.com")

        // @put and @get across calls, plus JS transform
        val combined = rule.getString("@put:{bkName:$.book.name}$.book.code@js:result + '-' + java.get('bkName')")
        assertEquals("77-Cyber Tide", combined.replace(".0-", "-"))
        assertEquals("Cyber Tide", rule.get("bkName"))

        // Inline {{...}} and <js>...</js>
        val templated = rule.getString("Name={{$.book.name}}")
        assertEquals("Name=Cyber Tide", templated)

        val scriptOnly = rule.getString("<js>'len:' + JSON.parse(result).book.chapters.length</js>")
        assertEquals("len:2", scriptOnly)

        // JSON string list
        assertEquals(listOf("Ch1", "Ch2"), rule.getStringList("$.book.chapters[*]"))

        // Regex Element extraction
        val regexMatch = rule.getElement(":\"name\":\\s*\"([^\"]+)\"") as? List<*>
        assertEquals("Cyber Tide", regexMatch?.get(1))

        // LinkedTreeMap content access
        val map = LinkedTreeMap<String, Any?>().apply {
            put("k", "val-1")
            put("list", listOf("a", "b"))
        }
        val mapRule = AnalyzeRule(ruleData, source).setContent(map)
        assertEquals("val-1", mapRule.getString("k"))
        assertEquals(listOf("a", "b"), mapRule.getStringList("list"))
    }
}
