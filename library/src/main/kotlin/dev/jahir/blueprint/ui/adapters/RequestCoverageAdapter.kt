package dev.jahir.blueprint.ui.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.ui.BlueprintMaterialTheme

internal class RequestCoverageAdapter : RecyclerView.Adapter<RequestCoverageAdapter.Holder>() {

    private var coverage: AdaptationCoverage = AdaptationCoverage()
    private var visible: Boolean = true

    @SuppressLint("NotifyDataSetChanged")
    fun update(nextCoverage: AdaptationCoverage, isVisible: Boolean = visible) {
        if (coverage == nextCoverage && visible == isVisible) return
        coverage = nextCoverage
        visible = isVisible
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = if (visible && coverage.hasData) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_request_coverage_m3, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(coverage)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view.findViewById(R.id.request_coverage_card)
        private val title: MaterialTextView = view.findViewById(R.id.request_coverage_title)
        private val pct: MaterialTextView = view.findViewById(R.id.request_coverage_pct)
        private val progress: LinearProgressIndicator = view.findViewById(R.id.request_coverage_progress)
        private val summary: MaterialTextView = view.findViewById(R.id.request_coverage_summary)

        fun bind(cov: AdaptationCoverage) {
            val ctx = itemView.context
            val accent = BlueprintMaterialTheme.accent(ctx)
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)

            card.setCardBackgroundColor(BlueprintMaterialTheme.surfaceContainerLow(ctx))
            title.setTextColor(onSurface)
            pct.setTextColor(accent)
            summary.setTextColor(onSurfaceVariant)
            progress.setIndicatorColor(accent)
            progress.trackColor = BlueprintMaterialTheme.progressTrack(ctx)

            title.text = if (cov.unadapted > 0) {
                ctx.getString(R.string.request_pending_title, cov.unadapted)
            } else {
                ctx.getString(R.string.adaptation_coverage_all_done)
            }
            pct.text = ctx.getString(R.string.request_coverage_covered, cov.percent)
            progress.setProgressCompat(cov.percent, false)
            summary.text = ctx.getString(R.string.adaptation_coverage_summary, cov.adapted, cov.total)
        }
    }
}
