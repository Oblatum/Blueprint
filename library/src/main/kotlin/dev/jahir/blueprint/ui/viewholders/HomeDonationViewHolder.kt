package dev.jahir.blueprint.ui.viewholders

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import com.afollestad.sectionedrecyclerview.SectionedViewHolder
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.listeners.HomeItemsListener
import dev.jahir.blueprint.data.models.HomeDonationCard
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.views.findView

class HomeDonationViewHolder(view: View) : SectionedViewHolder(view) {
    private val card: MaterialCardView? by view.findView(R.id.donation_card)
    private val iconContainer: FrameLayout? by view.findView(R.id.donation_icon_container)
    private val iconView: AppCompatImageView? by view.findView(R.id.donation_icon)
    private val titleView: MaterialTextView? by view.findView(R.id.donation_title)
    private val subtitleView: MaterialTextView? by view.findView(R.id.donation_subtitle)
    private val badgesContainer: LinearLayout? by view.findView(R.id.donation_badges)
    private val actionPill: MaterialTextView? by view.findView(R.id.donation_action_pill)

    fun bind(donation: HomeDonationCard?, listener: HomeItemsListener?) {
        donation ?: return
        val ctx = itemView.context
        val onSurface = BlueprintMaterialTheme.onSurface(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
        val secondaryContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
        val onSecondaryContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)

        card?.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(ctx))
        iconContainer?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14.dpToPx.toFloat()
            setColor(secondaryContainer)
        }
        iconView?.imageTintList = ColorStateList.valueOf(onSecondaryContainer)

        titleView?.setTextColor(onSurface)
        titleView?.text = donation.title
        subtitleView?.setTextColor(onSurfaceVariant)
        subtitleView?.text = donation.subtitle
        subtitleView?.isVisible = donation.subtitle.isNotBlank()

        badgesContainer?.let { container ->
            val validBadges = donation.badgeResIds.filter { it != 0 }.take(2)
            container.isVisible = validBadges.isNotEmpty()
            if (container.tag != validBadges) {
                container.tag = validBadges
                container.removeAllViews()
                val size = 20.dpToPx
                val gap = 5.dpToPx
                validBadges.forEachIndexed { idx, resId ->
                    val img = AppCompatImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageResource(resId)
                    }
                    container.addView(
                        img,
                        LinearLayout.LayoutParams(size, size).apply {
                            if (idx > 0) marginStart = gap
                        },
                    )
                }
            }
        }

        actionPill?.let { pill ->
            pill.isVisible = donation.actionLabel.isNotBlank()
            pill.text = donation.actionLabel
            pill.setTextColor(onSecondaryContainer)
            pill.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999.dpToPx.toFloat()
                setColor(secondaryContainer)
            }
        }

        (card ?: itemView).setOnClickListener {
            listener?.onDonationCardClicked(donation)
        }
    }
}
