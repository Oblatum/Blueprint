package dev.jahir.blueprint.ui.viewholders

import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import com.afollestad.sectionedrecyclerview.SectionedViewHolder
import com.google.android.material.card.MaterialCardView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.listeners.HomeItemsListener
import dev.jahir.blueprint.data.models.Counter
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.context.drawable
import dev.jahir.frames.extensions.context.string
import dev.jahir.frames.extensions.resources.lower
import dev.jahir.frames.extensions.resources.tint
import dev.jahir.frames.extensions.views.context
import dev.jahir.frames.extensions.views.findView

class CounterViewHolder(itemView: View) : SectionedViewHolder(itemView) {

    private val cardView: MaterialCardView? by itemView.findView(R.id.counter_card)
    private val iconView: AppCompatImageView? by itemView.findView(R.id.stat_icon)
    private val titleView: TextView? by itemView.findView(R.id.stat_title)
    private val descriptionView: TextView? by itemView.findView(R.id.stat_description)

    fun bind(counter: Counter?, listener: HomeItemsListener? = null) {
        counter ?: return
        cardView?.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(context))
        iconView?.setImageDrawable(
            context.drawable(counter.icon)?.tint(BlueprintMaterialTheme.accent(context))
        )
        titleView?.setTextColor(BlueprintMaterialTheme.onSurface(context))
        descriptionView?.setTextColor(BlueprintMaterialTheme.onSurfaceVariant(context))
        titleView?.text = "%d".format(counter.count)
        descriptionView?.text = context.string(counter.title).lower()
        (cardView ?: itemView).setOnClickListener { listener?.onCounterClicked(counter) }
    }
}
