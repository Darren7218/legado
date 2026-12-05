package io.legado.app.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WebViewVerificationContractTest {

    @Test
    fun resolveVerificationTargetUrlFallsBackCleanlyFromIntentUrlToBaseUrl() {
        assertEquals(
            "https://example.com/book/1,{\"method\":\"POST\"}",
            resolveVerificationTargetUrl(
                " https://example.com/book/1,{\"method\":\"POST\"} ",
                "https://example.com"
            )
        )
        assertEquals(
            "https://example.com",
            resolveVerificationTargetUrl("   ", " https://example.com ")
        )
        assertNull(resolveVerificationTargetUrl(null, "  "))
    }

    @Test
    fun backButtonNeverTrapsUserDuringChallengeOrFailedVerification() {
        assertTrue(
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = false,
                isCloudflareChallenge = false,
                isSavingVerification = false,
                verificationFailedOnce = false,
            )
        )
        assertTrue(
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = true,
                isCloudflareChallenge = true,
                isSavingVerification = false,
                verificationFailedOnce = false,
            )
        )
        assertTrue(
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = true,
                isCloudflareChallenge = false,
                isSavingVerification = true,
                verificationFailedOnce = false,
            )
        )
        assertTrue(
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = true,
                isCloudflareChallenge = false,
                isSavingVerification = false,
                verificationFailedOnce = true,
            )
        )
        assertFalse(
            shouldExitImmediatelyOnBack(
                sourceVerificationEnable = true,
                isCloudflareChallenge = false,
                isSavingVerification = false,
                verificationFailedOnce = false,
            )
        )
    }

    @Test
    fun formatVerificationErrorPrefersReadableMessageWithClassFallback() {
        assertEquals("HTTP 403", formatVerificationError(IllegalStateException(" HTTP 403 ")))
        assertEquals("IllegalStateException", formatVerificationError(IllegalStateException("")))
        assertEquals("", formatVerificationError(null))
    }

    @Test
    fun decodeEvaluatedHtmlResultHandlesNullBlanksAndEscapedQuotesCleanly() {
        assertEquals("", decodeEvaluatedHtmlResult(null))
        assertEquals("", decodeEvaluatedHtmlResult("null"))
        assertEquals("", decodeEvaluatedHtmlResult("  \"\" "))
        assertEquals(
            "<html><div title=\"ok\">\"</div></html>",
            decodeEvaluatedHtmlResult("\"\\u003Chtml\\u003E<div title=\\\"ok\\\">\\\"</div>\\u003C/html\\u003E\"")
        )
    }

    @Test
    fun webViewModelRefetchesUnconditionallyUsesResolvedSourceAndReportsErrors() {
        val source = projectFile("src/main/java/io/legado/app/ui/browser/WebViewModel.kt").readText()
        val saveFn = source.substringAfter("fun saveVerificationResult(")

        assertTrue(saveFn.contains("syncCookiesFromWebView(webView, pageUrl)"))
        assertTrue(saveFn.contains("if (isSavingVerification)"))
        assertTrue(saveFn.contains("SourceHelp.getSource(sourceOrigin, sourceType)"))
        assertTrue(saveFn.contains("decodeEvaluatedHtmlResult(rawHtml)"))
        assertTrue(saveFn.contains("runVerificationSave(onError, success)"))
        assertFalse(saveFn.contains("bookSourceDao.getBookSource"))
        assertFalse(saveFn.contains("if (html == null)"))
        assertFalse(saveFn.contains(".trim('\"')"))
        assertTrue(saveFn.contains("}.onError {"))
        assertTrue(saveFn.contains("}.onFinally {"))
    }

    @Test
    fun webViewActivitySyncsSafelyExposesManualBannerAndResetsChallengeState() {
        val activity = projectFile("src/main/java/io/legado/app/ui/browser/WebViewActivity.kt").readText()
        val layout = projectFile("src/main/res/layout/activity_web_view.xml").readText()

        assertFalse(activity.contains("CookieStore.setCookie("))
        assertTrue(activity.contains("viewModel.syncCookiesFromWebViewAsync("))
        assertTrue(activity.contains("override fun onRenderProcessGone("))
        assertTrue(activity.contains("WebViewPool.discard("))
        assertTrue(activity.contains("binding.btnVerificationDone.setOnClickListener"))
        assertTrue(activity.contains("binding.titleBar.setNavigationOnClickListener"))
        assertTrue(activity.contains("WebViewCookieSync.enableThirdPartyCookies(currentWebView, true)"))
        assertTrue(activity.contains("override fun onReceivedError("))
        assertTrue(activity.contains("hasMainFrameLoadError = true"))
        assertTrue(activity.contains("submitVerificationResult()"))
        assertTrue(activity.contains("isCloudflareChallenge = false"))
        val backCallback = activity.substringAfter("onBackPressedDispatcher.addCallback(this)")
            .substringBefore("override fun onCompatCreateOptionsMenu")
        assertFalse(backCallback.contains("finish()"))
        assertTrue(backCallback.contains("close()"))
        assertTrue(layout.contains("@+id/ll_verification_bar"))
        assertTrue(layout.contains("@+id/btn_verification_done"))
        assertTrue(layout.contains("@+id/tv_verification_status"))
    }

    @Test
    fun loginBackstageCookieManagerAndPoolKeepCookiesSafe() {
        val loginFragment = projectFile("src/main/java/io/legado/app/ui/login/WebViewLoginFragment.kt").readText()
        val backstage = projectFile("src/main/java/io/legado/app/help/http/BackstageWebView.kt").readText()
        val cookieStore = projectFile("src/main/java/io/legado/app/help/http/CookieStore.kt").readText()
        val cookieManager = projectFile("src/main/java/io/legado/app/help/http/CookieManager.kt").readText()
        val webViewPool = projectFile("src/main/java/io/legado/app/help/webView/WebViewPool.kt").readText()

        assertFalse(loginFragment.contains("CookieStore.setCookie("))
        assertTrue(loginFragment.contains("WebViewCookieSync.syncFromWebViewToTarget("))
        assertTrue(loginFragment.contains("WebViewCookieSync.enableThirdPartyCookies(webView, true)"))
        assertFalse(backstage.contains("CookieStore.setCookie("))
        assertTrue(backstage.contains("WebViewCookieSync.syncFromWebViewToTarget(it, pageUrl, url)"))
        assertTrue(backstage.contains("CacheManager.putMemory(resultCacheKey"))
        assertTrue(backstage.contains("override fun onReceivedError("))
        assertTrue(backstage.contains("override fun onRenderProcessGone("))
        assertTrue(backstage.contains("WebViewPool.discard("))
        val setWebCookieBody = cookieStore.substringAfter("fun setWebCookie(").substringBefore("override fun replaceCookie")
        assertTrue(setWebCookieBody.contains("cookieManager.flush()"))
        assertFalse(setWebCookieBody.contains("removeSessionCookies"))
        assertTrue(cookieStore.substringAfter("fun getKey(").substringBefore("override fun removeCookie").contains("NetworkUtils.getSubDomain(url)"))
        val removeCookieBody = cookieManager.substringAfter("fun removeCookie(").substringBefore("fun getCookieNoSession(")
        assertTrue(removeCookieBody.contains("CacheManager.deleteMemory(\"\${domain}_session_cookie\")"))
        assertTrue(removeCookieBody.contains("CookieStore.mapToCookie(cookieMap).orEmpty()"))
        assertTrue(cookieManager.substringAfter("fun applyToWebView(").contains("CookieStore.setWebCookie("))
        assertTrue(webViewPool.contains("WebViewCookieSync.enableThirdPartyCookies(this, false)"))
        assertTrue(webViewPool.contains("fun discard(pooledWebView: PooledWebView)"))
    }

    @Test
    fun verificationStringsExistInDefaultAndChineseLocales() {
        val enStrings = stringNames(projectFile("src/main/res/values/strings.xml"))
        val zhStrings = stringNames(projectFile("src/main/res/values-zh/strings.xml"))
        val requiredKeys = setOf(
            "verification_banner_ready",
            "verification_banner_challenge",
            "verification_banner_verifying",
            "verification_banner_failed",
            "verification_banner_failed_no_detail",
            "verification_back_retry_hint",
            "verification_done_action",
            "verification_code_empty",
        )

        assertTrue(enStrings.containsAll(requiredKeys))
        assertTrue(zhStrings.containsAll(requiredKeys))
    }

    @Test
    fun verificationImprovementsPreserveSessionOverridesLoadingRetryAndImageDialog() {
        val cookieStore = projectFile("src/main/java/io/legado/app/help/http/CookieStore.kt").readText()
        val webViewModel = projectFile("src/main/java/io/legado/app/ui/browser/WebViewModel.kt").readText()
        val webViewActivity = projectFile("src/main/java/io/legado/app/ui/browser/WebViewActivity.kt").readText()
        val helper = projectFile("src/main/java/io/legado/app/ui/browser/WebViewVerificationHelper.kt").readText()
        val codeDialog = projectFile("src/main/java/io/legado/app/ui/association/VerificationCodeDialog.kt").readText()
        val codeMenu = projectFile("src/main/res/menu/verification_code.xml").readText()

        assertTrue(cookieStore.substringAfter("override fun replaceCookie(").contains("CookieManager.removeSessionCookieKeys("))
        assertTrue(helper.contains("LOADING"))
        assertTrue(webViewModel.substringAfter("fun initData(").contains("onError: ((Throwable) -> Unit)? = null"))
        assertTrue(webViewModel.substringAfter("fun initData(").contains("headerMap.clear()"))
        assertTrue(webViewModel.substringAfter("fun initData(").contains("onError?.invoke("))
        assertTrue(webViewActivity.contains("private fun loadInitialPage()"))
        assertTrue(webViewActivity.substringAfter("private fun refresh()").substringBefore("private fun loadInitialPage()").contains("!hasLoadedInitialData"))
        assertTrue(webViewActivity.substringAfter("private fun updateVerificationBanner(").contains("VerificationBannerState.LOADING"))
        assertTrue(codeMenu.contains("menu_web_refresh"))
        assertTrue(codeDialog.contains("R.id.menu_web_refresh"))
        assertTrue(codeDialog.contains("EditorInfo.IME_ACTION_DONE"))
        assertTrue(codeDialog.contains("R.string.verification_code_empty"))
        assertTrue(codeDialog.contains("resource.config ?: Bitmap.Config.ARGB_8888"))
    }

    @Test
    fun phase2SearchPaginationRssAndLoginHardeningContractsHold() {
        val readRss = projectFile("src/main/java/io/legado/app/ui/rss/read/ReadRssActivity.kt").readText()
        val loginFragment = projectFile("src/main/java/io/legado/app/ui/login/WebViewLoginFragment.kt").readText()
        val bookContent = projectFile("src/main/java/io/legado/app/model/webBook/BookContent.kt").readText()
        val bookChapterList = projectFile("src/main/java/io/legado/app/model/webBook/BookChapterList.kt").readText()
        val searchModel = projectFile("src/main/java/io/legado/app/model/webBook/SearchModel.kt").readText()

        assertFalse(readRss.contains("CookieStore.setCookie("))
        assertTrue(readRss.contains("WebViewCookieSync.syncFromWebView("))
        assertTrue(readRss.contains("RssUrlFilter.compile("))
        assertTrue(readRss.contains("override fun onRenderProcessGone("))
        assertTrue(readRss.contains("WebViewPool.discard("))

        assertTrue(loginFragment.contains("WebViewCookieSync.syncFromWebViewToTarget("))
        assertTrue(loginFragment.contains("override fun onReceivedError("))
        assertTrue(loginFragment.contains("override fun onRenderProcessGone("))
        assertTrue(loginFragment.contains("override fun onDestroyView()"))
        assertTrue(loginFragment.contains("WebViewPool.discard("))

        assertTrue(bookContent.contains("getStrResponseAwait(jsStr = webJs)"))
        assertFalse(bookContent.contains("res.body!!"))
        assertTrue(bookChapterList.contains("book, nextUrl, res.url,"))
        assertFalse(bookChapterList.contains("res.body!!"))

        assertTrue(searchModel.contains("SearchResultMerger"))
        assertFalse(searchModel.contains("private suspend fun mergeItems("))
    }

    private fun stringNames(file: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length)
            .mapNotNull { nodes.item(it).attributes?.getNamedItem("name")?.nodeValue }
            .toSet()
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
