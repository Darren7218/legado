package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RuleBigDataHelpBehavioralTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `ruleDataKeyBatches deduplicates and chunks by batchSize`() {
        val keys = listOf("a", "b", "a", "c", "d", "e")
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")),
            ruleDataKeyBatches(keys, batchSize = 2),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `ruleDataKeyBatches rejects non-positive batchSize`() {
        ruleDataKeyBatches(listOf("a"), batchSize = 0)
    }

    @Test
    fun `findExistingRuleDataKeys unions results across batches`() {
        val seenBatches = mutableListOf<List<String>>()
        val result = findExistingRuleDataKeys(
            keys = listOf("k1", "k2", "k3", "k2", "k4", "k5"),
            batchSize = 2,
        ) { batch ->
            seenBatches.add(batch)
            batch.filter { it in setOf("k1", "k4") }
        }
        assertEquals(3, seenBatches.size)
        assertEquals(setOf("k1", "k4"), result)
    }

    @Test
    fun `clearInvalidRuleData keeps valid dirs removes stale and stray entries and respects existsNow`() {
        val root = tempFolder.newFolder("ruleData")
        val validDir = File(root, "valid").apply { mkdirs() }
        File(validDir, "bookUrl.txt").writeText("https://example.com/keep")
        File(validDir, "var.txt").writeText("v1")

        val staleDir = File(root, "stale").apply { mkdirs() }
        File(staleDir, "bookUrl.txt").writeText("https://example.com/remove")

        val resurrectedDir = File(root, "resurrected").apply { mkdirs() }
        File(resurrectedDir, "bookUrl.txt").writeText("https://example.com/race")

        val markerlessDir = File(root, "markerless").apply { mkdirs() }
        File(markerlessDir, "orphan.txt").writeText("orphan")

        val strayFile = File(root, "stray.txt").apply { writeText("junk") }

        clearInvalidRuleData(
            dataDir = root,
            markerFileName = "bookUrl.txt",
            findExistingKeys = { batch -> batch.filter { it == "https://example.com/keep" } },
            existsNow = { key -> key == "https://example.com/race" },
            accessLock = Any(),
        )

        assertTrue(validDir.exists())
        assertTrue(resurrectedDir.exists())
        assertFalse(staleDir.exists())
        assertFalse(markerlessDir.exists())
        assertFalse(strayFile.exists())
    }
}
