package io.legado.app.utils

import androidx.annotation.Keep
import io.legado.app.help.CacheManager
import java.util.concurrent.ConcurrentHashMap

/**
 * 发现按钮信息
 */
@Keep
class InfoMap(val sourceUrl: String): MutableMap<String, String> {
    @Volatile
    private var actualMap: ConcurrentHashMap<String, String>
    var needSave = false
    private var saveTime = 0

    init {
        val cache = CacheManager.get("infoMap_${sourceUrl}")
        val parsed = GSON.fromJsonObject<Map<String, String?>>(cache).getOrNull()
        actualMap = ConcurrentHashMap<String, String>().apply {
            parsed?.forEach { (k, v) ->
                if (v != null) put(k, v)
            }
        }
    }

    /**
     * time 保存时间 单位为秒
     */
    @JvmOverloads
    fun save(time: Int = 0, need: Boolean = true) {
        needSave = need
        saveTime = time
    }

    fun saveNow() {
        val snapshot = LinkedHashMap(actualMap)
        val json = GSON.toJson(snapshot)
        CacheManager.put("infoMap_${sourceUrl}", json, saveTime)
        needSave = false
    }

    fun get(): MutableMap<String, String> {
        return actualMap
    }

    fun set(value: Map<String, String>) {
        actualMap = ConcurrentHashMap(value)
    }

    override fun get(key: String) = actualMap[key]
    override fun put(key: String, value: String) = actualMap.put(key, value)
    override fun remove(key: String) = actualMap.remove(key)
    override fun putAll(from: Map<out String, String>) = actualMap.putAll(from)
    override fun containsKey(key: String) = actualMap.containsKey(key)
    override fun containsValue(value: String) = actualMap.containsValue(value)
    override val size get() = actualMap.size
    override val entries get() = actualMap.entries
    override val keys get() = actualMap.keys
    override val values get() = actualMap.values
    override fun isEmpty() = actualMap.isEmpty()
    override fun clear() = actualMap.clear()
}