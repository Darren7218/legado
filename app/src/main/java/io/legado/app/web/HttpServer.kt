package io.legado.app.web

import android.graphics.Bitmap
import fi.iki.elonen.NanoHTTPD
import io.legado.app.api.ReturnData
import io.legado.app.api.controller.BookController
import io.legado.app.api.controller.BookSourceController
import io.legado.app.api.controller.BookSourceCheckController
import io.legado.app.api.controller.HEAD_TAG_REGEX
import io.legado.app.api.controller.HttpLogController
import io.legado.app.api.controller.ReplaceRuleController
import io.legado.app.api.controller.ReviewController
import io.legado.app.api.controller.RssSourceController
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.utils.GSON
import io.legado.app.utils.LogUtils
import io.legado.app.utils.stackTraceStr
import io.legado.app.web.utils.AssetsWeb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okio.Pipe
import okio.buffer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI

class HttpServer(port: Int) : NanoHTTPD(port) {
    private val assetsWeb = AssetsWeb("web")

    override fun serve(session: IHTTPSession): Response {
        var returnData: ReturnData? = null
        var shouldCloseConnection = false
        val ct = ContentType(session.headers["content-type"]).tryUTF8()
        session.headers["content-type"] = ct.contentTypeHeader
        var uri = session.uri
        val logQuery = if (uri == "/legacyReviewPage") "<redacted>" else session.queryParameterString

        val startAt = System.currentTimeMillis()
        LogUtils.d(TAG) {
            "${session.method.name} - $uri - $logQuery - Start($startAt)"
        }

        try {
            when (session.method) {
                Method.OPTIONS -> {
                    val response = newFixedLengthResponse(
                        Response.Status.OK,
                        "text/plain; charset=utf-8",
                        ""
                    )
                    response.addHeader("Access-Control-Allow-Methods", "GET, POST")
                    response.addHeader("Access-Control-Allow-Headers", "content-type, x-legado-token")
                    response.addWebHeaders(session.headers["origin"], session.headers["host"], uri)
                    //response.addHeader("Access-Control-Max-Age", "3600");
                    return response
                }

                Method.POST -> {
                    if (uri !in KNOWN_POST_ROUTES) {
                        return newFixedLengthResponse(
                            Response.Status.NOT_FOUND,
                            "text/plain; charset=utf-8",
                            "Not Found"
                        ).apply {
                            addWebHeaders(session.headers["origin"], session.headers["host"], uri)
                            closeConnection(true)
                        }
                    }
                    val authError = when {
                        uri == "/saveJsSource" -> {
                            BookSourceController.validateJsSourceRequest(session.headers)
                        }

                        uri in PROTECTED_SOURCE_WRITE_ROUTES &&
                            !BookSourceController.hasValidJsSourceApiToken(session.headers) -> {
                            ReturnData().setErrorMsg("Web 书源访问令牌未配置或不正确")
                        }

                        else -> null
                    }
                    val requestError = authError ?: validatePostBodySize(uri, session.headers)
                    if (requestError != null) {
                        returnData = requestError
                        shouldCloseConnection = true
                    } else {
                        val files = HashMap<String, String>()
                        session.parseBody(files)
                        val postData = files["postData"]

                        returnData = runBlocking {
                            when (uri) {
                                "/saveBookSource" -> BookSourceController.saveSource(postData)
                                "/startBookSourceCheck" -> BookSourceCheckController.start(postData)
                                "/stopBookSourceCheck" -> BookSourceCheckController.stop(postData)
                                "/saveBookSources" -> BookSourceController.saveSources(postData)
                                "/saveJsSource" -> BookSourceController.saveJsSource(
                                    postData,
                                    session.parameters["openedSourceUrl"]?.firstOrNull(),
                                )
                                "/deleteBookSources" -> BookSourceController.deleteSources(postData)
                                "/saveBook" -> BookController.saveBook(postData)
                                "/deleteBook" -> BookController.deleteBook(postData)
                                "/saveBookProgress" -> BookController.saveBookProgress(postData)
                                "/addLocalBook" -> BookController.addLocalBook(
                                    session.parameters,
                                    files,
                                )
                                "/saveReadConfig" -> BookController.saveWebReadConfig(postData)
                                "/openLegacyReview" -> ReviewController.openLegacyReview(
                                    postData,
                                    session.headers["origin"],
                                )
                                "/runLegacyReview" -> ReviewController.runLegacyReview(postData)
                                "/saveRssSource" -> RssSourceController.saveSource(postData)
                                "/saveRssSources" -> RssSourceController.saveSources(postData)
                                "/deleteRssSources" -> RssSourceController.deleteSources(postData)
                                "/saveReplaceRule" -> ReplaceRuleController.saveRule(postData)
                                "/deleteReplaceRule" -> ReplaceRuleController.delete(postData)
                                "/testReplaceRule" -> ReplaceRuleController.testRule(postData)
                                else -> null
                            }
                        }
                    }
                }

                Method.GET -> {
                    val parameters = session.parameters
                    if (uri == "/legacyReviewPage") {
                        return legacyReviewPageResponse(
                            ReviewController.getLegacyReviewPage(parameters),
                            session.headers["origin"],
                            session.headers["host"],
                        )
                    }
                    val requestError = if (
                        uri in PROTECTED_HTTP_LOG_READ_ROUTES &&
                        !BookSourceController.hasValidJsSourceApiToken(session.headers)
                    ) {
                        ReturnData().setErrorMsg("Web 书源访问令牌未配置或不正确")
                    } else {
                        null
                    }
                    if (requestError != null) {
                        returnData = requestError
                        shouldCloseConnection = true
                    } else {
                        returnData = when (uri) {
                            "/getBookSource" -> BookSourceController.getSource(parameters)
                            "/getBookSources" -> BookSourceController.sources
                            "/getBookSourcesForManagement" -> BookSourceCheckController.sources(parameters)
                            "/getBookSourceCheckStates" -> BookSourceCheckController.states()
                            "/getJsSourceApiTokenRequired" ->
                                BookSourceController.isJsSourceApiTokenRequired
                            "/getHttpLogs" -> HttpLogController.getLogs(parameters)
                            "/getHttpLog" -> HttpLogController.getLog(parameters)
                            "/getBookshelf" -> BookController.bookshelf
                            "/getChapterList" -> BookController.getChapterList(parameters)
                            "/refreshToc" -> BookController.refreshToc(parameters)
                            "/getBookContent" -> BookController.getBookContent(parameters)
                            "/getReviewSummary" -> ReviewController.getSummary(parameters)
                            "/getReviewDetail" -> ReviewController.getDetail(parameters)
                            "/getReviewReplies" -> ReviewController.getReplies(parameters)
                            "/cover" -> BookController.getCover(parameters)
                            "/image" -> BookController.getImg(parameters)
                            "/getReadConfig" -> BookController.getWebReadConfig()
                            "/getRssSource" -> RssSourceController.getSource(parameters)
                            "/getRssSources" -> RssSourceController.sources
                            "/getReplaceRules" -> ReplaceRuleController.allRules
                            else -> null
                        }
                    }
                }

                else -> Unit
            }

            if (returnData == null) {
                if (uri.endsWith("/"))
                    uri += "index.html"
                return assetsWeb.getResponse(uri).apply {
                    addWebHeaders(session.headers["origin"], session.headers["host"], uri)
                }
            }

            val response = if (returnData.data is Bitmap) {
                val outputStream = ByteArrayOutputStream()
                (returnData.data as Bitmap).compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                val byteArray = outputStream.toByteArray()
                outputStream.close()
                val inputStream = ByteArrayInputStream(byteArray)
                newFixedLengthResponse(
                    Response.Status.OK,
                    "image/png",
                    inputStream,
                    byteArray.size.toLong()
                )
            } else {
                val data = returnData.data
                if (data is List<*> && data.size > 3000) {
                    val pipe = Pipe(16 * 1024)
                    Coroutine.async {
                        try {
                            pipe.sink.buffer().outputStream().bufferedWriter(Charsets.UTF_8).use {
                                GSON.toJson(returnData, it)
                            }
                        } catch (e: Throwable) {
                            pipe.cancel()
                            throw e
                        }
                    }
                    newChunkedResponse(
                        Response.Status.OK,
                        JSON_MIME,
                        pipe.source.buffer().inputStream()
                    )
                } else {
                    newFixedLengthResponse(
                        Response.Status.OK,
                        JSON_MIME,
                        GSON.toJson(returnData)
                    )
                }
            }
            response.addHeader("Access-Control-Allow-Methods", "GET, POST")
            response.addWebHeaders(session.headers["origin"], session.headers["host"], uri)
            if (shouldCloseConnection) {
                response.closeConnection(true)
            }
            LogUtils.d(TAG) {
                "${session.method.name} - $uri - $logQuery - End($startAt)"
            }
            return response
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtils.d(TAG) {
                "${session.method.name} - $uri - $logQuery - Error End($startAt)\n$e\n${e.stackTraceStr}"
            }
            return newFixedLengthResponse(
                Response.Status.INTERNAL_ERROR,
                "text/plain; charset=utf-8",
                "Internal server error"
            ).apply {
                addWebHeaders(session.headers["origin"], session.headers["host"], uri)
                closeConnection(true)
            }
        }

    }

    companion object {
        private const val TAG = "HttpServer"
        private const val JSON_MIME = "application/json; charset=utf-8"
        private const val VUE_CONTENT_SECURITY_POLICY =
            "default-src 'self' data: blob:; " +
                "script-src 'self'; style-src 'self' 'unsafe-inline'; " +
                "img-src * data: blob:; font-src 'self' data: http: https:; " +
                "connect-src * ws: wss:; frame-src 'self' http: https:; " +
                "object-src 'none'; base-uri 'self'"
        private const val LEGACY_REVIEW_RESOURCE_POLICY =
            "default-src 'none'; " +
                "script-src 'unsafe-inline' 'unsafe-eval'; " +
                "style-src 'unsafe-inline'; img-src http: https: data: blob:; " +
                "media-src http: https: data: blob:; font-src http: https: data:; " +
                "connect-src 'none'; object-src 'none'; base-uri http: https:; " +
                "form-action 'none'"
        private const val MAX_POST_JSON_BYTES = 10L * 1024L * 1024L
        private const val MAX_LOCAL_BOOK_UPLOAD_BYTES = 200L * 1024L * 1024L
        internal val KNOWN_POST_ROUTES = setOf(
            "/saveBookSource",
            "/startBookSourceCheck",
            "/stopBookSourceCheck",
            "/saveBookSources",
            "/saveJsSource",
            "/deleteBookSources",
            "/saveBook",
            "/deleteBook",
            "/saveBookProgress",
            "/addLocalBook",
            "/saveReadConfig",
            "/openLegacyReview",
            "/runLegacyReview",
            "/saveRssSource",
            "/saveRssSources",
            "/deleteRssSources",
            "/saveReplaceRule",
            "/deleteReplaceRule",
            "/testReplaceRule",
        )
        internal val PROTECTED_SOURCE_WRITE_ROUTES = setOf(
            "/startBookSourceCheck",
            "/stopBookSourceCheck",
            "/saveBookSource",
            "/saveBookSources",
            "/deleteBookSources",
            "/saveBook",
            "/deleteBook",
            "/saveBookProgress",
            "/addLocalBook",
            "/saveReadConfig",
            "/saveRssSource",
            "/saveRssSources",
            "/deleteRssSources",
            "/saveReplaceRule",
            "/deleteReplaceRule",
            "/testReplaceRule",
            "/openLegacyReview",
            "/runLegacyReview",
        )
        internal val PROTECTED_HTTP_LOG_READ_ROUTES = setOf(
            "/getBookSource",
            "/getBookSources",
            "/getBookSourceCheckStates",
            "/getBookSourcesForManagement",
            "/getRssSource",
            "/getRssSources",
            "/getHttpLogs",
            "/getHttpLog",
            "/getBookshelf",
            "/getChapterList",
            "/refreshToc",
            "/getBookContent",
            "/getReviewSummary",
            "/getReviewDetail",
            "/getReviewReplies",
            "/cover",
            "/image",
            "/getReadConfig",
            "/getReplaceRules",
        )

        internal fun validatePostBodySize(uri: String, headers: Map<String, String>): ReturnData? {
            val maxBytes = if (uri == "/addLocalBook") {
                MAX_LOCAL_BOOK_UPLOAD_BYTES
            } else {
                MAX_POST_JSON_BYTES
            }
            if (!headers["transfer-encoding"].isNullOrBlank()) {
                return ReturnData().setErrorMsg("不支持分块传输请求")
            }
            val rawLength = headers["content-length"]
            if (rawLength != null) {
                val contentLength = rawLength.toLongOrNull()
                    ?: return ReturnData().setErrorMsg("请求体长度无效")
                if (contentLength < 0 || contentLength > maxBytes) {
                    return ReturnData().setErrorMsg("请求体过大")
                }
            }
            return null
        }
    }

    private fun Response.addWebHeaders(origin: String?, hostHeader: String?, uri: String) {
        addHeader("X-Content-Type-Options", "nosniff")
        resolveAllowedCorsOrigin(origin, hostHeader)?.let {
            addHeader("Access-Control-Allow-Origin", it)
        }
        if (
            uri in PROTECTED_HTTP_LOG_READ_ROUTES ||
            uri == "/getJsSourceApiTokenRequired"
        ) {
            addHeader("Cache-Control", "no-store")
        }
        if (uri.startsWith("/vue/") && uri.endsWith(".html")) {
            addHeader("Cache-Control", "no-cache")
            addHeader("Content-Security-Policy", VUE_CONTENT_SECURITY_POLICY)
        }
    }

    private fun legacyReviewPageResponse(
        page: ReviewController.LegacyReviewWebPage?,
        origin: String?,
        hostHeader: String?,
    ): Response {
        val protectedHtml = page?.html?.let {
            val meta = "<meta http-equiv=\"Content-Security-Policy\" " +
                "content=\"$LEGACY_REVIEW_RESOURCE_POLICY\">"
            val headMatch = HEAD_TAG_REGEX.find(it)
            val headEnd = if (headMatch != null) it.indexOf('>', headMatch.range.first) else -1
            if (headEnd >= 0) it.substring(0, headEnd + 1) + meta + it.substring(headEnd + 1)
            else meta + it
        }
        return if (protectedHtml == null) {
            newFixedLengthResponse(
                Response.Status.NOT_FOUND,
                "text/plain; charset=utf-8",
                "旧评论会话无效或已过期"
            )
        } else {
            newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", protectedHtml)
        }.apply {
            addWebHeaders(origin, hostHeader, "/legacyReviewPage")
            addHeader("Cache-Control", "no-store")
            addHeader("Referrer-Policy", "no-referrer")
            addHeader(
                "Content-Security-Policy",
                "sandbox allow-scripts allow-modals; $LEGACY_REVIEW_RESOURCE_POLICY; " +
                    "frame-ancestors ${allowedFrameAncestor(page?.frameOrigin)}"
            )
        }
    }

    private fun allowedFrameAncestor(origin: String?): String {
        return sanitizeCorsOrigin(origin) ?: "'self'"
    }

}

internal fun sanitizeCorsOrigin(origin: String?): String? {
    val candidate = origin?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (candidate.indexOf('\r') >= 0 || candidate.indexOf('\n') >= 0) {
        return null
    }
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    if (uri.scheme !in setOf("http", "https") ||
        uri.rawAuthority.isNullOrBlank() ||
        !uri.rawUserInfo.isNullOrBlank() ||
        !uri.rawPath.isNullOrBlank() ||
        uri.rawQuery != null ||
        uri.rawFragment != null
    ) {
        return null
    }
    return "${uri.scheme}://${uri.rawAuthority}"
}

internal fun resolveAllowedCorsOrigin(origin: String?, hostHeader: String?): String? {
    val sanitized = sanitizeCorsOrigin(origin) ?: return null
    val originUri = runCatching { URI(sanitized) }.getOrNull() ?: return null
    val originHost = originUri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase()
    if (originHost == "localhost" || originHost == "127.0.0.1" || originHost == "::1") {
        return sanitized
    }
    val requestAuthority = hostHeader?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return if (originUri.rawAuthority.lowercase() == requestAuthority) sanitized else null
}
