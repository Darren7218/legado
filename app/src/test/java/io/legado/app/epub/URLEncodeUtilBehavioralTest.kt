package io.legado.app.epub

import me.ag2s.epublib.util.URLEncodeUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class URLEncodeUtilBehavioralTest {

    @Test
    fun encodesSpacesCjkAndAstralPairsWhilePreservingReservedChars() {
        val safe = "OEBPS/ch1_a-b.xhtml?x=1&y=2#top"
        assertSame(safe, URLEncodeUtil.encode(safe))
        assertEquals("a%20b/c%20d.xhtml", URLEncodeUtil.encode("a b/c d.xhtml"))
        assertEquals("%E7%AC%AC1%E7%AB%A0.xhtml", URLEncodeUtil.encode("第1章.xhtml"))
        assertEquals("%F0%9F%93%96.xhtml", URLEncodeUtil.encode("📖.xhtml"))
    }
}
