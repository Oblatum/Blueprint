package dev.jahir.blueprint.ui.adapters

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.ExtraChannelItem
import dev.jahir.blueprint.data.models.ExtraChannelSection
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.context.openLink

/**
 * Reusable Material 3 tonal-card section adapter for optional XML-configured extra channels
 * (e.g. Request footer links configured via request_extra_* in the app module).
 */
class ExtraChannelsAdapter(
    private var section: ExtraChannelSection = ExtraChannelSection(),
    private val onItemIntercept: ((Context, ExtraChannelItem) -> Boolean)? = null,
) : RecyclerView.Adapter<ExtraChannelsAdapter.Holder>() {

    private var visible: Boolean = true
    private var activeDialog: AlertDialog? = null

    @SuppressLint("NotifyDataSetChanged")
    fun update(nextSection: ExtraChannelSection, isVisible: Boolean = true) {
        if (section == nextSection && visible == isVisible) return
        section = nextSection
        visible = isVisible
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = if (visible && section.isNotEmpty) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_extra_channels_m3, parent, false),
            hasCustomInterceptor = onItemIntercept != null,
            onItemClick = ::handleItemClick,
        )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(section)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        dismissActiveDialog()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    internal fun dismissActiveDialog() {
        runCatching { activeDialog?.dismiss() }
        activeDialog = null
    }

    private fun handleItemClick(ctx: Context, item: ExtraChannelItem) {
        if (onItemIntercept?.invoke(ctx, item) == true) return
        if (item.hasNotice) {
            val activity = ctx as? Activity
            if (activity != null && (activity.isFinishing || activity.isDestroyed)) return
            dismissActiveDialog()
            val builder = MaterialAlertDialogBuilder(ctx)
                .setTitle(item.title)
                .setMessage(item.notice)
                .setNegativeButton(dev.jahir.frames.R.string.close, null)
            if (item.url.isNotBlank()) {
                val actionLabel = item.noticeActionLabel.ifBlank {
                    ctx.getString(android.R.string.ok)
                }
                builder.setPositiveButton(actionLabel) { _, _ ->
                    ctx.openLink(item.url)
                }
            }
            val dialog = builder.create()
            dialog.setOnDismissListener {
                if (activeDialog === dialog) activeDialog = null
            }
            activeDialog = dialog
            dialog.show()
        } else if (item.url.isNotBlank()) {
            ctx.openLink(item.url)
        }
    }

    class Holder(
        view: View,
        private val hasCustomInterceptor: Boolean = false,
        private val onItemClick: (Context, ExtraChannelItem) -> Unit,
    ) : RecyclerView.ViewHolder(view) {
        private val sectionTitle: MaterialTextView = view.findViewById(R.id.extra_channels_section_title)
        private val card: MaterialCardView = view.findViewById(R.id.extra_channels_card)
        private val container: LinearLayout = view.findViewById(R.id.extra_channels_container)

        fun bind(section: ExtraChannelSection) {
            val ctx = itemView.context
            val inflater = LayoutInflater.from(ctx)
            val accent = BlueprintMaterialTheme.accent(ctx)
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)

            card.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(ctx))
            sectionTitle.isVisible = section.sectionTitle.isNotBlank()
            sectionTitle.text = section.sectionTitle
            sectionTitle.setTextColor(accent)

            container.removeAllViews()
            section.items.forEach { item ->
                container.addView(buildRow(ctx, inflater, item, onSurface, onSurfaceVariant))
            }
        }

        private fun buildRow(
            ctx: Context,
            inflater: LayoutInflater,
            item: ExtraChannelItem,
            onSurface: Int,
            onSurfaceVariant: Int,
        ): View {
            val row = inflater.inflate(R.layout.item_extra_channel_row_m3, container, false)
            val actionable = item.hasNotice ||
                item.url.isNotBlank() ||
                (hasCustomInterceptor && item.id.isNotBlank())
            row.isClickable = actionable
            row.isFocusable = actionable
            if (actionable) {
                row.setOnClickListener { onItemClick(ctx, item) }
            } else {
                row.setOnClickListener(null)
            }

            val titleView = row.findViewById<MaterialTextView>(R.id.channel_row_title)
            val descView = row.findViewById<MaterialTextView>(R.id.channel_row_desc)
            val chevron = row.findViewById<AppCompatImageView>(R.id.channel_row_chevron)

            titleView.text = item.title
            titleView.setTextColor(onSurface)

            descView.isVisible = item.description.isNotBlank()
            if (item.description.isNotBlank()) {
                descView.text = item.description
                descView.setTextColor(onSurfaceVariant)
            }

            chevron.isVisible = actionable
            chevron.imageTintList = BlueprintMaterialTheme.csl(onSurfaceVariant)
            return row
        }
    }
}
