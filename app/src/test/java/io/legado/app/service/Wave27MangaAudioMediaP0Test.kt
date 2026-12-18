package io.legado.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave27MangaAudioMediaP0Test {

    private fun readSource(relPath: String): String {
        val candidates = listOf(File("src/main/java/$relPath"), File("app/src/main/java/$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `MangaAdapter fixes removeFooterView SparseArray crash and initializes mConfig`() {
        val src = readSource("io/legado/app/ui/book/manga/recyclerview/MangaAdapter.kt")
        assertTrue(src.contains("private var mConfig: MangaColorFilterConfig = MangaColorFilterConfig()"))
        assertTrue(src.contains("footerItems.removeAt(index)"))
        assertTrue(src.contains("notifyItemRemoved(getActualItemCount() + index)"))
        assertFalse(src.contains("notifyItemRemoved(getActualItemCount() + index - 2)"))
    }

    @Test
    fun `EpaperTransformation uses scanline buffer and erases pooled bitmap`() {
        val src = readSource("io/legado/app/ui/book/manga/entities/EpaperTransformation.kt")
        assertTrue(src.contains("resultBitmap.eraseColor(Color.WHITE)"))
        assertTrue(src.contains("val rowPixels = IntArray(outWidth)"))
        assertFalse(src.contains("IntArray(outWidth * outHeight)"))
    }

    @Test
    fun `MangaVH guards Glide callbacks against recycled ViewHolders and ReadManga dispatches on Main`() {
        val vh = readSource("io/legado/app/ui/book/manga/recyclerview/MangaVH.kt")
        assertTrue(vh.contains("if (mImage.tag != imageUrl) return false"))

        val readManga = readSource("io/legado/app/model/ReadManga.kt")
        assertTrue(readManga.contains("@Volatile\n    var curMangaChapter"))
        assertTrue(readManga.contains("withContext(Main) { mCallback?.loadFail(errorMsg) }"))
    }

    @Test
    fun `AudioPlayService and BaseReadAloudService fix focus gain and lazy teardown`() {
        val audio = readSource("io/legado/app/service/AudioPlayService.kt")
        assertTrue(audio.contains("if (exoPlayerDelegate.isInitialized())"))
        assertTrue(audio.contains("if (mediaSessionCompatDelegate.isInitialized())"))
        assertTrue(audio.contains("if (mFocusRequestDelegate.isInitialized())"))

        val readAloud = readSource("io/legado/app/service/BaseReadAloudService.kt")
        assertTrue(readAloud.contains("if (!requestFocus()) return"))
        assertTrue(readAloud.contains("if (isDestroyed) return@onGranted"))
    }

    @Test
    fun `HttpReadAloudService and VideoPlayService fix paused speed change, atomic wav, and destroy ordering`() {
        val httpTts = readSource("io/legado/app/service/HttpReadAloudService.kt")
        assertTrue(httpTts.contains("val wasPaused = pause"))
        assertTrue(httpTts.contains("if (wasPaused)"))
        assertTrue(httpTts.contains("exoPlayer.mediaItemCount == 0"))
        assertTrue(httpTts.contains("tempFile.renameTo(file)"))

        val video = readSource("io/legado/app/service/VideoPlayService.kt")
        assertTrue(video.contains("animator?.cancel()"))
        assertTrue(video.contains("VideoPlayService.pause = true"))
        val onDestroy = video.substringAfter("override fun onDestroy()")
        assertTrue(onDestroy.indexOf("VideoPlay.saveRead()") < onDestroy.indexOf("super.onDestroy()"))
    }
}
