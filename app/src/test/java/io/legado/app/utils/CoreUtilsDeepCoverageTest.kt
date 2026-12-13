package io.legado.app.utils

import io.legado.app.utils.compress.ZipUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoreUtilsDeepCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fileUtils_createsCopiesMovesListsAndDeletesSafely() {
        val root = tempFolder.newFolder("fu")
        val subFile = FileUtils.createFileIfNotExist(root, "nested", "note.txt")
        assertTrue(subFile.exists())
        FileUtils.writeText(subFile.absolutePath, "Hello Legado")
        assertEquals("Hello Legado", FileUtils.readText(subFile.absolutePath))

        FileUtils.createFolderIfNotExist(root, "copy")
        val copiedPath = FileUtils.getPath(root, "copy", "note_copy.txt")
        assertTrue(FileUtils.copy(subFile.absolutePath, copiedPath))
        assertEquals("Hello Legado", File(copiedPath).readText())

        val movedPath = FileUtils.getPath(root, "copy", "note_moved.txt")
        assertTrue(FileUtils.move(copiedPath, movedPath))
        assertFalse(File(copiedPath).exists())
        assertTrue(File(movedPath).exists())

        val listed = FileUtils.listDirsAndFiles(root.absolutePath)
        assertTrue(listed?.any { it.isDirectory && it.name == "nested" } == true)
        assertEquals("note_moved", FileUtils.getNameExcludeExtension(movedPath))

        assertTrue(FileUtils.delete(root, deleteRootDir = true))
        assertFalse(root.exists())
    }

    @Test
    fun stringUtilsAndEncoderUtils_roundTripCompressionBase64WordCountAndFullHalf() {
        val sample = "Repeatable StringUtils GZIP payload 中文测试! ".repeat(20)
        val compressed = StringUtils.compress(sample).getOrThrow()
        assertFalse(compressed.isEmpty())
        assertEquals(sample, StringUtils.unCompress(compressed).getOrThrow())
        assertEquals("", StringUtils.compress("").getOrThrow())

        assertEquals("12345", StringUtils.fullToHalf("１２３４５"))
        assertEquals("１２３", StringUtils.halfToFull("123"))
        assertTrue(StringUtils.isContainNumber("ch123"))
        assertTrue(StringUtils.isNumeric("98765"))
        assertFalse(StringUtils.isNumeric("12a"))
        assertEquals("Hello", StringUtils.toFirstCapital("hello"))
        assertTrue(StringUtils.repeat("ab", 3) == "ababab")
        assertEquals("abc", StringUtils.trim("　 abc 　"))
        assertEquals("1.2万字", StringUtils.wordCountFormat(12000))
        assertEquals("1234字", StringUtils.wordCountFormat(1234))
        assertEquals("", StringUtils.wordCountFormat(0))
        assertEquals(123, StringUtils.stringToInt("一百二十三"))

        val raw = "Hello + / = Test".toByteArray()
        val encodedDefault = EncoderUtils.base64Encode(raw, 0)
        assertArrayEquals(raw, EncoderUtils.base64DecodeToByteArray(encodedDefault, 0))
        val encodedUrl = EncoderUtils.base64Encode(raw, 8 or 1 or 2)
        assertFalse(encodedUrl.contains("+"))
        assertFalse(encodedUrl.contains("/"))
        assertFalse(encodedUrl.contains("="))
        assertArrayEquals(raw, EncoderUtils.base64DecodeToByteArray(encodedUrl, 8 or 1 or 2))
        assertEquals("Hello", EncoderUtils.base64Decode(EncoderUtils.base64Encode("Hello")))
        assertEquals("A%20B%u4e2d", EncoderUtils.escape("A B中"))
    }

    @Test
    fun zipUtils_zipsUnzipsListsPathsAndHandlesGzipByteArray() {
        val srcDir = tempFolder.newFolder("zipSrc")
        val f1 = File(srcDir, "a.txt").apply { writeText("content-a") }
        val nested = File(srcDir, "sub").apply { mkdirs() }
        File(nested, "b.txt").writeText("content-b")

        val zipFile = tempFolder.newFile("bundle.zip")
        assertTrue(ZipUtils.zipFiles(listOf(f1, nested), zipFile))

        val paths = ZipUtils.getFilesPath(zipFile)
        assertTrue(paths?.any { it.endsWith("a.txt") } == true)
        assertTrue(paths?.any { it.endsWith("b.txt") } == true)

        val outDir = tempFolder.newFolder("unzipOut")
        val extracted = ZipUtils.unZipToPath(zipFile, outDir)
        assertTrue(extracted.any { it.name == "a.txt" && it.readText() == "content-a" })
        assertTrue(extracted.any { it.name == "b.txt" && it.readText() == "content-b" })

        val payload = "zip-byte-array".toByteArray()
        assertTrue(ZipUtils.gzipByteArray(payload).isNotEmpty())
        assertTrue(ZipUtils.zipByteArray(payload, "entry.txt").isNotEmpty())
    }

    @Test
    fun networkUtilsTimeUtilsChineseAndRegexReplace_coverCoreBranches() {
        assertEquals("https://example.com/a/b.html", NetworkUtils.getAbsoluteURL("https://example.com/a/c.html", "b.html"))
        assertEquals("https://example.com", NetworkUtils.getBaseUrl("https://example.com/path/to?q=1"))
        assertEquals("127.0.0.1", NetworkUtils.getSubDomain("http://127.0.0.1:8080/p"))
        assertTrue(NetworkUtils.getSubDomain("https://sub.example.com/p").isNotEmpty())
        assertEquals("sub.example.com", NetworkUtils.getDomain("https://sub.example.com/p"))
        assertTrue(NetworkUtils.isIPAddress("127.0.0.1"))
        assertTrue(NetworkUtils.isIPAddress("2001:db8::1"))
        assertFalse(NetworkUtils.isIPAddress("not.an.ip"))
        assertTrue(NetworkUtils.encodedQuery("a=1&b=hello%20world"))
        assertFalse(NetworkUtils.encodedQuery("a=hello world"))
        assertNull(NetworkUtils.getBaseUrl("not a url"))

        assertEquals("01:05", 65_000.toDurationTime())
        assertEquals("1:01:05", 3_665_000.toDurationTime())
        assertTrue((System.currentTimeMillis() - 5_000L).toTimeAgo().contains("秒前"))
        assertTrue((System.currentTimeMillis() + 7_200_000L).toTimeAgo().contains("后"))

        val replaced = "hello 123 world 456".replace("num-strip", Regex("\\d+"), "#", timeout = 2_000L)
        assertEquals("hello # world #", replaced)

        assertTrue(ChineseUtils.s2t("图书馆").isNotEmpty())
        assertTrue(ChineseUtils.t2s("圖書館").isNotEmpty())
    }
}
