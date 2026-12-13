package io.legado.app.ui.book.read.page

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PageDelegateDestroyContractTest {

    @Test
    fun `page delegate teardown is idempotent and invoked once per lifecycle`() {
        val pageDelegate = readRepoFile(
            "app/src/main/java/io/legado/app/ui/book/read/page/delegate/PageDelegate.kt"
        )
        assertTrue(pageDelegate.contains("if (destroyed) return"))
        assertTrue(pageDelegate.contains("destroyed = true"))
        assertTrue(pageDelegate.contains("protected open fun onDestroy()"))

        val readView = readRepoFile(
            "app/src/main/java/io/legado/app/ui/book/read/page/ReadView.kt"
        )
        val setter = readView
            .substringAfter("var pageDelegate: PageDelegate? = null")
            .substringBefore("override var isScroll")
        assertTrue(setter.contains("field?.destroy()"))
        assertFalse(setter.contains("field?.onDestroy()"))

        val onDestroySection = readView
            .substringAfter("fun onDestroy() {")
            .substringBefore("\n    }")
        assertFalse(onDestroySection.contains("pageDelegate?.onDestroy()"))
        assertTrue(onDestroySection.contains("pageDelegate = null"))

        val scrollDelegate = readRepoFile(
            "app/src/main/java/io/legado/app/ui/book/read/page/delegate/ScrollPageDelegate.kt"
        )
        assertTrue(scrollDelegate.contains("runCatching { mVelocity.recycle() }"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .map { File(it, relativePath) }
            .first { File(it.parentFile, ".").exists() && it.isFile }
            .readText()
            .replace("\r\n", "\n")
    }
}
