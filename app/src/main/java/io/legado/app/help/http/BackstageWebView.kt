package io.legado.app.help.http

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AndroidRuntimeException
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import io.legado.app.data.appDb
import io.legado.app.data.entities.BaseSource
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.CacheManager
import io.legado.app.help.WebCacheManager
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.source.withSourceNavigationContext
import io.legado.app.help.webView.PooledWebView
import io.legado.app.help.webView.WebViewRequestConfig
import io.legado.app.help.webView.WebJsExtensions
import io.legado.app.help.webView.WebViewPool
import io.legado.app.help.webView.toWebViewRequestConfig
import io.legado.app.model.Debug
import io.legado.app.utils.GSON
import io.legado.app.utils.runOnUI
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.apache.commons.text.StringEscapeUtils
import splitties.init.appCtx
import java.lang.ref.WeakReference
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.CoroutineContext

/**
 * 后台webView
 */
class BackstageWebView(
    private val url: String? = null,
    private val html: String? = null,
    private val encode: String? = null,
    private val tag: String? = null,
    private val headerMap: HashMap<String, String>? = null,
    private val sourceRegex: String? = null,
    private val overrideUrlRegex: String? = null,
    private val javaScript: String? = null,
    private var delayTime: Long = 0,
    private val cacheFirst: Boolean = false,
    private val timeout: Long? = null,
    private val result: String? = null,
    private val isRule: Boolean = false
) {

    private val mHandler = Handler(Looper.getMainLooper())
    private val resultCacheKey = buildBackstageResultCacheKey()
    private val sessionBridgeCache = randomBridgeName()
    private val sessionBridgeSource = randomBridgeName()
    private val sessionBridgeJava = randomBridgeName()
    private val sessionInjectionString =
        "try{var cache=$sessionBridgeCache,source=$sessionBridgeSource,java=$sessionBridgeJava;}catch(e){}"
    private var compiledSourceRegex: Regex? = null
    private var compiledOverrideUrlRegex: Regex? = null
    private var callback: Callback? = null
    private var pooledWebView: PooledWebView? = null
    private var sessionWebJsExtensions: WebJsExtensions? = null

    suspend fun getStrResponse(): StrResponse = withTimeout(timeout ?: 60000L) {
        val preloadedSource = if (!html.isNullOrEmpty() && isRule) {
            tag?.let { key ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    appDb.bookSourceDao.getBookSource(key)
                }
            }
        } else {
            null
        }
        suspendCancellableCoroutine { block ->
            block.invokeOnCancellation {
                runOnUI {
                    destroy()
                }
            }
            runOnUI {
                if (!block.isActive) return@runOnUI
                callback = object : Callback() {
                    override fun onResult(response: StrResponse) {
                        if (block.isActive) {
                            block.resume(response)
                        }
                    }

                    override fun onError(error: Throwable) {
                        if (block.isActive)
                            block.resumeWithException(error)
                    }
                }
                if (javaScript == null && delayTime == 0L) {
                    delayTime = 900L
                }
                try {
                    load(block.context, preloadedSource)
                } catch (error: Throwable) {
                    callback?.onError(error)
                    destroy()
                }
            }
        }
    }

    private fun getEncoding(): String {
        return encode ?: "utf-8"
    }

    @Throws(AndroidRuntimeException::class)
    private fun load(
        navigationContext: CoroutineContext,
        preloadedSource: io.legado.app.data.entities.BookSource? = null,
    ) {
        val requestConfig = headerMap.toWebViewRequestConfig(AppConfig.userAgent)
        val webView = createWebView(requestConfig, navigationContext)
        try {
            when {
                !html.isNullOrEmpty() -> {
                    val loadedHtml = if (isRule) {
                        webView.addJavascriptInterface(WebCacheManager, sessionBridgeCache)
                        preloadedSource?.let {
                            val source = (it as BaseSource).withSourceNavigationContext(navigationContext)
                            webView.addJavascriptInterface(source, sessionBridgeSource)
                            val webJsExtensions = WebJsExtensions(it, null, webView,
                                navigationContext = navigationContext)
                            sessionWebJsExtensions = webJsExtensions
                            webView.addJavascriptInterface(webJsExtensions, sessionBridgeJava)
                        }
                        injectRuleHtmlCsp(html)
                    } else {
                        html
                    }
                    result?.let {
                        CacheManager.putMemory(resultCacheKey, it)
                    }
                    val safeBaseUrl = url?.takeIf { isAllowedBackstageUrl(it) }
                    webView.loadDataWithBaseURL(safeBaseUrl, loadedHtml, "text/html", getEncoding(), safeBaseUrl)
                }

                else -> {
                    val targetUrl = url?.trim()
                    if (targetUrl.isNullOrEmpty() || !isAllowedBackstageUrl(targetUrl)) {
                        throw IllegalArgumentException("Unsupported WebView URL scheme")
                    }
                    if (requestConfig.additionalHeaders.isEmpty()) {
                        webView.loadUrl(targetUrl)
                    } else {
                        webView.loadUrl(targetUrl, requestConfig.additionalHeaders)
                    }
                }
            }
        } catch (e: Exception) {
            callback?.onError(e)
            destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(
        requestConfig: WebViewRequestConfig,
        navigationContext: CoroutineContext
    ): WebView {
        val pooledWebView = WebViewPool.acquire(appCtx, forBackground = true)
        this.pooledWebView = pooledWebView
        val webView = pooledWebView.realWebView
        webView.onResume() //缓存库拿的需要激活
        val settings = webView.settings
        settings.blockNetworkImage = true
        settings.userAgentString = requestConfig.userAgent
        settings.cacheMode = if(cacheFirst) WebSettings.LOAD_CACHE_ELSE_NETWORK else WebSettings.LOAD_DEFAULT
        tag?.takeIf { it.isNotBlank() }?.let { sourceTag ->
            webView.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                    val messageLevel = consoleMessage.messageLevel().name
                    val message = consoleMessage.message()
                    Debug.log(sourceTag, "$messageLevel: $message", true)
                    return true
                }
            }
        }
        compiledSourceRegex = compileOptionalRegex(sourceRegex)
        compiledOverrideUrlRegex = compileOptionalRegex(overrideUrlRegex)
        if (compiledSourceRegex == null && compiledOverrideUrlRegex == null) {
            webView.webViewClient = HtmlWebViewClient(navigationContext)
        } else {
            webView.webViewClient = SnifferWebClient(navigationContext)
        }
        return webView
    }

    private fun destroy(discardWebView: Boolean = false) {
        mHandler.removeCallbacksAndMessages(null)
        callback = null
        if (result != null) {
            CacheManager.deleteMemory(resultCacheKey)
        }
        val released = pooledWebView
        pooledWebView = null
        sessionWebJsExtensions?.dispose()
        sessionWebJsExtensions = null
        released?.let {
            it.realWebView.removeJavascriptInterface(sessionBridgeCache)
            it.realWebView.removeJavascriptInterface(sessionBridgeSource)
            it.realWebView.removeJavascriptInterface(sessionBridgeJava)
            if (discardWebView) {
                WebViewPool.discard(it)
            } else {
                WebViewPool.release(it)
            }
        }
    }

    private fun failRequest(error: Throwable, discardWebView: Boolean = false) {
        callback?.onError(error)
        destroy(discardWebView)
    }

    private fun ownsWebView(view: WebView, navigationContext: CoroutineContext): Boolean =
        navigationContext.isActive && pooledWebView?.realWebView === view

    private fun getJs(): String {
        javaScript?.let {
            if (it.isNotEmpty()) {
                return it
            }
        }
        return JS
    }

    private fun syncCookiesNow(pageUrl: String?) {
        tag?.let {
            WebViewCookieSync.syncFromWebViewToTarget(it, pageUrl, url)
        }
    }

    private fun handleMainFrameError(
        view: WebView?,
        navigationContext: CoroutineContext,
        request: WebResourceRequest?,
        error: WebResourceError?,
    ) {
        if (view == null || !ownsWebView(view, navigationContext) || request?.isForMainFrame != true) {
            return
        }
        val detail = error?.description?.toString()?.takeIf { it.isNotBlank() }
            ?: "WebView error ${error?.errorCode}"
        failRequest(NoStackTraceException(detail))
    }

    private fun handleRenderProcessGone(
        view: WebView?,
        navigationContext: CoroutineContext,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        if (view == null || !ownsWebView(view, navigationContext)) {
            return false
        }
        val crashed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail?.didCrash() == true
        val message = if (crashed) "WebView renderer crashed" else "WebView renderer killed"
        failRequest(NoStackTraceException(message), discardWebView = true)
        return true
    }

    private fun setCookie(pageUrl: String) {
        tag?.let {
            Coroutine.async(executeContext = IO) {
                syncCookiesNow(pageUrl)
            }
        }
    }

    private inner class HtmlWebViewClient(
        private val navigationContext: CoroutineContext
    ) : WebViewClient() {

        private var runnable: EvalJsRunnable? = null
        private var isRedirect = false

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean {
            if (!ownsWebView(view, navigationContext)) return true
            if (isRule) return true
            if (!isAllowedBackstageUrl(request.url.toString())) return true
            isRedirect = isRedirect || if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                request.isRedirect
            } else {
                request.url.toString() != view.url
            }
            return super.shouldOverrideUrlLoading(view, request)
        }

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            if (isRule) {
                val scheme = request.url.scheme?.lowercase()
                if (scheme == "http" || scheme == "https" || request.isForMainFrame) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        403,
                        "Forbidden",
                        emptyMap(),
                        ByteArrayInputStream(ByteArray(0)),
                    )
                }
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!ownsWebView(view, navigationContext)) return
            setCookie(url)
            result?.let {
                view.evaluateJavascript("window.result = ${GSON.toJson(it)}", null)
            }
            runnable?.let { mHandler.removeCallbacks(it) }
            val nextRunnable = EvalJsRunnable(view, url, getJs())
            runnable = nextRunnable
            mHandler.postDelayed(nextRunnable, 100L + delayTime)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            handleMainFrameError(view, navigationContext, request, error)
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            return handleRenderProcessGone(view, navigationContext, detail)
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?
        ) {
            if (view != null && ownsWebView(view, navigationContext)) {
                handler?.proceed()
            } else {
                handler?.cancel()
            }
        }

        private inner class EvalJsRunnable(
            webView: WebView,
            private val url: String,
            mJavaScript: String
        ) : Runnable {
            private var retry = 0
            private val intervals = listOf(200L, 400L, 600L, 800L, 1000L)
            private val mWebView: WeakReference<WebView> = WeakReference(webView)
            private val jsStr = if (isRule) {
                "$sessionInjectionString\n$mJavaScript"
            } else mJavaScript
            override fun run() {
                val webView = mWebView.get() ?: return
                if (!ownsWebView(webView, navigationContext)) return
                webView.evaluateJavascript(jsStr) {
                    if (ownsWebView(webView, navigationContext)) {
                        handleResult(it, webView)
                    }
                }
            }

            private fun handleResult(result: String, webView: WebView) {
                if (result.isNotEmpty() && result != "null") {
                    Coroutine.async {
                        val content = StringEscapeUtils.unescapeJson(result)
                            .replace(quoteRegex, "")
                        syncCookiesNow(url)
                        buildStrResponse(content)
                    }.onSuccess {
                        if (ownsWebView(webView, navigationContext)) {
                            callback?.onResult(it)
                            destroy()
                        }
                    }.onError {
                        if (ownsWebView(webView, navigationContext)) {
                            callback?.onError(it)
                            destroy()
                        }
                    }
                    return
                }
                if (retry > 30) {
                    callback?.onError(NoStackTraceException("js执行超时"))
                    destroy()
                    return
                }
                val nextDelay = if (retry < intervals.size) {
                    intervals[retry]
                } else {
                    intervals.last()
                }
                retry++
                mHandler.postDelayed(this@EvalJsRunnable, nextDelay)
            }

            private fun buildStrResponse(content: String): StrResponse {
                if (!isRedirect) {
                    return StrResponse(url, content)
                }
                val originUrl = this@BackstageWebView.url ?: url
                val parsedOrigin = originUrl.toHttpUrlOrNull()
                val parsedTarget = url.toHttpUrlOrNull()
                if (parsedOrigin == null || parsedTarget == null) {
                    return StrResponse(url, content)
                }
                val originResponse = Response.Builder()
                    .code(302)
                    .request(Request.Builder().url(parsedOrigin).build())
                    .protocol(Protocol.HTTP_1_1)
                    .message("Found")
                    .build()
                val response = Response.Builder()
                    .code(200)
                    .request(Request.Builder().url(parsedTarget).build())
                    .protocol(Protocol.HTTP_1_1)
                    .message("OK")
                    .priorResponse(originResponse)
                    .build()
                return StrResponse(response, content)
            }
        }

    }

    private inner class SnifferWebClient(
        private val navigationContext: CoroutineContext
    ) : WebViewClient() {

        private var completed = false

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean {
            if (!ownsWebView(view, navigationContext)) return true
            val requestUrl = request.url.toString()
            if (handleOverrideUrlLoading(view, requestUrl)) {
                return true
            }
            if (!isAllowedBackstageUrl(requestUrl)) return true
            return super.shouldOverrideUrlLoading(view, request)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION", "KotlinRedundantDiagnosticSuppress")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            if (!ownsWebView(view, navigationContext)) return true
            if (handleOverrideUrlLoading(view, url)) {
                return true
            }
            if (!isAllowedBackstageUrl(url)) return true
            return super.shouldOverrideUrlLoading(view, url)
        }

        private fun handleOverrideUrlLoading(view: WebView, requestUrl: String): Boolean {
            val pattern = compiledOverrideUrlRegex ?: return false
            if (requestUrl.matches(pattern)) {
                completeSniff(requestUrl, view)
                return true
            }
            return false
        }

        override fun onLoadResource(view: WebView, resUrl: String) {
            if (!ownsWebView(view, navigationContext)) return
            val pattern = compiledSourceRegex ?: return
            if (resUrl.matches(pattern)) {
                completeSniff(resUrl, view)
            }
        }

        private fun completeSniff(resultUrl: String, view: WebView) {
            if (completed) return
            completed = true
            val pageUrl = view.url
            val targetUrl = url ?: resultUrl
            Coroutine.async {
                syncCookiesNow(pageUrl)
                StrResponse(targetUrl, resultUrl)
            }.onSuccess {
                if (ownsWebView(view, navigationContext)) {
                    callback?.onResult(it)
                    destroy()
                }
            }.onError {
                if (ownsWebView(view, navigationContext)) {
                    failRequest(it)
                }
            }
        }

        override fun onPageFinished(webView: WebView, url: String) {
            if (!ownsWebView(webView, navigationContext)) return
            setCookie(url)
            if (!javaScript.isNullOrEmpty()) {
                val runnable = LoadJsRunnable(webView, javaScript)
                mHandler.postDelayed(runnable, 100L + delayTime)
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (!completed) {
                handleMainFrameError(view, navigationContext, request, error)
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            return handleRenderProcessGone(view, navigationContext, detail)
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?
        ) {
            if (view != null && ownsWebView(view, navigationContext)) {
                handler?.proceed()
            } else {
                handler?.cancel()
            }
        }

        private inner class LoadJsRunnable(
            webView: WebView,
            private val mJavaScript: String?
        ) : Runnable {
            private val mWebView: WeakReference<WebView> = WeakReference(webView)
            override fun run() {
                val webView = mWebView.get() ?: return
                if (ownsWebView(webView, navigationContext)) {
                    webView.loadUrl("javascript:${mJavaScript}")
                }
            }
        }

    }

    companion object {
        const val JS = "document.documentElement.outerHTML"
        private val quoteRegex = "^\"|\"$".toRegex()

        private fun randomBridgeName(): String {
            val token = UUID.randomUUID().toString().replace("-", "")
            return "b$token"
        }

        internal fun isAllowedBackstageUrl(rawUrl: String): Boolean {
            val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
            return parsed.scheme == "http" || parsed.scheme == "https"
        }
    }

    abstract class Callback {
        abstract fun onResult(response: StrResponse)
        abstract fun onError(error: Throwable)
    }
}

internal fun buildBackstageResultCacheKey(id: String = UUID.randomUUID().toString()): String {
    return "webview_result_$id"
}

internal fun compileOptionalRegex(pattern: String?): Regex? {
    return pattern?.takeIf { it.isNotBlank() }?.toRegex()
}

internal const val RULE_HTML_CSP_META =
    "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'\">"

internal fun injectRuleHtmlCsp(html: String): String {
    var i = 0
    val len = html.length
    while (i < len) {
        val lt = html.indexOf('<', i)
        if (lt < 0) break
        if (html.startsWith("<!--", lt)) {
            val endComment = html.indexOf("-->", lt + 4)
            i = if (endComment >= 0) endComment + 3 else len
            continue
        }
        if (html.startsWith("<!", lt) || html.startsWith("<?", lt)) {
            val gt = html.indexOf('>', lt + 2)
            i = if (gt >= 0) gt + 1 else len
            continue
        }
        if (lt + 5 <= len && html.regionMatches(lt, "<head", 0, 5, ignoreCase = true)) {
            val next = html.getOrNull(lt + 5)
            if (next != null && (next.isWhitespace() || next == '>' || next == '/')) {
                val headEnd = html.indexOf('>', lt + 5)
                if (headEnd >= 0) {
                    return html.substring(0, headEnd + 1) + RULE_HTML_CSP_META +
                        html.substring(headEnd + 1)
                }
            }
        }
        val tagEnd = html.indexOf('>', lt + 1)
        if (tagEnd < 0) break
        i = tagEnd + 1
    }
    return RULE_HTML_CSP_META + html
}
