package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileExtensionsBehavioralTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `isSameOrDescendantOf handles self children traversal and sibling prefix tricks`() {
        val root = tempFolder.newFolder("books")
        val child = File(root, "nested/ch1.txt")
        val siblingPrefix = tempFolder.newFolder("books_extra")
        val siblingChild = File(siblingPrefix, "ch1.txt")
        val traversalEscape = File(root, "../outside.txt")

        assertTrue(root.isSameOrDescendantOf(root))
        assertTrue(child.isSameOrDescendantOf(root))
        assertFalse(siblingPrefix.isSameOrDescendantOf(root))
        assertFalse(siblingChild.isSameOrDescendantOf(root))
        assertFalse(traversalEscape.isSameOrDescendantOf(root))
    }

    @Test
    fun `file and folder creation and replace preserve or reset state as contracted`() {
        val targetFile = tempFolder.root.getFile("dir", "sub", "book.txt")
        assertFalse(tempFolder.root.exists("dir", "sub", "book.txt"))

        targetFile.createFileIfNotExist()
        assertTrue(targetFile.exists())
        targetFile.outputStream(append = false).use { it.write("hello".toByteArray()) }
        targetFile.outputStream(append = true).use { it.write("-world".toByteArray()) }
        assertEquals("hello-world", targetFile.readText())

        // createFileIfNotExist keeps prior contents; createFileReplace wipes them
        targetFile.createFileIfNotExist()
        assertEquals("hello-world", targetFile.readText())
        targetFile.createFileReplace()
        assertTrue(targetFile.isFile)
        assertEquals(0L, targetFile.length())

        val folder = tempFolder.root.getFile("cache_dir")
        folder.createFolderIfNotExist()
        assertTrue(folder.isDirectory)
        File(folder, "stale.tmp").writeText("old")
        folder.createFolderIfNotExist()
        assertTrue(File(folder, "stale.tmp").exists())
        folder.createFolderReplace()
        assertTrue(folder.isDirectory)
        assertFalse(File(folder, "stale.tmp").exists())
    }

    @Test
    fun `checkWrite succeeds for writable directory and returns false when parent is a regular file`() {
        val writableDir = tempFolder.newFolder("writable_dir")
        assertTrue(writableDir.checkWrite())

        val regularFile = tempFolder.newFile("regular.dat")
        assertFalse(regularFile.checkWrite())

        val blockedChild = File(regularFile, "nested")
        assertFalse(blockedChild.checkWrite())
    }
}
