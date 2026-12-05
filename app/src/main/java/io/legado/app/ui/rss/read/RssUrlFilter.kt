package io.legado.app.ui.rss.read

import java.util.regex.PatternSyntaxException

internal class RssUrlFilter private constructor(
    private val mode: Mode,
    private val rules: List<Rule>,
) {
    internal enum class Mode {
        NONE,
        BLACKLIST,
        WHITELIST,
    }

    internal data class Rule(
        val literal: String,
        val regex: Regex?,
    ) {
        fun matches(url: String): Boolean {
            return url.startsWith(literal) || regex?.matches(url) == true
        }
    }

    fun shouldBlock(url: String): Boolean {
        return when (mode) {
            Mode.NONE -> false
            Mode.BLACKLIST -> rules.any { it.matches(url) }
            Mode.WHITELIST -> rules.none { it.matches(url) }
        }
    }

    companion object {
        fun compile(
            blacklistCsv: String?,
            whitelistCsv: String?,
            onInvalidRegex: (isBlacklist: Boolean, pattern: String, error: PatternSyntaxException) -> Unit = { _, _, _ -> },
        ): RssUrlFilter {
            val blacklistPatterns = parsePatterns(blacklistCsv)
            if (blacklistPatterns.isNotEmpty()) {
                val compiled = blacklistPatterns.map { compileRule(it, true, onInvalidRegex) }
                return RssUrlFilter(Mode.BLACKLIST, compiled)
            }
            val whitelistPatterns = parsePatterns(whitelistCsv)
            if (whitelistPatterns.isNotEmpty()) {
                val compiled = whitelistPatterns.map { compileRule(it, false, onInvalidRegex) }
                return RssUrlFilter(Mode.WHITELIST, compiled)
            }
            return RssUrlFilter(Mode.NONE, emptyList())
        }

        private fun parsePatterns(csv: String?): List<String> {
            if (csv.isNullOrBlank()) return emptyList()
            return csv.split(",").mapNotNull { part ->
                part.trim().takeIf { it.isNotEmpty() }
            }
        }

        private fun compileRule(
            pattern: String,
            isBlacklist: Boolean,
            onInvalidRegex: (Boolean, String, PatternSyntaxException) -> Unit,
        ): Rule {
            val regex = try {
                pattern.toRegex()
            } catch (e: PatternSyntaxException) {
                onInvalidRegex(isBlacklist, pattern, e)
                null
            }
            return Rule(pattern, regex)
        }
    }
}
