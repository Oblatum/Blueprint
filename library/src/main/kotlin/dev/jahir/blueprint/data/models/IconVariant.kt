package dev.jahir.blueprint.data.models

import android.content.res.Resources
import dev.jahir.blueprint.R
import org.xmlpull.v1.XmlPullParser

/** The launcher alias is stable. Multiple systems and OEM components can share a semantic slot. */
data class IconVariant(
    val alias: String,
    val component: String,
    val standard: String,
    val variant: String,
    val slot: String = alias
) {
    companion object {
        fun read(resources: Resources): List<IconVariant> =
            IconSystem.read(resources).flatMap { it.icons }
    }
}

/** Optional metadata for packs that offer system-specific mappings. Preview names are originals. */
data class IconSystem(
    val key: String,
    val title: String,
    val subtitle: String,
    val brands: List<String>,
    val preview: List<String>,
    val icons: List<IconVariant>
) {
    private data class SlotComponent(
        val slot: String,
        val alias: String,
        val component: String,
        val standard: String
    )

    companion object {
        fun read(resources: Resources): List<IconSystem> = buildList {
            resources.getXml(R.xml.blueprint_icon_variants).use { parser ->
                fun attr(name: String): String {
                    val id = parser.getAttributeResourceValue(null, name, 0)
                    return if (id != 0) resources.getString(id)
                    else parser.getAttributeValue(null, name).orEmpty().trim()
                }
                fun words(name: String) = attr(name).split(' ').filter { it.isNotEmpty() }

                val slots = linkedMapOf<String, MutableList<SlotComponent>>()
                var activeSlotId: String? = null
                var activeSlotAlias = ""
                var activeSlotStandard = ""

                var group: IconSystem? = null
                val icons = mutableListOf<IconVariant>()
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    when (parser.eventType) {
                        XmlPullParser.START_TAG -> when (parser.name) {
                            "slot" -> {
                                val id = attr("id")
                                if (id.isNotEmpty()) {
                                    activeSlotId = id
                                    activeSlotAlias = attr("alias")
                                    activeSlotStandard = attr("standard")
                                    slots.getOrPut(id) { mutableListOf() }
                                }
                            }
                            "component" -> {
                                val slotId = activeSlotId ?: continue
                                val compName = attr("name")
                                val alias = attr("alias").ifEmpty { activeSlotAlias }
                                val standard = attr("standard").ifEmpty { activeSlotStandard }
                                if (alias.isNotEmpty() && '/' in compName && standard.isNotEmpty()) {
                                    slots.getValue(slotId).add(
                                        SlotComponent(slotId, alias, compName, standard)
                                    )
                                }
                            }
                            "system" -> group = IconSystem(
                                attr("key"), attr("title"), attr("subtitle"),
                                words("brands"), words("preview"), emptyList()
                            )
                            "override" -> {
                                val slotId = attr("slot")
                                val variant = attr("variant")
                                if (slotId.isNotEmpty() && variant.isNotEmpty()) {
                                    slots[slotId].orEmpty().forEach { entry ->
                                        icons.add(
                                            IconVariant(
                                                alias = entry.alias,
                                                component = entry.component,
                                                standard = entry.standard,
                                                variant = variant,
                                                slot = entry.slot
                                            )
                                        )
                                    }
                                }
                            }
                            "icon" -> {
                                val icon = IconVariant(
                                    attr("alias"), attr("component"), attr("standard"), attr("variant")
                                )
                                if (icon.alias.isNotEmpty() && '/' in icon.component &&
                                    icon.standard.isNotEmpty() && icon.variant.isNotEmpty()
                                ) icons.add(icon)
                            }
                        }
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "slot" -> {
                                activeSlotId = null
                                activeSlotAlias = ""
                                activeSlotStandard = ""
                            }
                            "system" -> {
                                add(checkNotNull(group).copy(icons = icons.toList()))
                                group = null
                                icons.clear()
                            }
                        }
                    }
                }
                // Also support the original flat <variants><icon .../>...</variants> catalog.
                if (icons.isNotEmpty()) {
                    add(IconSystem("", "", "", emptyList(), emptyList(), icons.toList()))
                }
            }
        }
    }
}
