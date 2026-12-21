package io.legado.app.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.Serializable

class ACacheBehavioralTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stringAndBinaryRoundTripRemoveAndClear() {
        val dir = tempFolder.newFolder("basic")
        val cache = ACache.createForTest(dir, maxSize = 1024L * 1024L, maxCount = 32)

        assertNull(cache.getAsString("missing"))
        assertNull(cache.getAsBinary("missing"))

        cache.put("greeting", "hello world")
        assertEquals("hello world", cache.getAsString("greeting"))
        assertNotNull(cache.file("greeting"))

        val payload = byteArrayOf(0x01, 0x02, 0x7F, (-1).toByte(), 0x00)
        cache.put("bin", payload, 60)
        assertArrayEquals(payload, cache.getAsBinary("bin"))

        assertTrue(cache.remove("greeting"))
        assertNull(cache.getAsString("greeting"))
        assertNull(cache.file("greeting"))

        cache.clear()
        assertNull(cache.getAsBinary("bin"))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun ttlHeaderEnforcesExpiryAndDeletesExpiredEntry() {
        val dir = tempFolder.newFolder("ttl")
        val cache = ACache.createForTest(dir, maxSize = 1024L * 1024L, maxCount = 16)

        cache.put("fresh", "still-valid", saveTime = 60)
        assertEquals("still-valid", cache.getAsString("fresh"))

        cache.put("expired", "gone", saveTime = -1)
        assertNull(cache.getAsString("expired"))
        assertNull(cache.file("expired"))

        cache.put("expiredBin", byteArrayOf(1, 2, 3), saveTime = -1)
        assertNull(cache.getAsBinary("expiredBin"))
        assertNull(cache.file("expiredBin"))

        cache.put("zeroTtl", "persistent", saveTime = 0)
        assertEquals("persistent", cache.getAsString("zeroTtl"))
    }

    @Test
    fun serializableRoundTripAndCorruptPayloadRecovery() {
        val dir = tempFolder.newFolder("corrupt")
        val cache = ACache.createForTest(dir, maxSize = 1024L * 1024L, maxCount = 16)

        val sample = SampleEntry("legado", 44)
        cache.put("obj", sample, saveTime = 60)
        assertEquals(sample, cache.getAsObject("obj"))

        // Malformed TTL header does not crash and returns original text safely
        val badHeaderFile = File(dir, "badDate".hashCode().toString())
        badHeaderFile.writeText("0000000000000-notanumber payload")
        assertEquals("payload", cache.getAsString("badDate"))

        // Truncated/invalid serialized object returns null instead of throwing
        cache.put("badObj", byteArrayOf(0x00, 0x01, 0x02, 0x03), saveTime = 60)
        assertNull(cache.getAsObject("badObj"))
    }

    @Test
    fun countAndSizeLimitsEvictOldEntries() {
        val countDir = tempFolder.newFolder("count-limit")
        val countCache = ACache.createForTest(countDir, maxSize = 1024L * 1024L, maxCount = 2)
        countCache.put("k1", "a")
        Thread.sleep(15)
        countCache.put("k2", "b")
        Thread.sleep(15)
        countCache.put("k3", "c")

        val surviving = listOfNotNull(
            countCache.getAsString("k1"),
            countCache.getAsString("k2"),
            countCache.getAsString("k3"),
        )
        assertEquals(2, surviving.size)
        assertEquals("c", countCache.getAsString("k3"))

        val sizeDir = tempFolder.newFolder("size-limit")
        val sizeCache = ACache.createForTest(sizeDir, maxSize = 25L, maxCount = 10)
        sizeCache.put("s1", "0123456789012345") // 16 bytes
        Thread.sleep(15)
        sizeCache.put("s2", "ABCDEFGHIJKLMNOP") // 16 bytes -> triggers eviction of s1
        assertNull(sizeCache.getAsString("s1"))
        assertEquals("ABCDEFGHIJKLMNOP", sizeCache.getAsString("s2"))
    }

    private data class SampleEntry(val name: String, val wave: Int) : Serializable
}
