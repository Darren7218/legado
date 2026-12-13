package io.legado.app.model.analyzeRule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleAnalyzerAndEnginesCoverageTest {

    @Test
    fun ruleAnalyzer_splitsCombinatorsPreservesBalancedGroupsAndResolvesInnerRules() {
        val analyzer = RuleAnalyzer("$.items[?(@.tag=='a&&b')]&&$.items[0]||$.fallback")
        val parts = analyzer.splitRule("&&", "||", "%%")
        assertEquals("&&", analyzer.elementsType)
        assertEquals(listOf("$.items[?(@.tag=='a&&b')]", "$.items[0]||$.fallback"), parts)

        val codeAnalyzer = RuleAnalyzer("prefix-{$.first}-mid-{$.second}-end", code = true)
        val interpolated = codeAnalyzer.innerRule("{$.") { key ->
            when (key) {
                "$.first" -> "ONE"
                "$.second" -> "TWO"
                else -> ""
            }
        }
        assertEquals("prefix-ONE-mid-TWO-end", interpolated)

        assertThrows(IllegalArgumentException::class.java) {
            RuleAnalyzer("a[unclosed&&b").splitRule("&&")
        }
    }

    @Test
    fun analyzeByJSoup_supportsTagClassIdSlicesAttributesAndCombinators() {
        val html = """
            <html><body>
              <div id="wrap">
                <p class="row" data-id="10">First <b>Bold</b></p>
                <p class="row" data-id="20">Second</p>
                <p class="row" data-id="30">Third</p>
                <a class="ext" href="/next">Next</a>
              </div>
            </body></html>
        """.trimIndent()
        val jsoup = AnalyzeByJSoup(html)

        assertEquals(3, jsoup.getElements("class.row").size)
        // Negative index slice [!0] drops index 0, [0:2] selects inclusive indices 0..2
        assertEquals(listOf("Second", "Third"), jsoup.getStringList("class.row[!0]@text"))
        assertEquals(listOf("First Bold", "Second", "Third"), jsoup.getStringList("class.row[0:2]@text"))
        assertEquals("10", jsoup.getString0("class.row.0@data-id"))
        assertEquals("First", jsoup.getStringList("class.row.0@textNodes").joinToString("\n").trim())
        assertEquals("/next", jsoup.getString("id.wrap@a.ext@href"))
        assertEquals("First Bold\nThird", jsoup.getString("class.row.0@text%%class.row.-1@text"))
        assertTrue(jsoup.getString("id.wrap@html").orEmpty().contains("<b>Bold</b>"))
        assertNull(jsoup.getString(""))
    }

    @Test
    fun analyzeByJSonPath_handlesTemplatesFiltersCombinatorsAndInvalidJsonErrors() {
        val json = """
            {
              "store": {
                "items": [
                  {"name": "Sword", "active": true, "price": 10},
                  {"name": "Shield", "active": false, "price": 20},
                  {"name": "Bow", "active": true, "price": 30}
                ]
              }
            }
        """.trimIndent()
        val jp = AnalyzeByJSonPath(json)

        assertEquals(listOf("Sword", "Bow"), jp.getStringList("$.store.items[?(@.active==true)].name"))
        assertEquals("Sword-Bow", jp.getString("{$.store.items[0].name}-{$.store.items[2].name}"))
        assertEquals("Sword\nShield", jp.getString("$.store.items[0].name&&$.store.items[1].name"))
        assertEquals("Sword", jp.getString("$.missing||$.store.items[0].name"))
        assertEquals(3, jp.getList("$.store.items[*]")?.size)
        assertEquals(
            listOf("Sword", "Shield", "Bow"),
            jp.getStringList("$.store.items[*].name"),
        )
        assertNull(jp.getString(""))

        var caught = false
        val broken = AnalyzeByJSonPath("{}") { caught = true }
        broken.getString("$.nonexistent.path")
        assertTrue(caught)
    }

    @Test
    fun analyzeByRegex_handlesMultiStepElementAndElements() {
        val text = "<box><item id='1'>Alpha</item><item id='2'>Beta</item></box>"
        val single = AnalyzeByRegex.getElement(
            text,
            arrayOf("<box>.*?</box>", "<item id='(\\d+)'>([^<]+)</item>"),
        )
        assertEquals(listOf("<item id='1'>Alpha</item>", "1", "Alpha"), single)

        val multi = AnalyzeByRegex.getElements(
            text,
            arrayOf("<item id='(\\d+)'>([^<]+)</item>"),
        )
        assertEquals(2, multi.size)
        assertEquals("2", multi[1][1])
        assertEquals("Beta", multi[1][2])

        assertNull(AnalyzeByRegex.getElement(text, arrayOf("NO_MATCH")))
        assertTrue(AnalyzeByRegex.getElements(text, arrayOf()).isEmpty())
    }
}
