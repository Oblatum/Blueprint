package dev.jahir.blueprint.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardMetricsTest {

    @Test
    fun adaptationCoverageHandlesZeroAndNormalValues() {
        val empty = AdaptationCoverage()
        assertFalse(empty.hasData)
        assertEquals(0, empty.total)
        assertEquals(0, empty.percent)

        val partial = AdaptationCoverage(adapted = 148, unadapted = 24)
        assertTrue(partial.hasData)
        assertEquals(172, partial.total)
        assertEquals(86, partial.percent)

        val complete = AdaptationCoverage(adapted = 50, unadapted = 0)
        assertEquals(100, complete.percent)
    }

    @Test
    fun iconLibraryBreakdownCountsRealCategoriesWithStrictDeduplication() {
        val all = IconsCategory(
            "All",
            arrayListOf(
                Icon("a", 1),
                Icon("b", 2),
                Icon("c", 3),
                Icon("d", 4),
                Icon("e", 5),
                Icon("f", 6),
            ),
        )
        // Meta category New and Update must NOT steal icons from real categories
        val recent = IconsCategory("New and Update", arrayListOf(Icon("a", 1), Icon("b", 2)))
        // System brand subcategories collapse into System (including OPPO Alt, vivo, iOS) and deduplicate id=2
        val miui = IconsCategory("MIUI", arrayListOf(Icon("b", 2), Icon("c", 3)))
        val oppoAlt = IconsCategory("OPPO Alt", arrayListOf(Icon("b", 2), Icon("f", 6)))
        val vivo = IconsCategory("vivo", arrayListOf(Icon("v1", 10)))
        val ios = IconsCategory("iOS", arrayListOf(Icon("i1", 11)))
        // Cross-category overlap: id=3 also appears in Tools, id=4 appears in Tools & Games
        val tools = IconsCategory("Tools", arrayListOf(Icon("c", 3), Icon("d", 4), Icon("e", 5)))
        val games = IconsCategory("Games", arrayListOf(Icon("d", 4), Icon("g", 7)))
        // Standalone trailing Icon Packs excluded from All is still counted in library total
        val iconPacks = IconsCategory("Icon Packs", arrayListOf(Icon("p1", 8), Icon("p2", 9)))

        val breakdown = computeIconLibraryBreakdown(
            listOf(all, recent, miui, oppoAlt, vivo, ios, tools, games, iconPacks),
        )
        assertTrue(breakdown.hasData)
        assertEquals(11, breakdown.total)
        assertEquals(2, breakdown.recentCount)
        // System gets {2, 3, 6, 10, 11} = 5; Tools gets {4, 5} = 2 (id=3 already claimed by System);
        // Icon Packs gets {8, 9} = 2; Games gets {7} = 1 (id=4 already claimed by Tools);
        // Uncategorized id=1 (only in All / New and Update) falls into Other = 1.
        assertEquals(5, breakdown.systemCount)
        assertEquals(1, breakdown.gamesCount)
        assertEquals(5, breakdown.regularCount)
        assertEquals(4, breakdown.categoryCount)
        assertEquals(
            listOf(
                IconBreakdownSegment("System", 5),
                IconBreakdownSegment("Tools", 2),
                IconBreakdownSegment("Icon Packs", 2),
                IconBreakdownSegment("Games", 1),
                IconBreakdownSegment("Other", 1, isOther = true),
            ),
            breakdown.segments,
        )
        assertEquals(breakdown.total, breakdown.segments.sumOf { it.count })
    }

    @Test
    fun iconLibraryBreakdownHandlesNoMetaOverlapCleanly() {
        val social = IconsCategory("Social", arrayListOf(Icon("s1", 1), Icon("s2", 2)))
        val ai = IconsCategory("AI", arrayListOf(Icon("a1", 3)))
        val all = IconsCategory("All", arrayListOf(Icon("s1", 1), Icon("s2", 2), Icon("a1", 3)))

        val breakdown = computeIconLibraryBreakdown(listOf(social, ai, all))
        assertEquals(3, breakdown.total)
        assertEquals(0, breakdown.recentCount)
        assertEquals(2, breakdown.categoryCount)
        assertEquals(
            listOf(
                IconBreakdownSegment("Social", 2),
                IconBreakdownSegment("AI", 1),
            ),
            breakdown.segments,
        )
        assertFalse(breakdown.segments.any { it.isOther })
    }
}
