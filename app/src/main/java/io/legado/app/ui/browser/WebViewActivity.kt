package io.legado.app.ui.browser

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.size
import io.legado.app.R
import io.legado.app.base.VMBaseActivity
import io.legado.app.constant.AppConst.imagePathKey
import io.legado.app.databinding.ActivityWebViewBinding
import io.legado.app.help.http.WebViewCookieSync
import io.legado.app.help.config.AppConfig
import io.legado.app.help.source.SourceVerificationHelp
import io.legado.app.lib.dialogs.SelectItem
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.dialogs.selector
import io.legado.app.lib.theme.accentColor
import io.legado.app.ui.association.OnLineImportActivity
import io.legado.app.ui.file.HandleFileContract
import io.legado.app.utils.ACache
import io.legado.app.utils.gone
import io.legado.app.utils.invisible
import io.legado.app.utils.keepScreenOn
import io.legado.app.utils.longSnackbar
import io.legado.app.utils.openUrl
import io.legado.app.utils.sendToClip
import io.legado.app.utils.setOnApplyWindowInsetsListenerCompat
import io.legado.app.utils.startActivity
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.toggleSystemBar
import io.legado.app.utils.viewbindingdelegate.viewBinding
import io.legado.app.utils.visible
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import io.legado.app.constant.AppLog
import io.legado.app.help.webView.WebJsExtensions
import io.legado.app.help.webView.WebJsExtensions.Companion.basicJs
import io.legado.app.help.webView.WebJsExtensions.Companion.nameBasic
import io.legado.app.help.webView.WebJsExtensions.Companion.nameJava
import io.legado.app.help.http.CookieManager as AppCookieManager
import androidx.core.net.toUri
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.webView.PooledWebView
import io.legado.app.help.webView.WebViewPool
import io.legado.app.help.webView.WebViewPool.BLANK_HTML
import io.legado.app.help.webView.WebViewPool.DATA_HTML
import io.legado.app.help.webView.toWebViewRequestConfig
import io.legado.app.model.Download
import splitties.systemservices.powerManager
import splitties.views.bottomPadding
import java.lang.ref.WeakReference
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import androidx.core.graphics.createBitmap
import io.legado.app.help.WebCacheManager
import io.legado.app.help.webView.WebJsExtensions.Companion.nameCache

class WebViewActivity : VMBaseActivity<ActivityWebViewBinding, WebViewModel>() {
    companion object {
        // 是否输出日志
        var sessionShowWebLog = false
    }

    private lateinit var pooledWebView: PooledWebView
    private lateinit var currentWebView: WebView

    override val binding by viewBinding(ActivityWebViewBinding::inflate)
    override val viewModel by viewModels<WebViewModel>()
    private var customWebViewCallback: WebChromeClient.CustomViewCallback? = null
    private var webPic: String? = null
    private var isCloudflareChallenge = false
    private var verificationFailedOnce = false
    private var hasMainFrameLoadError = false
    private var hasLoadedInitialData = false
    private var webViewDiscarded = false
    private var isFullScreen = false
    private var isWebFullscreen = false
    private var orientationBeforeWebFullscreen: Int? = null
    private var pendingWebOrientation: Int? = null
    private var wasScreenOff = false
    private var needClearHistory = true
    private val saveImage = registerForActivityResult(HandleFileContract()) {
        it.uri?.let { uri ->
            ACache.get().put(imagePathKey, uri.toString())
            viewModel.saveImage(webPic, uri.toString())
        }
    }

    private fun attachPooledWebView() {
        pooledWebView = WebViewPool.acquire(this)
        currentWebView = pooledWebView.realWebView
        webViewDiscarded = false
        binding.webViewContainer.addView(currentWebView)
    }

    private fun refresh() {
        verificationFailedOnce = false
        hasMainFrameLoadError = false
        if (webViewDiscarded) {
            binding.webViewContainer.removeAllViews()
            attachPooledWebView()
            hasLoadedInitialData = false
            loadInitialPage()
            return
        }
        if (!hasLoadedInitialData) {
            loadInitialPage()
            return
        }
        if (!viewModel.isSavingVerification) {
            updateVerificationBanner(VerificationBannerState.READY)
        }
        currentWebView.reload()
    }

    private fun loadInitialPage() {
        viewModel.sourceVerificationEnable =
            intent.getBooleanExtra("sourceVerificationEnable", false)
        verificationFailedOnce = false
        hasMainFrameLoadError = false
        updateVerificationBanner(VerificationBannerState.LOADING)
        viewModel.initData(
            intent,
            onError = { error ->
                if (!isFinishing && !isDestroyed) {
                    verificationFailedOnce = true
                    updateVerificationBanner(
                        VerificationBannerState.FAILED,
                        formatVerificationError(error)
                    )
                }
            }
        ) {
            if (isFinishing || isDestroyed) return@initData
            hasLoadedInitialData = true
            updateVerificationBanner(VerificationBannerState.READY)
            val url = viewModel.baseUrl
            val headerMap = viewModel.headerMap
            val requestConfig = headerMap.toWebViewRequestConfig(AppConfig.userAgent)
            initWebView(url, requestConfig.userAgent)
            val html = viewModel.html
            if (html.isNullOrEmpty()) {
                currentWebView.loadUrl(url, requestConfig.additionalHeaders)
            } else {
                if (viewModel.localHtml) {
                    viewModel.source?.let {
                        val webJsExtensions = WebJsExtensions(it, this, currentWebView)
                        currentWebView.addJavascriptInterface(webJsExtensions, nameJava)
                    }
                    currentWebView.addJavascriptInterface(WebCacheManager, nameCache)
                }
                currentWebView.loadDataWithBaseURL(url, html, "text/html", "utf-8", url)
            }
        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        binding.root.setOnApplyWindowInsetsListenerCompat { view, windowInsets ->
            val typeMask = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            view.bottomPadding = windowInsets.getInsets(typeMask).bottom
            windowInsets
        }
        binding.titleBar.setNavigationOnClickListener {
            close()
        }
        binding.btnVerificationDone.setOnClickListener {
            submitVerificationResult()
        }
        attachPooledWebView()
        if (!SourceVerificationHelp.attachVerificationUi(
                intent.getStringExtra("verificationResultKey"),
                ::finishVerificationUi,
            )
        ) {
            finish()
            return
        }
        currentWebView.post {
            currentWebView.clearHistory()
        }
        binding.titleBar.title = intent.getStringExtra("title") ?: getString(R.string.loading)
        binding.titleBar.subtitle = intent.getStringExtra("sourceName")
        loadInitialPage()
        currentWebView.clearHistory()
        onBackPressedDispatcher.addCallback(this) {
            if (binding.customWebView.size > 0) { //网页全屏
                hideCustomView()
                return@addCallback
            }
            if (isFullScreen) { //按钮全屏
                toggleFullScreen()
                return@addCallback
            }
            if (!webViewDiscarded && currentWebView.canGoBack()) {
                val list = currentWebView.copyBackForwardList()
                val size = list.size
                if (size == 1) {
                    close()
                    return@addCallback
                }
                val currentIndex = list.currentIndex
                val currentItem = list.currentItem
                val currentUrl = currentItem?.originalUrl ?: BLANK_HTML
                val currentTitle = currentItem?.title
                var steps = 1
                for (i in currentIndex - 1 downTo 0) {
                    val item = list.getItemAtIndex(i)
                    val itemUrl = item.originalUrl
                    if (itemUrl == BLANK_HTML) {
                        close()
                        return@addCallback
                    }
                    if (itemUrl != currentUrl || currentTitle != item.title) {
                        break
                    }
                    if (currentUrl == DATA_HTML) {
                        break
                    }
                    steps++
                }
                if (steps == size) {
                    close()
                    return@addCallback
                }
                currentWebView.goBackOrForward(-steps)
                return@addCallback
            }
            close()
        }
    }

    override fun onCompatCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.web_view, menu)
        return super.onCompatCreateOptionsMenu(menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        if (viewModel.sourceOrigin.isNotEmpty()) {
            menu.findItem(R.id.menu_disable_source)?.isVisible = true
            menu.findItem(R.id.menu_delete_source)?.isVisible = true
        }
        menu.findItem(R.id.menu_show_web_log)?.isChecked = sessionShowWebLog
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onCompatOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_web_refresh -> refresh()
            R.id.menu_open_in_browser -> openUrl(viewModel.baseUrl)
            R.id.menu_copy_url -> sendToClip(viewModel.baseUrl)
            R.id.menu_ok -> submitVerificationResult()

            R.id.menu_full_screen -> toggleFullScreen()
            R.id.menu_show_web_log -> {
                sessionShowWebLog = !sessionShowWebLog
                item.isChecked = sessionShowWebLog
            }
            R.id.menu_disable_source -> {
                viewModel.disableSource {
                    finish()
                }
            }

            R.id.menu_delete_source -> {
                alert(R.string.draw) {
                    setMessage(getString(R.string.sure_del) + "\n" + viewModel.sourceName)
                    noButton()
                    yesButton {
                        viewModel.deleteSource {
                            finish()
                        }
                    }
                }
            }
        }
        return super.onCompatOptionsItemSelected(item)
    }

    //实现starBrowser调起页面全屏
    private fun toggleFullScreen() {
        isFullScreen = !isFullScreen
        toggleSystemBar(!isFullScreen)
        if (isFullScreen) {
            supportActionBar?.hide()
        } else {
            supportActionBar?.show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView(url: String, userAgent: String) {
        binding.progressBar.fontColor = accentColor
        currentWebView.webChromeClient = CustomWebChromeClient()
        // 添加 JavaScript 接口
        currentWebView.addJavascriptInterface(JSInterface(this), nameBasic)
        currentWebView.webViewClient = CustomWebViewClient()
        currentWebView.settings.apply {
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = userAgent
        }
        WebViewCookieSync.enableThirdPartyCookies(currentWebView, true)
        AppCookieManager.applyToWebView(url)
        currentWebView.setOnLongClickListener {
            val hitTestResult = currentWebView.hitTestResult
            if (hitTestResult.type == WebView.HitTestResult.IMAGE_TYPE ||
                hitTestResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                hitTestResult.extra?.let { webPic ->
                    selector(
                        arrayListOf(
                            SelectItem(getString(R.string.action_save), "save"),
                            SelectItem(getString(R.string.select_folder), "selectFolder")
                        )
                    ) { _, charSequence, _ ->
                        when (charSequence.value) {
                            "save" -> saveImage(webPic)
                            "selectFolder" -> selectSaveFolder()
                        }
                    }
                    return@setOnLongClickListener true
                }
            }
            return@setOnLongClickListener false
        }
        currentWebView.setDownloadListener { url, _, contentDisposition, _, _ ->
            var fileName = URLUtil.guessFileName(url, contentDisposition, null)
            fileName = URLDecoder.decode(fileName, "UTF-8")
            currentWebView.longSnackbar(fileName, getString(R.string.action_download)) {
                Download.start(this, url, fileName)
            }
        }
    }

    private fun saveImage(webPic: String) {
        this.webPic = webPic
        val path = ACache.get().getAsString(imagePathKey)
        if (path.isNullOrEmpty()) {
            selectSaveFolder()
        } else {
            viewModel.saveImage(webPic, path)
        }
    }

    private fun selectSaveFolder() {
        val default = arrayListOf<SelectItem<Int>>()
        val path = ACache.get().getAsString(imagePathKey)
        if (!path.isNullOrEmpty()) {
            default.add(SelectItem(path, -1))
        }
        saveImage.launch {
            otherActions = default
        }
    }

    override fun finish() {
        SourceVerificationHelp.checkResult(intent.getStringExtra("verificationResultKey"))
        super.finish()
    }

    private fun finishVerificationUi() {
        val finished = CountDownLatch(1)
        runOnUiThread {
            try {
                finish()
            } finally {
                finished.countDown()
            }
        }
        finished.await(5, SECONDS)
    }

    private fun close() {
        if (
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = viewModel.sourceVerificationEnable,
                isCloudflareChallenge = isCloudflareChallenge,
                isSavingVerification = viewModel.isSavingVerification,
                verificationFailedOnce = verificationFailedOnce,
            )
        ) {
            finish()
            return
        }
        submitVerificationResult(fromBack = true)
    }

    private fun submitVerificationResult(fromBack: Boolean = false) {
        if (!viewModel.sourceVerificationEnable || !::currentWebView.isInitialized || webViewDiscarded) {
            finish()
            return
        }
        if (viewModel.isSavingVerification) {
            return
        }
        updateVerificationBanner(VerificationBannerState.VERIFYING)
        viewModel.saveVerificationResult(
            currentWebView,
            onError = { error ->
                if (!isFinishing && !isDestroyed) {
                    verificationFailedOnce = true
                    val detail = formatVerificationError(error)
                    updateVerificationBanner(VerificationBannerState.FAILED, detail)
                    if (fromBack) {
                        toastOnUi(R.string.verification_back_retry_hint)
                    } else {
                        toastOnUi(
                            if (detail.isNotEmpty()) {
                                getString(R.string.verification_banner_failed, detail)
                            } else {
                                getString(R.string.verification_banner_failed_no_detail)
                            }
                        )
                    }
                }
            }
        ) {
            finish()
        }
    }

    private fun updateVerificationBanner(
        state: VerificationBannerState,
        errorDetail: String = ""
    ) {
        if (!viewModel.sourceVerificationEnable) {
            binding.llVerificationBar.visibility = View.GONE
            return
        }
        binding.llVerificationBar.visibility = View.VISIBLE
        val busy = state == VerificationBannerState.LOADING ||
            state == VerificationBannerState.VERIFYING
        binding.pbVerification.visibility = if (busy) View.VISIBLE else View.GONE
        binding.btnVerificationDone.isEnabled = !busy
        binding.btnVerificationDone.alpha = if (busy) 0.5f else 1f
        binding.tvVerificationStatus.text = when (state) {
            VerificationBannerState.LOADING -> getString(R.string.loading)
            VerificationBannerState.READY -> getString(R.string.verification_banner_ready)
            VerificationBannerState.CHALLENGE_ACTIVE ->
                getString(R.string.verification_banner_challenge)
            VerificationBannerState.VERIFYING -> getString(R.string.verification_banner_verifying)
            VerificationBannerState.FAILED -> {
                if (errorDetail.isNotEmpty()) {
                    getString(R.string.verification_banner_failed, errorDetail)
                } else {
                    getString(R.string.verification_banner_failed_no_detail)
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (powerManager.isInteractive) {
            wasScreenOff = false
            if (!webViewDiscarded && ::currentWebView.isInitialized) {
                currentWebView.onPause()
            }
        } else {
            wasScreenOff = true
        }
    }

    override fun onResume() {
        super.onResume()
        if (!wasScreenOff && !webViewDiscarded && ::currentWebView.isInitialized) {
            currentWebView.onResume()
        }
    }

    override fun onDestroy() {
        hideCustomView()
        if (!webViewDiscarded && ::pooledWebView.isInitialized) {
            WebViewPool.release(pooledWebView)
        }
        super.onDestroy()
    }

    private fun lockWebOrientation(orientation: String) {
        if (orientation == "unlock") {
            pendingWebOrientation = null
            if (isWebFullscreen) {
                orientationBeforeWebFullscreen?.let { requestedOrientation = it }
            }
            return
        }
        val requested = when (orientation) {
            "portrait", "portrait-primary" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "portrait-secondary" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "landscape-primary" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "landscape-secondary" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            "any", "unspecified" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else -> return
        }
        if (isWebFullscreen) {
            requestedOrientation = requested
        } else {
            // The JavascriptInterface thread can receive a lock before onShowCustomView.
            pendingWebOrientation = requested
        }
    }

    private fun hideCustomView() {
        if (!isWebFullscreen) return
        isWebFullscreen = false
        val callback = customWebViewCallback
        customWebViewCallback = null
        binding.customWebView.removeAllViews()
        binding.llView.visible()
        orientationBeforeWebFullscreen?.let { requestedOrientation = it }
        orientationBeforeWebFullscreen = null
        pendingWebOrientation = null
        keepScreenOn(false)
        toggleSystemBar(!isFullScreen)
        // Clear the state first: Chromium may re-enter onHideCustomView here.
        callback?.onCustomViewHidden()
    }

    @Suppress("unused")
    private class JSInterface(activity: WebViewActivity) {
        private val activityRef: WeakReference<WebViewActivity> = WeakReference(activity)
        @JavascriptInterface
        fun lockOrientation(orientation: String) {
            val ctx = activityRef.get() ?: return
            ctx.runOnUiThread {
                if (!ctx.isFinishing && !ctx.isDestroyed) {
                    ctx.lockWebOrientation(orientation)
                }
            }
        }

        @JavascriptInterface
        fun onCloseRequested() {
            val ctx = activityRef.get()
            if (ctx != null && !ctx.isFinishing && !ctx.isDestroyed) {
                ctx.runOnUiThread {
                    ctx.close()
                }
            }
        }
    }

    inner class CustomWebChromeClient : WebChromeClient() {
        override fun getDefaultVideoPoster(): Bitmap {
            return super.getDefaultVideoPoster() ?: createBitmap(100, 100)
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            binding.progressBar.setDurProgress(newProgress)
            binding.progressBar.gone(newProgress == 100)
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null || isWebFullscreen) {
                if (callback !== customWebViewCallback) callback?.onCustomViewHidden()
                return
            }
            orientationBeforeWebFullscreen = requestedOrientation
            isWebFullscreen = true
            binding.llView.invisible()
            binding.customWebView.addView(view)
            customWebViewCallback = callback
            keepScreenOn(true)
            toggleSystemBar(false)
            requestedOrientation = pendingWebOrientation
                ?: ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            pendingWebOrientation = null
        }

        override fun onHideCustomView() {
            hideCustomView()
        }

        /* 覆盖window.close() */
        override fun onCloseWindow(window: WebView?) {
            close()
        }

        /* 监听网页日志 */
        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            viewModel.source?.let { source ->
                if (sessionShowWebLog) {
                    val messageLevel = consoleMessage.messageLevel().name
                    val message = consoleMessage.message()
                    AppLog.put("${source.getTag()}${messageLevel}: $message",
                        NoStackTraceException("\n${message}\n- Line ${consoleMessage.lineNumber()} of ${consoleMessage.sourceId()}"))
                    return true
                }
            }
            return false
        }
        
    }

    inner class CustomWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            request?.let {
                return shouldOverrideUrlLoading(it.url)
            }
            return true
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION", "KotlinRedundantDiagnosticSuppress")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            url?.let {
                return shouldOverrideUrlLoading(it.toUri())
            }
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            hideCustomView()
            pendingWebOrientation = null
            verificationFailedOnce = false
            hasMainFrameLoadError = false
            if (needClearHistory) {
                needClearHistory = false
                currentWebView.clearHistory() //清除历史
            }
            super.onPageStarted(view, url, favicon)
            currentWebView.evaluateJavascript(basicJs, null)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true &&
                viewModel.sourceVerificationEnable &&
                !isFinishing &&
                !isDestroyed &&
                !viewModel.isSavingVerification
            ) {
                hasMainFrameLoadError = true
                isCloudflareChallenge = false
                updateVerificationBanner(
                    VerificationBannerState.FAILED,
                    error?.description?.toString().orEmpty()
                )
            }
        }
        
        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            // The document created after onPageStarted may replace its injected globals.
            view?.evaluateJavascript(basicJs, null)
            viewModel.syncCookiesFromWebViewAsync(url ?: view?.url)
            val pageTitle = view?.title
            if (!pageTitle.isNullOrBlank() && pageTitle != url && pageTitle != view.url) {
                binding.titleBar.title = pageTitle
            } else {
                intent.getStringExtra("title")?.let {
                    binding.titleBar.title = it
                }
            }
            view?.evaluateJavascript("!!window._cf_chl_opt") {
                if (isFinishing || isDestroyed) return@evaluateJavascript
                if (it == "true") {
                    isCloudflareChallenge = true
                    updateVerificationBanner(VerificationBannerState.CHALLENGE_ACTIVE)
                } else if (isCloudflareChallenge) {
                    isCloudflareChallenge = false
                    if (viewModel.sourceVerificationEnable) {
                        submitVerificationResult()
                    }
                } else if (!viewModel.isSavingVerification &&
                    !verificationFailedOnce &&
                    !hasMainFrameLoadError
                ) {
                    updateVerificationBanner(VerificationBannerState.READY)
                }
            }
        }

        private fun shouldOverrideUrlLoading(url: Uri): Boolean {
            return when (url.scheme) {
                "http", "https" -> false
                "legado", "yuedu" -> {
                    startActivity<OnLineImportActivity> {
                        data = url
                    }
                    true
                }

                else -> {
                    binding.root.longSnackbar(R.string.jump_to_another_app, R.string.confirm) {
                        openUrl(url)
                    }
                    true
                }
            }
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?
        ) {
            handler?.proceed()
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            if (view !== currentWebView) return false
            webViewDiscarded = true
            WebViewPool.discard(pooledWebView)
            if (!isFinishing && !isDestroyed) {
                hasMainFrameLoadError = true
                isCloudflareChallenge = false
                verificationFailedOnce = true
                val crashed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail?.didCrash() == true
                val message = if (crashed) {
                    "WebView renderer crashed"
                } else {
                    "WebView renderer stopped"
                }
                if (viewModel.sourceVerificationEnable) {
                    updateVerificationBanner(VerificationBannerState.FAILED, message)
                }
                toastOnUi(message)
                if (!viewModel.sourceVerificationEnable) {
                    finish()
                }
            }
            return true
        }

    }

}
