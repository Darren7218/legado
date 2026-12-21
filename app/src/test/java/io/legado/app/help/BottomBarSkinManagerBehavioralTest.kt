package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BottomBarSkinManagerBehavioralTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recoverInterruptedSavesCleansTempDirsAndRestoresOrDropsBackups() {
        val root = tempFolder.newFolder("skins")
        val saveTemp = File(root, ".save-1234").apply { mkdirs() }
        val deleteTemp = File(root, ".delete-5678").apply { mkdirs() }
        val restoreBackup = File(root, ".backup-ocean").apply {
            mkdirs()
            File(this, "bookshelf_selected.png").writeBytes(byteArrayOf(1, 2, 3))
        }
        val existingSkin = File(root, "sunset").apply {
            mkdirs()
            File(this, "marker.txt").writeText("keep")
        }
        val shadowedBackup = File(root, ".backup-sunset").apply {
            mkdirs()
            File(this, "marker.txt").writeText("stale")
        }
        val invalidBackup = File(root, ".backup-.hidden").apply { mkdirs() }

        BottomBarSkinManager.recoverInterruptedSaves(root)

        assertFalse(saveTemp.exists())
        assertFalse(deleteTemp.exists())
        assertFalse(restoreBackup.exists())
        assertTrue(File(root, "ocean/bookshelf_selected.png").isFile)
        assertFalse(shadowedBackup.exists())
        assertEquals("keep", File(existingSkin, "marker.txt").readText())
        assertFalse(invalidBackup.exists())
    }

    @Test
    fun buildPrefillMapsSelectedAndNormalSlotsAndIgnoresUnknownFiles() {
        val dir = tempFolder.newFolder("prefill")
        val bSel = File(dir, "bookshelf_selected.png").apply { writeBytes(byteArrayOf(1)) }
        val bNorm = File(dir, "BOOKSHELF_NORMAL.WEBP").apply { writeBytes(byteArrayOf(2)) }
        val hSel = File(dir, "home_selected.svg").apply { writeBytes(byteArrayOf(3)) }
        val unknown = File(dir, "other_selected.png").apply { writeBytes(byteArrayOf(4)) }

        val prefill = BottomBarSkinManager.buildPrefill(listOf(bSel, bNorm, hSel, unknown))

        assertEquals(setOf("bookshelf", "home"), prefill.keys)
        assertEquals(bSel, prefill["bookshelf"]?.selected)
        assertEquals(bNorm, prefill["bookshelf"]?.normal)
        assertEquals(hSel, prefill["home"]?.selected)
        assertNull(prefill["home"]?.normal)
    }

    @Test
    fun archiveExtractSanitizesPathsDeduplicatesCaseInsensitiveAndEnforcesLimits() {
        val zipBytes = buildZip(
            "dir/" to null,
            "readme.txt" to "ignore".toByteArray(),
            "../../bookshelf_selected.png" to byteArrayOf(1, 2, 3),
            "sub/BOOKSHELF_SELECTED.png" to byteArrayOf(4, 5, 6),
        )
        val dest = tempFolder.newFolder("extract")
        val extracted = BottomBarSkinArchive.extract(ByteArrayInputStream(zipBytes), dest)

        assertEquals(2, extracted.size)
        val names = extracted.map(File::getName).sorted()
        assertEquals(listOf("BOOKSHELF_SELECTED (2).png", "bookshelf_selected.png"), names)
        assertTrue(extracted.all { it.canonicalFile.parentFile == dest.canonicalFile })
        assertNotNull(BottomBarSkinFormat.parseEntryName("bookshelf_selected.png"))

        val noImagesZip = buildZip("notes.txt" to "hi".toByteArray())
        try {
            BottomBarSkinArchive.extract(ByteArrayInputStream(noImagesZip), tempFolder.newFolder("empty"))
            fail("Expected empty image zip rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val tooManyEntries = (0..BottomBarSkinArchive.MAX_ENTRIES).map { "i$it.png" to byteArrayOf(1) }
        try {
            BottomBarSkinArchive.extract(
                ByteArrayInputStream(buildZip(*tooManyEntries.toTypedArray())),
                tempFolder.newFolder("many"),
            )
            fail("Expected MAX_ENTRIES rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private fun buildZip(vararg entries: Pair<String, ByteArray?>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                if (bytes != null) {
                    zip.write(bytes)
                }
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
