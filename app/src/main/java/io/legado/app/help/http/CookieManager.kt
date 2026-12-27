package io.legado.app.help.http

import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.help.CacheManager
import io.legado.app.utils.NetworkUtils
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Connection

@Suppress("ConstPropertyName")
object CookieManager {
    /**
     * <domain>_session_cookie 会话期 cookie，应用重启后失效
     * <domain>_cookie cookies 缓存
     */

    const val cookieJarHeader = "CookieJar"

    /**
     * 从响应中保存Cookies
     */
    fun saveResponse(response: Response) {
        val url = response.request.url
        val headers = response.headers
        saveCookiesFromHeaders(url, headers)
    }

    fun saveResponse(response: Connection.Response) {
        val url = response.url().toHttpUrlOrNull() ?: return
        val headers = response.multiHeaders().toHeaders()
        saveCookiesFromHeaders(url, headers)
    }

    private fun saveCookiesFromHeaders(url: HttpUrl, headers: Headers) {
        val domain = NetworkUtils.getSubDomain(url.toString())
        val now = System.currentTimeMillis()
        val cookies = Cookie.parseAll(url, headers)
        val (expired, active) = cookies.partition { it.expiresAt <= now }
        if (expired.isNotEmpty()) {
            val expiredKeys = expired.mapTo(linkedSetOf()) { it.name }
            removePersistentCookieKeys(domain, expiredKeys)
            removeSessionCookieKeys(domain, expiredKeys)
        }

        val sessionCookie = active.filter { !it.persistent }.getString()
        updateSessionCookie(domain, sessionCookie)

        val cookieString = active.filter { it.persistent }.getString()
        CookieStore.replaceCookie(domain, cookieString)
    }

    internal fun removePersistentCookieKeys(domain: String, keys: Collection<String>) {
        if (keys.isEmpty()) return
        CookieStore.withDomainLock(domain) {
            val existing = loadCookieNoSessionLocked(domain)
            if (existing.isEmpty()) return
            val remaining = pruneCookieKeys(existing, keys.toSet())
            CookieStore.setCookie(domain, remaining.orEmpty())
        }
    }

    /**
     * 加载Cookies到请求中
     */
    fun loadRequest(request: Request): Request {
        val url = request.url.toString()
        val domain = NetworkUtils.getSubDomain(url)

        val cookie = CookieStore.getCookie(domain)
        val requestCookie = request.header("Cookie")

        val newCookie = mergeCookies(requestCookie, cookie) ?: return request

        kotlin.runCatching {
            return request.newBuilder()
                .header("Cookie", newCookie)
                .build()
        }.onFailure {
            CookieStore.removeCookie(url)
            val msg = "设置cookie出错，已清除cookie $domain cookie:$newCookie\n$it"
            AppLog.put(msg, it)
        }

        return request
    }

    private fun getSessionCookieMap(domain: String): MutableMap<String, String>? {
        return getSessionCookie(domain)?.let { CookieStore.cookieToMap(it) }
    }

    fun getSessionCookie(domain: String): String? {
        return CacheManager.getFromMemory("${domain}_session_cookie") as? String
    }

    private fun updateSessionCookie(domain: String, cookies: String) {
        if (cookies.isBlank()) return
        CookieStore.withDomainLock(domain) {
            val sessionCookie = getSessionCookie(domain)
            if (sessionCookie.isNullOrEmpty()) {
                CookieStore.cachedCookieDomains.add(domain)
                CacheManager.putMemory("${domain}_session_cookie", cookies)
                return
            }

            val ck = mergeCookies(sessionCookie, cookies) ?: return
            CookieStore.cachedCookieDomains.add(domain)
            CacheManager.putMemory("${domain}_session_cookie", ck)
        }
    }

    internal fun removeSessionCookieKeys(domain: String, keys: Collection<String>) {
        if (keys.isEmpty()) return
        CookieStore.withDomainLock(domain) {
            val sessionCookie = getSessionCookie(domain) ?: return
            val remaining = pruneCookieKeys(sessionCookie, keys.toSet())
            if (remaining.isNullOrEmpty()) {
                CacheManager.deleteMemory("${domain}_session_cookie")
            } else if (remaining != sessionCookie) {
                CookieStore.cachedCookieDomains.add(domain)
                CacheManager.putMemory("${domain}_session_cookie", remaining)
            }
        }
    }

    internal fun pruneCookieKeys(rawCookie: String?, keysToRemove: Set<String>): String? {
        if (rawCookie.isNullOrBlank() || keysToRemove.isEmpty()) {
            return rawCookie?.takeIf { it.isNotBlank() }
        }
        val filtered = CookieStore.cookieToMap(rawCookie).apply {
            keysToRemove.forEach { remove(it) }
        }
        return CookieStore.mapToCookie(filtered)
    }

    fun mergeCookies(vararg cookies: String?): String? {
        val cookieMap = mergeCookiesToMap(*cookies)
        return CookieStore.mapToCookie(cookieMap)
    }

    fun mergeCookiesToMap(vararg cookies: String?): MutableMap<String, String> {
        val merged = linkedMapOf<String, String>()
        cookies.forEach { cookie ->
            if (!cookie.isNullOrBlank()) {
                merged.putAll(CookieStore.cookieToMap(cookie))
            }
        }
        return merged
    }

    /**
     * 删除单个Cookie
     */
    fun removeCookie(url: String, key: String) {
        val domain = NetworkUtils.getSubDomain(url)
        CookieStore.withDomainLock(domain) {
            getSessionCookieMap(domain)?.let {
                if (it.remove(key) != null) {
                    val remainingSession = CookieStore.mapToCookie(it)
                    if (remainingSession.isNullOrEmpty()) {
                        CacheManager.deleteMemory("${domain}_session_cookie")
                    } else {
                        CookieStore.cachedCookieDomains.add(domain)
                        CacheManager.putMemory("${domain}_session_cookie", remainingSession)
                    }
                }
            }

            val cookie = getCookieNoSession(url)
            if (cookie.isNotEmpty()) {
                val cookieMap = CookieStore.cookieToMap(cookie)
                if (cookieMap.remove(key) != null) {
                    CookieStore.setCookie(url, CookieStore.mapToCookie(cookieMap).orEmpty())
                }
            }
        }
    }

    fun getCookieNoSession(url: String): String {
        val domain = NetworkUtils.getSubDomain(url)
        return CookieStore.withDomainLock(domain) {
            loadCookieNoSessionLocked(domain)
        }
    }

    private fun loadCookieNoSessionLocked(domain: String): String {
        val cacheCookie = CacheManager.getFromMemory("${domain}_cookie") as? String
        if (cacheCookie != null) {
            return cacheCookie
        }
        val loaded = appDb.cookieDao.get(domain)?.cookie ?: ""
        CookieStore.cachedCookieDomains.add(domain)
        CacheManager.putMemory("${domain}_cookie", loaded)
        return loaded
    }

    fun applyToWebView(url: String) {
        CookieStore.setWebCookie(url, CookieStore.getCookie(url))
    }

    fun List<Cookie>.getString() = buildString {
        this@getString.forEachIndexed { index, cookie ->
            if (index > 0) append("; ")
            append(cookie.name).append('=').append(cookie.value)
        }
    }

    private fun Map<String, List<String>>.toHeaders(): Headers {
        return Headers.Builder().apply {
            this@toHeaders.forEach { (k, v) ->
                if (!k.equals("Set-Cookie", ignoreCase = true)) return@forEach
                v.forEach {
                    runCatching { addUnsafeNonAscii(k, it) }
                }
            }
        }.build()
    }

}
