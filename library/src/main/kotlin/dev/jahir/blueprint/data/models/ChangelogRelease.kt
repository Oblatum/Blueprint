package dev.jahir.blueprint.data.models

import android.content.Context
import android.content.res.XmlResourceParser
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.annotation.XmlRes
import dev.jahir.blueprint.extensions.blueprintFormat
import dev.jahir.blueprint.extensions.clean
import dev.jahir.blueprint.extensions.drawableRes
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.xmlpull.v1.XmlPullParser

enum class ChangelogIconChange {
    ADDED,
    UPDATED,
}

data class ChangelogIconEntry(
    val drawableName: String,
    val change: ChangelogIconChange = ChangelogIconChange.ADDED,
)

/**
 * WebP illustration entry declared in `res/xml/changelog.xml` via `<image ... />`:
 * - [src]: Asset path under `assets/changelog/` (e.g. `"changelog/v4_hero.webp"` or `"v4_hero.webp"`)
 *   or a WebP drawable resource name (e.g. `"changelog_v4_hero"`).
 * - [darkSrc]: Optional dark-mode WebP variant automatically preferred when dark theme is active.
 * - [caption]: Optional short caption rendered subtly beneath the illustration.
 * - [aspectRatio]: Optional aspect hint (e.g. `"16:9"` or `"1.78"`) used before async decode finishes.
 */
data class ChangelogImageEntry(
    val src: String,
    val darkSrc: String = "",
    val caption: String = "",
    val aspectRatio: Float? = null,
) {
    fun preferredSources(darkTheme: Boolean): List<String> = buildList(2) {
        if (darkTheme && darkSrc.isNotBlank()) add(darkSrc)
        if (src.isNotBlank() && (!darkTheme || src != darkSrc)) add(src)
    }
}

sealed class ChangelogContentBlock {
    data class SectionHeader(
        val title: String,
        val muted: Boolean = false,
    ) : ChangelogContentBlock()
    data class TextItem(
        val text: String,
        val leadTitle: String = "",
    ) : ChangelogContentBlock()
    data class Illustration(val image: ChangelogImageEntry) : ChangelogContentBlock()
}

data class ChangelogRelease(
    val title: String,
    val date: String = "",
    val summary: String = "",
    val lead: String = "",
    val items: List<String> = emptyList(),
    val iconEntries: List<ChangelogIconEntry> = emptyList(),
    val blocks: List<ChangelogContentBlock> = items.map { ChangelogContentBlock.TextItem(it) },
) {
    val addedCount: Int
        get() = iconEntries.count { it.change == ChangelogIconChange.ADDED }

    val updatedCount: Int
        get() = iconEntries.count { it.change == ChangelogIconChange.UPDATED }

    val hasIcons: Boolean
        get() = iconEntries.isNotEmpty()

    val images: List<ChangelogImageEntry>
        get() = blocks.mapNotNull { (it as? ChangelogContentBlock.Illustration)?.image }

    val hasImages: Boolean
        get() = blocks.any { it is ChangelogContentBlock.Illustration }

    val displaySummary: String
        get() = summary.ifBlank { items.joinToString(" · ") }

    fun resolveIcons(
        context: Context,
        catalogByResId: Map<Int, Icon> = emptyMap(),
        changeFilter: ChangelogIconChange? = null,
    ): List<Icon> {
        val entries = if (changeFilter == null) iconEntries
        else iconEntries.filter { it.change == changeFilter }
        val seen = HashSet<Int>(entries.size)
        return buildList(entries.size) {
            entries.forEach { entry ->
                val resId = context.drawableRes(entry.drawableName)
                if (resId != 0 && seen.add(resId)) {
                    add(
                        catalogByResId[resId]
                            ?: Icon(entry.drawableName.clean().blueprintFormat(), resId),
                    )
                }
            }
        }
    }
}

/** Parses `"16:9"`, `"4/3"`, or `"1.78"` aspect ratio hints into a clamped positive float. */
fun parseChangelogAspectRatio(raw: String): Float? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val sep = trimmed.indexOfAny(charArrayOf(':', '/'))
    val ratio = if (sep > 0) {
        val w = trimmed.substring(0, sep).trim().toFloatOrNull()
        val h = trimmed.substring(sep + 1).trim().toFloatOrNull()
        if (w != null && h != null && w > 0f && h > 0f) w / h else null
    } else {
        trimmed.toFloatOrNull()?.takeIf { it > 0f }
    }
    return ratio?.coerceIn(0.4f, 4.0f)
}

/**
 * Resolves candidate asset paths (in priority order) for a WebP changelog illustration source:
 * - `"changelog/foo.webp"` -> `["changelog/foo.webp"]`
 * - `"changelog/foo"` -> `["changelog/foo.webp", "changelog/foo"]`
 * - `"foo.webp"` -> `["changelog/foo.webp", "foo.webp"]`
 * - `"foo"` -> `["changelog/foo.webp", "foo.webp"]`
 */
fun resolveChangelogAssetCandidates(rawSrc: String): List<String> {
    val cleaned = rawSrc.trim().removePrefix("/")
    if (cleaned.isEmpty()) return emptyList()
    val hasSlash = cleaned.contains('/')
    val hasWebpExt = cleaned.endsWith(".webp", ignoreCase = true)
    val hasAnyExt = cleaned.substringAfterLast('/').contains('.')
    return buildList(3) {
        if (hasSlash) {
            if (hasAnyExt) {
                add(cleaned)
            } else {
                add("$cleaned.webp")
                add(cleaned)
            }
        } else if (hasWebpExt) {
            add("changelog/$cleaned")
            add(cleaned)
        } else if (hasAnyExt) {
            add("changelog/$cleaned")
            add(cleaned)
        } else {
            add("changelog/$cleaned.webp")
            add("$cleaned.webp")
        }
    }.distinct()
}

/**
 * Pure-Kotlin accumulator for `res/xml/changelog.xml` tags, shared between runtime XML parsing
 * and JVM unit tests.
 */
internal class ChangelogXmlAccumulator {
    private val releases = mutableListOf<ChangelogRelease>()
    private var currentTitle: String? = null
    private var currentDate = ""
    private var currentSummary = ""
    private var currentLead = ""
    private val currentItems = mutableListOf<String>()
    private val currentBlocks = mutableListOf<ChangelogContentBlock>()
    private val currentIcons = mutableListOf<ChangelogIconEntry>()

    fun onVersion(
        title: String,
        date: String = "",
        summary: String = "",
        lead: String = "",
    ) {
        flush()
        currentTitle = title.trim()
        currentDate = date.trim()
        currentSummary = summary.trim()
        currentLead = lead.trim()
    }

    fun onSection(title: String, muted: Boolean = false) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        currentBlocks.add(ChangelogContentBlock.SectionHeader(title = clean, muted = muted))
    }

    fun onItem(text: String, title: String = "") {
        val cleanText = text.trim()
        val cleanTitle = title.trim()
        if (cleanText.isEmpty() && cleanTitle.isEmpty()) return
        val resolvedText = cleanText.ifEmpty { cleanTitle }
        val resolvedTitle = if (cleanText.isNotEmpty()) cleanTitle else ""
        currentItems.add(
            if (resolvedTitle.isNotEmpty()) "$resolvedTitle · $resolvedText" else resolvedText,
        )
        currentBlocks.add(
            ChangelogContentBlock.TextItem(
                text = resolvedText,
                leadTitle = resolvedTitle,
            ),
        )
    }

    fun onImage(
        src: String,
        darkSrc: String = "",
        caption: String = "",
        aspect: String = "",
    ) {
        val cleanSrc = src.trim()
        val cleanDark = darkSrc.trim()
        if (cleanSrc.isEmpty() && cleanDark.isEmpty()) return
        val resolvedSrc = cleanSrc.ifEmpty { cleanDark }
        val entry = ChangelogImageEntry(
            src = resolvedSrc,
            darkSrc = if (cleanSrc.isNotEmpty()) cleanDark else "",
            caption = caption.trim(),
            aspectRatio = parseChangelogAspectRatio(aspect),
        )
        currentBlocks.add(ChangelogContentBlock.Illustration(entry))
    }

    fun onIcon(drawable: String, rawChange: String = "") {
        val clean = drawable.trim()
        if (clean.isEmpty()) return
        val change = when (rawChange.trim().lowercase()) {
            "updated", "update", "redesigned", "refreshed" -> ChangelogIconChange.UPDATED
            else -> ChangelogIconChange.ADDED
        }
        currentIcons.add(ChangelogIconEntry(clean, change))
    }

    fun finish(): List<ChangelogRelease> {
        flush()
        return releases.toList()
    }

    private fun pruneEmptySections(blocks: List<ChangelogContentBlock>): List<ChangelogContentBlock> {
        if (blocks.isEmpty()) return emptyList()
        val out = ArrayList<ChangelogContentBlock>(blocks.size)
        var pendingHeader: ChangelogContentBlock.SectionHeader? = null
        for (block in blocks) {
            when (block) {
                is ChangelogContentBlock.SectionHeader -> pendingHeader = block
                else -> {
                    pendingHeader?.let {
                        out.add(it)
                        pendingHeader = null
                    }
                    out.add(block)
                }
            }
        }
        return out
    }

    private fun flush() {
        val title = currentTitle
        val prunedBlocks = pruneEmptySections(currentBlocks)
        if (
            !title.isNullOrBlank() &&
            (
                prunedBlocks.isNotEmpty() ||
                    currentItems.isNotEmpty() ||
                    currentIcons.isNotEmpty() ||
                    currentSummary.isNotBlank() ||
                    currentLead.isNotBlank()
                )
        ) {
            releases.add(
                ChangelogRelease(
                    title = title,
                    date = currentDate,
                    summary = currentSummary,
                    lead = currentLead,
                    items = currentItems.toList(),
                    iconEntries = currentIcons.distinctBy { it.drawableName },
                    blocks = prunedBlocks,
                ),
            )
        }
        currentDate = ""
        currentSummary = ""
        currentLead = ""
        currentItems.clear()
        currentBlocks.clear()
        currentIcons.clear()
    }
}

/**
 * Shared WebP changelog illustration loader with OOM-safe bounded downsampling and in-memory
 * [LruCache]. Supports both `assets/changelog/*.webp` (recommended) and `res/drawable*/*.webp`
 * across Oblatum Paper, HyperOS, and Material 3 styles.
 */
object ChangelogImageLoader {
    private val maxCacheKb = (Runtime.getRuntime().maxMemory() / 1024L / 16L)
        .toInt()
        .coerceIn(4 * 1024, 24 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            maxOf(1, value.allocationByteCount / 1024)
    }

    private val executor: ExecutorService by lazy {
        Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "ChangelogWebpLoader").apply { isDaemon = true }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    fun cacheKey(entry: ChangelogImageEntry, darkTheme: Boolean, maxWidthPx: Int): String =
        "${entry.src}|${entry.darkSrc}|$darkTheme|${maxWidthPx.coerceIn(256, 2048)}"

    fun getCached(entry: ChangelogImageEntry, darkTheme: Boolean, maxWidthPx: Int): Bitmap? =
        cache.get(cacheKey(entry, darkTheme, maxWidthPx))

    fun loadBlocking(
        context: Context,
        entry: ChangelogImageEntry,
        darkTheme: Boolean,
        maxWidthPx: Int = 1440,
    ): Bitmap? {
        val targetWidth = maxWidthPx.coerceIn(256, 2048)
        val key = cacheKey(entry, darkTheme, targetWidth)
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val appCtx = context.applicationContext
        val decoded = entry.preferredSources(darkTheme).firstNotNullOfOrNull { source ->
            decodeFromAssets(appCtx, source, targetWidth)
                ?: decodeFromDrawable(appCtx, source, targetWidth)
        } ?: return null

        cache.put(key, decoded)
        return decoded
    }

    fun loadAsync(
        context: Context,
        entry: ChangelogImageEntry,
        darkTheme: Boolean,
        maxWidthPx: Int = 1440,
        onResult: (Bitmap?) -> Unit,
    ) {
        val targetWidth = maxWidthPx.coerceIn(256, 2048)
        getCached(entry, darkTheme, targetWidth)?.let { cached ->
            if (!cached.isRecycled) {
                onResult(cached)
                return
            }
        }
        val appCtx = context.applicationContext
        executor.execute {
            val bmp = runCatching { loadBlocking(appCtx, entry, darkTheme, targetWidth) }.getOrNull()
            mainHandler.post { onResult(bmp) }
        }
    }

    private fun decodeFromAssets(context: Context, source: String, maxWidthPx: Int): Bitmap? {
        val candidates = resolveChangelogAssetCandidates(source)
        for (assetPath in candidates) {
            val bmp = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxWidthPx)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.assets.open(assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        return null
    }

    private fun decodeFromDrawable(context: Context, source: String, maxWidthPx: Int): Bitmap? {
        val cleanName = source.trim()
            .substringAfterLast('/')
            .removeSuffix(".webp")
            .removeSuffix(".WEBP")
        if (cleanName.isEmpty() || cleanName.contains('.')) return null
        val resId = context.drawableRes(cleanName)
        if (resId == 0) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxWidthPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)
        }.getOrNull()
    }

    private fun computeInSampleSize(srcWidth: Int, srcHeight: Int, maxWidthPx: Int): Int {
        var sample = 1
        val maxHeightPx = (maxWidthPx * 2.5f).toInt()
        while ((srcWidth / (sample * 2)) >= maxWidthPx || (srcHeight / (sample * 2)) >= maxHeightPx) {
            sample *= 2
        }
        return sample
    }
}

fun Context.loadDefaultChangelogReleases(): List<ChangelogRelease> {
    @Suppress("DiscouragedApi")
    val resId = resources.getIdentifier("changelog", "xml", packageName)
    if (resId == 0) return emptyList()
    return loadChangelogReleases(resId)
}

fun Context.loadChangelogReleases(@XmlRes changelogResId: Int): List<ChangelogRelease> {
    val accumulator = ChangelogXmlAccumulator()

    fun XmlResourceParser.attrText(vararg names: String): String {
        for (name in names) {
            val resId = getAttributeResourceValue(null, name, 0)
            val value = if (resId != 0) getString(resId).trim()
            else getAttributeValue(null, name).orEmpty().trim()
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    runCatching {
        resources.getXml(changelogResId).use { parser ->
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "version" -> {
                            accumulator.onVersion(
                                title = parser.attrText("title"),
                                date = parser.attrText("date"),
                                summary = parser.attrText("summary"),
                                lead = parser.attrText("lead"),
                            )
                        }
                        "section" -> {
                            accumulator.onSection(
                                title = parser.attrText("title"),
                                muted = parser.attrText("tone").equals("muted", ignoreCase = true),
                            )
                        }
                        "item" -> {
                            accumulator.onItem(
                                text = parser.attrText("text"),
                                title = parser.attrText("title"),
                            )
                        }
                        "image", "illustration" -> {
                            accumulator.onImage(
                                src = parser.attrText("src", "asset", "drawable"),
                                darkSrc = parser.attrText("darkSrc", "dark_src", "darkDrawable"),
                                caption = parser.attrText("caption", "alt"),
                                aspect = parser.attrText("aspect"),
                            )
                        }
                        "icon" -> {
                            accumulator.onIcon(
                                drawable = parser.attrText("drawable"),
                                rawChange = parser.attrText("change"),
                            )
                        }
                    }
                }
                event = parser.next()
            }
        }
    }
    return accumulator.finish()
}
