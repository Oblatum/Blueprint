package dev.jahir.blueprint.data.listeners

import android.content.Intent
import androidx.annotation.IdRes
import dev.jahir.blueprint.data.models.Counter
import dev.jahir.blueprint.data.models.HomeCommunityItem
import dev.jahir.blueprint.data.models.HomeDonationCard

interface HomeItemsListener {
    fun onIconsPreviewClicked() {}
    fun onCounterClicked(counter: Counter) {}
    fun onCoverageClicked() {}
    fun onAppLinkClicked(url: String = "", intent: Intent? = null) {}
    fun onCommunityItemClicked(item: HomeCommunityItem) {}
    fun onDonationCardClicked(card: HomeDonationCard) {}
    fun onShareClicked() {}
    fun onDonateClicked() {}
    fun onMenuItemClicked(@IdRes menuItemId: Int) {}
}
