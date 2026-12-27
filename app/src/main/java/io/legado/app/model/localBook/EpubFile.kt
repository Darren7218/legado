package io.legado.app.model.localBook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.BookHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.utils.FileUtils
import io.legado.app.utils.HtmlFormatter
import io.legado.app.utils.isXml
import io.legado.app.utils.printOnDebug
import me.ag2s.epublib.domain.EpubBook
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.TOCReference
import me.ag2s.epublib.epub.EpubReader
import me.ag2s.epublib.util.zip.AndroidZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.select.Elements
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.charset.Charset

private val EPUB_URI_HEX_CHARS =
    charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')

private fun hexDigitValue(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
}

private fun isValidPercentTriple(s: String, index: Int): Boolean {
    return index + 2 < s.length &&
        s[index] == '%' &&
        hexDigitValue(s[index + 1]) >= 0 &&
        hexDigitValue(s[index + 2]) >= 0
}

private fun isSafeEpubUriChar(c: Char): Boolean {
    return c in 'a'..'z' ||
        c in 'A'..'Z' ||
        c in '0'..'9' ||
        c in "/.-_~+:@!$&'()*+,;="
}

internal fun decodeEpubHref(href: String): String {
    if (!href.contains('%')) return href
    val out = StringBuilder(href.length)
    val bytes = ArrayList<Byte>()
    var i = 0
    while (i < href.length) {
        if (isValidPercentTriple(href, i)) {
            val hi = hexDigitValue(href[i + 1])
            val lo = hexDigitValue(href[i + 2])
            bytes.add(((hi shl 4) or lo).toByte())
            i += 3
        } else {
            if (bytes.isNotEmpty()) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.clear()
            }
            out.append(href[i])
            i++
        }
    }
    if (bytes.isNotEmpty()) {
        out.append(String(bytes.toByteArray(), Charsets.UTF_8))
    }
    return out.toString()
}

private fun encodePathForEpubUri(raw: String): String {
    val sb = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c == '%' && isValidPercentTriple(raw, i)) {
            sb.append(raw, i, i + 3)
            i += 3
            continue
        }
        if (isSafeEpubUriChar(c)) {
            sb.append(c)
            i++
            continue
        }
        val charCount = if (Character.isHighSurrogate(c) && i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
            2
        } else {
            1
        }
        val utf8Bytes = raw.substring(i, i + charCount).toByteArray(Charsets.UTF_8)
        for (b in utf8Bytes) {
            val unsigned = b.toInt() and 0xFF
            sb.append('%')
            sb.append(EPUB_URI_HEX_CHARS[unsigned ushr 4])
            sb.append(EPUB_URI_HEX_CHARS[unsigned and 0x0F])
        }
        i += charCount
    }
    return sb.toString()
}

internal fun resolveEpubImageHref(pageHref: String, rawSrc: String): String {
    val src = rawSrc.trim()
    if (src.isEmpty()) return ""
    val lowerSrc = src.lowercase()
    if (lowerSrc.startsWith("data:") || lowerSrc.startsWith("http://") || lowerSrc.startsWith("https://")) {
        return src
    }
    val normalizedPage = pageHref.replace('\\', '/')
    val normalizedSrc = src.replace('\\', '/')
    return runCatching {
        val resolved = URI(encodePathForEpubUri(normalizedPage))
            .resolve(encodePathForEpubUri(normalizedSrc))
            .toString()
        decodeEpubHref(resolved)
    }.getOrElse {
        decodeEpubHref(normalizedSrc)
    }
}

class EpubFile(var book: Book) : AutoCloseable {

    companion object : BaseLocalBookParse {
        private val cache = CloseableCache<EpubFile>()

        @Synchronized
        private fun getEFile(book: Book): EpubFile {
            return cache.getOrCreate(
                matches = { it.openedBookUrl == book.bookUrl },
                create = { EpubFile(book) },
            ).also { it.book = book }
        }

        @Synchronized
        override fun getChapterList(book: Book): ArrayList<BookChapter> {
            return getEFile(book).getChapterList()
        }

        @Synchronized
        fun getToc(book: Book): List<EpubTocNode> =
            epubTocNodes(getEFile(book).epubBook?.tableOfContents?.tocReferences.orEmpty())

        @Synchronized
        override fun getContent(book: Book, chapter: BookChapter): String? {
            return getEFile(book).getContent(chapter)
        }

        @Synchronized
        fun repairCachedContent(book: Book, chapter: BookChapter, content: String): String =
            getEFile(book).repairCachedContent(chapter, content)

        @Synchronized
        override fun getImage(
            book: Book,
            href: String
        ): InputStream? {
            return getEFile(book).getImage(href)
        }

        @Synchronized
        override fun upBookInfo(book: Book) {
            return getEFile(book).upBookInfo()
        }

        @Synchronized
        fun clear() {
            cache.clear()
        }

        @Synchronized
        fun clear(bookUrl: String) {
            cache.clearIf { it.openedBookUrl == bookUrl }
        }

        private val COVER_PAGE_REGEX = Regex("^(?:cover|bookcover|frontcover)(?:[_-]?\\d+)?\\.(?:x?html?)$")
        private const val MAX_EPUB_IMAGE_BYTES = 32L * 1024 * 1024
        private val XML_ENCODING_REGEX = Regex("<\\?xml[^>]*encoding=['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)

        internal fun detectResourceCharset(
            bytes: ByteArray,
            inputEncoding: String?,
            fallback: Charset = Charsets.UTF_8,
        ): Charset {
            if (bytes.size >= 3 &&
                (bytes[0].toInt() and 0xFF) == 0xEF &&
                (bytes[1].toInt() and 0xFF) == 0xBB &&
                (bytes[2].toInt() and 0xFF) == 0xBF
            ) {
                return Charsets.UTF_8
            }
            if (bytes.size >= 2) {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE
                if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE
            }
            val head = String(bytes, 0, bytes.size.coerceAtMost(256), Charsets.ISO_8859_1)
            val xmlEnc = XML_ENCODING_REGEX.find(head)?.groupValues?.getOrNull(1)
            if (!xmlEnc.isNullOrBlank()) {
                runCatching { Charset.forName(xmlEnc) }.getOrNull()?.let { return it }
            }
            val declared = inputEncoding?.takeIf { it.isNotBlank() }?.let {
                runCatching { Charset.forName(it) }.getOrNull()
            }
            return declared ?: fallback
        }
    }

    private val openedBookUrl = book.bookUrl

    private var mCharset: Charset = Charset.defaultCharset()

    /**
     *持有引用，避免被回收
     */
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var zipFile: AndroidZipFile? = null
    private var readingBoundaries: Map<String, BookChapter>? = null
    private val checkedContentCaches = HashSet<String>()
    private var epubBook: EpubBook? = null
        get() {
            if (field == null || fileDescriptor == null) {
                field = readEpub()
            }
            return field
        }
    private var epubBookContents: List<Resource>? = null
        get() {
            if (field == null || fileDescriptor == null) {
                field = epubBook?.contents
            }
            return field
        }

    init {
        upBookCover(true)
    }

    /**
     * 重写epub文件解析代码，直接读出压缩包文件生成Resources给epublib，这样的好处是可以逐一修改某些文件的格式错误
     */
    private fun readEpub(): EpubBook? {
        return kotlin.runCatching {
            close()
            BookHelp.getBookPFD(book)?.let { descriptor ->
                val openedZip = try {
                    AndroidZipFile(descriptor, book.originName)
                } catch (error: Throwable) {
                    descriptor.close()
                    throw error
                }
                fileDescriptor = descriptor
                zipFile = openedZip
                EpubReader().readEpubLazy(openedZip, "utf-8")
            }
        }.onFailure {
            close()
            AppLog.put("读取Epub文件失败\n${it.localizedMessage}", it)
            it.printOnDebug()
        }.getOrThrow()
    }

    private fun readingBoundary(chapter: BookChapter): BookChapter {
        if (readingBoundaries == null) getChapterList()
        return readingBoundaries?.get(chapter.url) ?: chapter
    }

    private fun repairCachedContent(chapter: BookChapter, content: String): String {
        val boundary = readingBoundary(chapter)
        if (!checkedContentCaches.add(chapter.url)) return content
        val changedBoundary = boundary.startFragmentId != chapter.startFragmentId ||
            boundary.endFragmentId != chapter.endFragmentId ||
            boundary.getVariable("nextUrl") != chapter.getVariable("nextUrl")
        val crossResourceFragment = !chapter.endFragmentId.isNullOrBlank() &&
            chapter.url.substringBeforeLast("#") != chapter.getVariable("nextUrl").substringBeforeLast("#")
        if (!changedBoundary && !crossResourceFragment) return content
        // Only replace an unchanged output of the old reader. A user's edited text wins.
        if (content != getContent(chapter, legacyBoundary = true)) return content
        return getContent(chapter) ?: content
    }

    private fun getContent(chapter: BookChapter, legacyBoundary: Boolean = false): String? {
        /*获取当前章节文本*/
        val contents = epubBookContents ?: return null
        val boundary = if (legacyBoundary) chapter else readingBoundary(chapter)
        val nextChapterFirstResourceHref = boundary.getVariable("nextUrl").substringBeforeLast("#")
        val currentChapterFirstResourceHref = chapter.url.substringBeforeLast("#")
        val isLastChapter = nextChapterFirstResourceHref.isBlank()
        val startFragmentId = boundary.startFragmentId
        val endFragmentId = boundary.endFragmentId
        val elements = Elements()
        var findChapterFirstSource = false
        val includeNextChapterResource = !endFragmentId.isNullOrBlank()
        /*一些书籍依靠href索引的resource会包含多个章节，需要依靠fragmentId来截取到当前章节的内容*/
        /*注:这里较大增加了内容加载的时间，所以首次获取内容后可存储到本地cache，减少重复加载*/
        for (res in contents) {
            if (!findChapterFirstSource) {
                if (currentChapterFirstResourceHref != res.href) continue
                findChapterFirstSource = true
                // 第一个xhtml文件
                elements.add(
                    getBody(res, startFragmentId,
                        endFragmentId.takeIf { legacyBoundary || currentChapterFirstResourceHref == nextChapterFirstResourceHref })
                )
                // 不是最后章节 且 已经遍历到下一章节的内容时停止
                if (!isLastChapter && res.href == nextChapterFirstResourceHref) break
                continue
            }
            if (nextChapterFirstResourceHref != res.href) {
                // 其余部分
                elements.add(getBody(res, null, null))
            } else {
                // 下一章节的第一个xhtml
                if (includeNextChapterResource) {
                    //有Fragment 则添加到上一章节
                    elements.add(getBody(res, null, endFragmentId))
                }
                break
            }
        }
        //title标签中的内容不需要显示在正文中，去除
        elements.select("title").remove()
        elements.select("[style*=display:none]").remove()
        elements.select("img[src=\"cover.jpeg\"]").forEachIndexed { i, it ->
            if (i > 0) it.remove()
        }
        elements.select("img").forEach {
            if (it.attributesSize() <= 1) {
                return@forEach
            }
            val src = it.attr("src")
            it.clearAttributes()
            it.attr("src", src)
        }
        val tag = Book.rubyTag
        if (book.getDelTag(tag)) {
            elements.select("rp, rt").remove()
        }
        val html = elements.outerHtml()
        return HtmlFormatter.formatKeepImg(html)
    }

    private fun getBody(res: Resource, startFragmentId: String?, endFragmentId: String?): Element {
        /**
         * <image width="1038" height="670" xlink:href="..."/>
         * ...titlepage.xhtml
         * 大多数epub文件的封面页都会带有cover，可以一定程度上解决封面读取问题
         */
        val fileName = res.href.substringAfterLast('/').lowercase()
        if (fileName == "titlepage.xhtml" || COVER_PAGE_REGEX.matches(fileName)) {
            return Jsoup.parseBodyFragment("<img src=\"cover.jpeg\" />")
        }

        // Jsoup可能会修复不规范的xhtml文件 解析处理后再获取
        val rawBodyHtml = readResourceText(res, mCharset)
        var bodyElement = Jsoup.parse(rawBodyHtml).body()
        bodyElement.children().run {
            select("script").remove()
            select("style").remove()
        }
        // 获取body对应的文本
        var bodyString = bodyElement.outerHtml()
        val originBodyString = bodyString
        /**
         * 某些xhtml文件 章节标题和内容不在一个节点或者不是兄弟节点
         * <div>
         *    <a class="mulu1>目录1</a>
         * </div>
         * <p>....</p>
         * <div>
         *    <a class="mulu2>目录2</a>
         * </div>
         * <p>....</p>
         * 先找到FragmentId对应的Element 然后直接截取之间的html
         */
        var startOffset = 0
        if (!startFragmentId.isNullOrBlank()) {
            bodyElement.getElementById(startFragmentId)?.outerHtml()?.let {
                val tagStart = it.substringBefore("\n")
                val idx = bodyString.indexOf(tagStart)
                if (idx >= 0) {
                    bodyString = bodyString.substring(idx)
                    startOffset = tagStart.length
                }
            }
        }
        if (!endFragmentId.isNullOrBlank() && endFragmentId != startFragmentId) {
            bodyElement.getElementById(endFragmentId)?.outerHtml()?.let {
                val tagStart = it.substringBefore("\n")
                val idx = bodyString.indexOf(tagStart, startIndex = startOffset.coerceAtMost(bodyString.length))
                if (idx >= 0) {
                    bodyString = bodyString.substring(0, idx)
                }
            }
        }
        //截取过再重新解析
        if (bodyString != originBodyString) {
            bodyElement = Jsoup.parse(bodyString).body()
        }
        /*选择去除正文中的H标签，部分书籍标题与阅读标题重复待优化*/
        val tag = Book.hTag
        if (book.getDelTag(tag)) {
            bodyElement.run {
                select("h1, h2, h3, h4, h5, h6").remove()
                //getElementsMatchingOwnText(chapter.title)?.remove()
            }
        }
        bodyElement.select("image").forEach {
            it.tagName("img", Parser.NamespaceHtml)
            val imageHref = it.attr("xlink:href").ifBlank { it.attr("href") }
            it.attr("src", imageHref)
        }
        bodyElement.select("img").forEach {
            val resolvedHref = resolveEpubImageHref(res.href, it.attr("src"))
            it.attr("src", resolvedHref)
        }
        return bodyElement
    }

    private fun readResourceText(res: Resource, fallback: Charset): String {
        return try {
            val bytes = res.data ?: return ""
            val resourceCharset = detectResourceCharset(bytes, res.inputEncoding, fallback)
            String(bytes, resourceCharset)
        } finally {
            if (res is me.ag2s.epublib.domain.LazyResource) {
                res.close()
            }
        }
    }

    private fun resolveResourceCharset(res: Resource, fallback: Charset): Charset {
        return try {
            val bytes = res.data
            if (bytes != null) {
                detectResourceCharset(bytes, res.inputEncoding, fallback)
            } else {
                res.inputEncoding?.takeIf { it.isNotBlank() }?.let {
                    runCatching { Charset.forName(it) }.getOrNull()
                } ?: fallback
            }
        } finally {
            if (res is me.ag2s.epublib.domain.LazyResource) {
                res.close()
            }
        }
    }

    private fun getImage(href: String): InputStream? {
        val resource = if (href == "cover.jpeg") {
            epubBook?.coverImage
        } else {
            val resources = epubBook?.resources ?: return null
            resources.getByHref(href) ?: decodeEpubHref(href).takeIf { it != href }?.let {
                resources.getByHref(it)
            }
        } ?: return null
        val bytes = resource.inputStream?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_EPUB_IMAGE_BYTES) {
                    throw IOException("EPUB image exceeds safe size limit")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        } ?: return null
        return java.io.ByteArrayInputStream(bytes)
    }

    private fun upBookCover(fastCheck: Boolean = false) {
        try {
            epubBook?.let {
                if (book.coverUrl.isNullOrEmpty()) {
                    book.coverUrl = LocalBook.getCoverPath(book)
                }
                val coverPath = book.coverUrl ?: return
                if (fastCheck && File(coverPath).exists()) {
                    return
                }
                /*部分书籍DRM处理后，封面获取异常，待优化*/
                val coverResource = it.coverImage
                val data = try {
                    coverResource?.data
                } finally {
                    coverResource?.close()
                }
                if (data != null && data.isNotEmpty() && data.size <= 32 * 1024 * 1024) {
                    val boundsOpts = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    BitmapFactory.decodeByteArray(data, 0, data.size, boundsOpts)
                    if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                        AppLog.putDebug("Epub: 封面尺寸无效. path: ${book.bookUrl}")
                        return
                    }
                    var sampleSize = 1
                    while (boundsOpts.outWidth / sampleSize > 1080 || boundsOpts.outHeight / sampleSize > 1080) {
                        sampleSize *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                    }
                    val cover = BitmapFactory.decodeByteArray(data, 0, data.size, decodeOpts)
                    if (cover == null) {
                        AppLog.putDebug("Epub: 封面解码失败. path: ${book.bookUrl}")
                        return
                    }
                    val coverFile = FileUtils.createFileIfNotExist(coverPath)
                    val saved = try {
                        FileOutputStream(coverFile).use { out ->
                            cover.compress(Bitmap.CompressFormat.JPEG, 90, out).also { ok ->
                                if (ok) out.flush()
                            }
                        }
                    } finally {
                        cover.recycle()
                    }
                    if (!saved) {
                        coverFile.delete()
                    }
                } else {
                    AppLog.putDebug("Epub: 封面获取为空. path: ${book.bookUrl}")
                }
            }
        } catch (e: OutOfMemoryError) {
            AppLog.put("加载书籍封面内存不足\n${e.localizedMessage}", e)
        } catch (e: Exception) {
            AppLog.put("加载书籍封面失败\n${e.localizedMessage}", e)
            e.printOnDebug()
        }
    }

    private fun upBookInfo() {
        if (epubBook == null) {
            cache.clearIf { it === this }
            book.intro = "书籍导入异常"
        } else {
            upBookCover()
            val metadata = epubBook!!.metadata
            book.name = metadata.firstTitle
            if (book.name.isEmpty()) {
                book.name = book.originName.replace(Regex("(?i)\\.epub$"), "")
            }

            if (metadata.authors.isNotEmpty()) {
                val author =
                    metadata.authors[0].toString().replace("^, |, $".toRegex(), "")
                book.author = author
            }
            if (metadata.descriptions.isNotEmpty()) {
                val desc = metadata.descriptions[0]
                book.intro = if (desc.isXml()) {
                    Jsoup.parse(metadata.descriptions[0]).text()
                } else {
                    desc
                }
            }
        }
    }

    private fun getChapterList(): ArrayList<BookChapter> {
        val chapterList = ArrayList<BookChapter>()
        epubBook?.let { eBook ->
            val refs = eBook.tableOfContents.tocReferences
            if (refs == null || refs.isEmpty()) {
                AppLog.putDebug("Epub: NCX file parse error, check the file: ${book.bookUrl}")
                val spineReferences = eBook.spine.spineReferences
                var i = 0
                val size = spineReferences.size
                while (i < size) {
                    val resource = spineReferences[i].resource
                    var title = resource.title.orEmpty()
                    if (title.isEmpty()) {
                        try {
                            val doc = Jsoup.parse(readResourceText(resource, mCharset))
                            val elements = doc.getElementsByTag("title")
                            if (elements.isNotEmpty()) {
                                title = elements[0].text()
                            }
                        } catch (e: IOException) {
                            e.printStackTrace()
                        }
                    }
                    val chapter = BookChapter()
                    chapter.index = i
                    chapter.bookUrl = book.bookUrl
                    chapter.url = resource.href
                    if (i == 0 && title.isEmpty()) {
                        chapter.title = "封面"
                    } else {
                        chapter.title = title
                    }
                    chapterList.lastOrNull()?.putVariable("nextUrl", chapter.url)
                    chapterList.add(chapter)
                    i++
                }
            } else {
                parseFirstPage(chapterList, refs)
                parseMenu(chapterList, refs)
            }
        }
        // Multiple navigation labels may point to the same content. Keep the established
        // reading identities, and link boundaries between actual, distinct resources only.
        val readingChapters = ArrayList(chapterList.distinctBy { it.url })
        readingChapters.forEachIndexed { index, chapter ->
            chapter.index = index
            val next = readingChapters.getOrNull(index + 1)
            chapter.endFragmentId = next?.startFragmentId
            chapter.putVariable("nextUrl", next?.url)
        }
        getWordCount(readingChapters, book)
        readingBoundaries = readingChapters.associate { it.url to it.copy() }
        return readingChapters
    }

    /*获取书籍起始页内容。部分书籍第一章之前存在封面，引言，扉页等内容*/
    /*tile获取不同书籍风格杂乱，格式化处理待优化*/
    private fun parseFirstPage(
        chapterList: ArrayList<BookChapter>,
        refs: List<TOCReference>?
    ) {
        val contents = epubBook?.contents
        if (epubBook == null || contents == null || refs == null) return
        val firstHref = epubTocNodes(refs).firstOrNull { it.href != null }?.href ?: return
        var i = 0
        while (i < contents.size) {
            val content = contents[i]
            if (!content.mediaType.toString().contains("htm")) {
                i++
                continue
            }
            /**
             * 检索到第一章href停止
             * completeHref可能有fragment(#id) 必须去除
             * fix https://github.com/gedoor/legado/issues/1932
             */
            if (firstHref.substringBeforeLast("#") == content.href) break
            val chapter = BookChapter()
            var title = content.title
            if (title.isNullOrEmpty()) {
                val titleResource = epubBook?.resources?.getByHref(content.href) ?: content
                val htmlText = readResourceText(titleResource, mCharset)
                val elements = htmlText.takeIf { it.isNotEmpty() }?.let {
                    Jsoup.parse(it).getElementsByTag("title")
                }
                title =
                    if (!elements.isNullOrEmpty() && elements[0].text().isNotBlank())
                        elements[0].text()
                    else
                        "--卷首--"
            }
            chapter.bookUrl = book.bookUrl
            chapter.title = title
            chapter.url = content.href
            chapter.startFragmentId =
                if (content.href.substringAfter("#") == content.href) null
                else content.href.substringAfter("#")

            chapterList.lastOrNull()?.endFragmentId = chapter.startFragmentId
            chapterList.lastOrNull()?.putVariable("nextUrl", chapter.url)
            chapterList.add(chapter)
            i++
        }
    }

    private fun parseMenu(
        chapterList: ArrayList<BookChapter>,
        refs: List<TOCReference>?,
    ) {
        refs?.forEach { ref ->
            if (ref.resource != null) {
                val chapter = BookChapter()
                chapter.bookUrl = book.bookUrl
                chapter.title = ref.title.orEmpty()
                chapter.url = ref.completeHref
                chapter.startFragmentId = ref.fragmentId
                chapter.isVolume = !ref.children.isNullOrEmpty()
                chapterList.add(chapter)
            }
            if (ref.children != null && ref.children.isNotEmpty()) {
                parseMenu(chapterList, ref.children)
            }
        }
    }


    override fun close() {
        readingBoundaries = null
        checkedContentCaches.clear()
        epubBookContents = null
        epubBook = null
        val openedZip = zipFile
        val descriptor = fileDescriptor
        zipFile = null
        fileDescriptor = null
        kotlin.runCatching {
            if (openedZip != null) {
                openedZip.close()
            } else {
                descriptor?.close()
            }
        }.onFailure {
            kotlin.runCatching { descriptor?.close() }
            it.printOnDebug()
        }
    }

    private fun getWordCount(list: ArrayList<BookChapter>, book: Book) {
        if (!AppConfig.tocCountWords) {
            return
        }
        val chapterList = appDb.bookChapterDao.getChapterList(book.bookUrl)
        if (chapterList.isNotEmpty()) {
            val map = chapterList.associateBy({ it.getFileName() }, { it.wordCount })
            for (bookChapter in list) {
                val wordCount = map[bookChapter.getFileName()]
                if (wordCount != null) {
                    bookChapter.wordCount = wordCount
                }
            }
        }
    }

}
