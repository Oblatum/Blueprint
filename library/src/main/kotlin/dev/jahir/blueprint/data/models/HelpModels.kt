package dev.jahir.blueprint.data.models

import java.util.Locale

enum class HelpActionType {
    OPEN_TAB_APPLY,
    OPEN_TAB_REQUEST,
    OPEN_SYSTEM_STYLES,
    OPEN_SETTINGS,
    OPEN_PRIVACY_POLICY,
}

data class HelpAction(
    val type: HelpActionType,
    val label: String,
)

data class HelpItem(
    val id: String,
    val question: String,
    val answer: String,
    val keywords: String = "",
    val action: HelpAction? = null,
)

data class HelpSection(
    val id: String,
    val title: String = "",
    val items: List<HelpItem>,
)

fun tokenizeHelpQuery(rawQuery: String): List<String> =
    rawQuery.trim()
        .split(WHITESPACE_REGEX)
        .asSequence()
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

fun filterHelpSections(
    sections: List<HelpSection>,
    rawQuery: String,
): List<HelpSection> {
    val tokens = tokenizeHelpQuery(rawQuery)
    if (tokens.isEmpty()) {
        return sections.filter { it.items.isNotEmpty() }
    }
    return sections.mapNotNull { section ->
        val matched = section.items.filter { item -> item.matchesAll(tokens) }
        if (matched.isEmpty()) null else section.copy(items = matched)
    }
}

private fun HelpItem.matchesAll(tokens: List<String>): Boolean =
    tokens.all { token ->
        question.contains(token, ignoreCase = true) ||
            answer.contains(token, ignoreCase = true) ||
            keywords.contains(token, ignoreCase = true)
    }

/**
 * Computes merged, non-overlapping inclusive character ranges in [text] matching any token in
 * [tokens] (case-insensitive). Uses direct [String.indexOf] so indices always stay in bounds.
 */
fun findHelpHighlightRanges(text: String, tokens: List<String>): List<IntRange> {
    if (text.isEmpty() || tokens.isEmpty()) return emptyList()
    val raw = ArrayList<IntRange>()
    for (token in tokens) {
        if (token.isEmpty()) continue
        var start = 0
        while (start < text.length) {
            val idx = text.indexOf(token, startIndex = start, ignoreCase = true)
            if (idx < 0) break
            val endInclusive = (idx + token.length - 1).coerceAtMost(text.lastIndex)
            if (idx <= endInclusive) {
                raw.add(idx..endInclusive)
            }
            start = idx + token.length
        }
    }
    if (raw.size <= 1) return raw
    raw.sortWith(compareBy<IntRange> { it.first }.thenBy { it.last })
    val merged = ArrayList<IntRange>(raw.size)
    var current = raw[0]
    for (i in 1 until raw.size) {
        val next = raw[i]
        current = if (next.first <= current.last + 1) {
            current.first..maxOf(current.last, next.last)
        } else {
            merged.add(current)
            next
        }
    }
    merged.add(current)
    return merged
}

private val WHITESPACE_REGEX = Regex("[\\s\\u3000]+")
