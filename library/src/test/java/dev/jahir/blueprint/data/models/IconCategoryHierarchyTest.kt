package dev.jahir.blueprint.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconCategoryHierarchyTest {

    @Test
    fun groupsSystemBrandsUnderSingleSystemCategoryWithSubFilters() {
        val raw = listOf(
            IconsCategory("New and Update", arrayListOf(Icon("ChatGPT", 10))),
            IconsCategory("OPPO Alt", arrayListOf(Icon("OPPO Camera Alt", 5))),
            IconsCategory("OPPO", arrayListOf(Icon("OPPO Camera", 2), Icon("OPPO Notes", 3))),
            IconsCategory("System Basic", arrayListOf(Icon("Phone", 1))),
            IconsCategory("Xiaomi", arrayListOf(Icon("MIUI Gallery", 4))),
            IconsCategory("AI", arrayListOf(Icon("ChatGPT", 10))),
            IconsCategory("Games", arrayListOf(Icon("Genshin", 20))),
            IconsCategory(
                "All",
                arrayListOf(
                    Icon("Phone", 1),
                    Icon("OPPO Camera", 2),
                    Icon("OPPO Notes", 3),
                    Icon("OPPO Camera Alt", 5),
                    Icon("MIUI Gallery", 4),
                    Icon("ChatGPT", 10),
                    Icon("Genshin", 20),
                ),
            ),
        )

        val grouped = groupIconCategories(raw)
        assertEquals(
            listOf("All", "New and Update", "System", "AI", "Games"),
            grouped.primary.map { it.title },
        )
        // System sub-categories start with "System All" followed by canonical brand order
        assertEquals(
            listOf("System All", "System Basic", "Xiaomi", "OPPO", "OPPO Alt"),
            grouped.systemSubCategories.map { it.title },
        )
        assertEquals(5, grouped.resolveSystemIcons("System All").size)
        assertEquals(listOf(4), grouped.resolveSystemIcons("Xiaomi").map { it.resId })
        assertEquals(listOf(2, 3), grouped.resolveSystemIcons("OPPO").map { it.resId })
        assertEquals(listOf(5), grouped.resolveSystemIcons("OPPO Alt").map { it.resId })
    }

    @Test
    fun recentOverrideIconsDriveNewAndUpdateCategory() {
        val raw = listOf(
            IconsCategory("New and Update", arrayListOf(Icon("OldRecent", 99))),
            IconsCategory("AI", arrayListOf(Icon("Claude", 11))),
            IconsCategory("All", arrayListOf(Icon("Claude", 11), Icon("OldRecent", 99))),
        )
        val override = listOf(Icon("Claude", 11))
        val grouped = groupIconCategories(raw, recentOverrideIcons = override)
        val recent = grouped.primary.first { isRecentCategoryTitle(it.title) }
        assertEquals(listOf(11), recent.getIcons().map { it.resId })
        assertTrue(grouped.allUniqueIcons.map { it.resId }.containsAll(listOf(11, 99)))
    }

    @Test
    fun trailingIconPacksExcludedFromAllTabStillSearchable() {
        val raw = listOf(
            IconsCategory("AI", arrayListOf(Icon("ChatGPT", 10))),
            IconsCategory("Games", arrayListOf(Icon("Genshin", 20))),
            IconsCategory("Icon Packs", arrayListOf(Icon("Bubblegum", 30))),
            IconsCategory("All", arrayListOf(Icon("ChatGPT", 10), Icon("Genshin", 20))),
        )
        val grouped = groupIconCategories(raw)
        assertEquals(listOf("All", "AI", "Games", "Icon Packs"), grouped.primary.map { it.title })
        val allTabIds = grouped.primary.first { isAllCategoryTitle(it.title) }.getIcons().map { it.resId }
        assertEquals(listOf(10, 20), allTabIds)
        assertTrue(grouped.allUniqueIcons.map { it.resId }.containsAll(listOf(10, 20, 30)))
    }
}
