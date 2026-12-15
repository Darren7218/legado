@file:Suppress("unused")

package io.legado.app.help.http

import android.text.TextUtils
import androidx.annotation.Keep
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern.equalsRegex
import io.legado.app.constant.AppPattern.semicolonRegex
import io.legado.app.data.appDb
import io.legado.app.data.entities.Cookie
import io.legado.app.help.CacheManager
import io.legado.app.help.http.CookieManager.getCookieNoSession
import io.legado.app.help.http.CookieManager.mergeCookiesToMap
import io.legado.app.help.http.api.CookieManagerInterface
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.removeCookie
import io.legado.app.utils.splitNotBlank
import java.util.concurrent.ConcurrentHashMap

@Keep
object CookieStore : CookieManagerInterface {

    internal val cachedCookieDomains = ConcurrentHashMap.newKeySet<String>()
    private val domainLocks = Array(64) { Any() }

    internal inline fun <T> withDomainLock(domain: String, block: () -> T): T {
        val stripe = (domain.hashCode() and Int.MAX_VALUE) % domainLocks.size
        return synchronized(domainLocks[stripe], block)
    }

    internal fun clearMemoryCookies() {
        val iterator = cachedCookieDomains.iterator()
        while (iterator.hasNext()) {
            val domain = iterator.next()
            CacheManager.deleteMemory("${domain}_cookie")
            CacheManager.deleteMemory("${domain}_session_cookie")
            iterator.remove()
        }
    }

    /**
     *保存cookie到数据库，会自动识别url的二级域名
     */
    override fun setCookie(url: String, cookie: String?) {
        try {
            saveCookie(url, cookie)
        } catch (e: Exception) {
            AppLog.put("保存Cookie失败\n$e", e)
        }
    }

    private fun saveCookie(url: String, cookie: String?) {
        val domain = NetworkUtils.getSubDomain(url)
        withDomainLock(domain) {
            val cookieValue = cookie ?: ""
            appDb.cookieDao.insert(Cookie(domain, cookieValue))
            cachedCookieDomains.add(domain)
            CacheManager.putMemory("${domain}_cookie", cookieValue)
        }
    }

    fun setWebCookie(url: String, cookie: String) {
        if (cookie.isBlank()) return
        try {
            val cleanUrl = WebViewCookieSync.stripUrlOptions(url) ?: url
            val baseUrl = NetworkUtils.getBaseUrl(cleanUrl) ?: return
            val cookies = cookie.splitNotBlank(";")
            val cookieManager = android.webkit.CookieManager.getInstance()
            cookies.forEach {
                cookieManager.setCookie(baseUrl, it)
            }
            cookieManager.flush()
        } catch (e: Exception) {
            AppLog.put("设置WebCookie失败\n$e", e)
        }
    }

    override fun replaceCookie(url: String, cookie: String) {
        if (TextUtils.isEmpty(url) || TextUtils.isEmpty(cookie)) {
            return
        }
        val domain = NetworkUtils.getSubDomain(url)
        withDomainLock(domain) {
            setCookie(url, mergeCookie(url, cookie))
            val updatedKeys = cookieToMap(cookie).keys
            if (updatedKeys.isNotEmpty()) {
                CookieManager.removeSessionCookieKeys(domain, updatedKeys)
            }
        }
    }

    internal fun restoreCookie(url: String, cookie: String) {
        if (TextUtils.isEmpty(url) || TextUtils.isEmpty(cookie)) {
            return
        }
        val domain = NetworkUtils.getSubDomain(url)
        withDomainLock(domain) {
            saveCookie(url, mergeCookie(url, cookie))
        }
    }

    private fun mergeCookie(url: String, cookie: String): String {
        return mergeCookieValues(getCookieNoSession(url), cookie)
    }

    internal fun mergeCookieValues(oldCookie: String, cookie: String): String {
        if (oldCookie.isEmpty()) {
            return cookie
        }
        val cookieMap = cookieToMap(oldCookie)
        cookieMap.putAll(cookieToMap(cookie))
        return mapToCookie(cookieMap).orEmpty()
    }

    /**
     *获取url所属的二级域名的cookie
     */
    override fun getCookie(url: String): String {
        val domain = NetworkUtils.getSubDomain(url)

        val cookie = getCookieNoSession(url)
        val sessionCookie = CookieManager.getSessionCookie(domain)

        val cookieMap = mergeCookiesToMap(cookie, sessionCookie)

        return trimCookieMapToLimit(cookieMap) { removeKey ->
            CookieManager.removeCookie(url, removeKey)
        }
    }

    fun getKey(url: String, key: String): String {
        val domain = NetworkUtils.getSubDomain(url)
        val cookie = getCookieNoSession(url)
        val sessionCookie = CookieManager.getSessionCookie(domain)
        val cookieMap = mergeCookiesToMap(cookie, sessionCookie)
        return cookieMap[key] ?: ""
    }

    internal const val MAX_COOKIE_LENGTH = 4096

    private val protectedCookieNames = setOf(
        "cf_clearance",
        "__cf_bm",
        "sid",
        "jsessionid",
        "phpsessid",
    )

    private val protectedCookieSubstrings = listOf(
        "clearance",
        "session",
        "token",
        "auth",
    )

    internal fun trimCookieMapToLimit(
        cookieMap: MutableMap<String, String>,
        maxLength: Int = MAX_COOKIE_LENGTH,
        onRemove: (String) -> Unit = {},
    ): String {
        var ck = mapToCookie(cookieMap) ?: ""
        while (ck.length > maxLength) {
            val removeKey = selectEvictionKey(cookieMap) ?: break
            onRemove(removeKey)
            cookieMap.remove(removeKey)
            ck = mapToCookie(cookieMap) ?: ""
        }
        return ck
    }

    internal fun selectEvictionKey(cookieMap: Map<String, String>): String? {
        if (cookieMap.isEmpty()) return null
        val candidates = cookieMap.entries
            .filterNot { isProtectedCookieKey(it.key) }
            .ifEmpty { cookieMap.entries.toList() }
        return candidates.maxWithOrNull(
            compareBy<Map.Entry<String, String>> { it.key.length + it.value.length + 1 }
                .thenBy { it.key }
        )?.key
    }

    private fun isProtectedCookieKey(key: String): Boolean {
        val lower = key.lowercase()
        if (lower in protectedCookieNames) return true
        return protectedCookieSubstrings.any { lower.contains(it) }
    }

    override fun removeCookie(url: String) {
        val domain = NetworkUtils.getSubDomain(url)
        withDomainLock(domain) {
            appDb.cookieDao.delete(domain)
            CacheManager.deleteMemory("${domain}_cookie")
            CacheManager.deleteMemory("${domain}_session_cookie")
            cachedCookieDomains.remove(domain)
        }
        android.webkit.CookieManager.getInstance().removeCookie(url)
    }

    override fun cookieToMap(cookie: String): MutableMap<String, String> {
        val cookieMap = mutableMapOf<String, String>()
        if (cookie.isBlank()) {
            return cookieMap
        }
        val pairArray = cookie.split(semicolonRegex).dropLastWhile { it.isEmpty() }.toTypedArray()
        for (pair in pairArray) {
            val pairs = pair.split(equalsRegex, 2).dropLastWhile { it.isEmpty() }.toTypedArray()
            if (pairs.size <= 1) {
                continue
            }
            val key = pairs[0].trim { it <= ' ' }
            val value = pairs[1]
            if (value.isNotBlank() || value.trim { it <= ' ' } == "null") {
                cookieMap[key] = value.trim { it <= ' ' }
            }
        }
        return cookieMap
    }

    override fun mapToCookie(cookieMap: Map<String, String>?): String? {
        if (cookieMap.isNullOrEmpty()) {
            return null
        }
        val builder = StringBuilder()
        cookieMap.keys.forEachIndexed { index, key ->
            if (index > 0) builder.append("; ")
            builder.append(key).append("=").append(cookieMap[key])
        }
        return builder.toString()
    }

    fun clear() {
        appDb.cookieDao.deleteOkHttp()
        clearMemoryCookies()
    }

}
