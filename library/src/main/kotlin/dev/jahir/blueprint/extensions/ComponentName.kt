package dev.jahir.blueprint.extensions

import android.content.ComponentName

private const val COMPONENT_INFO_PREFIX = "ComponentInfo{"
private const val SHORTCUT_INFO_PREFIX = "ShortcutInfo{"

/**
 * Normalizes a "package/activity" string to "package/fullActivityName".
 * Expands shorthand "pkg/.Activity" to "pkg/pkg.Activity".
 * Returns null if the package or activity portion is blank or malformed.
 */
internal fun normalizeComponent(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val slash = trimmed.indexOf('/')
    if (slash <= 0 || slash >= trimmed.lastIndex) return null
    val pkg = trimmed.substring(0, slash).trim()
    val act = trimmed.substring(slash + 1).trim()
    if (pkg.isEmpty() || act.isEmpty() || '/' in act) return null
    val fullActivity = if (act.startsWith(".")) "$pkg$act" else act
    return "$pkg/$fullActivity"
}

/**
 * Normalizes a pinned shortcut identity into "ShortcutInfo{package/shortcutId}".
 */
internal fun normalizeShortcutKey(packageName: String?, shortcutId: String?): String? {
    val pkg = packageName?.trim().orEmpty()
    val id = shortcutId?.trim().orEmpty()
    if (pkg.isEmpty() || id.isEmpty() || '/' in pkg || '}' in pkg || '}' in id) return null
    return "$SHORTCUT_INFO_PREFIX$pkg/$id}"
}

/**
 * Extracts and normalizes "ComponentInfo{package/activity}" from appfilter.xml.
 */
internal fun parseAppFilterComponent(rawAttribute: String?): String? {
    val value = rawAttribute?.trim().orEmpty()
    if (value.isEmpty() || value.startsWith(":")) return null
    if (!value.startsWith(COMPONENT_INFO_PREFIX) || !value.endsWith("}")) return null
    val inner = value.substring(COMPONENT_INFO_PREFIX.length, value.length - 1)
    return normalizeComponent(inner)
}

/**
 * Extracts and normalizes optional "ShortcutInfo{package/shortcutId}" entries from appfilter.xml.
 */
internal fun parseAppFilterShortcut(rawAttribute: String?): String? {
    val value = rawAttribute?.trim().orEmpty()
    if (value.isEmpty() || value.startsWith(":")) return null
    if (!value.startsWith(SHORTCUT_INFO_PREFIX) || !value.endsWith("}")) return null
    val inner = value.substring(SHORTCUT_INFO_PREFIX.length, value.length - 1)
    val slash = inner.indexOf('/')
    if (slash <= 0 || slash >= inner.lastIndex) return null
    val pkg = inner.substring(0, slash)
    val id = inner.substring(slash + 1)
    return normalizeShortcutKey(pkg, id)
}

/**
 * Extracts either a normalized ComponentInfo entry ("pkg/fullActivity") or ShortcutInfo entry
 * ("ShortcutInfo{pkg/shortcutId}") from appfilter.xml.
 */
internal fun parseAppFilterEntry(rawAttribute: String?): String? =
    parseAppFilterComponent(rawAttribute) ?: parseAppFilterShortcut(rawAttribute)

/**
 * Parses a normalized or shorthand "package/activity" into an Android [ComponentName].
 */
internal fun parseComponentName(component: String?, fallbackPkg: String? = null): ComponentName? {
    val normalized = normalizeComponent(component) ?: return null
    val slash = normalized.indexOf('/')
    val pkg = normalized.substring(0, slash)
    val cls = normalized.substring(slash + 1)
    if (!fallbackPkg.isNullOrBlank() && pkg != fallbackPkg) return null
    return ComponentName(pkg, cls)
}

/**
 * Formats a concise activity suffix for disambiguating entries that share both package and label.
 */
internal fun shortActivityName(packageName: String, component: String): String {
    val normalized = normalizeComponent(component) ?: component
    val activity = normalized.substringAfter('/', normalized)
    return when {
        activity.startsWith("$packageName.") -> activity.removePrefix(packageName)
        else -> activity
    }
}
