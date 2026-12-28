package dev.jahir.blueprint.data.requests

import dev.jahir.blueprint.BuildConfig
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.extensions.normalizeComponent
import dev.jahir.blueprint.extensions.normalizeShortcutKey

object ShortcutScanSupport {
    val enabled: Boolean
        get() = BuildConfig.ENABLE_SHORTCUT_SCAN
}

enum class ShortcutScanSource {
    DUMPSYS_ROOT,
    HIDDEN_MAIN_FALLBACK,
    UNAVAILABLE
}

data class DiscoveredShortcut(
    val packageName: String,
    val shortcutId: String,
    val label: String,
    val targetComponent: String?,
    val hasExplicitComponent: Boolean,
    val bitmapPath: String? = null
)

data class ShortcutScanResult(
    val source: ShortcutScanSource,
    val items: List<DiscoveredShortcut>,
    val errorMessage: String? = null
)

data class ShortcutScanSummary(
    val source: ShortcutScanSource,
    val addedCount: Int,
    val totalFoundCount: Int
)

/**
 * Converts discovered shortcuts to unthemed [RequestApp] items against [themedEntries].
 * Checks both ComponentInfo ("pkg/fullActivity") and optional ShortcutInfo ("ShortcutInfo{pkg/id}").
 *
 * When a shortcut's resolved component matches a host launcher entry in [launcherComponents]
 * or is shared by multiple discovered shortcuts, it cannot be uniquely represented by that
 * ComponentInfo and falls back to its own `ShortcutInfo{pkg/id}` identity.
 */
internal fun filterUnthemedShortcuts(
    discovered: List<DiscoveredShortcut>,
    themedEntries: Set<String>,
    selfPackageName: String? = null,
    launcherComponents: Set<String> = emptySet()
): List<RequestApp> {
    val normalizedLauncherComponents = launcherComponents.mapNotNull { normalizeComponent(it) }.toSet()
    val componentCounts = discovered
        .mapNotNull { it.targetComponent?.let(::normalizeComponent) }
        .groupingBy { it }
        .eachCount()

    val result = ArrayList<RequestApp>()
    for (item in discovered) {
        if (item.packageName == selfPackageName) continue
        val shortcutKey = normalizeShortcutKey(item.packageName, item.shortcutId)
        val rawComp = item.targetComponent?.let { normalizeComponent(it) }
        val isAmbiguousComp = rawComp != null && (
            rawComp in normalizedLauncherComponents ||
                (componentCounts[rawComp] ?: 0) > 1
            )
        val effectiveComp = if (isAmbiguousComp) null else rawComp

        if (effectiveComp != null && effectiveComp in themedEntries) continue
        if (shortcutKey != null && shortcutKey in themedEntries) continue

        val componentValue = effectiveComp ?: shortcutKey ?: "${item.packageName}/${item.shortcutId}"
        val resolvedPkg = if (effectiveComp != null) {
            effectiveComp.substringBefore('/').ifBlank { item.packageName }
        } else {
            item.packageName
        }
        val formattedName = item.label.trim().replace(Regex("\\s+"), " ").ifBlank { item.shortcutId }

        result.add(
            RequestApp(
                name = formattedName,
                packageName = resolvedPkg,
                component = componentValue,
                shortcutId = item.shortcutId,
                isShortcut = true,
                hasExplicitComponent = effectiveComp != null,
                bitmapPath = item.bitmapPath
            )
        )
    }
    return result
}
