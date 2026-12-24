package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphanumComparatorBehavioralTest {

    @Test
    fun `natural numeric ordering sorts chapters numerically rather than lexicographically`() {
        val input = listOf(
            "Chapter 10",
            "Chapter 2",
            "Chapter 1",
            "Chapter 20",
            "Chapter 3",
        )
        val sorted = input.sortedWith(AlphanumComparator)
        assertEquals(
            listOf(
                "Chapter 1",
                "Chapter 2",
                "Chapter 3",
                "Chapter 10",
                "Chapter 20",
            ),
            sorted,
        )
    }

    @Test
    fun `mixed CJK titles and multi-digit chunks sort numerically including large numbers`() {
        val input = listOf(
            "第100章 终章",
            "第2章 初遇",
            "第10章 转折",
            "第1章 序",
            "第9999999999999章 番外",
            "第10000000000000章 后记",
        )
        val sorted = input.sortedWith(AlphanumComparator)
        assertEquals(
            listOf(
                "第1章 序",
                "第2章 初遇",
                "第10章 转折",
                "第100章 终章",
                "第9999999999999章 番外",
                "第10000000000000章 后记",
            ),
            sorted,
        )
    }

    @Test
    fun `comparator obeys reflexivity antisymmetry and transitivity with equal numeric length`() {
        val samples = listOf("", "a", "a1", "a01", "a2", "a10", "b", "1", "02", "10", "第1回", "第12回")
        for (a in samples) {
            assertEquals("Reflexivity failed for '$a'", 0, AlphanumComparator.compare(a, a))
            for (b in samples) {
                val ab = AlphanumComparator.compare(a, b).coerceIn(-1, 1)
                val ba = AlphanumComparator.compare(b, a).coerceIn(-1, 1)
                assertEquals("Antisymmetry failed for '$a' vs '$b'", -ab, ba)
                for (c in samples) {
                    val bc = AlphanumComparator.compare(b, c)
                    val ac = AlphanumComparator.compare(a, c)
                    if (ab > 0 && bc > 0) {
                        assertTrue("Transitivity failed for '$a' > '$b' > '$c'", ac > 0)
                    } else if (ab < 0 && bc < 0) {
                        assertTrue("Transitivity failed for '$a' < '$b' < '$c'", ac < 0)
                    }
                }
            }
        }
    }
}
