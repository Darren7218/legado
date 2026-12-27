package io.legado.app.api.controller

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import com.bumptech.glide.Glide
import io.legado.app.api.ReturnData
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.data.entities.BookSource
import io.legado.app.help.AppWebDav
import io.legado.app.help.CacheManager
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.isEpub
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isMobi
import io.legado.app.help.book.isPdf
import io.legado.app.help.book.update
import io.legado.app.help.config.AppConfig
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.http.okHttpClient
import io.legado.app.lib.cronet.CronetInterceptor
import io.legado.app.model.BookCover
import io.legado.app.model.ImageProvider
import io.legado.app.model.ReadBook
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.app.utils.cnCompare
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.printOnDebug
import io.legado.app.utils.stackTraceStr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import splitties.init.appCtx
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit

private val windowsDrivePrefix = Regex("^[A-Za-z]:")

internal fun requireSafeUploadedBookFileName(fileName: String): String {
    val isUnsafe = fileName.isBlank() ||
            fileName == "." ||
            fileName == ".." ||
            fileName.indexOfAny(charArrayOf('/', '\\')) >= 0 ||
            windowsDrivePrefix.containsMatchIn(fileName) ||
            fileName.any { Character.isISOControl(it) }
    require(!isUnsafe) { "Invalid uploaded book file name" }
    return fileName
}

internal fun isAllowedCoverPath(
    coverPath: String?,
    knownCoverPaths: Collection<String>,
): Boolean {
    val candidate = coverPath?.trim()
    if (candidate.isNullOrEmpty()) return false
    return candidate in knownCoverPaths
}

object BookController {

    private data class ImageContext(
        val bookUrl: String,
        val book: Book,
        val bookSource: BookSource?,
        val cachedAt: Long = System.currentTimeMillis(),
    )

    private const val IMAGE_CONTEXT_TTL_MS = 60_000L
    private const val WEB_REQUEST_TIMEOUT_MS = 30_000L

    @Volatile
    private var cachedImageContext: ImageContext? = null
    private val defaultCoverCache by lazy { WeakHashMap<Drawable, Bitmap>() }

    /**
     * 书架所有书籍
     */
    val bookshelf: ReturnData
        get() {
            val books = appDb.bookDao.all
            val returnData = ReturnData()
            return if (books.isEmpty()) {
                returnData.setErrorMsg("还没有添加小说")
            } else {
                val data = when (AppConfig.bookshelfSort) {
                    1 -> books.sortedByDescending { it.latestChapterTime }
                    2 -> books.sortedWith { o1, o2 ->
                        o1.name.cnCompare(o2.name)
                    }

                    3 -> books.sortedBy { it.order }
                    else -> books.sortedByDescending { it.durChapterTime }
                }
                returnData.setData(data)
            }
        }

    /**
     * 获取封面
     */
    fun getCover(parameters: Map<String, List<String>>): ReturnData {
        val returnData = ReturnData()
        val coverPath = parameters["path"]?.firstOrNull()
        val knownCovers = appDb.bookDao.getAllCoverPaths().flatMapTo(HashSet()) {
            listOfNotNull(it.coverUrl, it.customCoverUrl, it.persistedCoverUrl)
        }
        return try {
            if (!isAllowedCoverPath(coverPath, knownCovers)) {
                return returnData.setData(getDefaultCoverBitmap())
            }
            val ftBitmap = ImageLoader.loadBitmap(appCtx, coverPath)
                .override(84, 112)
                .centerCrop()
                .submit()
            val bitmap = try {
                val loaded = ftBitmap.get(3, TimeUnit.SECONDS)
                loaded.copy(loaded.config ?: Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Bitmap copy failed")
            } finally {
                Glide.with(appCtx).clear(ftBitmap)
            }
            returnData.setData(bitmap)
        } catch (e: Exception) {
            try {
                returnData.setData(getDefaultCoverBitmap())
            } catch (e: Exception) {
                returnData.setErrorMsg(e.localizedMessage ?: "getCover error")
            }
        }
    }

    private fun getDefaultCoverBitmap(): Bitmap = synchronized(defaultCoverCache) {
        defaultCoverCache.getOrPut(BookCover.defaultDrawable) {
            val target = Glide.with(appCtx)
                .asBitmap()
                .load(BookCover.defaultDrawable.toBitmap())
                .override(84, 112)
                .centerCrop()
                .submit()
            try {
                val loaded = target.get()
                loaded.copy(loaded.config ?: Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Bitmap copy failed")
            } finally {
                Glide.with(appCtx).clear(target)
            }
        }
    }

    /**
     * 获取正文图片
     */
    fun getImg(parameters: Map<String, List<String>>): ReturnData {
        val returnData = ReturnData()
        val bookUrl = parameters["url"]?.firstOrNull()
        if (bookUrl.isNullOrBlank()) {
            return returnData.setErrorMsg("bookUrl为空")
        }
        val src = parameters["path"]?.firstOrNull()?.trim()
            ?: return returnData.setErrorMsg("图片链接为空")
        if (!isSafeWebImageSrc(src)) {
            return returnData.setErrorMsg("不支持的图片地址")
        }
        val width = parameters["width"]?.firstOrNull()?.toIntOrNull()?.coerceIn(1, 4096) ?: 640
        val cachedContext = cachedImageContext
        val now = System.currentTimeMillis()
        val imageContext = cachedContext?.takeIf { it.bookUrl == bookUrl }
            ?.takeIf { now - it.cachedAt < IMAGE_CONTEXT_TTL_MS }
            ?: appDb.bookDao.getBook(bookUrl)?.let { book ->
                val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
                ImageContext(bookUrl, book, bookSource, now).also {
                    cachedImageContext = it
                }
            } ?: return returnData.setErrorMsg("bookUrl不对")
        val isHttpImage = src.startsWith("http://", ignoreCase = true) ||
            src.startsWith("https://", ignoreCase = true)
        val isArchiveLocalBook = imageContext.book.isLocal &&
            (imageContext.book.isEpub || imageContext.book.isPdf || imageContext.book.isMobi)
        if (!isHttpImage && !isArchiveLocalBook) {
            return returnData.setErrorMsg("不支持的图片地址")
        }
        val bitmap = try {
            runBlocking {
                withTimeout(WEB_REQUEST_TIMEOUT_MS) {
                    if (isHttpImage) {
                        if (!BookHelp.isImageExist(imageContext.book, src)) {
                            val bytes = fetchSafeWebImageBytes(src)
                            BookHelp.writeImage(imageContext.book, src, bytes)
                        }
                    } else {
                        ImageProvider.cacheImage(imageContext.book, src, imageContext.bookSource)
                    }
                    ImageProvider.getImage(imageContext.book, src, width)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return returnData.setErrorMsg(e.localizedMessage ?: "获取图片失败")
        }
        return returnData.setData(bitmap)
    }

    /**
     * 更新目录
     */
    fun refreshToc(parameters: Map<String, List<String>>): ReturnData {
        val returnData = ReturnData()
        try {
            val bookUrl = parameters["url"]?.firstOrNull()
            if (bookUrl.isNullOrEmpty()) {
                return returnData.setErrorMsg("参数url不能为空，请指定书籍地址")
            }
            val book = appDb.bookDao.getBook(bookUrl)
                ?: return returnData.setErrorMsg("未在数据库找到对应书籍，请先添加")
            if (book.isLocal) {
                val toc = LocalBook.getChapterList(book)
                appDb.bookChapterDao.replaceByBook(book.bookUrl, toc)
                book.update()
                return returnData.setData(toc)
            } else {
                val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
                    ?: return returnData.setErrorMsg("未找到对应书源,请换源")
                val toc = runBlocking {
                    withTimeout(WEB_REQUEST_TIMEOUT_MS) {
                        if (book.tocUrl.isBlank()) {
                            WebBook.getBookInfoAwait(bookSource, book)
                        }
                        WebBook.getChapterListAwait(bookSource, book).getOrThrow()
                    }
                }
                appDb.bookChapterDao.replaceByBook(book.bookUrl, toc)
                book.update()
                return returnData.setData(toc)
            }
        } catch (e: Exception) {
            return returnData.setErrorMsg(e.localizedMessage ?: "refresh toc error")
        }
    }

    /**
     * 获取目录
     */
    fun getChapterList(parameters: Map<String, List<String>>): ReturnData {
        val bookUrl = parameters["url"]?.firstOrNull()
        val returnData = ReturnData()
        if (bookUrl.isNullOrEmpty()) {
            return returnData.setErrorMsg("参数url不能为空，请指定书籍地址")
        }
        val chapterList = appDb.bookChapterDao.getChapterList(bookUrl)
        if (chapterList.isEmpty()) {
            return refreshToc(parameters)
        }
        return returnData.setData(chapterList)
    }

    /**
     * 获取正文
     */
    fun getBookContent(parameters: Map<String, List<String>>): ReturnData {
        val bookUrl = parameters["url"]?.firstOrNull()
        val index = parameters["index"]?.firstOrNull()?.toIntOrNull()
        val returnData = ReturnData()
        if (bookUrl.isNullOrEmpty()) {
            return returnData.setErrorMsg("参数url不能为空，请指定书籍地址")
        }
        if (index == null || index < 0) {
            return returnData.setErrorMsg("参数index不能为空, 请指定目录序号")
        }
        val book = appDb.bookDao.getBook(bookUrl)
            ?: return returnData.setErrorMsg("未找到")
        val chapter = appDb.bookChapterDao.getChapter(bookUrl, index)
            ?: return returnData.setErrorMsg("未找到")
        var content: String? = BookHelp.getContent(book, chapter)
        if (content != null) {
            val contentProcessor = ContentProcessor.get(book.name, book.origin)
            content = runBlocking {
                contentProcessor.getContent(book, chapter, content, includeTitle = false)
                    .toString()
            }
            return returnData.setData(content)
        }
        val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
            ?: return returnData.setErrorMsg("未找到书源")
        try {
            content = runBlocking {
                withTimeout(WEB_REQUEST_TIMEOUT_MS) {
                    WebBook.getContentAwait(bookSource, book, chapter).let {
                        val contentProcessor = ContentProcessor.get(book.name, book.origin)
                        contentProcessor.getContent(book, chapter, it, includeTitle = false)
                            .toString()
                    }
                }
            }
            returnData.setData(content)
        } catch (e: Exception) {
            returnData.setErrorMsg(e.localizedMessage ?: "获取正文失败")
        }
        return returnData
    }

    /**
     * 保存书籍
     */
    suspend fun saveBook(postData: String?): ReturnData {
        val returnData = ReturnData()
        GSON.fromJsonObject<Book>(postData).getOrNull()?.let { book ->
            AppWebDav.uploadBookProgress(book)
            book.save()
            return returnData.setData("")
        }
        return returnData.setErrorMsg("格式不对")
    }

    /**
     * 删除书籍
     */
    fun deleteBook(postData: String?): ReturnData {
        val returnData = ReturnData()
        GSON.fromJsonObject<Book>(postData).getOrNull()?.let { book ->
            book.delete()
            if (cachedImageContext?.bookUrl == book.bookUrl) {
                cachedImageContext = null
            }
            return returnData.setData("")
        }
        return returnData.setErrorMsg("格式不对")
    }

    /**
     * 保存进度
     */
    suspend fun saveBookProgress(postData: String?): ReturnData {
        val returnData = ReturnData()
        GSON.fromJsonObject<BookProgress>(postData)
            .onFailure { it.printOnDebug() }
            .getOrNull()?.let { bookProgress ->
                appDb.bookDao.getBook(bookProgress.name, bookProgress.author)?.let { book ->
                    book.durChapterIndex = bookProgress.durChapterIndex
                    book.durChapterPos = bookProgress.durChapterPos
                    book.durChapterTitle = bookProgress.durChapterTitle
                    book.durChapterTime = bookProgress.durChapterTime
                    AppWebDav.uploadBookProgress(bookProgress) {
                        book.syncTime = System.currentTimeMillis()
                    }
                    book.update()
                    ReadBook.book?.let {
                        if (it.name == bookProgress.name &&
                            it.author == bookProgress.author
                        ) {
                            ReadBook.webBookProgress = bookProgress
                        }
                    }
                    return returnData.setData("")
                }
            }
        return returnData.setErrorMsg("格式不对")
    }

    /**
     * 添加本地书籍
     */
    fun addLocalBook(
        parameters: Map<String, List<String>>,
        files: Map<String, String>
    ): ReturnData {
        val returnData = ReturnData()
        val rawFileName = parameters["fileName"]?.firstOrNull()
            ?: return returnData.setErrorMsg("fileName 不能为空")
        val fileName = kotlin.runCatching {
            requireSafeUploadedBookFileName(rawFileName)
        }.getOrElse {
            return returnData.setErrorMsg("fileName 格式不正确")
        }
        val fileData = files["fileData"]
            ?: return returnData.setErrorMsg("fileData 不能为空")
        kotlin.runCatching {
            val uri = File(fileData).inputStream().use { LocalBook.saveBookFile(it, fileName) }
            LocalBook.importFile(uri)
        }.onFailure {
            return when (it) {
                is SecurityException -> returnData.setErrorMsg("需重新设置书籍保存位置!")
                else -> returnData.setErrorMsg("保存书籍错误\n${it.localizedMessage}")
            }
        }
        return returnData.setData(true)
    }

    /**
     * 保存web阅读界面配置
     */
    fun saveWebReadConfig(postData: String?): ReturnData {
        val returnData = ReturnData()
        postData?.let {
            CacheManager.put("webReadConfig", postData)
        } ?: CacheManager.delete("webReadConfig")
        return returnData.setData("")
    }

    /**
     * 获取web阅读界面配置
     */
    fun getWebReadConfig(): ReturnData {
        val returnData = ReturnData()
        val data = CacheManager.get("webReadConfig")
            ?: return returnData.setErrorMsg("没有配置")
        return returnData.setData(data)
    }

}

private const val MAX_WEB_IMAGE_BYTES = 32L * 1024 * 1024
private const val MAX_WEB_IMAGE_REDIRECTS = 5

internal fun isSafeWebImageSrc(rawSrc: String): Boolean {
    val trimmed = rawSrc.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("//")) return false
    val lower = trimmed.lowercase()
    if (lower.contains("@js:") || lower.contains("<js>") ||
        trimmed.contains("{{") || trimmed.contains(",{")
    ) {
        return false
    }
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return true
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        ?.takeIf { it.isNotEmpty() } ?: return false
    if (host == "localhost" || host.endsWith(".localhost") || host == "0.0.0.0") {
        return false
    }
    if (host.startsWith("127.") || host.startsWith("169.254.") ||
        host.startsWith("10.") || host.startsWith("192.168.") ||
        host == "::1" || host.startsWith("fe80:") ||
        (host.contains(':') && (host.startsWith("fc") || host.startsWith("fd")))
    ) {
        return false
    }
    val isHexOrDecimalIp = host.startsWith("0x") && host.length > 2 &&
        host.substring(2).all { it.isDigit() || it in 'a'..'f' }
    if (isHexOrDecimalIp) return false
    val isIpLiteral = host.all { it.isDigit() || it == '.' } || host.contains(':')
    if (isIpLiteral) {
        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        if (!isSafeResolvedAddress(addr)) return false
    }
    return true
}

internal fun isSafeResolvedAddress(addr: InetAddress): Boolean {
    if (addr.isLoopbackAddress || addr.isLinkLocalAddress ||
        addr.isAnyLocalAddress || addr.isSiteLocalAddress || addr.isMulticastAddress
    ) {
        return false
    }
    val bytes = addr.address
    if (bytes.size == 4) {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        // Block 0.0.0.0/8 ("this" network)
        if (b0 == 0) return false
        // Block CGNAT 100.64.0.0/10
        if (b0 == 100 && b1 in 64..127) return false
        // Block IETF protocol assignments 192.0.0.0/24
        if (b0 == 192 && b1 == 0 && b2 == 0) return false
        // Block benchmarking 198.18.0.0/15
        if (b0 == 198 && b1 in 18..19) return false
        // Block reserved 240.0.0.0/4 (includes broadcast)
        if (b0 >= 240) return false
    } else if (bytes.size == 16) {
        val b0 = bytes[0].toInt() and 0xFF
        // Block IPv6 ULA fc00::/7 (Java's isSiteLocalAddress only covers deprecated fec0::/10)
        if ((b0 and 0xFE) == 0xFC) return false
        // Block NAT64 well-known prefix 64:ff9b::/96
        if (b0 == 0x00 && (bytes[1].toInt() and 0xFF) == 0x64 &&
            (bytes[2].toInt() and 0xFF) == 0xFF && (bytes[3].toInt() and 0xFF) == 0x9B &&
            (4..11).all { bytes[it].toInt() == 0 }
        ) {
            return false
        }
        // Block NAT64 local-use prefix 64:ff9b:1::/48
        if (b0 == 0x00 && (bytes[1].toInt() and 0xFF) == 0x64 &&
            (bytes[2].toInt() and 0xFF) == 0xFF && (bytes[3].toInt() and 0xFF) == 0x9B &&
            bytes[4].toInt() == 0 && (bytes[5].toInt() and 0xFF) == 0x01
        ) {
            return false
        }
        // Block IPv4-compatible IPv6 ::/96 (and ::/128)
        if ((0..11).all { bytes[it].toInt() == 0 }) return false
        // Block IPv4-translated IPv6 ::ffff:0:0:0/96
        if ((0..7).all { bytes[it].toInt() == 0 } &&
            (bytes[8].toInt() and 0xFF) == 0xFF &&
            (bytes[9].toInt() and 0xFF) == 0xFF &&
            bytes[10].toInt() == 0 && bytes[11].toInt() == 0
        ) {
            return false
        }
        // Block 6to4 2002::/16
        if (b0 == 0x20 && (bytes[1].toInt() and 0xFF) == 0x02) return false
        // Block Teredo 2001:0000::/32
        if (b0 == 0x20 && (bytes[1].toInt() and 0xFF) == 0x01 &&
            bytes[2].toInt() == 0 && bytes[3].toInt() == 0
        ) {
            return false
        }
    }
    return true
}

private fun fetchSafeWebImageBytes(rawUrl: String): ByteArray {
    var currentUrl = rawUrl.trim()
    repeat(MAX_WEB_IMAGE_REDIRECTS + 1) {
        if (!isSafeWebImageSrc(currentUrl)) {
            throw IOException("Blocked unsafe image URL")
        }
        val httpUrl = currentUrl.toHttpUrlOrNull()
            ?: throw IOException("Invalid image URL")
        val resolved = InetAddress.getAllByName(httpUrl.host)
        if (resolved.isEmpty() || resolved.any { !isSafeResolvedAddress(it) }) {
            throw IOException("Blocked non-public image host")
        }
        val pinnedDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname.equals(httpUrl.host, ignoreCase = true)) {
                    return resolved.toList()
                }
                return InetAddress.getAllByName(hostname).also { addrs ->
                    if (addrs.isEmpty() || addrs.any { !isSafeResolvedAddress(it) }) {
                        throw IOException("Blocked non-public DNS target")
                    }
                }.toList()
            }
        }
        val client = okHttpClient.newBuilder()
            .apply {
                interceptors().removeAll { it is CronetInterceptor }
            }
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(pinnedDns)
            .build()
        val request = Request.Builder().url(httpUrl).get().build()
        client.newCall(request).execute().use { response ->
            if (response.code in 300..399) {
                val location = response.header("Location")
                    ?: throw IOException("Redirect missing Location")
                val nextUrl = httpUrl.resolve(location)?.toString()
                    ?: throw IOException("Invalid redirect target")
                currentUrl = nextUrl
                return@repeat
            }
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${response.message}")
            }
            val body = response.body
            if (body.contentLength() > MAX_WEB_IMAGE_BYTES) {
                throw IOException("Image exceeds maximum size")
            }
            body.byteStream().use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_WEB_IMAGE_BYTES) {
                        throw IOException("Image exceeds maximum size")
                    }
                    out.write(buf, 0, read)
                }
                return out.toByteArray()
            }
        }
    }
    throw IOException("Too many image redirects")
}
