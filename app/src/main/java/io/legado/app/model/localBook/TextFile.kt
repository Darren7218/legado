package io.legado.app.model.localBook

import androidx.annotation.Keep
import com.script.ScriptBindings
import com.script.rhino.RhinoScriptEngine
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.TxtTocRule
import io.legado.app.exception.EmptyFileException
import io.legado.app.help.DefaultData
import io.legado.app.help.book.isLocalModified
import io.legado.app.help.config.AppConfig
import io.legado.app.utils.EncodingDetect
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.StringUtils
import io.legado.app.utils.Utf8BomUtils
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import kotlin.math.min

class TextFile(private var book: Book) {

    @Suppress("ConstPropertyName")
    companion object {
        private val padRegex = "^[\\n\\s]+".toRegex()
        const val spaceChars = "🫅🈳🏻"
        private const val txtBufferSize = 8 * 1024 * 1024
        private var textFile: TextFile? = null

        @Synchronized
        private fun getTextFile(book: Book): TextFile {
            val current = textFile
            if (current == null || current.book.bookUrl != book.bookUrl || book.isLocalModified()) {
                return TextFile(book).also { textFile = it }
            }
            current.book = book
            return current
        }

        @Synchronized
        @Throws(FileNotFoundException::class)
        fun getChapterList(book: Book): ArrayList<BookChapter> {
            return getTextFile(book).getChapterList()
        }

        @Synchronized
        @Throws(FileNotFoundException::class)
        fun getContent(book: Book, bookChapter: BookChapter): String {
            return getTextFile(book).getContent(bookChapter)
        }

        @Synchronized
        fun clear() {
            textFile = null
        }

    }

    private val blank: Byte = 0x0a

    //默认从文件中获取数据的长度
    private val bufferSize = 512000

    //没有标题的时候，每个章节的最大长度
    private val maxLengthWithNoToc = 10 * 1024

    //使用正则划分目录，每个章节的最大允许长度
    private val maxLengthWithToc = 102400

    private var charset: Charset = book.fileCharset()

    private var txtBuffer: ByteArray? = null
    private var bufferStart = -1L
    private var bufferEnd = -1L

    //选中更好的目录规则判断阈值
    private val overRuleCount = 2
    private val replaceBook = book.toReplaceBook()
    class MutableRef<String>(var value: String)
    private val lastVolumeTitle = MutableRef("")

    /**
     * 获取目录
     */
    @Throws(FileNotFoundException::class, SecurityException::class, EmptyFileException::class)
    fun getChapterList(): ArrayList<BookChapter> {
        val modified = book.isLocalModified()
        if (book.charset == null || book.tocUrl.isBlank() || modified) {
            LocalBook.getBookInputStream(book).use { bis ->
                val buffer = ByteArray(bufferSize)
                val length = bis.read(buffer)
                if (length == -1) throw EmptyFileException("Unexpected Empty Txt File")
                if (book.charset.isNullOrBlank() || modified) {
                    book.charset = EncodingDetect.getEncode(buffer.copyOf(length))
                }
                charset = book.fileCharset()
                if (book.tocUrl.isBlank() || modified) {
                    val blockContent = String(buffer, 0, length, charset)
                    val tocRule = getTocRule(blockContent)
                    book.tocUrl = tocRule?.let { it.rule + spaceChars + it.replacement } ?: ""
                }
            }
        }
        val (toc, wordCount) = analyze(book.tocUrl.split(spaceChars, limit = 2))
        book.wordCount = StringUtils.wordCountFormat(wordCount)
        toc.forEachIndexed { index, bookChapter ->
            bookChapter.index = index
            bookChapter.bookUrl = book.bookUrl
            bookChapter.url = MD5Utils.md5Encode16(book.originName + index + bookChapter.title)
        }
        getWordCount(toc, book)
        return toc
    }

    fun getContent(chapter: BookChapter): String {
        val start = chapter.start ?: return ""
        val end = chapter.end ?: return ""
        if (start < 0L || end <= start || end - start > Int.MAX_VALUE) {
            return ""
        }
        if (txtBuffer == null || start >= bufferEnd || end <= bufferStart) {
            LocalBook.getBookInputStream(book).use { bis ->
                val nextBufferStart = txtBufferSize.toLong() * (start / txtBufferSize.toLong())
                skipFully(bis, nextBufferStart)
                val loaded = readUpTo(bis, txtBufferSize)
                txtBuffer = loaded
                bufferStart = nextBufferStart
                bufferEnd = nextBufferStart + loaded.size
            }
        }

        val count = (end - start).toInt()
        val buffer = ByteArray(count)
        var actualLength = count
        val currentBuffer = txtBuffer
        if (currentBuffer == null || start < bufferStart || end > bufferEnd) {
            /** 章节内容在缓冲区交界处或超出缓冲区 */
            LocalBook.getBookInputStream(book).use { bis ->
                skipFully(bis, start)
                actualLength = readFully(bis, buffer)
            }
        } else {
            /** 章节内容在缓冲区内 */
            currentBuffer.copyInto(
                buffer,
                0,
                (start - bufferStart).toInt(),
                (end - bufferStart).toInt()
            )
        }
        if (actualLength <= 0) {
            return ""
        }
        return String(buffer, 0, actualLength, charset)
            .replace(padRegex, "　　")
    }

    /**
     * 按规则解析目录
     */
    private fun analyze(rr: List<String>): Pair<ArrayList<BookChapter>, Int> {
        if (rr.isEmpty() || rr[0].isEmpty()) {
            return analyze()
        }
        val pattern = try {
            rr[0].toPattern(Pattern.MULTILINE)
        } catch (_: java.util.regex.PatternSyntaxException) {
            return analyze()
        }
        val jsStr = rr.getOrNull(1)
        lastVolumeTitle.value = ""
        val toc = arrayListOf<BookChapter>()
        var bookWordCount = 0
        LocalBook.getBookInputStream(book).use { bis ->
            var blockContent: String
            //加载章节
            var curOffset: Long = 0
            //读取的长度
            var length: Int
            var lastChapterWordCount = 0
            val buffer = ByteArray(bufferSize)
            val head = readUpTo(bis, 3)
            head.copyInto(buffer)
            val resolvedCharset = resolveEffectiveCharset(charset, head)
            if (resolvedCharset != charset) {
                charset = resolvedCharset
                book.charset = resolvedCharset.name()
            }
            val effectiveByteLenCharset = when (charset) {
                Charsets.UTF_16 -> Charsets.UTF_16BE
                else -> charset
            }
            val bomBytes = stripTextBom(head, charset)
            var bufferStart = head.size - bomBytes
            if (bomBytes > 0) {
                buffer.copyInto(buffer, 0, bomBytes, head.size)
                curOffset = bomBytes.toLong()
            }
            //获取文件中的数据到buffer，直到没有数据为止
            while (true) {
                val bytesRead = bis.read(buffer, bufferStart, bufferSize - bufferStart)
                val totalBytes = bufferStart + if (bytesRead > 0) bytesRead else 0
                if (totalBytes <= 0) break
                val end = if (bytesRead > 0 && totalBytes == bufferSize) {
                    findSafeChunkEnd(buffer, totalBytes, charset, blank)
                } else {
                    totalBytes
                }
                //将数据转换成String, 不能超过length
                blockContent = String(buffer, 0, end, charset)
                buffer.copyInto(buffer, 0, end, totalBytes)
                bufferStart = totalBytes - end
                length = end
                //当前Block下使过的String的指针
                var seekPos = 0
                var blockByteOffset = curOffset
                //进行正则匹配
                val matcher: Matcher = pattern.matcher(blockContent)
                //如果存在相应章节
                while (matcher.find()) { //获取匹配到的字符在字符串中的起始位置
                    val chapterStart = matcher.start()
                    //获取章节内容
                    val chapterContent = blockContent.substring(seekPos, chapterStart)
                    val chapterContentLength = chapterContent.length
                    val chapterLength = chapterContent.toByteArray(effectiveByteLenCharset).size.toLong()
                    val titleLength = matcher.group().toByteArray(effectiveByteLenCharset).size.toLong()
                    val chapterEndOffset = blockByteOffset + chapterLength
                    val lastStart = toc.lastOrNull()?.start ?: curOffset
                    val lastChapter = toc.lastOrNull()
                    val lastTitle = lastChapter?.title
                    if (book.getSplitLongChapter() && chapterEndOffset - lastStart > maxLengthWithToc) {
                        //章节字数太多进行拆分
                        val title = replacement(
                            matcher.group(),
                            jsStr,
                            toc,
                            lastTitle,
                            chapterContentLength
                        ).takeIf { it.isNotEmpty() } ?: run {
                            seekPos += chapterContentLength + matcher.group().length
                            blockByteOffset += chapterLength + titleLength
                            continue
                        }
                        lastChapter?.let {
                            it.end = it.start
                            it.isVolume = true
                            lastVolumeTitle.value = it.title
                            it.tag = null
                        }
                        val (chapters, wordCount) = analyze(lastStart, chapterEndOffset)
                        lastTitle?.let {
                            chapters.forEachIndexed { index, bookChapter ->
                                bookChapter.title = "$lastTitle(${index + 1})"
                            }
                        }
                        toc.addAll(chapters)
                        bookWordCount += wordCount
                        //创建当前章节
                        val curChapter = BookChapter()
                        curChapter.title = title
                        curChapter.start = chapterEndOffset + titleLength
                        curChapter.end = curChapter.start
                        toc.add(curChapter)
                        lastChapterWordCount = 0
                    } else if (seekPos == 0 && (chapterStart != 0 || toc.isNotEmpty())) {
                        /**
                         * 如果 seekPos == 0 && chapterStart != 0 表示当前block处前面有一段内容
                         * 第一种情况一定是序章 第二种情况是上一个章节的内容
                         */
                        if (toc.isEmpty()) { //如果当前没有章节，那么就是序章
                            //加入简介
                            if (chapterContent.isNotBlank()) {
                                val title = replacement("前言", jsStr, toc)
                                if (title.isNotEmpty()) {
                                    //如果js把"前言"处理成空了，那么就不要前言,并且前言内容会全部放到简介里面去
                                    val qyChapter = BookChapter()
                                    qyChapter.title = title
                                    qyChapter.start = curOffset
                                    qyChapter.end = curOffset + chapterLength
                                    qyChapter.wordCount =
                                        StringUtils.wordCountFormat(chapterContentLength)
                                    toc.add(qyChapter)
                                }
                                book.intro = if (chapterContentLength > 600 && title.isNotEmpty()) {
                                    chapterContent.take(600)
                                } else {
                                    chapterContent
                                }
                            }
                            val title = replacement(
                                matcher.group(),
                                jsStr,
                                toc
                            ).takeIf { it.isNotEmpty() } ?: run {
                                seekPos += chapterContentLength + matcher.group().length
                                blockByteOffset += chapterLength + titleLength
                                lastChapterWordCount += chapterContentLength + matcher.group().length
                                bookWordCount += chapterContentLength + matcher.group().length
                                continue
                            }
                            //创建当前章节
                            val curChapter = BookChapter()
                            curChapter.title = title
                            curChapter.start = curOffset + chapterLength + titleLength
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        } else { //否则就block分割之后，上一个章节的剩余内容
                            //获取上一章节
                            val lastChapter = toc.last()
                            val title = replacement(
                                matcher.group(),
                                jsStr,
                                toc,
                                lastChapter.title,
                                chapterContentLength
                            ).takeIf { it.isNotEmpty() } ?: run {
                                seekPos += chapterContentLength + matcher.group().length
                                blockByteOffset += chapterLength + titleLength
                                lastChapterWordCount += chapterContentLength + matcher.group().length
                                bookWordCount += chapterContentLength + matcher.group().length
                                continue
                            }
                            if (lastChapterWordCount == 0 && chapterContent.isBlank()) {
                                lastChapter.isVolume = true
                                lastVolumeTitle.value = lastChapter.title
                            } else {
                                lastChapter.isVolume = false
                            }
                            //将当前段落添加上一章去
                            lastChapter.end = chapterEndOffset
                            lastChapterWordCount += chapterContentLength
                            lastChapter.wordCount =
                                StringUtils.wordCountFormat(lastChapterWordCount)
                            //创建当前章节
                            val curChapter = BookChapter()
                            curChapter.title = title
                            curChapter.start = chapterEndOffset + titleLength
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        }
                        bookWordCount += chapterContentLength
                        lastChapterWordCount = 0
                    } else {
                        if (toc.isNotEmpty()) { //获取章节内容
                            //获取上一章节
                            val lastChapter = toc.last()
                            val title = replacement(
                                matcher.group(),
                                jsStr,
                                toc,
                                lastChapter.title,
                                chapterContentLength
                            ).takeIf { it.isNotEmpty() }
                                ?: run {
                                    seekPos += chapterContentLength + matcher.group().length
                                    blockByteOffset += chapterLength + titleLength
                                    lastChapterWordCount += chapterContentLength + matcher.group().length
                                    bookWordCount += chapterContentLength + matcher.group().length
                                    continue
                                }
                            if (lastChapterWordCount == 0 && chapterContent.isBlank()) {
                                lastChapter.isVolume = true
                                lastVolumeTitle.value = lastChapter.title
                            } else {
                                lastChapter.isVolume = false
                            }
                            lastChapter.end = chapterEndOffset
                            lastChapter.wordCount =
                                StringUtils.wordCountFormat(lastChapterWordCount + chapterContentLength)
                            //创建当前章节
                            val curChapter = BookChapter()
                            curChapter.title = title
                            curChapter.start = chapterEndOffset + titleLength
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        } else { //如果章节不存在则创建章节
                            val title = replacement(matcher.group(), jsStr, toc).takeIf { it.isNotEmpty() }
                                ?: run {
                                    seekPos += chapterContentLength + matcher.group().length
                                    blockByteOffset += chapterLength + titleLength
                                    lastChapterWordCount += chapterContentLength + matcher.group().length
                                    bookWordCount += chapterContentLength + matcher.group().length
                                    continue
                                }
                            val curChapter = BookChapter()
                            curChapter.title = title
                            curChapter.start = chapterEndOffset + titleLength
                            curChapter.end = curChapter.start
                            curChapter.wordCount =
                                StringUtils.wordCountFormat(lastChapterWordCount + chapterContentLength)
                            toc.add(curChapter)
                        }
                        bookWordCount += chapterContentLength
                        lastChapterWordCount = 0
                    }
                    //设置指针偏移
                    seekPos += chapterContentLength + matcher.group().length
                    blockByteOffset += chapterLength + titleLength
                }
                val wordCount = blockContent.length - seekPos
                bookWordCount += wordCount
                lastChapterWordCount += wordCount
                //block的偏移点
                curOffset += length.toLong()
                //设置上一章的结尾
                toc.lastOrNull()?.let {
                    it.end = curOffset
                    it.wordCount = StringUtils.wordCountFormat(lastChapterWordCount)
                }
                if (bytesRead < 0 && bufferStart == 0) break
            }
            toc.lastOrNull()?.let { chapter ->
                //章节字数太多进行拆分
                val start = chapter.start
                val end = chapter.end
                if (book.getSplitLongChapter() && start != null && end != null && end - start > maxLengthWithToc) {
                    chapter.end = start
                    chapter.isVolume = true
                    chapter.tag = null
                    val lastTitle = chapter.title
                    lastVolumeTitle.value = lastTitle
                    val (chapters, _) = analyze(
                        start, end
                    )
                    chapters.forEachIndexed { index, bookChapter ->
                        bookChapter.title = "$lastTitle(${index + 1})"
                    }
                    toc.addAll(chapters)
                }
            }
        }
        return toc to bookWordCount
    }

    /**
     * 无规则拆分目录
     */
    private fun analyze(
        fileStart: Long = 0L, fileEnd: Long = Long.MAX_VALUE
    ): Pair<ArrayList<BookChapter>, Int> {
        val toc = arrayListOf<BookChapter>()
        var bookWordCount = 0
        LocalBook.getBookInputStream(book).use { bis ->
            //block的个数
            var blockPos = 0
            //加载章节
            var curOffset: Long = 0
            var chapterPos = 0
            //读取的长度
            var length = 0
            var lastChapterWordCount = 0
            val buffer = ByteArray(bufferSize)
            var bufferStart: Int
            if (fileStart == 0L) {
                val head = readUpTo(bis, 3)
                head.copyInto(buffer)
                val resolvedCharset = resolveEffectiveCharset(charset, head)
                if (resolvedCharset != charset) {
                    charset = resolvedCharset
                    book.charset = resolvedCharset.name()
                }
                val bomBytes = stripTextBom(head, charset)
                bufferStart = head.size - bomBytes
                if (bomBytes > 0) {
                    buffer.copyInto(buffer, 0, bomBytes, head.size)
                    curOffset = bomBytes.toLong()
                }
            } else {
                skipFully(bis, fileStart)
                curOffset = fileStart
                bufferStart = 0
            }
            //获取文件中的数据到buffer，直到没有数据为止
            while (
                fileEnd - curOffset - bufferStart > 0 &&
                bis.read(
                    buffer,
                    bufferStart,
                    min((bufferSize - bufferStart).toLong(), fileEnd - curOffset - bufferStart).toInt()
                ).also { length = it } > 0
            ) {
                blockPos++
                //章节在buffer的偏移量
                var chapterOffset = 0
                //当前剩余可分配的长度
                length += bufferStart
                var strLength = length
                //分章的位置
                chapterPos = 0
                while (strLength > 0) {
                    chapterPos++
                    //是否长度超过一章
                    if (strLength > maxLengthWithNoToc) { //在buffer中一章的终止点
                        var end = length
                        val targetEnd = (chapterOffset + maxLengthWithNoToc).coerceAtMost(length)
                        val isUtf16 = charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE || charset == Charsets.UTF_16
                        if (isUtf16) {
                            var i = targetEnd and 1.inv()
                            var found = false
                            while (i + 1 < length) {
                                val isLf = if (charset == Charsets.UTF_16BE) {
                                    buffer[i] == 0.toByte() && buffer[i + 1] == blank
                                } else {
                                    buffer[i] == blank && buffer[i + 1] == 0.toByte()
                                }
                                if (isLf) {
                                    end = i + 2
                                    found = true
                                    break
                                }
                                i += 2
                            }
                            if (!found) {
                                end = (chapterOffset + findSafeChunkEnd(
                                    buffer.copyOfRange(chapterOffset, targetEnd),
                                    targetEnd - chapterOffset,
                                    charset,
                                    blank,
                                )).coerceAtLeast(chapterOffset + 2).coerceAtMost(length)
                            }
                        } else {
                            //从 targetEnd 向后寻找换行符作为终止点，避免整块512KB合并成一章
                            var found = false
                            for (i in targetEnd until length) {
                                if (buffer[i] == blank) {
                                    end = i + 1
                                    found = true
                                    break
                                }
                            }
                            if (!found) {
                                end = (chapterOffset + findSafeChunkEnd(
                                    buffer.copyOfRange(chapterOffset, targetEnd),
                                    targetEnd - chapterOffset,
                                    charset,
                                    blank,
                                )).coerceAtLeast(chapterOffset + 1).coerceAtMost(length)
                            }
                        }
                        val content = String(buffer, chapterOffset, end - chapterOffset, charset)
                        bookWordCount += content.length
                        lastChapterWordCount = content.length
                        val chapter = BookChapter()
                        chapter.title = "第${blockPos}章($chapterPos)"
                        val chapterStart = toc.lastOrNull()?.end ?: curOffset
                        chapter.start = chapterStart
                        chapter.end = chapterStart + end - chapterOffset
                        chapter.wordCount = StringUtils.wordCountFormat(content.length)
                        toc.add(chapter)
                        //减去已经被分配的长度
                        strLength -= (end - chapterOffset)
                        //设置偏移的位置
                        chapterOffset = end
                    } else {
                        buffer.copyInto(buffer, 0, length - strLength, length)
                        length -= strLength
                        bufferStart = strLength
                        strLength = 0
                    }
                }
                //block的偏移点
                curOffset += length.toLong()
            }
            //设置结尾章节
            val content = String(buffer, 0, bufferStart, charset)
            bookWordCount += content.length
            if (bufferStart > 100 || toc.isEmpty()) {
                val chapter = BookChapter()
                chapter.title = "第${blockPos}章(${chapterPos})"
                val chapterStart = toc.lastOrNull()?.end ?: curOffset
                chapter.start = chapterStart
                chapter.end = chapterStart + bufferStart
                chapter.wordCount = StringUtils.wordCountFormat(content.length)
                toc.add(chapter)
            } else {
                val wordCount = lastChapterWordCount + content.length
                toc.lastOrNull()?.let {
                    it.end = (it.end ?: curOffset) + bufferStart
                    it.wordCount = StringUtils.wordCountFormat(wordCount)
                }
            }
        }
        return toc to bookWordCount
    }

    /**
     * 获取合适的目录规则
     */
    private fun getTocRule(content: String): TxtTocRule? {
        val rules = getTocRules() //.reversed() 改动num >= maxNum条件，不需要再反转
        var maxNum = -1
        var mTocRule: TxtTocRule? = null
        for (tocRule in rules) {
            val pattern = try {
                tocRule.rule.toPattern(Pattern.MULTILINE)
            } catch (e: PatternSyntaxException) {
                AppLog.put("TXT目录规则正则语法错误:${tocRule.name}\n$e", e)
                continue
            }
            val matcher = pattern.matcher(content)
            var start = 0
            var csNum = 0
            var numE = 0
            var lastTitle: String? = null
            while (matcher.find()) {
                val contentLength = matcher.start() - start
                if (start == 0 || contentLength > 1000) {
                    val title = replacement(matcher.group(), tocRule.replacement, csNum, lastTitle, contentLength)
                    if (title.isNotEmpty()) {
                        lastTitle = title
                        csNum++
                    }
                    start = matcher.end()
                } else if (contentLength < 100) {
                    numE++ //这种不足100字的一般被识别为卷，即错误识别，正常章节数小于卷3倍的不选
                }
            }
            if (csNum >= numE * 3 && (csNum > maxNum + overRuleCount)) { //后面的规则匹配数量没超过最大值2个，那么依旧用前面那个
                maxNum = csNum
                mTocRule = tocRule
                if (maxNum > 70) {
                    break
                } //能获取60个章节，说明这个规则能基本匹配，并且排在前面，所以不考虑后面的规则
            }
        }
        return mTocRule
    }

    @Keep
    @Suppress("unused")
    class JsExtensions(val lastVolumeTitle: MutableRef<String>, val toc: ArrayList<BookChapter>? = null) {
        fun putVolume(title: String) {
            lastVolumeTitle.value = title
            if (toc != null) {
                val start = toc.lastOrNull()?.end ?: 0
                toc.add(BookChapter(title = title, isVolume = true, start = start, end = start))
            }
        }
    }

    /**
     * 净化标题
     */
    private fun replacement(
        content: String,
        jsStr: String?,
        toc: ArrayList<BookChapter>,
        prevTitle: String? = null,
        prevLength: Int = -1
    ): String {
        if (jsStr.isNullOrBlank()) {
            return content
        }
        return evalJs(content, jsStr, toc.size + 1, prevTitle, prevLength, toc)
    }

    private fun replacement(
        content: String,
        jsStr: String?,
        index: Int,
        prevTitle: String? = null,
        prevLength: Int = -1
    ): String {
        if (jsStr.isNullOrBlank()) {
            return content
        }
        return evalJs(content, jsStr, index + 1, prevTitle, prevLength)
    }

    private fun evalJs(content: String, jsStr: String, index: Int, prevTitle: String?, prevLength: Int = -1, toc: ArrayList<BookChapter>? = null):String {
        return RhinoScriptEngine.run {
            val bindings = ScriptBindings()
            bindings["result"] = content
            bindings["book"] = replaceBook
            bindings["index"] = index
            bindings["prevTitle"] = prevTitle
            bindings["prevLength"] = prevLength
            bindings["lastVolumeTitle"] = lastVolumeTitle.value
            bindings["java"] = JsExtensions(lastVolumeTitle, toc)
            eval(jsStr, bindings)
        }.toString()
    }


            /**
     * 获取启用的目录规则
     */
    private fun getTocRules(): List<TxtTocRule> {
        var rules = appDb.txtTocRuleDao.enabled
        if (appDb.txtTocRuleDao.count == 0) {
            rules = DefaultData.txtTocRules.apply {
                appDb.txtTocRuleDao.insert(*this.toTypedArray())
            }.filter {
                it.enable
            }
        }
        return rules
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

internal fun skipFully(input: InputStream, bytesToSkip: Long): Long {
    if (bytesToSkip <= 0L) return 0L
    var remaining = bytesToSkip
    val scratch = ByteArray(8192)
    while (remaining > 0L) {
        val skipped = input.skip(remaining)
        if (skipped > 0L) {
            remaining -= skipped
            continue
        }
        val toRead = min(remaining, scratch.size.toLong()).toInt()
        val readCount = input.read(scratch, 0, toRead)
        if (readCount < 0) break
        remaining -= readCount
    }
    return bytesToSkip - remaining
}

internal fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
    if (maxBytes <= 0) return ByteArray(0)
    val output = ByteArrayOutputStream(min(maxBytes, 64 * 1024))
    val chunk = ByteArray(min(maxBytes, 64 * 1024))
    var remaining = maxBytes
    while (remaining > 0) {
        val readCount = input.read(chunk, 0, min(remaining, chunk.size))
        if (readCount < 0) break
        output.write(chunk, 0, readCount)
        remaining -= readCount
    }
    return output.toByteArray()
}

internal fun readFully(input: InputStream, target: ByteArray): Int {
    var offset = 0
    while (offset < target.size) {
        val readCount = input.read(target, offset, target.size - offset)
        if (readCount < 0) break
        offset += readCount
    }
    return offset
}

internal fun resolveEffectiveCharset(charset: Charset, head: ByteArray): Charset {
    if (charset == Charsets.UTF_16 && head.size >= 2) {
        val b0 = head[0].toInt() and 0xFF
        val b1 = head[1].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE
        if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE
    }
    return charset
}

internal fun stripTextBom(head: ByteArray, charset: Charset): Int {
    if (head.size >= 3 && Utf8BomUtils.hasBom(head)) {
        return 3
    }
    if (head.size >= 2) {
        val b0 = head[0].toInt() and 0xFF
        val b1 = head[1].toInt() and 0xFF
        if (charset == Charsets.UTF_16LE && b0 == 0xFF && b1 == 0xFE) {
            return 2
        }
        if (charset == Charsets.UTF_16BE && b0 == 0xFE && b1 == 0xFF) {
            return 2
        }
        if (charset == Charsets.UTF_16 && ((b0 == 0xFF && b1 == 0xFE) || (b0 == 0xFE && b1 == 0xFF))) {
            return 2
        }
    }
    return 0
}

internal fun findSafeChunkEnd(
    buffer: ByteArray,
    totalBytes: Int,
    charset: Charset,
    blank: Byte = 0x0a,
): Int {
    if (totalBytes <= 0) return 0
    when (charset) {
        Charsets.UTF_16LE -> {
            val alignedEnd = totalBytes and 1.inv()
            var i = alignedEnd - 2
            while (i >= 0) {
                if (buffer[i] == blank && buffer[i + 1] == 0.toByte()) {
                    return i + 2
                }
                i -= 2
            }
            return if (totalBytes >= 2) alignedEnd else totalBytes
        }
        Charsets.UTF_16BE, Charsets.UTF_16 -> {
            val alignedEnd = totalBytes and 1.inv()
            var i = alignedEnd - 2
            while (i >= 0) {
                if (buffer[i] == 0.toByte() && buffer[i + 1] == blank) {
                    return i + 2
                }
                i -= 2
            }
            return if (totalBytes >= 2) alignedEnd else totalBytes
        }
        else -> {
            for (i in totalBytes - 1 downTo 0) {
                if (buffer[i] == blank) {
                    return i + 1
                }
            }
            // Avoid splitting a trailing UTF-8 multi-byte character across chunks.
            if (charset == Charsets.UTF_8) {
                var back = totalBytes
                while (back > 0 && (buffer[back - 1].toInt() and 0xC0) == 0x80) {
                    back--
                }
                if (back > 0) {
                    val lead = buffer[back - 1].toInt() and 0xFF
                    val expectedLen = when {
                        lead and 0xE0 == 0xC0 -> 2
                        lead and 0xF0 == 0xE0 -> 3
                        lead and 0xF8 == 0xF0 -> 4
                        else -> 1
                    }
                    if (expectedLen > 1 && totalBytes - (back - 1) < expectedLen) {
                        return (back - 1).coerceAtLeast(1)
                    }
                }
            }
            return totalBytes
        }
    }
}