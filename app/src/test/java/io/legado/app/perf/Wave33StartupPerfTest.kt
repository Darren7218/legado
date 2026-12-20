package io.legado.app.perf

import io.legado.app.constant.AppPattern
import io.legado.app.model.computeProportionalCacheBudget
import io.legado.app.ui.book.read.page.provider.countReadableChars
import io.legado.app.utils.calculatePowerOfTwoSampleSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave33StartupPerfTest {

    private fun readSource(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `computeProportionalCacheBudget respects heap divisor floor and hard cap`() {
        val m = 1024 * 1024
        // 192 MB heap / 6 = 32 MB, capped below configured 50 MB
        assertEquals(32 * m, computeProportionalCacheBudget(192L * m, 50 * m, 6, 8 * m, 128 * m))
        // 512 MB heap / 6 = ~85 MB, configured 50 MB wins
        assertEquals(50 * m, computeProportionalCacheBudget(512L * m, 50 * m, 6, 8 * m, 128 * m))
        // 2 GB heap / 6 > 128 MB, hard cap wins
        assertEquals(128 * m, computeProportionalCacheBudget(2048L * m, 512 * m, 6, 8 * m, 128 * m))
        // Tiny heap floors to minBytes
        assertEquals(8 * m, computeProportionalCacheBudget(16L * m, 50 * m, 6, 8 * m, 128 * m))
    }

    @Test
    fun `calculatePowerOfTwoSampleSize downsamples large images safely`() {
        assertEquals(1, calculatePowerOfTwoSampleSize(400, 300, 500, 500))
        assertEquals(1, calculatePowerOfTwoSampleSize(0, 0, 500, 500))
        assertEquals(4, calculatePowerOfTwoSampleSize(2000, 1600, 500, 400))
        assertEquals(8, calculatePowerOfTwoSampleSize(4000, 4000, 500, 500))
    }

    @Test
    fun `countReadableChars matches legacy noWordCountRegex length`() {
        val samples = listOf(
            "",
            "   \t\n\r\u3000\u200B\u200C\u200D\u200E\u200F\uFEFF",
            "  第一章　开始\n\u200B你好，世界！\uFEFF  ",
            "Hello\tWorld 123\u200D!",
        )
        samples.forEach { sample ->
            val expected = sample.replace(AppPattern.noWordCountRegex, "").length
            assertEquals("Mismatch for: $sample", expected, countReadableChars(sample))
        }
    }

    @Test
    fun `startup and hot-path contracts hold`() {
        val provider = readSource("io/legado/app/api/ReaderProvider.kt")
        assertFalse(provider.contains("ShortCuts.buildShortCuts"))

        val main = readSource("io/legado/app/ui/main/MainActivity.kt")
        assertFalse(main.contains("offscreenPageLimit = 3"))
        assertTrue(main.contains("withContext(IO)"))

        val cover = readSource("io/legado/app/ui/widget/image/CoverImageView.kt")
        assertFalse(cover.contains("CoroutineScope(Dispatchers.Default).launch"))
        assertTrue(cover.contains("value.allocationByteCount"))
        assertTrue(cover.contains("cachedDrawKey"))

        val convert = readSource("io/legado/app/utils/ConvertExtensions.kt")
        assertFalse(convert.contains("options.outWidth = width"))
        assertTrue(convert.contains("options.inJustDecodeBounds = true"))
    }
}
