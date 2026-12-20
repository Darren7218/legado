package io.legado.app.model

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Size
import androidx.collection.LruCache
import io.legado.app.R
import io.legado.app.constant.AppLog.putDebug
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.isEpub
import io.legado.app.help.book.isMobi
import io.legado.app.help.book.isPdf
import io.legado.app.help.config.AppConfig
import io.legado.app.model.localBook.EpubFile
import io.legado.app.model.localBook.MobiFile
import io.legado.app.model.localBook.PdfFile
import io.legado.app.utils.BitmapUtils
import io.legado.app.utils.FileUtils
import io.legado.app.utils.SvgUtils
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

internal fun computeProportionalCacheBudget(
    maxMemoryBytes: Long,
    configuredBytes: Int,
    divisor: Int,
    minBytes: Int,
    hardCapBytes: Int,
): Int {
    val heapShare = (maxMemoryBytes / divisor.coerceAtLeast(1)).coerceAtLeast(minBytes.toLong())
        .coerceAtMost(hardCapBytes.toLong()).toInt()
    val configured = configuredBytes.coerceAtLeast(minBytes).coerceAtMost(hardCapBytes)
    return min(configured, heapShare)
}

object ImageProvider {

    private val localImageLocks = Array(64) { Mutex() }
    private val localDecodeLocks = Array(64) { Any() }

    private fun localImageLockFor(path: String): Mutex {
        val index = (path.hashCode() and Int.MAX_VALUE) % localImageLocks.size
        return localImageLocks[index]
    }

    private fun localDecodeLockFor(path: String): Any {
        val index = (path.hashCode() and Int.MAX_VALUE) % localDecodeLocks.size
        return localDecodeLocks[index]
    }

    private val errorBitmap: Bitmap by lazy {
        BitmapFactory.decodeResource(appCtx.resources, R.drawable.image_loading_error)
    }

    /**
     * 缓存bitmap LruCache实现
     * filePath bitmap
     */
    private const val M = 1024 * 1024
    private const val MIN_CACHE_BYTES = 8 * M
    private const val MAX_CACHE_BYTES = 128 * M
    val cacheSize: Int
        get() {
            if (AppConfig.bitmapCacheSize !in 1..1024) {
                AppConfig.bitmapCacheSize = 50
            }
            return computeProportionalCacheBudget(
                maxMemoryBytes = Runtime.getRuntime().maxMemory(),
                configuredBytes = AppConfig.bitmapCacheSize * M,
                divisor = 6,
                minBytes = MIN_CACHE_BYTES,
                hardCapBytes = MAX_CACHE_BYTES,
            )
        }

    val bitmapLruCache = BitmapLruCache()

    class BitmapLruCache : LruCache<String, Bitmap>(cacheSize) {

        private var removeCount = 0

        val count get() = (putCount() + createCount() - evictionCount() - removeCount).coerceAtLeast(0)

        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.byteCount
        }

        override fun entryRemoved(
            evicted: Boolean,
            key: String,
            oldValue: Bitmap,
            newValue: Bitmap?
        ) {
            if (!evicted && newValue == null) {
                synchronized(this) {
                    removeCount++
                }
            }
            // Do not synchronously recycle() evicted Bitmaps here: ContentTextView /
            // ParagraphReadView / RenderNode may still hold a reference across frames.
        }

    }

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            bitmapLruCache.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            bitmapLruCache.trimToSize(bitmapLruCache.size() / 2)
        }
    }

    fun put(key: String, bitmap: Bitmap) {
        ensureLruCacheSize(bitmap)
        bitmapLruCache.put(key, bitmap)
    }

    fun get(key: String): Bitmap? {
        return bitmapLruCache[key]
    }

    fun remove(key: String): Bitmap? {
        return bitmapLruCache.remove(key)
    }

    fun clearImage(book: Book, src: String) {
        val path = BookHelp.getImage(book, src).absolutePath
        synchronized(localDecodeLockFor(path)) {
            BookHelp.delImage(book, src)
            bitmapLruCache.remove(path)
            BitmapUtils.removeImageSizeCache(path)
        }
    }

    internal fun replaceResources(book: Book, images: Collection<String>, replace: () -> Unit) {
        replace()
        images.forEach { src ->
            val path = BookHelp.getImage(book, src).absolutePath
            synchronized(localDecodeLockFor(path)) {
                bitmapLruCache.remove(path)
                BitmapUtils.removeImageSizeCache(path)
            }
        }
    }

    private fun getNotRecycled(key: String): Bitmap? {
        val bitmap = bitmapLruCache[key] ?: return null
        if (bitmap.isRecycled) {
            bitmapLruCache.remove(key)
            return null
        }
        return bitmap
    }

    private fun ensureLruCacheSize(bitmap: Bitmap) {
        val lruMaxSize = bitmapLruCache.maxSize()
        val lruSize = bitmapLruCache.size()
        val byteCount = bitmap.byteCount
        val hardBudget = computeProportionalCacheBudget(
            maxMemoryBytes = Runtime.getRuntime().maxMemory(),
            configuredBytes = MAX_CACHE_BYTES,
            divisor = 6,
            minBytes = MIN_CACHE_BYTES,
            hardCapBytes = MAX_CACHE_BYTES,
        )
        val size = if (byteCount > lruMaxSize) {
            min(hardBudget, (byteCount * 1.3).toInt())
        } else if (lruSize + byteCount > lruMaxSize && bitmapLruCache.count < 5) {
            min(hardBudget, (lruSize + byteCount * 1.3).toInt())
        } else {
            lruMaxSize
        }
        if (size > lruMaxSize) {
            bitmapLruCache.resize(size)
        }
    }

    /**
     *缓存网络图片和epub图片
     */
    suspend fun cacheImage(
        book: Book,
        src: String,
        bookSource: BookSource?
    ): File {
        return withContext(IO) {
            val vFile = BookHelp.getImage(book, src)
            if (!BookHelp.isImageExist(book, src)) {
                if (book.isEpub || book.isPdf || book.isMobi) {
                    localImageLockFor(vFile.absolutePath).withLock {
                        if (!BookHelp.isImageExist(book, src)) {
                            val inputStream = when {
                                book.isEpub -> EpubFile.getImage(book, src)
                                book.isPdf -> PdfFile.getImage(book, src)
                                else -> MobiFile.getImage(book, src)
                            }
                            inputStream?.use { input ->
                                val parent = vFile.parentFile
                                if (parent != null && !parent.exists()) {
                                    parent.mkdirs()
                                }
                                val tempFile = File(
                                    parent,
                                    "${vFile.name}.tmp.${System.nanoTime()}"
                                )
                                var committed = false
                                try {
                                    FileOutputStream(tempFile).use { output ->
                                        input.copyTo(output)
                                        output.flush()
                                    }
                                    if (tempFile.renameTo(vFile)) {
                                        committed = true
                                    } else {
                                        val fallback = FileUtils.createFileIfNotExist(vFile.absolutePath)
                                        tempFile.inputStream().use { srcIn ->
                                            FileOutputStream(fallback).use { out ->
                                                srcIn.copyTo(out)
                                            }
                                        }
                                        committed = true
                                    }
                                } finally {
                                    if (!committed || tempFile.exists()) {
                                        tempFile.delete()
                                    }
                                }
                            }
                        }
                    }
                } else {
                    BookHelp.saveImage(bookSource, book, src)
                }
            }
            return@withContext vFile
        }
    }

    /**
     *获取图片宽度高度信息
     */
    suspend fun getImageSize(
        book: Book,
        src: String,
        bookSource: BookSource?
    ): Size {
        val file = cacheImage(book, src, bookSource)
        BitmapUtils.getImageSize(file.absolutePath)?.let { return it }
        run {
            //svg size
            val size = SvgUtils.getSize(file.absolutePath)
            if (size != null) return size
            putDebug("ImageProvider: $src Unsupported image type")
            //file.delete() 重复下载
            return Size(errorBitmap.width, errorBitmap.height)
        }
    }

    /**
     *获取bitmap 使用LruCache缓存
     */
    fun getImage(
        book: Book,
        src: String,
        width: Int,
        height: Int? = null
    ): Bitmap {
        //src为空白时 可能被净化替换掉了 或者规则失效
        if (book.getUseReplaceRule() && src.isBlank()) {
            book.setUseReplaceRule(false)
            appCtx.toastOnUi(R.string.error_image_url_empty)
        }
        val vFile = BookHelp.getImage(book, src)
        val path = vFile.absolutePath
        synchronized(localDecodeLockFor(path)) {
            if (!vFile.exists()) return errorBitmap
            //epub文件提供图片链接是相对链接，同时阅读多个epub文件，缓存命中错误
            //bitmapLruCache的key同一改成缓存文件的路径
            val cacheBitmap = getNotRecycled(path)
            if (cacheBitmap != null) return cacheBitmap
            return kotlin.runCatching {
                val bitmap = BitmapUtils.decodeBitmap(path, width, height)
                    ?: SvgUtils.createBitmap(path, width, height)
                    ?: throw NoStackTraceException(appCtx.getString(R.string.error_decode_bitmap))
                put(path, bitmap)
                bitmap
            }.onFailure {
                //错误图片占位,防止重复获取
                put(path, errorBitmap)
            }.getOrDefault(errorBitmap)
        }
    }

    fun clear() {
        bitmapLruCache.evictAll()
        BitmapUtils.clearImageSizeCache()
    }

}
