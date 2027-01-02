package dev.jahir.blueprint.data.models

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import dev.jahir.blueprint.R

data class ExtraChannelItem(
    val title: String,
    val description: String = "",
    val url: String = "",
    val notice: String = "",
    val noticeActionLabel: String = "",
    val id: String = "",
) {
    val hasNotice: Boolean
        get() = notice.isNotBlank()
}

data class ExtraChannelSection(
    val sectionTitle: String = "",
    val items: List<ExtraChannelItem> = emptyList(),
) {
    val isNotEmpty: Boolean
        get() = items.isNotEmpty()
}

data class AboutLegalInfo(
    val label: String = "",
    val url: String = "",
) {
    val hasContent: Boolean
        get() = label.isNotBlank()
}

fun Context.loadRequestExtraChannels(): ExtraChannelSection = loadExtraSection(
    sectionTitleRes = R.string.request_extra_section_title,
    titlesRes = R.array.request_extra_titles,
    descriptionsRes = R.array.request_extra_descriptions,
    linksRes = R.array.request_extra_links,
    noticesRes = R.array.request_extra_notices,
    noticeActionsRes = R.array.request_extra_notice_actions,
)

fun Context.loadAboutProjectChannels(): ExtraChannelSection = loadExtraSection(
    sectionTitleRes = R.string.about_project_section_title,
    titlesRes = R.array.about_project_titles,
    descriptionsRes = R.array.about_project_descriptions,
    linksRes = R.array.about_project_links,
    noticesRes = R.array.about_project_notices,
    noticeActionsRes = R.array.about_project_notice_actions,
)

fun Context.loadHelpExtraChannels(): ExtraChannelSection = loadExtraSection(
    sectionTitleRes = R.string.help_extra_section_title,
    titlesRes = R.array.help_extra_titles,
    descriptionsRes = R.array.help_extra_descriptions,
    linksRes = R.array.help_extra_links,
    noticesRes = null,
    noticeActionsRes = null,
)

fun Context.loadAboutTagline(): String = runCatching {
    getString(R.string.about_tagline).trim()
}.getOrDefault("")

fun Context.loadAboutLegalInfo(): AboutLegalInfo = runCatching {
    AboutLegalInfo(
        label = getString(R.string.about_legal_label).trim(),
        url = getString(R.string.about_legal_url).trim(),
    )
}.getOrDefault(AboutLegalInfo())

private fun Context.loadExtraSection(
    @StringRes sectionTitleRes: Int,
    @ArrayRes titlesRes: Int,
    @ArrayRes descriptionsRes: Int,
    @ArrayRes linksRes: Int,
    @ArrayRes noticesRes: Int?,
    @ArrayRes noticeActionsRes: Int?,
): ExtraChannelSection {
    val sectionTitle = runCatching { getString(sectionTitleRes).trim() }.getOrDefault("")
    val titles = runCatching { resources.getStringArray(titlesRes) }.getOrDefault(emptyArray())
    val descriptions = runCatching { resources.getStringArray(descriptionsRes) }.getOrDefault(emptyArray())
    val links = runCatching { resources.getStringArray(linksRes) }.getOrDefault(emptyArray())
    val notices = noticesRes?.let { runCatching { resources.getStringArray(it) }.getOrDefault(emptyArray()) } ?: emptyArray()
    val noticeActions = noticeActionsRes?.let { runCatching { resources.getStringArray(it) }.getOrDefault(emptyArray()) } ?: emptyArray()

    val items = titles.mapIndexedNotNull { index, rawTitle ->
        val title = rawTitle.trim()
        if (title.isEmpty()) return@mapIndexedNotNull null
        ExtraChannelItem(
            title = title,
            description = descriptions.getOrNull(index).orEmpty().trim(),
            url = links.getOrNull(index).orEmpty().trim(),
            notice = notices.getOrNull(index).orEmpty().trim(),
            noticeActionLabel = noticeActions.getOrNull(index).orEmpty().trim(),
        )
    }
    return ExtraChannelSection(sectionTitle = sectionTitle, items = items)
}

fun Context.localizedIconCategoryTitle(rawTitle: String): String = when {
    rawTitle.equals("All", ignoreCase = true) -> getString(R.string.icon_cat_all)
    rawTitle.equals("New and Update", ignoreCase = true) -> getString(R.string.icon_cat_recent)
    rawTitle.equals("System", ignoreCase = true) -> getString(R.string.icon_cat_system)
    rawTitle.equals("System All", ignoreCase = true) -> getString(R.string.icon_cat_system_all)
    rawTitle.equals("System Basic", ignoreCase = true) ||
        rawTitle.equals("Basic", ignoreCase = true) -> getString(R.string.icon_cat_basic)
    rawTitle.equals("Xiaomi", ignoreCase = true) ||
        rawTitle.equals("MIUI", ignoreCase = true) -> getString(R.string.icon_cat_xiaomi)
    rawTitle.equals("OPPO", ignoreCase = true) -> "OPPO"
    rawTitle.equals("OPPO Alt", ignoreCase = true) -> "OPPO Alt"
    rawTitle.equals("Samsung", ignoreCase = true) -> getString(R.string.icon_cat_samsung)
    rawTitle.equals("vivo", ignoreCase = true) -> "vivo"
    rawTitle.equals("Google", ignoreCase = true) -> "Google"
    rawTitle.equals("Huawei", ignoreCase = true) ||
        rawTitle.equals("EMUI", ignoreCase = true) -> getString(R.string.icon_cat_huawei)
    rawTitle.equals("OnePlus", ignoreCase = true) -> getString(R.string.icon_cat_oneplus)
    rawTitle.equals("Smartisan", ignoreCase = true) -> getString(R.string.icon_cat_smartisan)
    rawTitle.equals("iOS", ignoreCase = true) -> "iOS"
    rawTitle.equals("Other Systems", ignoreCase = true) -> getString(R.string.icon_cat_other_systems)
    rawTitle.equals("Dynamic icon", ignoreCase = true) -> getString(R.string.icon_cat_dynamic)
    rawTitle.equals("AI", ignoreCase = true) -> "AI"
    rawTitle.equals("Social", ignoreCase = true) -> getString(R.string.icon_cat_social)
    rawTitle.equals("Media", ignoreCase = true) -> getString(R.string.icon_cat_media)
    rawTitle.equals("Tools", ignoreCase = true) -> getString(R.string.icon_cat_tools)
    rawTitle.equals("Geek", ignoreCase = true) -> getString(R.string.icon_cat_geek)
    rawTitle.equals("Life", ignoreCase = true) -> getString(R.string.icon_cat_life)
    rawTitle.equals("Finance", ignoreCase = true) -> getString(R.string.icon_cat_finance)
    rawTitle.equals("Reading", ignoreCase = true) -> getString(R.string.icon_cat_reading)
    rawTitle.equals("Games", ignoreCase = true) -> getString(R.string.icon_cat_games)
    rawTitle.equals("Icon Packs", ignoreCase = true) -> getString(R.string.icon_cat_icon_packs)
    rawTitle.equals("Other", ignoreCase = true) -> getString(R.string.icon_cat_other)
    else -> rawTitle
}
