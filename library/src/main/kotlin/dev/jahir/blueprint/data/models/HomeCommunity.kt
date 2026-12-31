package dev.jahir.blueprint.data.models

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

/**
 * Configurable community/organization entry rendered on the Home screen.
 * Downstream apps supply concrete items from their own resources via [BlueprintActivity].
 */
data class HomeCommunityItem(
    val title: String,
    val subtitle: String = "",
    @DrawableRes val imageResId: Int = 0,
    val url: String = "",
    val isPhoto: Boolean = false,
)

data class HomeCommunitySection(
    @StringRes val titleRes: Int = 0,
    val title: String = "",
    val items: List<HomeCommunityItem> = emptyList(),
) {
    val isNotEmpty: Boolean
        get() = items.isNotEmpty()
}

/**
 * Optional support/donation entry card rendered on the Home screen.
 * Downstream apps configure copy, badges, and click handling (e.g. QR code sheet).
 */
data class HomeDonationCard(
    val title: String,
    val subtitle: String = "",
    val actionLabel: String = "",
    val badgeResIds: List<Int> = emptyList(),
)
