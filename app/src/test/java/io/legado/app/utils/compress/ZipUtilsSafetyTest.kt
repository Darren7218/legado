package io.legado.app.utils.compress

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipUtilsSafetyTest {

    @Test
    fun gzipByteArrayProducesValidCompleteGzipPayloads() {
        val payloads = listOf(
            ByteArray(0),
            "Legado GZIP round-trip".toByteArray(Charsets.UTF_8),
            ("阅读器测试中文内容 0123456789 ".repeat(400)).toByteArray(Charsets.UTF_8),
        )

        payloads.forEach { original ->
            val compressed = ZipUtils.gzipByteArray(original)
            val decompressed = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
            assertArrayEquals(original, decompressed)
        }
    }

    @Test
    fun getFilesNameReturnsAllFilesWhenFilterIsNullAndFiltersWhenProvided() {
        val bytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("folder/"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("folder/chapter1.txt"))
                zos.write("one".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("cover.jpg"))
                zos.write("img".toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        assertEquals(
            listOf("folder/chapter1.txt", "cover.jpg"),
            ZipUtils.getFilesName(ByteArrayInputStream(bytes)),
        )
        assertEquals(
            listOf("folder/chapter1.txt"),
            ZipUtils.getFilesName(ByteArrayInputStream(bytes)) { it.endsWith(".txt") },
        )
    }

    @Test
    fun getFilesPathAndGetCommentsHandleNullCommentsAndCloseZipDescriptors() {
        val tempDir = Files.createTempDirectory("legado-ziputils-test").toFile()
        try {
            val zipFile = File(tempDir, "archive.zip")
            ZipOutputStream(zipFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("a.txt"))
                zos.write("alpha".toByteArray())
                zos.closeEntry()

                val commented = ZipEntry("b.txt").apply { comment = "note-b" }
                zos.putNextEntry(commented)
                zos.write("beta".toByteArray())
                zos.closeEntry()
            }

            assertEquals(listOf("a.txt", "b.txt"), ZipUtils.getFilesPath(zipFile))
            assertEquals(listOf("", "note-b"), ZipUtils.getComments(zipFile))
            // If ZipFile leaked an open descriptor, Windows would block deleting the file.
            assertTrue(zipFile.delete())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun zipFilesRejectsBlankSourcePathsWithoutThrowingNpe() = runBlocking {
        val tempDir = Files.createTempDirectory("legado-zipfiles-blank").toFile()
        try {
            val destZip = File(tempDir, "out.zip")
            assertFalse(ZipUtils.zipFiles(listOf("   "), destZip.absolutePath, null))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
