package dev.jahir.blueprint.extensions

import android.content.Context
import android.content.Intent
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.frames.extensions.resources.getAttributeValue
import dev.jahir.frames.extensions.resources.nextOrNull
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

fun Context.getIconDisplayName(icon: Icon): String {
    val fallback = icon.name
    val drawableName = getIconDrawableName(icon) ?: return fallback

    installedAppLabel(drawableName)?.let { return it }

    return IconNameMapping.get(this)[drawableName].orEmpty().ifBlank { fallback }
}

fun Context.getIconDrawableName(icon: Icon): String? =
    DrawableEntryNameCache.get(this, icon.resId)

fun Context.getMappedIconName(drawableName: String): String? =
    IconNameMapping.get(this)[drawableName]?.takeIf { it.isNotBlank() }

/**
 * Builds a `drawableName -> installedAppLabel` map using a single launcher query rather than
 * per-icon PackageManager lookups so search indexing stays fast on large icon libraries.
 */
fun Context.buildInstalledDrawableLabels(): Map<String, String> {
    val pm = packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = runCatching { pm.queryIntentActivitiesCompat(launcherIntent, 0) }
        .getOrDefault(emptyList())
    if (resolved.isEmpty()) return emptyMap()

    val labelByComponent = HashMap<String, String>(resolved.size)
    val labelByPackage = HashMap<String, String>(resolved.size)
    for (ri in resolved) {
        val ai = ri.activityInfo ?: continue
        val pkg = ai.packageName ?: continue
        val cls = ai.name ?: continue
        val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrNull().orEmpty()
        if (label.isEmpty()) continue
        labelByComponent.putIfAbsent("$pkg/$cls", label)
        labelByPackage.putIfAbsent(pkg, label)
    }

    val result = HashMap<String, String>()
    val byComponents = AppFilterPackages.getComponents(this)
    for ((drawableName, components) in byComponents) {
        for (raw in components) {
            val cn = parseComponentName(raw) ?: continue
            val exact = labelByComponent["${cn.packageName}/${cn.className}"]
            if (!exact.isNullOrBlank()) {
                result[drawableName] = exact
                break
            }
        }
    }
    val byPackages = AppFilterPackages.get(this)
    for ((drawableName, pkgs) in byPackages) {
        if (drawableName in result) continue
        for (pkg in pkgs) {
            val lbl = labelByPackage[pkg]
            if (!lbl.isNullOrBlank()) {
                result[drawableName] = lbl
                break
            }
        }
    }
    return result
}

/**
 * Builds a pre-lowercased search text index (`resId -> searchable text`) covering the formatted
 * icon name, raw drawable entry name, localized `appname.xml` name, and optional installed label.
 */
fun Context.buildIconSearchIndex(
    icons: Iterable<Icon>,
    installedLabels: Map<String, String> = emptyMap(),
): Map<Int, String> {
    val nameMap = IconNameMapping.get(this)
    val index = HashMap<Int, String>()
    for (icon in icons) {
        if (icon.resId in index) continue
        val drawableName = getIconDrawableName(icon).orEmpty()
        val mappedName = if (drawableName.isNotEmpty()) nameMap[drawableName].orEmpty() else ""
        val installed = if (drawableName.isNotEmpty()) installedLabels[drawableName].orEmpty() else ""
        val combined = buildString {
            append(icon.name)
            if (drawableName.isNotEmpty()) {
                append(' ')
                append(drawableName)
            }
            if (mappedName.isNotEmpty()) {
                append(' ')
                append(mappedName)
            }
            if (installed.isNotEmpty()) {
                append(' ')
                append(installed)
            }
        }.lowercase(Locale.ROOT)
        index[icon.resId] = combined
    }
    return index
}

fun Context.matchesIconQuery(
    icon: Icon,
    query: String,
    searchIndex: Map<Int, String>? = null,
): Boolean {
    val trimmed = query.trim().lowercase(Locale.ROOT)
    if (trimmed.isEmpty()) return true
    val tokens = trimmed.split(' ').filter { it.isNotEmpty() }
    val haystack = searchIndex?.get(icon.resId) ?: run {
        val drawableName = getIconDrawableName(icon).orEmpty()
        val mapped = if (drawableName.isNotEmpty()) IconNameMapping.get(this)[drawableName].orEmpty() else ""
        "${icon.name} $drawableName $mapped".lowercase(Locale.ROOT)
    }
    return tokens.all { token -> haystack.contains(token) }
}

private object DrawableEntryNameCache {
    private val lock = Any()
    private var cachedPkg: String? = null
    private val cache = HashMap<Int, String>()

    fun get(context: Context, resId: Int): String? {
        if (resId == 0) return null
        val pkg = context.packageName
        synchronized(lock) {
            if (cachedPkg != pkg) {
                cachedPkg = pkg
                cache.clear()
            }
            cache[resId]?.let { return it.ifEmpty { null } }
        }
        val entry = try {
            context.resources.getResourceEntryName(resId)
        } catch (_: Exception) {
            ""
        }
        synchronized(lock) {
            if (cachedPkg == pkg) {
                cache[resId] = entry
            }
        }
        return entry.ifEmpty { null }
    }
}

private object IconNameMapping {

    private data class CacheEntry(
        val packageName: String,
        val localeTag: String,
        val map: Map<String, String>,
    )

    private val lock = Any()

    @Volatile
    private var cached: CacheEntry? = null

    fun get(context: Context): Map<String, String> {
        val pkg = context.packageName
        val localeTag = context.getPrimaryLocaleTag()
        val current = cached
        if (current != null && current.packageName == pkg && current.localeTag == localeTag) {
            return current.map
        }

        synchronized(lock) {
            val second = cached
            if (second != null && second.packageName == pkg && second.localeTag == localeTag) {
                return second.map
            }

            val loaded = load(context)
            cached = CacheEntry(pkg, localeTag, loaded)
            return loaded
        }
    }

    private fun load(context: Context): Map<String, String> {
        val result = HashMap<String, String>()
        val parser = try {
            context.resources.getXml(R.xml.appname)
        } catch (_: Exception) {
            null
        } ?: return emptyMap()

        try {
            var event: Int? = parser.eventType
            while (event != null && event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val key = parser.getAttributeValue("drawable")
                        ?: parser.getAttributeValue("icon")
                        ?: parser.getAttributeValue("file")
                        ?: parser.getAttributeValue("key")

                    val value = parser.getAttributeValue("cn")
                        ?: parser.getAttributeValue("zh")
                        ?: parser.getAttributeValue("label")
                        ?: parser.getAttributeValue("title")
                        ?: parser.getAttributeValue("name")

                    if (!key.isNullOrBlank() && !value.isNullOrBlank()) {
                        result[key.trim()] = value.trim()
                    }
                }
                event = parser.nextOrNull()
            }
        } catch (_: Exception) {
            return emptyMap()
        } finally {
            try {
                parser.close()
            } catch (_: Exception) {
            }
        }

        return result
    }
}

private fun Context.getPrimaryLocaleTag(): String =
    (resources.configuration.locales[0] ?: Locale.getDefault()).toLanguageTag()

private fun Context.installedAppLabel(drawableName: String): String? {
    val pm = packageManager
    val mappedComponents = AppFilterPackages.getComponents(this)[drawableName].orEmpty()
    val parsed = mappedComponents.mapNotNull { parseComponentName(it) }

    // Prefer an active launcher entry first (using implicit per-package launcher queries so
    // ACTION_MAIN / CATEGORY_LAUNCHER filters are genuinely checked) so multi-entry apps resolve
    // to the exact desktop entry label rather than an internal or application-wide label.
    val launcherEntriesByPkg = HashMap<String, Map<String, android.content.pm.ResolveInfo>>()
    for (cn in parsed) {
        val entries = launcherEntriesByPkg.getOrPut(cn.packageName) {
            runCatching {
                val intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(cn.packageName)
                pm.queryIntentActivitiesCompat(intent, 0)
                    .mapNotNull { ri -> ri.activityInfo?.name?.let { it to ri } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
        val ri = entries[cn.className] ?: continue
        val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull()
        if (!label.isNullOrBlank()) return label
    }
    for (cn in parsed) {
        try {
            val label = pm.getActivityInfoCompat(cn, 0).loadLabel(pm).toString()
            if (label.isNotBlank()) return label
        } catch (_: Exception) {
        }
    }
    for (pkg in AppFilterPackages.get(this)[drawableName].orEmpty()) {
        try {
            val label = pm.getApplicationLabel(pm.getApplicationInfoCompat(pkg, 0)).toString()
            if (label.isNotBlank()) return label
        } catch (_: Exception) {
            // Another mapped package may be installed or visible.
        }
    }
    return null
}
