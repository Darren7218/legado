package io.legado.app.model

import io.legado.app.constant.AppConst
import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.data.entities.RssSource
import io.legado.app.data.entities.RuleSub
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.config.ReplacePreviewConfig
import io.legado.app.help.http.decompressed
import io.legado.app.help.http.newCallResponseBody
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.source.requireSourceUrl
import io.legado.app.help.source.SourceHelp
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import java.util.concurrent.ConcurrentHashMap

object RuleUpdate {
    val cacheBookSourceMap = ConcurrentHashMap<String, List<BookSource>>()
    val cacheRssSourceMap = ConcurrentHashMap<String, List<RssSource>>()
    val cacheReplaceRuleMap = ConcurrentHashMap<String, List<ReplaceRule>>()

    suspend fun cacheSource(ruleSub: RuleSub): Boolean {
        val url = ruleSub.url
        val type = ruleSub.type
        val silentUpdate = ruleSub.silentUpdate
        val update = ruleSub.update
        val updateInterval = ruleSub.updateInterval
        if (update + updateInterval * 3600 * 1000L > System.currentTimeMillis()) {
            return false
        } else {
            ruleSub.update = System.currentTimeMillis()
            appDb.ruleSubDao.update(ruleSub)
        }
        var upRules = false
        okHttpClient.newCallResponseBody {
            if (url.endsWith("#requestWithoutUA")) {
                url(url.substringBeforeLast("#requestWithoutUA"))
                header(AppConst.UA_NAME, "null")
            } else {
                url(url)
            }
        }.decompressed().byteStream().use {
            when (type) {
                0 -> GSON.fromJsonArray<BookSource>(it).getOrThrow().let { lists ->
                    val source = lists.firstOrNull() ?: return@let
                    if (source.bookSourceUrl.isEmpty()) {
                        throw NoStackTraceException("不是书源")
                    }
                    val localByUrl = lists.map { item -> item.bookSourceUrl }.distinct()
                        .chunked(900)
                        .flatMap { chunk -> appDb.bookSourceDao.getBookSourceParts(chunk) }
                        .associateBy { part -> part.bookSourceUrl }
                    val toInsert = arrayListOf<BookSource>()
                    lists.forEach { list ->
                        val localSource = localByUrl[list.bookSourceUrl]
                        if (localSource == null || localSource.lastUpdateTime < list.lastUpdateTime) {
                            if (silentUpdate) {
                                if (localSource != null) {
                                    list.bookSourceGroup = localSource.bookSourceGroup
                                }
                                toInsert.add(list)
                                upRules = true
                            } else {
                                cacheBookSourceMap[url] = lists
                                return true
                            }
                        }
                    }
                    if (toInsert.isNotEmpty()) {
                        SourceHelp.insertBookSource(*toInsert.toTypedArray())
                    }
                }
                1 -> GSON.fromJsonArray<RssSource>(it).getOrThrow().let { lists ->
                    lists.forEach { source -> source.requireSourceUrl() }
                    val localByUrl = appDb.rssSourceDao.all.associateBy { item -> item.sourceUrl }
                    val toInsert = arrayListOf<RssSource>()
                    lists.forEach { list ->
                        val localSource = localByUrl[list.sourceUrl]
                        if (localSource == null || localSource.lastUpdateTime < list.lastUpdateTime) {
                            if (silentUpdate) {
                                if (localSource != null) {
                                    list.sourceGroup = localSource.sourceGroup
                                }
                                toInsert.add(list)
                            } else {
                                cacheRssSourceMap[url] = lists
                                return true
                            }
                        }
                    }
                    if (toInsert.isNotEmpty()) {
                        SourceHelp.insertRssSource(*toInsert.toTypedArray())
                    }
                }
                2 -> GSON.fromJsonArray<ReplaceRule>(it).getOrThrow().let { lists ->
                    val oldById = appDb.replaceRuleDao.all.associateBy { item -> item.id }
                    lists.forEach { list ->
                        val oldRule = oldById[list.id]
                        val contentChanged = oldRule != null &&
                            (list.pattern != oldRule.pattern || list.replacement != oldRule.replacement)
                        val previewChanged = list.previewText != null &&
                            list.previewText != ReplacePreviewConfig.sample(list.id)
                        if (oldRule == null || contentChanged || previewChanged) {
                            if (silentUpdate) {
                                val insertedId = appDb.replaceRuleDao.insert(list).firstOrNull()
                                if (insertedId != null) {
                                    ReplacePreviewConfig.saveImportedSamples(
                                        listOf(list),
                                        listOf(insertedId),
                                        clearMissing = contentChanged
                                    )
                                }
                                upRules = true
                            } else {
                                cacheReplaceRuleMap[url] = lists
                                return true
                            }
                        }
                    }
                }
            }
            if (upRules) {
                ContentProcessor.upReplaceRules()
            }
        }
        return false
    }
}
