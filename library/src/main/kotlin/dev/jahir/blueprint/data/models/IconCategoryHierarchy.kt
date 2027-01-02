package dev.jahir.blueprint.data.models

import java.util.Locale

const val ICON_CATEGORY_ALL = "All"
const val ICON_CATEGORY_RECENT = "New and Update"
const val ICON_CATEGORY_SYSTEM = "System"
const val ICON_CATEGORY_SYSTEM_ALL = "System All"

private val SYSTEM_SUBCATEGORY_ORDER = listOf(
    "system basic",
    "basic",
    "xiaomi",
    "miui",
    "oppo",
    "oppo alt",
    "samsung",
    "vivo",
    "google",
    "huawei",
    "emui",
    "oneplus",
    "smartisan",
    "ios",
    "other systems",
    "xperia",
    "dynamic icon",
)

private val SYSTEM_SUBCATEGORY_SET = SYSTEM_SUBCATEGORY_ORDER.toSet()

fun isAllCategoryTitle(title: String): Boolean =
    title.trim().equals(ICON_CATEGORY_ALL, ignoreCase = true)

fun isRecentCategoryTitle(title: String): Boolean {
    val k = title.trim().lowercase(Locale.ROOT)
    return k == "new and update" || k == "new" || k == "updated" || k == "latest"
}

fun isSystemGroupTitle(title: String): Boolean =
    title.trim().equals(ICON_CATEGORY_SYSTEM, ignoreCase = true)

fun isSystemSubCategoryTitle(title: String): Boolean {
    val k = title.trim().lowercase(Locale.ROOT)
    return k in SYSTEM_SUBCATEGORY_SET
}

data class GroupedIconCategories(
    val primary: List<IconsCategory>,
    val systemSubCategories: List<IconsCategory>,
    val allUniqueIcons: List<Icon>,
) {
    fun resolveSystemIcons(selectedSubTitle: String?): List<Icon> {
        if (systemSubCategories.isEmpty()) {
            return primary.firstOrNull { isSystemGroupTitle(it.title) }?.getIcons().orEmpty()
        }
        val match = selectedSubTitle?.let { sel ->
            systemSubCategories.firstOrNull { it.title.equals(sel, ignoreCase = true) }
        }
        return (match ?: systemSubCategories.first()).getIcons()
    }
}

/**
 * Collapses brand/ROM system categories (System Basic, Xiaomi, OPPO, Samsung, Google, Huawei,
 * OnePlus, Other Systems, etc.) under a single top-level [ICON_CATEGORY_SYSTEM] category while
 * exposing those individual sub-categories for secondary filtering.
 *
 * When [recentOverrideIcons] is non-empty (e.g. sourced directly from structured changelog.xml),
 * it becomes the canonical icon list for [ICON_CATEGORY_RECENT].
 */
fun groupIconCategories(
    rawCategories: List<IconsCategory>,
    recentOverrideIcons: List<Icon>? = null,
): GroupedIconCategories {
    val nonEmpty = rawCategories.filter { it.getIcons().isNotEmpty() }
    val allCat = nonEmpty.firstOrNull { isAllCategoryTitle(it.title) }
    val rawRecentCat = nonEmpty.firstOrNull { isRecentCategoryTitle(it.title) }
    val rawSystemSubs = nonEmpty
        .filter { isSystemSubCategoryTitle(it.title) }
        .sortedBy { cat ->
            val idx = SYSTEM_SUBCATEGORY_ORDER.indexOf(cat.title.trim().lowercase(Locale.ROOT))
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    val rawSystemTop = nonEmpty.firstOrNull { isSystemGroupTitle(it.title) }
    val functionalCats = nonEmpty.filter { cat ->
        !isAllCategoryTitle(cat.title) &&
            !isRecentCategoryTitle(cat.title) &&
            !isSystemGroupTitle(cat.title) &&
            !isSystemSubCategoryTitle(cat.title)
    }

    val seenAll = HashSet<Int>()
    val allUnique = buildList {
        val preferredOrder = buildList {
            if (allCat != null) add(allCat)
            addAll(nonEmpty.filter { it != allCat })
        }
        preferredOrder.forEach { cat ->
            cat.getIcons().forEach { icon ->
                if (seenAll.add(icon.resId)) add(icon)
            }
        }
    }

    val effectiveRecentCat: IconsCategory? = when {
        !recentOverrideIcons.isNullOrEmpty() -> {
            val dedup = ArrayList(recentOverrideIcons.distinctBy { it.resId })
            IconsCategory(ICON_CATEGORY_RECENT, dedup)
        }
        rawRecentCat != null -> rawRecentCat
        else -> null
    }

    val mergedSystemIcons = buildList {
        val seen = HashSet<Int>()
        rawSystemSubs.forEach { sub ->
            sub.getIcons().forEach { icon ->
                if (seen.add(icon.resId)) add(icon)
            }
        }
        rawSystemTop?.getIcons()?.forEach { icon ->
            if (seen.add(icon.resId)) add(icon)
        }
    }

    val systemPrimaryCat = if (mergedSystemIcons.isNotEmpty()) {
        IconsCategory(ICON_CATEGORY_SYSTEM, ArrayList(mergedSystemIcons))
    } else null

    val systemSubList = if (rawSystemSubs.size > 1) {
        buildList {
            add(IconsCategory(ICON_CATEGORY_SYSTEM_ALL, ArrayList(mergedSystemIcons)))
            addAll(rawSystemSubs)
        }
    } else {
        rawSystemSubs
    }

    val effectiveAllCat = allCat ?: if (allUnique.isNotEmpty()) {
        IconsCategory(ICON_CATEGORY_ALL, ArrayList(allUnique))
    } else null

    val primary = buildList {
        if (effectiveAllCat != null) add(effectiveAllCat)
        if (effectiveRecentCat != null) add(effectiveRecentCat)
        if (systemPrimaryCat != null) add(systemPrimaryCat)
        addAll(functionalCats)
    }

    return GroupedIconCategories(
        primary = primary,
        systemSubCategories = systemSubList,
        allUniqueIcons = allUnique,
    )
}
