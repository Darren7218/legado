package io.legado.app.epub

import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.Spine
import me.ag2s.epublib.domain.SpineReference
import me.ag2s.epublib.domain.TableOfContents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpineBehavioralTest {

    @Test
    fun buildsFromTocHandlesBoundsAndLookups() {
        val ch1 = Resource("ch1", byteArrayOf(1), "OEBPS/ch1.xhtml", MediaTypes.XHTML)
        val ch2 = Resource("ch2", byteArrayOf(2), "OEBPS/ch2.xhtml", MediaTypes.XHTML)
        val dupCh1 = Resource("ch1", byteArrayOf(3), "OEBPS/ch1_dup.xhtml", MediaTypes.XHTML)

        val toc = TableOfContents()
        toc.addSection(ch1, "Part 1/Chapter 1")
        toc.addSection(ch1, "Part 1/Chapter 1 Again")
        toc.addSection(ch2, "Part 1/Chapter 2")

        val spine = Spine(toc)
        assertEquals(2, spine.size())
        assertEquals(ch1, spine.getResource(0))
        assertEquals(ch2, spine.getResource(1))
        assertNull(spine.getResource(-1))
        assertNull(spine.getResource(2))

        spine.addSpineReference(SpineReference(dupCh1))
        assertEquals(0, spine.findFirstResourceById("ch1"))
        assertEquals(1, spine.findFirstResourceById("ch2"))
        assertEquals(-1, spine.findFirstResourceById("missing"))
        assertEquals(-1, spine.findFirstResourceById("  "))
        assertEquals(-1, spine.getResourceIndex(null as Resource?))
        assertEquals(1, spine.getResourceIndex(ch2))
        assertEquals(2, spine.getResourceIndex(dupCh1))
    }
}
