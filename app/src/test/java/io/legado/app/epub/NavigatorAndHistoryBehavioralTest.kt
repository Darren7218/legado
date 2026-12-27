package io.legado.app.epub

import me.ag2s.epublib.browsersupport.NavigationEvent
import me.ag2s.epublib.browsersupport.NavigationHistory
import me.ag2s.epublib.browsersupport.Navigator
import me.ag2s.epublib.domain.EpubBook
import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.Spine
import me.ag2s.epublib.domain.SpineReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorAndHistoryBehavioralTest {

    @Test
    fun navigatorTracksSpineBoundsListenersAndHistoryHandlesBranchingAndEviction() {
        val r0 = Resource("r0", byteArrayOf(0), "ch0.xhtml", MediaTypes.XHTML)
        val r1 = Resource("r1", byteArrayOf(1), "ch1.xhtml", MediaTypes.XHTML)
        val r2 = Resource("r2", byteArrayOf(2), "ch2.xhtml", MediaTypes.XHTML)
        val book = EpubBook().apply {
            resources.add(r0)
            resources.add(r1)
            resources.add(r2)
            spine = Spine(listOf(SpineReference(r0), SpineReference(r1), SpineReference(r2)))
            coverPage = r0
        }
        val navigator = Navigator(book)
        val events = mutableListOf<NavigationEvent>()
        val listener = me.ag2s.epublib.browsersupport.NavigationEventListener { events.add(it) }
        navigator.addNavigationEventListener(listener)

        assertFalse(navigator.hasPreviousSpineSection())
        assertTrue(navigator.hasNextSpineSection())
        assertEquals(0, navigator.gotoPreviousSpineSection("test"))
        assertEquals(1, navigator.gotoNextSpineSection("test"))
        assertEquals(2, navigator.gotoLastSpineSection("test"))
        assertEquals(2, navigator.gotoSpineSection(99, "test"))
        assertEquals(2, events.size)
        navigator.removeNavigationEventListener(listener)
        navigator.gotoFirstSpineSection("test")
        assertEquals(2, events.size)

        val history = NavigationHistory(navigator).apply {
            maxHistorySize = 3
            historyWaitTime = -1L
        }
        assertEquals("ch0.xhtml", history.currentHref)
        history.addLocation("ch0.xhtml")
        assertEquals(1, history.currentSize)

        history.addLocation("ch1.xhtml")
        history.addLocation("ch2.xhtml")
        assertEquals(2, history.currentPos)
        assertTrue(history.move(-1))
        assertEquals("ch1.xhtml", history.currentHref)
        assertEquals(1, history.currentPos)
        assertTrue(history.move(1))
        assertEquals("ch2.xhtml", history.currentHref)
        assertFalse(history.move(1))

        assertTrue(history.move(-1))
        history.addLocation("chX.xhtml")
        assertEquals(3, history.currentSize)
        assertEquals("chX.xhtml", history.currentHref)
        assertFalse(history.move(1))

        history.addLocation("chY.xhtml")
        history.addLocation("chZ.xhtml")
        assertEquals(3, history.currentSize)
        assertEquals("chZ.xhtml", history.currentHref)
        assertTrue(history.move(-2))
        assertEquals("chX.xhtml", history.currentHref)
        assertFalse(history.move(-1))

        val sizeBeforeSelf = history.currentSize
        history.navigationPerformed(NavigationEvent(history, navigator))
        assertEquals(sizeBeforeSelf, history.currentSize)
    }
}
