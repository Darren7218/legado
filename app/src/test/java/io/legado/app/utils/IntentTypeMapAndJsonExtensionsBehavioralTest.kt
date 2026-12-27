package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IntentTypeMapAndJsonExtensionsBehavioralTest {

    @Test
    fun intentTypeHandlesAudioVideoAndEdgePaths() {
        assertEquals("audio/*", IntentType.from("a.mp3"))
        assertEquals("audio/*", IntentType.from("dir/track.M4A"))
        assertEquals("video/*", IntentType.from("movie.MP4"))
        assertEquals("video/*", IntentType.from("clip.3gp"))
        assertEquals("image/*", IntentType.from("cover.PNG"))
        assertEquals("text/plain", IntentType.from(File("notes.txt")))
        assertEquals("text/plain", IntentType.from("README"))
        assertEquals("application/vnd.android.package-archive", IntentType.from("app.apk"))
        assertEquals("*/*", IntentType.from("archive.bin"))
        assertEquals("*/*", IntentType.from(null as String?))
    }

    @Test
    fun mapExtensionsHandleCaseInsensitiveLookupAndBoundedCaching() {
        val map = hashMapOf("Content-Type" to "text/html")
        assertTrue(map.has("content-type", ignoreCase = true))
        assertFalse(map.has("content-type", ignoreCase = false))
        assertEquals("text/html", map.get("CONTENT-TYPE", ignoreCase = true))
        assertNull(map.get("missing", ignoreCase = true))

        val cache = mutableMapOf<String, Int>()
        assertEquals(1, cache.getOrPutLimit("a", 2) { 1 })
        assertEquals(2, cache.getOrPutLimit("b", 2) { 2 })
        assertEquals(3, cache.getOrPutLimit("c", 2) { 3 })
        assertEquals(2, cache.size)
        assertFalse(cache.containsKey("c"))
        assertEquals(1, cache.getOrPutLimit("a", 2) { 99 })
    }

    @Test
    fun jsonExtensionsReadTypedPrimitivesAndSuppressMissingPaths() {
        val ctx = jsonPath.parse("""{"s":"hi","b":true,"i":42,"l":9876543210}""")
        assertEquals("hi", ctx.readString("$.s"))
        assertEquals(true, ctx.readBool("$.b"))
        assertEquals(42, ctx.readInt("$.i"))
        assertEquals(9876543210L, ctx.readLong("$.l"))
        assertNull(ctx.readString("$.missing"))
        assertNull(ctx.readInt("$.missing"))
    }
}
