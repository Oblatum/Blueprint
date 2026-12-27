package dev.jahir.blueprint.ui.viewholders

import android.content.res.ColorStateList
import android.view.View
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import com.afollestad.sectionedrecyclerview.SectionedViewHolder
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.listeners.HomeItemsListener
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.views.findView
import java.util.Locale

class HomeCoverageViewHolder(view: View) : SectionedViewHolder(view) {
    private val card: MaterialCardView? by view.findView(R.id.coverage_card)
    private val iconView: AppCompatImageView? by view.findView(R.id.coverage_icon)
    private val percentView: MaterialTextView? by view.findView(R.id.coverage_percent)
    private val titleView: MaterialTextView? by view.findView(R.id.coverage_title)
    private val actionView: MaterialTextView? by view.findView(R.id.coverage_action)
    private val chevronView: AppCompatImageView? by view.findView(R.id.coverage_chevron)
    private val progressView: LinearProgressIndicator? by view.findView(R.id.coverage_progress)
    private val summaryView: MaterialTextView? by view.findView(R.id.coverage_summary)

    fun bind(coverage: AdaptationCoverage, listener: HomeItemsListener?) {
        val ctx = itemView.context
        val accent = BlueprintMaterialTheme.accent(ctx)
        val onSurface = BlueprintMaterialTheme.onSurface(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)

        card?.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(ctx))
        iconView?.imageTintList = ColorStateList.valueOf(accent)
        percentView?.setTextColor(onSurface)
        titleView?.setTextColor(onSurfaceVariant)
        actionView?.setTextColor(accent)
        chevronView?.imageTintList = ColorStateList.valueOf(accent)
        summaryView?.setTextColor(onSurfaceVariant)
        progressView?.setIndicatorColor(accent)
        progressView?.trackColor = BlueprintMaterialTheme.progressTrack(ctx)

        percentView?.text = String.format(Locale.getDefault(), "%d%%", coverage.percent)
        progressView?.setProgressCompat(coverage.percent, false)
        summaryView?.text = ctx.getString(
            R.string.adaptation_coverage_summary,
            coverage.adapted,
            coverage.total,
        )
        actionView?.text = if (coverage.unadapted > 0) {
            ctx.getString(R.string.adaptation_coverage_missing, coverage.unadapted)
        } else {
            ctx.getString(R.string.adaptation_coverage_all_done)
        }
        chevronView?.isVisible = coverage.unadapted > 0

        (card ?: itemView).setOnClickListener { listener?.onCoverageClicked() }
    }
}
