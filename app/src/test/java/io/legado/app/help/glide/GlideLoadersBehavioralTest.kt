package io.legado.app.help.glide

import android.text.TextUtils
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mockStatic
import java.io.File
import java.io.InputStream

class GlideLoadersBehavioralTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `FilePathLoader delivers existing file and fails on missing or directory`() {
        val loader = FilePathLoader()
        assertTrue(loader.handles("/any/path"))
        val realFile = tempFolder.newFile("cover.png")
        realFile.writeBytes(byteArrayOf(1, 2, 3))

        var ready: File? = null
        var failure: Exception? = null
        val loadData = loader.buildLoadData(realFile.absolutePath, 100, 100, Options())
        assertNotNull(loadData)
        loadData!!.fetcher.loadData(Priority.NORMAL, object : DataFetcher.DataCallback<File> {
            override fun onDataReady(data: File?) { ready = data }
            override fun onLoadFailed(e: Exception) { failure = e }
        })
        assertEquals(realFile.absolutePath, ready?.absolutePath)
        assertNull(failure)
        assertEquals(File::class.java, loadData.fetcher.dataClass)
        assertEquals(DataSource.LOCAL, loadData.fetcher.dataSource)

        val dir = tempFolder.newFolder("not_a_file")
        for (bad in listOf(dir.absolutePath, File(tempFolder.root, "missing.png").absolutePath)) {
            var err: Exception? = null
            FilePathLoader.FilePathFetcher(bad).loadData(
                Priority.NORMAL,
                object : DataFetcher.DataCallback<File> {
                    override fun onDataReady(data: File?) = Unit
                    override fun onLoadFailed(e: Exception) { err = e }
                }
            )
            assertNotNull("Expected failure for $bad", err)
        }
    }

    @Test
    fun `LegadoDataUrlLoader filters schemes respects mangaOption and cancels fetcher cleanly`() {
        val loader = LegadoDataUrlLoader()
        assertTrue(loader.handles("data:image/png;base64,AAAA"))
        assertFalse(loader.handles("https://example.com/a.png"))

        mockStatic(TextUtils::class.java).use { textUtils ->
            textUtils.`when`<Boolean> { TextUtils.isEmpty(any()) }.thenAnswer { inv ->
                val value = inv.getArgument<CharSequence?>(0)
                value == null || value.isEmpty()
            }
            val disabled = Options().apply { set(OkHttpModelLoader.mangaOption, false) }
            assertNull(loader.buildLoadData("data:image/png;base64,AAAA", 10, 10, disabled))

            val enabled = Options().apply { set(OkHttpModelLoader.mangaOption, true) }
            val loadData = loader.buildLoadData("data:image/png;base64,AAAA", 10, 10, enabled)
            assertNotNull(loadData)
            assertEquals(InputStream::class.java, loadData!!.fetcher.dataClass)
            assertEquals(DataSource.LOCAL, loadData.fetcher.dataSource)
            loadData.fetcher.cancel()
            loadData.fetcher.cleanup()
        }
    }
}
