package io.legado.app.help

import android.webkit.JavascriptInterface
import androidx.annotation.Keep
import androidx.collection.LruCache
import io.legado.app.data.appDb
import io.legado.app.data.entities.Cache
import io.legado.app.model.analyzeRule.QueryTTF
import io.legado.app.utils.ACache
import io.legado.app.utils.memorySize

private val queryTTFMap = LruCache<String, QueryTTF>(4)

/**
 * 最多只缓存不超过堆内存1/10（且不超过50M）的数据,防止OOM
 */
private val memoryCacheBudgetBytes: Int = io.legado.app.model.computeProportionalCacheBudget(
    maxMemoryBytes = Runtime.getRuntime().maxMemory(),
    configuredBytes = 1024 * 1024 * 50,
    divisor = 10,
    minBytes = 1024 * 1024 * 4,
    hardCapBytes = 1024 * 1024 * 50,
)

private val memoryLruCache = object : LruCache<String, Any>(memoryCacheBudgetBytes) {

    override fun sizeOf(key: String, value: Any): Int = when (value) {
        is String -> value.memorySize()
        is ByteArray -> value.size + 24
        is Collection<*> -> (value.size * 32 + 32).coerceAtLeast(32)
        is Map<*, *> -> (value.size * 48 + 32).coerceAtLeast(32)
        is Int, is Long, is Float, is Double, is Boolean -> 16
        else -> 64
    }

}

object AppCacheManager {

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            memoryLruCache.evictAll()
            queryTTFMap.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            memoryLruCache.trimToSize(memoryLruCache.size() / 2)
        }
    }

    fun put(key: String, queryTTF: QueryTTF) {
        queryTTFMap.put(key, queryTTF)
    }

    fun getQueryTTF(key: String): QueryTTF? {
        return queryTTFMap[key]
    }

    fun clearSourceVariables() {
        memoryLruCache.snapshot().keys.forEach {
            if (it.startsWith("v_")
                || it.startsWith("userInfo_")
                || it.startsWith("loginHeader_")
                || it.startsWith("sourceVariable_")
                || it.startsWith("infoMap_")
            ) {
                memoryLruCache.remove(it)
            }
        }
    }

}


@Keep
@Suppress("unused")
object CacheManager {

    /**
     * saveTime 单位为秒
     */
    @JvmOverloads
    @Synchronized
    fun put(key: String, value: Any, saveTime: Int = 0) {
        val deadline =
            if (saveTime == 0) 0L else System.currentTimeMillis() + saveTime * 1000L
        when (value) {
            is ByteArray -> ACache.get().put(key, value, saveTime)
            else -> {
                val valueStr = value.toString()
                val cache = Cache(key, valueStr, deadline)
                appDb.cacheDao.insert(cache)
                if (deadline == 0L) {
                    putMemory(key, valueStr)
                } else {
                    deleteMemory(key)
                }
            }
        }
    }

    fun putMemory(key: String, value: Any) {
        memoryLruCache.put(key, value)
    }

    //从内存中获取数据 使用lruCache
    fun getFromMemory(key: String): Any? {
        return memoryLruCache[key]
    }

    fun deleteMemory(key: String) {
        memoryLruCache.remove(key)
    }

    @Synchronized
    fun get(key: String): String? {
        getFromMemory(key)?.let {
            if (it is String) return it
        }
        val cache = appDb.cacheDao.get(key)
        if (cache != null && (cache.deadline == 0L || cache.deadline > System.currentTimeMillis())) {
            return cache.value?.also {
                if (cache.deadline == 0L) {
                    putMemory(key, it)
                }
            }
        }
        return null
    }

    @Synchronized
    fun get(key: String, onlyDisk: Boolean): String? {
        if (!onlyDisk) {
            return get(key)
        }
        val cache = appDb.cacheDao.get(key)
        if (cache != null && (cache.deadline == 0L || cache.deadline > System.currentTimeMillis())) {
            return cache.value
        }
        return null
    }

    fun getInt(key: String): Int? {
        when (val cached = getFromMemory(key)) {
            is Int -> return cached
            is Number -> return cached.toInt()
            is String -> return cached.toIntOrNull()
        }
        return get(key)?.toIntOrNull()
    }

    fun getLong(key: String): Long? {
        when (val cached = getFromMemory(key)) {
            is Long -> return cached
            is Number -> return cached.toLong()
            is String -> return cached.toLongOrNull()
        }
        return get(key)?.toLongOrNull()
    }

    fun getDouble(key: String): Double? {
        when (val cached = getFromMemory(key)) {
            is Double -> return cached
            is Number -> return cached.toDouble()
            is String -> return cached.toDoubleOrNull()
        }
        return get(key)?.toDoubleOrNull()
    }

    fun getFloat(key: String): Float? {
        when (val cached = getFromMemory(key)) {
            is Float -> return cached
            is Number -> return cached.toFloat()
            is String -> return cached.toFloatOrNull()
        }
        return get(key)?.toFloatOrNull()
    }

    fun getByteArray(key: String): ByteArray? {
        return ACache.get().getAsBinary(key)
    }

    fun putFile(key: String, value: String, saveTime: Int = 0) {
        ACache.get().put(key, value, saveTime)
    }

    fun getFile(key: String): String? {
        return ACache.get().getAsString(key)
    }

    @Synchronized
    fun delete(key: String) {
        appDb.cacheDao.delete(key)
        deleteMemory(key)
        ACache.get().remove(key)
    }
}

internal fun isReservedCacheKey(key: String): Boolean {
    return key == "webReadConfig" ||
        key.startsWith("loginHeader_") ||
        key.startsWith("userInfo_") ||
        key.startsWith("sourceVariable_") ||
        key.startsWith("webview_result_") ||
        key.startsWith("v_") ||
        key.startsWith("infoMap_") ||
        key.startsWith("cacheFile_") ||
        key.endsWith("_cookie") ||
        key.endsWith("_session_cookie") ||
        key.endsWith("_cookieJar")
}

@Keep
@Suppress("unused")
object WebCacheManager {
    @JvmOverloads
    @JavascriptInterface
    fun put(key: String, value: String, saveTime: Int = 0) {
        if (isReservedCacheKey(key)) return
        CacheManager.put(key, value, saveTime)
    }
    @JavascriptInterface
    fun putMemory(key: String, value: String) {
        if (isReservedCacheKey(key)) return
        memoryLruCache.put(key, value)
    }
    @JavascriptInterface
    fun getFromMemory(key: String): String? {
        if (isReservedCacheKey(key)) return null
        return memoryLruCache[key]?.toString()
    }
    @JavascriptInterface
    fun deleteMemory(key: String) {
        if (isReservedCacheKey(key)) return
        memoryLruCache.remove(key)
    }
    @JavascriptInterface
    @Synchronized
    fun get(key: String): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.get(key)
    }
    @JavascriptInterface
    @Synchronized
    fun get(key: String, onlyDisk: Boolean): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.get(key, onlyDisk)
    }
    @JavascriptInterface
    fun putFile(key: String, value: String, saveTime: Int = 0) {
        if (isReservedCacheKey(key)) return
        CacheManager.putFile(key, value, saveTime)
    }
    @JavascriptInterface
    fun getFile(key: String): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getFile(key)
    }
    @JavascriptInterface
    @Synchronized
    fun delete(key: String) {
        if (isReservedCacheKey(key)) return
        CacheManager.delete(key)
    }
}

@Keep
@Suppress("unused")
object ScriptCacheManager {
    @JvmOverloads
    fun put(key: String, value: Any, saveTime: Int = 0) {
        if (isReservedCacheKey(key)) return
        CacheManager.put(key, value, saveTime)
    }
    fun putMemory(key: String, value: Any) {
        if (isReservedCacheKey(key)) return
        CacheManager.putMemory(key, value)
    }
    fun getFromMemory(key: String): Any? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getFromMemory(key)
    }
    fun deleteMemory(key: String) {
        if (isReservedCacheKey(key)) return
        CacheManager.deleteMemory(key)
    }
    fun get(key: String): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.get(key)
    }
    fun get(key: String, onlyDisk: Boolean): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.get(key, onlyDisk)
    }
    fun getInt(key: String): Int? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getInt(key)
    }
    fun getLong(key: String): Long? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getLong(key)
    }
    fun getDouble(key: String): Double? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getDouble(key)
    }
    fun getFloat(key: String): Float? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getFloat(key)
    }
    fun getByteArray(key: String): ByteArray? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getByteArray(key)
    }
    fun putFile(key: String, value: String, saveTime: Int = 0) {
        if (isReservedCacheKey(key)) return
        CacheManager.putFile(key, value, saveTime)
    }
    fun getFile(key: String): String? {
        if (isReservedCacheKey(key)) return null
        return CacheManager.getFile(key)
    }
    fun delete(key: String) {
        if (isReservedCacheKey(key)) return
        CacheManager.delete(key)
    }
}
