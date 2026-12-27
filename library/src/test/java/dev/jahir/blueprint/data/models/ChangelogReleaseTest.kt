package dev.jahir.blueprint.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogReleaseTest {

    @Test
    fun accumulatorPreservesInterleavedItemsAndWebpIllustrations() {
        val acc = ChangelogXmlAccumulator()
        acc.onVersion(title = "v4.0.0", date = "2026-12-27", summary = "Major release")
        acc.onImage(
            src = "changelog/hero_light.webp",
            darkSrc = "changelog/hero_dark.webp",
            caption = "Hero banner",
            aspect = "16:9",
        )
        acc.onItem("First highlight")
        acc.onImage(src = "mask_compare.webp", caption = "Adaptive mask")
        acc.onItem("Second highlight")
        acc.onIcon("wechat", "added")
        acc.onIcon("jd", "updated")

        val releases = acc.finish()
        assertEquals(1, releases.size)
        val r = releases.first()
        assertEquals(listOf("First highlight", "Second highlight"), r.items)
        assertTrue(r.hasImages)
        assertEquals(2, r.images.size)
        assertEquals(4, r.blocks.size)

        val hero = (r.blocks[0] as ChangelogContentBlock.Illustration).image
        assertEquals("changelog/hero_light.webp", hero.src)
        assertEquals("changelog/hero_dark.webp", hero.darkSrc)
        assertEquals("Hero banner", hero.caption)
        assertEquals(16f / 9f, hero.aspectRatio!!, 0.001f)
        assertEquals(
            listOf("changelog/hero_dark.webp", "changelog/hero_light.webp"),
            hero.preferredSources(darkTheme = true),
        )
        assertEquals(
            listOf("changelog/hero_light.webp"),
            hero.preferredSources(darkTheme = false),
        )

        assertEquals("First highlight", (r.blocks[1] as ChangelogContentBlock.TextItem).text)
        assertEquals("mask_compare.webp", (r.blocks[2] as ChangelogContentBlock.Illustration).image.src)
        assertEquals("Second highlight", (r.blocks[3] as ChangelogContentBlock.TextItem).text)
        assertEquals(1, r.addedCount)
        assertEquals(1, r.updatedCount)
    }

    @Test
    fun imageOnlyReleaseIsPreserved() {
        val acc = ChangelogXmlAccumulator()
        acc.onVersion(title = "v4.0.1")
        acc.onImage(src = "changelog/preview.webp")
        val releases = acc.finish()
        assertEquals(1, releases.size)
        assertTrue(releases.first().hasImages)
        assertTrue(releases.first().items.isEmpty())
    }

    @Test
    fun assetCandidateResolutionSupportsWebpPathsAndBareNames() {
        assertEquals(
            listOf("changelog/v4_hero.webp"),
            resolveChangelogAssetCandidates("changelog/v4_hero.webp"),
        )
        assertEquals(
            listOf("changelog/v4_hero.webp", "changelog/v4_hero"),
            resolveChangelogAssetCandidates("/changelog/v4_hero"),
        )
        assertEquals(
            listOf("changelog/v4_hero.webp", "v4_hero.webp"),
            resolveChangelogAssetCandidates("v4_hero.webp"),
        )
        assertEquals(
            listOf("changelog/v4_hero.webp", "v4_hero.webp"),
            resolveChangelogAssetCandidates("v4_hero"),
        )
    }

    @Test
    fun aspectRatioParserHandlesColonSlashDecimalAndInvalidInputs() {
        assertEquals(16f / 9f, parseChangelogAspectRatio("16:9")!!, 0.001f)
        assertEquals(4f / 3f, parseChangelogAspectRatio("4 / 3")!!, 0.001f)
        assertEquals(2.0f, parseChangelogAspectRatio("2.0")!!, 0.001f)
        assertNull(parseChangelogAspectRatio(""))
        assertNull(parseChangelogAspectRatio("abc"))
        assertNull(parseChangelogAspectRatio("16:0"))
    }
}
