package dev.jahir.blueprint.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpModelsTest {

    private val sampleSections = listOf(
        HelpSection(
            id = "install",
            title = "Install",
            items = listOf(
                HelpItem(
                    id = "apply_pack",
                    question = "How to apply Oblatum?",
                    answer = "Use OPPO ColorOS or third-party launchers.",
                    keywords = "xiaomi redmi hyperos launcher",
                ),
                HelpItem(
                    id = "keep_installed",
                    question = "Can I uninstall after applying?",
                    answer = "Do not uninstall or freeze the icon pack.",
                    keywords = "remove delete reboot",
                ),
            ),
        ),
        HelpSection(
            id = "system",
            title = "System icons",
            items = listOf(
                HelpItem(
                    id = "oem_refresh",
                    question = "Home screen icons did not update?",
                    answer = "Reapply Oblatum to refresh launcher cache.",
                    keywords = "xiaomi hyperos cache refresh",
                ),
            ),
        ),
        HelpSection(
            id = "empty_section",
            title = "Empty",
            items = emptyList(),
        ),
    )

    @Test
    fun tokenizeSplitsAsciiAndFullWidthWhitespaceAndDeduplicates() {
        assertEquals(
            listOf("xiaomi", "刷新", "cache"),
            tokenizeHelpQuery("  Xiaomi\u3000刷新   XIAOMI\tCache  "),
        )
        assertTrue(tokenizeHelpQuery("   \u3000\t ").isEmpty())
    }

    @Test
    fun filterBlankQueryDropsEmptySectionsAndPreservesOrder() {
        val result = filterHelpSections(sampleSections, "   ")
        assertEquals(listOf("install", "system"), result.map { it.id })
        assertEquals(2, result[0].items.size)
        assertEquals(1, result[1].items.size)
    }

    @Test
    fun filterMultiWordAndMatchesAcrossQuestionAnswerAndKeywords() {
        // "xiaomi" only in keywords, "cache" in answer/keywords -> narrows strictly to oem_refresh
        val result = filterHelpSections(sampleSections, "Xiaomi\u3000cache")
        assertEquals(1, result.size)
        assertEquals("system", result[0].id)
        assertEquals(listOf("oem_refresh"), result[0].items.map { it.id })
    }

    @Test
    fun filterReturnsEmptyWhenNoItemMatchesAllTokens() {
        val result = filterHelpSections(sampleSections, "xiaomi uninstall")
        assertTrue(result.isEmpty())
    }

    @Test
    fun highlightRangesAreCaseInsensitiveMergedAndInBounds() {
        val text = "Xiaomi HyperOS icons on xiaomi launcher"
        val ranges = findHelpHighlightRanges(text, listOf("xiaomi", "omi"))
        assertEquals(listOf(0..5, 24..29), ranges)

        val adjacent = findHelpHighlightRanges("ColorOS", listOf("color", "os"))
        assertEquals(listOf(0..6), adjacent)

        assertTrue(findHelpHighlightRanges("", listOf("a")).isEmpty())
        assertTrue(findHelpHighlightRanges("abc", emptyList()).isEmpty())
    }
}
