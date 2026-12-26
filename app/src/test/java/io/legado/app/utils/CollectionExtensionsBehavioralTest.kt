package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CollectionExtensionsBehavioralTest {

    @Test
    fun `fastSum handles empty single and multiple values`() {
        assertEquals(0f, emptyList<Float>().fastSum(), 0.0001f)
        assertEquals(3.5f, listOf(3.5f).fastSum(), 0.0001f)
        assertEquals(6.25f, listOf(1.5f, 2.25f, 2.5f).fastSum(), 0.0001f)
    }

    @Test
    fun `fastBinarySearch finds elements returns insertion points and validates range`() {
        val sorted = listOf(10, 20, 30, 40, 50)
        assertEquals(2, sorted.fastBinarySearch { it.compareTo(30) })
        assertEquals(-4, sorted.fastBinarySearch { it.compareTo(35) })
        assertEquals(3, sorted.fastBinarySearch(fromIndex = 2, toIndex = 5) { it.compareTo(40) })
        assertEquals(-3, sorted.fastBinarySearch(fromIndex = 2, toIndex = 4) { it.compareTo(10) })

        assertThrows(IllegalArgumentException::class.java) {
            sorted.fastBinarySearch(fromIndex = 3, toIndex = 2) { it.compareTo(20) }
        }
        assertThrows(IndexOutOfBoundsException::class.java) {
            sorted.fastBinarySearch(fromIndex = -1, toIndex = 2) { it.compareTo(20) }
        }
        assertThrows(IndexOutOfBoundsException::class.java) {
            sorted.fastBinarySearch(fromIndex = 0, toIndex = 6) { it.compareTo(20) }
        }
    }

    @Test
    fun `fastBinarySearchBy compares selected keys including nulls`() {
        data class Entry(val id: Int?)
        val entries = listOf(Entry(null), Entry(2), Entry(5), Entry(9))
        assertEquals(0, entries.fastBinarySearchBy(null) { it.id })
        assertEquals(2, entries.fastBinarySearchBy(5) { it.id })
        assertEquals(-4, entries.fastBinarySearchBy(7) { it.id })
    }

    @Test
    fun `removeLastElement removes last item and throws when empty`() {
        val list = mutableListOf("a", "b", "c")
        assertEquals("c", list.removeLastElement())
        assertEquals(listOf("a", "b"), list)
        list.clear()
        assertThrows(NoSuchElementException::class.java) { list.removeLastElement() }
    }

    @Test
    fun `moveRelativeTo and mergeFilteredOrder preserve non-matching positions`() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(items, moveRelativeTo(items, "a", "a", after = false) { it })
        assertEquals(items, moveRelativeTo(items, "x", "a", after = true) { it })
        assertEquals(listOf("a", "c", "d", "b"), moveRelativeTo(items, "b", "d", after = true) { it })
        assertEquals(listOf("a", "d", "b", "c"), moveRelativeTo(items, "d", "b", after = false) { it })

        assertEquals(
            listOf("a", "d", "c", "b"),
            mergeFilteredOrder(items, listOf("d", "missing", "b", "d")) { it },
        )
    }
}
