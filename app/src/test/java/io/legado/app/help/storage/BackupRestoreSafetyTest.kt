package io.legado.app.help.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BackupRestoreSafetyTest {

    @Test
    fun copyFileAtomicallyCreatesReplacesAndPreservesExistingOnFailure() {
        val tempRoot = Files.createTempDirectory("legado-backup-test").toFile()
        try {
            val targetDir = File(tempRoot, "dest")
            val firstSource = File(tempRoot, "first.zip").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }
            copyFileAtomically(firstSource, targetDir, "backup.zip")
            val destFile = File(targetDir, "backup.zip")
            assertTrue(destFile.isFile)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), destFile.readBytes())
            assertEquals(listOf("backup.zip"), targetDir.list()?.toList())

            val secondSource = File(tempRoot, "second.zip").apply {
                writeBytes(byteArrayOf(9, 8, 7))
            }
            copyFileAtomically(secondSource, targetDir, "backup.zip")
            assertArrayEquals(byteArrayOf(9, 8, 7), destFile.readBytes())
            assertEquals(listOf("backup.zip"), targetDir.list()?.toList())

            val missingSource = File(tempRoot, "missing.zip")
            try {
                copyFileAtomically(missingSource, targetDir, "backup.zip")
                fail("Expected missing source copy to fail")
            } catch (_: Exception) {
                // Expected failure
            }
            assertArrayEquals(byteArrayOf(9, 8, 7), destFile.readBytes())
            assertEquals(listOf("backup.zip"), targetDir.list()?.toList())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun backupAndRestoreContractsAvoidDestructiveWritesAndUnpackedLeaks() {
        val backupSource = projectFile("src/main/java/io/legado/app/help/storage/Backup.kt").readText()
        val restoreSource = projectFile("src/main/java/io/legado/app/help/storage/Restore.kt").readText()

        assertTrue(backupSource.contains("copyFileAtomically("))
        assertFalse(backupSource.contains("DocumentFile.fromTreeUri(context, uri)!!"))

        assertTrue(restoreSource.contains("FileUtils.delete(Backup.backupPath)"))
        assertFalse(restoreSource.contains("if (lanTransfer) FileUtils.delete(restorePath)"))
        assertTrue(restoreSource.contains("FileUtils.delete(restorePath)"))
        assertFalse(restoreSource.contains("DocumentFile.fromSingleUri(context, uri)!!"))
        assertFalse(restoreSource.contains("File(uri.path!!)"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
