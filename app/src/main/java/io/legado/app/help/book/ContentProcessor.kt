package io.legado.app.help.book

import android.os.Build
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.constant.AppPattern.spaceRegex
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.exception.RegexTimeoutException
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.utils.ChineseUtils
import io.legado.app.utils.escapeRegex
import io.legado.app.utils.replace
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import splitties.init.appCtx
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

internal fun sameTitleLineMatcher(
    content: String,
    namePattern: String,
    titlePattern: String
): java.util.regex.Matcher {
    val unquotedName = namePattern.removePrefix("\\Q").removeSuffix("\\E")
    val prefixRegex = if (unquotedName.isBlank() || unquotedName.all { it.isWhitespace() }) {
        "[\\s\\p{P}]*"
    } else {
        "[\\s\\p{P}]*(?:$namePattern[\\s\\p{P}]*)*"
    }
    return Pattern.compile(
        "^$prefixRegex$titlePattern" +
            "[\\t\\x0B\\f\\p{Zs}]*(?:(?:\\r\\n|\\r|\\n)\\s*|$)"
    ).matcher(content)
}

internal data class ProcessedBookParagraphs(
    val textList: List<String>,
    val titleLength: Int,
)

internal fun processBookParagraphs(
    content: String,
    includeTitle: Boolean,
    titleLineCount: Int,
    paragraphIndent: String = ReadBookConfig.paragraphIndent,
): ProcessedBookParagraphs {
    val contents = arrayListOf<String>()
    var titleLength = 0
    content.lineSequence().forEachIndexed { index, str ->
        val paragraph = str.trim {
            it.code <= 0x20 || it == '　'
        }
        if (paragraph.isNotEmpty()) {
            if (contents.isEmpty() && includeTitle) {
                contents.add(paragraph)
            } else {
                contents.add("$paragraphIndent$paragraph")
            }
            if (index < titleLineCount) titleLength += contents.last().length + 1
        }
    }
    val length = contents.sumOf { it.length } + (contents.size - 1).coerceAtLeast(0)
    return ProcessedBookParagraphs(contents, titleLength.coerceAtMost(length))
}

internal fun contentProcessorCacheKey(bookName: String, bookOrigin: String): Pair<String, String> =
    bookName to bookOrigin

class ContentProcessor private constructor(
    private val bookName: String,
    private val bookOrigin: String
) {

    companion object {
        private val processors =
            ConcurrentHashMap<Pair<String, String>, WeakReference<ContentProcessor>>()
        private val isAndroid8 = Build.VERSION.SDK_INT in 26..27

        fun get(book: Book) = get(book.name, book.origin)

        fun get(bookName: String, bookOrigin: String): ContentProcessor {
            if (processors.size > 64) {
                pruneCleared()
            }
            val key = contentProcessorCacheKey(bookName, bookOrigin)
            processors[key]?.get()?.let { return it }
            val candidate = ContentProcessor(bookName, bookOrigin)
            while (true) {
                val existingRef = processors.putIfAbsent(key, WeakReference(candidate))
                    ?: return candidate
                existingRef.get()?.let { return it }
                if (processors.replace(key, existingRef, WeakReference(candidate))) {
                    return candidate
                }
            }
        }

        internal fun pruneCleared() {
            val iterator = processors.entries.iterator()
            while (iterator.hasNext()) {
                val (key, ref) = iterator.next()
                if (ref.get() == null) {
                    processors.remove(key, ref)
                }
            }
        }

        fun upReplaceRules() {
            val iterator = processors.entries.iterator()
            while (iterator.hasNext()) {
                val (key, ref) = iterator.next()
                val processor = ref.get()
                if (processor == null) {
                    processors.remove(key, ref)
                } else {
                    processor.upReplaceRules()
                }
            }
        }

    }

    @Volatile
    private var titleReplaceRules: List<ReplaceRule> = emptyList()
    @Volatile
    private var contentReplaceRules: List<ReplaceRule> = emptyList()
    val removeSameTitleCache: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        upReplaceRules()
        upRemoveSameTitle()
    }

    fun upReplaceRules() {
        titleReplaceRules =
            appDb.replaceRuleDao.findEnabledByTitleScope(bookName, bookOrigin).toList()
        contentReplaceRules =
            appDb.replaceRuleDao.findEnabledByContentScope(bookName, bookOrigin).toList()
    }

    private fun upRemoveSameTitle() {
        val book = appDb.bookDao.getBookByOrigin(bookName, bookOrigin) ?: return
        removeSameTitleCache.clear()
        val files = BookHelp.getChapterFiles(book).filter {
            it.endsWith("nr")
        }
        removeSameTitleCache.addAll(files)
    }

    fun getTitleReplaceRules(): List<ReplaceRule> {
        return titleReplaceRules
    }

    @Suppress("MemberVisibilityCanBePrivate")
    fun getContentReplaceRules(): List<ReplaceRule> {
        return contentReplaceRules
    }

    fun getContent(
        book: Book,
        chapter: BookChapter,
        content: String,
        includeTitle: Boolean = true,
        useReplace: Boolean = true,
        chineseConvert: Boolean = true,
        reSegment: Boolean = true,
        replaceEnabledOverride: Boolean? = null,
        titleReplaceRulesOverride: List<ReplaceRule>? = null,
        contentReplaceRulesOverride: List<ReplaceRule>? = null,
    ): BookContent {
        var mContent = content
        var sameTitleRemoved = false
        var effectiveReplaceRules: ArrayList<ReplaceRule>? = null
        val replaceEnabled = replaceEnabledOverride ?: (useReplace && book.getUseReplaceRule())
        val titleRules = titleReplaceRulesOverride ?: titleReplaceRules
        val contentRules = contentReplaceRulesOverride ?: contentReplaceRules
        val contentReplaceEnabled = replaceEnabled &&
            (contentReplaceRulesOverride == null || contentRules.isNotEmpty())
        val replaceBook by lazy { book.toReplaceBook() }
        if (content != "null") {
            //去除重复标题
            val fileName = chapter.getFileName("nr")
            if (!removeSameTitleCache.contains(fileName)) try {
                val name = Pattern.quote(book.name)
                var title = chapter.title.escapeRegex().replace(spaceRegex, "\\\\s*")
                var matcher = sameTitleLineMatcher(mContent, name, title)
                if (matcher.find()) {
                    mContent = mContent.substring(matcher.end())
                    sameTitleRemoved = true
                } else if (replaceEnabled) {
                    title = Pattern.quote(
                        chapter.getDisplayTitle(
                            titleRules,
                            chineseConvert = false,
                            replaceBook = replaceBook
                        )
                    )
                    matcher = sameTitleLineMatcher(mContent, name, title)
                    if (matcher.find()) {
                        mContent = mContent.substring(matcher.end())
                        sameTitleRemoved = true
                    }
                }
            } catch (e: Exception) {
                AppLog.put("去除重复标题出错\n${e.localizedMessage}", e)
            }
            if (reSegment && book.getReSegment()) {
                //重新分段
                mContent = ContentHelp.reSegment(mContent, chapter.title)
            }
            if (chineseConvert) {
                //简繁转换
                try {
                    when (AppConfig.chineseConverterType) {
                        1 -> mContent = ChineseUtils.t2s(mContent)
                        2 -> mContent = ChineseUtils.s2t(mContent)
                    }
                } catch (_: Exception) {
                    appCtx.toastOnUi("简繁转换出错")
                }
            }
            val useHtmlMap = mutableMapOf<String, String>()
            if (AppConfig.adaptSpecialStyle) { //html处理
                mContent = AppPattern.useHtmlRegex.replace(mContent) { matchResult ->
                    val placeholder = "特殊格式的占位不应该被看见${useHtmlMap.size}。"
                    useHtmlMap[placeholder] = "\n${matchResult.value.replace("\n","")}\n"
                    placeholder
                }
            }
            if (contentReplaceEnabled) {
                //替换
                effectiveReplaceRules = arrayListOf()
                mContent = mContent.lines().joinToString("\n") { it.trim() }
                contentRules.forEach { item ->
                    if (!item.isEnabled || item.pattern.isEmpty()) {
                        return@forEach
                    }
                    try {
                        val tmp = if (item.isRegex) {
                            mContent.replace(
                                item.name,
                                item.regex,
                                item.replacement,
                                item.getValidTimeoutMillisecond(),
                                chapter,
                                replaceBook
                            )
                        } else {
                            mContent.replace(item.pattern, item.replacement)
                        }
                        if (mContent != tmp) {
                            effectiveReplaceRules.add(item)
                            mContent = tmp
                        }
                    } catch (e: RegexTimeoutException) {
                        item.isEnabled = false
                        contentReplaceRules = contentReplaceRules.filter { it.isEnabled }
                        appDb.replaceRuleDao.enable(item.id, false)
                        AppLog.put("替换净化: 规则 ${item.name} 超时已禁用", e)
                        appCtx.toastOnUi("替换净化: 规则 ${item.name} 超时已禁用")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.put("替换净化: 规则 ${item.name}替换出错: ${e.localizedMessage}", e)
                        appCtx.toastOnUi("替换净化: 规则 ${item.name}替换出错")
                    }
                }
            }
            useHtmlMap.forEach { (placeholder, originalContent) ->
                mContent = mContent.replace(placeholder, originalContent)
            }
        }
        var titleLineCount = 0
        var displayTitle: String? = null
        if (includeTitle) {
            //重新添加标题
            val title = chapter.getDisplayTitle(
                titleRules,
                useReplace = replaceEnabled,
                replaceBook = replaceBook
            )
            titleLineCount = title.lineSequence().count()
            displayTitle = title
            mContent = title + "\n" + mContent
        }
        if (isAndroid8) {
            mContent = mContent.replace('\u00A0', ' ')
        }
        val paragraphs = processBookParagraphs(mContent, includeTitle, titleLineCount)
        return BookContent(sameTitleRemoved, paragraphs.textList, effectiveReplaceRules,
            paragraphs.titleLength, displayTitle)
    }

}
