package io.legado.app.model.localBook

import io.legado.app.model.remote.RemoteBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileNotFoundException
import java.util.concurrent.CancellationException

class LocalBookAndConfigBoundsTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `resolveLocalBookOutputFile accepts nested path and rejects traversal`() {
        val root = tempFolder.newFolder("books")
        val ok = resolveLocalBookOutputFile(root, "sub/novel.epub")
        assertTrue(ok.canonicalPath.startsWith(root.canonicalPath))

        val traversal = runCatching {
            resolveLocalBookOutputFile(root, "../escape.txt")
        }
        assertTrue(traversal.isFailure)
        assertTrue(traversal.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `isMissingLocalBookFile handles security cancellation content and local errors`() {
        assertFalse(isMissingLocalBookFile(isContentUri = true, localFileExists = false, error = SecurityException()))
        assertFalse(isMissingLocalBookFile(isContentUri = false, localFileExists = false, error = CancellationException()))
        assertTrue(isMissingLocalBookFile(isContentUri = true, localFileExists = true, error = FileNotFoundException()))
        assertTrue(
            isMissingLocalBookFile(
                isContentUri = true,
                localFileExists = true,
                error = IllegalArgumentException("wrapped java.io.FileNotFoundException"),
            )
        )
        assertTrue(isMissingLocalBookFile(isContentUri = false, localFileExists = false, error = RuntimeException()))
        assertFalse(isMissingLocalBookFile(isContentUri = false, localFileExists = true, error = RuntimeException()))
    }

    @Test
    fun `findExactRemoteBook skips directories and matches exact filename`() {
        val items = listOf(
            RemoteBook(filename = "book.txt", path = "/dir/book.txt", size = 0L, lastModify = 0L, contentType = "folder"),
            RemoteBook(filename = "other.txt", path = "/other.txt", size = 10L, lastModify = 1L, contentType = "txt"),
            RemoteBook(filename = "book.txt", path = "/book.txt", size = 20L, lastModify = 2L, contentType = "txt"),
        )
        val hit = findExactRemoteBook(items, "book.txt")
        assertEquals("/book.txt", hit?.path)
        assertNull(findExactRemoteBook(items, "missing.txt"))
    }
}
