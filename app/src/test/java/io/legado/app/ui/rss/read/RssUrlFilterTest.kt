package io.legado.app.ui.rss.read

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RssUrlFilterTest {

    @Test
    fun emptyBlacklistAndWhitelistAllowAllUrls() {
        val filter = RssUrlFilter.compile(blacklistCsv = null, whitelistCsv = "  ")
        assertFalse(filter.shouldBlock("https://example.com/article.html"))
        assertFalse(filter.shouldBlock("https://cdn.example.com/image.png"))
    }

    @Test
    fun blacklistTakesPrecedenceOverWhitelistAndMatchesPrefixOrRegex() {
        val filter = RssUrlFilter.compile(
            blacklistCsv = "https://ads.example.com/, .*\\.tracker\\.js",
            whitelistCsv = "https://example.com/",
        )

        assertTrue(filter.shouldBlock("https://ads.example.com/banner.js"))
        assertTrue(filter.shouldBlock("https://cdn.example.com/pixel.tracker.js"))
        assertFalse(filter.shouldBlock("https://other.example.org/page.html"))
    }

    @Test
    fun whitelistBlocksUrlsThatMatchNeitherPrefixNorRegex() {
        val filter = RssUrlFilter.compile(
            blacklistCsv = " , ",
            whitelistCsv = "https://example.com/assets/, .*\\.css",
        )

        assertFalse(filter.shouldBlock("https://example.com/assets/app.js"))
        assertFalse(filter.shouldBlock("https://cdn.other.com/style.css"))
        assertTrue(filter.shouldBlock("https://analytics.other.com/collect"))
    }

    @Test
    fun invalidRegexReportsOnceAtCompileTimeAndStillAllowsPrefixMatch() {
        val reported = mutableListOf<Triple<Boolean, String, String>>()
        val filter = RssUrlFilter.compile(
            blacklistCsv = "https://blocked.test/, [broken-regex",
            whitelistCsv = null,
        ) { isBlacklist, pattern, error ->
            reported += Triple(isBlacklist, pattern, error.javaClass.simpleName)
        }

        assertEquals(1, reported.size)
        assertTrue(reported.single().first)
        assertEquals("[broken-regex", reported.single().second)

        assertTrue(filter.shouldBlock("https://blocked.test/ad.js"))
        assertTrue(filter.shouldBlock("[broken-regex/path"))
        assertFalse(filter.shouldBlock("https://safe.example.com/main.js"))
    }
}
