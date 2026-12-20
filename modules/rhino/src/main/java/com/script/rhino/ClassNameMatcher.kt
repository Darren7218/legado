package com.script.rhino

import androidx.collection.LruCache
import kotlin.math.min

class ClassNameMatcher(classNames: List<String>) {

    private val sortedClassNames = buildNormalizedPrefixes(classNames)
    private val matchCache = LruCache<String, Boolean>(64)

    fun match(className: String): Boolean {
        matchCache[className]?.let {
            return it
        }
        val match = matchInternal(className)
        matchCache.put(className, match)
        return match
    }

    private fun matchInternal(className: String): Boolean {
        val index = sortedClassNames.fastBinarySearch { prefix ->
            comparePrefix(className, prefix)
        }
        if (index >= 0) {
            return true
        }
        val prefix = sortedClassNames.getOrNull(-index - 2) ?: return false
        val boundary = className.getOrNull(prefix.length)
        return (boundary == '.' || boundary == '$') && className.startsWith(prefix)
    }

    private fun buildNormalizedPrefixes(classNames: List<String>): List<String> {
        val sorted = classNames.filter { it.isNotEmpty() }.sorted()
        val result = ArrayList<String>(sorted.size)
        for (entry in sorted) {
            val prev = result.lastOrNull()
            if (prev != null && isSameOrDescendant(entry, prev)) {
                continue
            }
            result.add(entry)
        }
        return result
    }

    private fun isSameOrDescendant(candidate: String, prefix: String): Boolean {
        if (candidate == prefix) return true
        if (!candidate.startsWith(prefix)) return false
        val boundary = candidate[prefix.length]
        return boundary == '.' || boundary == '$'
    }

    private fun comparePrefix(className: String, prefix: String): Int {
        val len = min(className.length, prefix.length)
        for (i in 0 ..< len) {
            val c1 = className[i]
            val c2 = prefix[i]
            if (c1 != c2) return c2 - c1
        }
        return prefix.length - className.length
    }

}
