package io.legado.app.epub

import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.TableOfContents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TableOfContentsBehavioralTest {

    @Test
    fun splitsPathsSharesParentsPadsIndicesDeduplicatesResourcesAndCalculatesDepth() {
        val r1 = Resource("1", byteArrayOf(1), "ch1.xhtml", MediaTypes.XHTML)
        val r2 = Resource("2", byteArrayOf(2), "ch2.xhtml", MediaTypes.XHTML)
        val r1SameHref = Resource("1b", byteArrayOf(3), "ch1.xhtml", MediaTypes.XHTML)

        val toc = TableOfContents()
        assertEquals(0, toc.calculateDepth())
        assertNull(toc.addSection(r1, emptyArray<String>()))

        toc.addSection(r1, "Book/Part A/Chapter 1")
        toc.addSection(r1SameHref, "Book/Part A/Chapter 1 Ref")
        toc.addSection(r2, "Book/Part B/Chapter 2")

        assertEquals(1, toc.tocReferences.size)
        assertEquals(2, toc.tocReferences[0].children.size)
        assertEquals(6, toc.size())
        assertEquals(3, toc.calculateDepth())
        assertEquals(listOf(r1, r2), toc.allUniqueResources)

        val padded = TableOfContents()
        val sec = padded.addSection(r2, intArrayOf(1, 2), "Sec ", ".")
        assertEquals(r2, sec.resource)
        assertEquals("Sec 1", padded.tocReferences[0].title)
        assertEquals("Sec 2", padded.tocReferences[1].title)
        assertEquals("Sec 2.3", padded.tocReferences[1].children[2].title)
        assertEquals(2, padded.calculateDepth())
    }
}
