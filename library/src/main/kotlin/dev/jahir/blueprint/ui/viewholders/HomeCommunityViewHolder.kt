package dev.jahir.blueprint.ui.viewholders

import android.content.res.ColorStateList
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import com.afollestad.sectionedrecyclerview.SectionedViewHolder
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.listeners.HomeItemsListener
import dev.jahir.blueprint.data.models.HomeCommunityItem
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.views.findView

class HomeCommunityViewHolder(view: View) : SectionedViewHolder(view) {
    private val card: MaterialCardView? by view.findView(R.id.community_card)
    private val imageView: AppCompatImageView? by view.findView(R.id.community_image)
    private val titleView: MaterialTextView? by view.findView(R.id.community_title)
    private val subtitleView: MaterialTextView? by view.findView(R.id.community_subtitle)
    private val externalIcon: AppCompatImageView? by view.findView(R.id.community_external_icon)

    private val roundedPhotoOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, 10.dpToPx.toFloat())
        }
    }

    fun bind(item: HomeCommunityItem?, listener: HomeItemsListener?) {
        item ?: return
        val ctx = itemView.context
        val onSurface = BlueprintMaterialTheme.onSurface(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)

        card?.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(ctx))
        titleView?.setTextColor(onSurface)
        subtitleView?.setTextColor(onSurfaceVariant)
        externalIcon?.imageTintList = ColorStateList.valueOf(onSurfaceVariant)
        externalIcon?.alpha = 0.58f

        titleView?.text = item.title
        subtitleView?.text = item.subtitle
        subtitleView?.isVisible = item.subtitle.isNotBlank()

        imageView?.let { img ->
            if (item.imageResId != 0) {
                img.isVisible = true
                img.scaleType = if (item.isPhoto) {
                    ImageView.ScaleType.CENTER_CROP
                } else {
                    ImageView.ScaleType.FIT_CENTER
                }
                if (item.isPhoto) {
                    img.outlineProvider = roundedPhotoOutline
                    img.clipToOutline = true
                } else {
                    img.outlineProvider = ViewOutlineProvider.BACKGROUND
                    img.clipToOutline = false
                }
                img.setImageResource(item.imageResId)
            } else {
                img.isVisible = false
                img.setImageDrawable(null)
            }
        }

        (card ?: itemView).setOnClickListener {
            listener?.onCommunityItemClicked(item)
        }
    }
}
