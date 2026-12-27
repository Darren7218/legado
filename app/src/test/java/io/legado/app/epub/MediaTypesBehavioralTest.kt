package io.legado.app.epub

import me.ag2s.epublib.domain.MediaTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTypesBehavioralTest {

    @Test
    fun resolvesCaseInsensitiveExtensionsAndDistinguishesSvgFromBitmaps() {
        assertEquals(MediaTypes.XHTML, MediaTypes.determineMediaType("CHAPTER.HTML"))
        assertEquals(MediaTypes.XHTML, MediaTypes.determineMediaType("page.htm"))
        assertEquals(MediaTypes.JPG, MediaTypes.determineMediaType("cover.JPEG"))
        assertEquals(MediaTypes.PNG, MediaTypes.determineMediaType("art.PnG"))
        assertEquals(MediaTypes.WEBP, MediaTypes.determineMediaType("photo.webp"))
        assertEquals(MediaTypes.SVG, MediaTypes.determineMediaType("diagram.SVG"))
        assertEquals(MediaTypes.UNKNOWN, MediaTypes.determineMediaType("notes.unknownext"))

        assertTrue(MediaTypes.isBitmapImage(MediaTypes.JPG))
        assertTrue(MediaTypes.isBitmapImage(MediaTypes.PNG))
        assertTrue(MediaTypes.isBitmapImage(MediaTypes.GIF))
        assertTrue(MediaTypes.isBitmapImage(MediaTypes.WEBP))
        assertFalse(MediaTypes.isBitmapImage(MediaTypes.SVG))
        assertTrue(MediaTypes.isImage(MediaTypes.SVG))
        assertFalse(MediaTypes.isImage(MediaTypes.XHTML))

        assertEquals(MediaTypes.EPUB, MediaTypes.getMediaTypeByName("application/epub+zip"))
        assertNull(MediaTypes.getMediaTypeByName("application/x-does-not-exist"))
    }
}
