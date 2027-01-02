package dev.jahir.blueprint.data.models

import android.content.Context
import dev.jahir.blueprint.R
import java.util.Locale
import kotlin.math.roundToInt

const val ICON_CATEGORY_OTHER = "Other"

data class IconBreakdownSegment(
    val title: String,
    val count: Int,
    val isOther: Boolean = false,
)

data class IconLibraryBreakdown(
    val total: Int,
    val recentCount: Int,
    val systemCount: Int,
    val gamesCount: Int,
    val regularCount: Int,
    val segments: List<IconBreakdownSegment> = emptyList(),
) {
    val recentPercent: Int
        get() = if (total > 0) ((recentCount * 100f) / total.toFloat()).roundToInt().coerceIn(0, 100) else 0

    val categoryCount: Int
        get() = segments.count { !it.isOther && it.count > 0 }

    val hasData: Boolean
        get() = total > 0
}

private val DEFAULT_RECENT_KEYS = setOf("new and update", "new", "updated", "latest")
private val DEFAULT_SYSTEM_KEYS = setOf(
    "basic",
    "system",
    "system all",
    "system basic",
    "google",
    "xiaomi",
    "miui",
    "huawei",
    "emui",
    "oppo",
    "oppo alt",
    "samsung",
    "vivo",
    "oneplus",
    "smartisan",
    "ios",
    "other systems",
    "xperia",
    "dynamic icon",
)
private val DEFAULT_GAME_KEYS = setOf("games", "game")

// Curated, perceptually balanced editorial hues shared by Blueprint M3 & HyperOS breakdown charts.
private val LIGHT_SEGMENT_PALETTE = intArrayOf(
    0xFF1FA074.toInt(), // Emerald
    0xFFE5940A.toInt(), // Amber
    0xFFE05A4F.toInt(), // Coral
    0xFF7C5CE6.toInt(), // Iris
    0xFF0EA5B7.toInt(), // Teal
    0xFFD96B98.toInt(), // Rose
    0xFF5E7CE2.toInt(), // Periwinkle
    0xFF65A30D.toInt(), // Olive
    0xFFD97736.toInt(), // Terracotta
    0xFF3B82A6.toInt(), // Steel Blue
    0xFF8B7355.toInt(), // Warm Umber
)

private val DARK_SEGMENT_PALETTE = intArrayOf(
    0xFF34D399.toInt(), // Mint
    0xFFFBBF24.toInt(), // Warm Gold
    0xFFF87171.toInt(), // Soft Coral
    0xFFA78BFA.toInt(), // Lavender
    0xFF22D3EE.toInt(), // Sky Cyan
    0xFFF472B6.toInt(), // Soft Rose
    0xFF818CF8.toInt(), // Periwinkle
    0xFFA3E635.toInt(), // Lime
    0xFFFB923C.toInt(), // Apricot
    0xFF60A5FA.toInt(), // Ice Blue
    0xFFD6B48C.toInt(), // Warm Sand
)

/**
 * Returns a consistent ARGB color for breakdown segment [index]:
 * - index 0 uses the theme [accentColor]
 * - [isOther] uses the muted neutral [otherColor]
 * - remaining segments cycle through a curated light/dark editorial palette.
 */
fun iconBreakdownSegmentColor(
    index: Int,
    isOther: Boolean,
    darkSurface: Boolean,
    accentColor: Int,
    otherColor: Int,
): Int {
    if (isOther) return otherColor
    if (index == 0) return accentColor
    val palette = if (darkSurface) DARK_SEGMENT_PALETTE else LIGHT_SEGMENT_PALETTE
    return palette[(index - 1) % palette.size]
}

fun Context.computeIconLibraryBreakdown(categories: List<IconsCategory>): IconLibraryBreakdown {
    val recentKeys = runCatching {
        resources.getStringArray(R.array.icon_breakdown_recent_categories)
            .map { it.trim().lowercase(Locale.ROOT) }.toSet()
    }.getOrDefault(DEFAULT_RECENT_KEYS).ifEmpty { DEFAULT_RECENT_KEYS }
    val systemKeys = runCatching {
        resources.getStringArray(R.array.icon_breakdown_system_categories)
            .map { it.trim().lowercase(Locale.ROOT) }.toSet()
    }.getOrDefault(DEFAULT_SYSTEM_KEYS).ifEmpty { DEFAULT_SYSTEM_KEYS }
    val gameKeys = runCatching {
        resources.getStringArray(R.array.icon_breakdown_games_categories)
            .map { it.trim().lowercase(Locale.ROOT) }.toSet()
    }.getOrDefault(DEFAULT_GAME_KEYS).ifEmpty { DEFAULT_GAME_KEYS }
    return computeIconLibraryBreakdown(categories, recentKeys, systemKeys, gameKeys)
}

/**
 * Computes a strictly deduplicated breakdown by real top-level categories:
 * - Meta tabs (`All`, `New and Update`) never create buckets or steal icons from real categories.
 * - System brand subcategories (`System Basic`, `Xiaomi`, `OPPO`, `OPPO Alt`, `Samsung`, etc.)
 *   collapse into a single `System` category.
 * - Cross-category duplicates are deduplicated deterministically so every icon is counted once
 *   and `segments.sumOf { it.count } == total`.
 * - Any uncategorized icons present only in `All` / `New and Update` fall into a trailing `Other`
 *   segment so totals always reconcile cleanly.
 */
fun computeIconLibraryBreakdown(
    categories: List<IconsCategory>,
    recentKeys: Set<String> = DEFAULT_RECENT_KEYS,
    systemKeys: Set<String> = DEFAULT_SYSTEM_KEYS,
    gameKeys: Set<String> = DEFAULT_GAME_KEYS,
): IconLibraryBreakdown {
    if (categories.isEmpty()) return IconLibraryBreakdown(0, 0, 0, 0, 0, emptyList())

    val allIds = HashSet<Int>()
    val recentIds = HashSet<Int>()
    val systemIds = LinkedHashSet<Int>()
    val functionalGroups = LinkedHashMap<String, Pair<String, LinkedHashSet<Int>>>()

    categories.forEach { cat ->
        val rawTitle = cat.title.trim()
        val key = rawTitle.lowercase(Locale.ROOT)
        val ids = cat.getIcons().map { it.resId }
        allIds.addAll(ids)

        when {
            isAllCategoryTitle(rawTitle) -> Unit
            key in recentKeys || isRecentCategoryTitle(rawTitle) -> recentIds.addAll(ids)
            key in systemKeys || isSystemGroupTitle(rawTitle) || isSystemSubCategoryTitle(rawTitle) -> {
                systemIds.addAll(ids)
            }
            rawTitle.isNotEmpty() && ids.isNotEmpty() -> {
                val existing = functionalGroups[key]
                if (existing != null) {
                    existing.second.addAll(ids)
                } else {
                    functionalGroups[key] = rawTitle to LinkedHashSet(ids)
                }
            }
        }
    }

    val total = allIds.size
    if (total == 0) return IconLibraryBreakdown(0, 0, 0, 0, 0, emptyList())

    // Strictly deduplicate across real categories in deterministic order (System first, then functional order).
    val claimedIds = HashSet<Int>(total)
    val orderedRealSegments = mutableListOf<Pair<Int, IconBreakdownSegment>>()
    var systemUniqueCount = 0
    var gamesUniqueCount = 0
    var orderIndex = 0

    if (systemIds.isNotEmpty()) {
        var count = 0
        systemIds.forEach { id -> if (claimedIds.add(id)) count++ }
        if (count > 0) {
            systemUniqueCount = count
            orderedRealSegments.add(orderIndex++ to IconBreakdownSegment(ICON_CATEGORY_SYSTEM, count))
        }
    }

    functionalGroups.forEach { (key, entry) ->
        val (displayTitle, ids) = entry
        var count = 0
        ids.forEach { id -> if (claimedIds.add(id)) count++ }
        if (count > 0) {
            if (key in gameKeys) gamesUniqueCount += count
            orderedRealSegments.add(orderIndex++ to IconBreakdownSegment(displayTitle, count))
        }
    }

    val sortedSegments = orderedRealSegments
        .sortedWith(compareByDescending<Pair<Int, IconBreakdownSegment>> { it.second.count }.thenBy { it.first })
        .map { it.second }
        .toMutableList()

    val uncategorizedCount = (total - claimedIds.size).coerceAtLeast(0)
    if (uncategorizedCount > 0) {
        sortedSegments.add(IconBreakdownSegment(ICON_CATEGORY_OTHER, uncategorizedCount, isOther = true))
    }

    val regularCount = (total - systemUniqueCount - gamesUniqueCount).coerceAtLeast(0)

    return IconLibraryBreakdown(
        total = total,
        recentCount = recentIds.size,
        systemCount = systemUniqueCount,
        gamesCount = gamesUniqueCount,
        regularCount = regularCount,
        segments = sortedSegments,
    )
}
