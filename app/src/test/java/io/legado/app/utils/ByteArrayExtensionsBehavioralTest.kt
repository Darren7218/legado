package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ByteArrayExtensionsBehavioralTest {

    @Test
    fun `kmp indexOf handles overlapping prefixes and suffixes and slice bounds`() {
        val haystack = "AABABABAC".encodeToByteArray()
        val needle = "ABABAC".encodeToByteArray()
        assertEquals(3, haystack.indexOf(needle))

        val repeated = "AAAAAAAAB".encodeToByteArray()
        assertEquals(6, repeated.indexOf("AAB".encodeToByteArray()))
        assertEquals(-1, repeated.indexOf("AAC".encodeToByteArray()))

        // Sliced range excludes earlier matches and clamps safely at bounds
        val dup = "ab_ab_ab".encodeToByteArray()
        assertEquals(3, dup.indexOf("ab".encodeToByteArray(), start = 1, stop = 6))
        assertEquals(-1, dup.indexOf("ab".encodeToByteArray(), start = 1, stop = 4))
        assertEquals(0, dup.indexOf("ab".encodeToByteArray(), start = -5, stop = 99))
    }

    @Test
    fun `empty pattern returns clamped start or -1 when slice is inverted instead of throwing`() {
        val bytes = byteArrayOf(10, 20, 30)
        assertEquals(0, bytes.indexOf(byteArrayOf()))
        assertEquals(2, bytes.indexOf(byteArrayOf(), start = 2, stop = 3))
        assertEquals(0, byteArrayOf().indexOf(byteArrayOf()))
        assertEquals(-1, bytes.indexOf(byteArrayOf(), start = 3, stop = 1))
        assertEquals(-1, byteArrayOf(1, 2).indexOf(byteArrayOf(1, 2, 3)))
    }
}
