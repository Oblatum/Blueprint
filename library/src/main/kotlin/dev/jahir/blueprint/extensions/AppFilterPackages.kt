package dev.jahir.blueprint.extensions

import android.content.Context
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.IconVariant
import org.xmlpull.v1.XmlPullParser

/** Shared by installed labels and the app/store actions. Never cache the selected image. */
internal object AppFilterPackages {
    private var cachedFor: String? = null
    private var packages: Map<String, List<String>> = emptyMap()
    private var components: Map<String, List<String>> = emptyMap()

    @Synchronized
    fun get(context: Context): Map<String, List<String>> {
        ensureLoaded(context)
        return packages
    }

    @Synchronized
    fun getComponents(context: Context): Map<String, List<String>> {
        ensureLoaded(context)
        return components
    }

    private fun ensureLoaded(context: Context) {
        if (cachedFor == context.packageName) return
        val variants = runCatching { IconVariant.read(context.resources) }.getOrDefault(emptyList())
        val index = IconPackageIndex(variants)
        try {
            context.resources.getXml(R.xml.appfilter).use { parser ->
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
                    index.add(
                        parser.getAttributeValue(null, "drawable")?.trim().orEmpty(),
                        parser.getAttributeValue(null, "component")?.trim().orEmpty()
                    )
                }
            }
        } catch (_: Exception) {
            packages = emptyMap()
            components = emptyMap()
            return
        }
        cachedFor = context.packageName
        packages = index.toMap()
        components = index.toComponentMap()
    }
}

internal class IconPackageIndex(variants: List<IconVariant>) {
    private val aliases = variants.groupBy {
        it.alias to (normalizeComponent(it.component) ?: it.component.trim())
    }
    private val packages = mutableMapOf<String, MutableSet<String>>()
    private val components = mutableMapOf<String, MutableSet<String>>()

    fun add(drawable: String, component: String) {
        if (drawable.isEmpty()) return
        val trimmed = component.trim()
        if (trimmed.startsWith("ShortcutInfo{")) return
        val full = trimmed.substringAfter('{').substringBefore('}').trim()
        val normalized = normalizeComponent(full)
        val pkg = (normalized?.substringBefore('/') ?: full.substringBefore('/').substringBefore(' ')).trim()
        if ('.' !in pkg) return

        val aliasKey = normalized ?: full
        val matches = aliases[drawable to aliasKey]
        if (matches == null) {
            record(drawable, pkg, normalized)
        } else for (pair in matches) {
            record(pair.standard, pkg, normalized)
            record(pair.variant, pkg, normalized)
        }
    }

    private fun record(drawable: String, pkg: String, component: String?) {
        packages.getOrPut(drawable) { mutableSetOf() }.add(pkg)
        if (component != null) {
            components.getOrPut(drawable) { mutableSetOf() }.add(component)
        }
    }

    fun toMap(): Map<String, List<String>> = packages.mapValues { it.value.sorted() }

    fun toComponentMap(): Map<String, List<String>> = components.mapValues { it.value.sorted() }
}
