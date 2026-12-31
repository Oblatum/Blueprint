package dev.jahir.blueprint.ui.decorations

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import dev.jahir.blueprint.ui.adapters.HomeAdapter
import dev.jahir.frames.ui.decorations.GridSpacingItemDecoration

open class HomeGridSpacingItemDecoration(
    private val spanCount: Int,
    private val spacing: Int
) : GridSpacingItemDecoration(spanCount, spacing, true) {

    override fun internalOffsetsSetup(outRect: Rect, view: View, parent: RecyclerView) {
        val absolutePosition = parent.getChildAdapterPosition(view)
        if (absolutePosition == RecyclerView.NO_POSITION) return
        val adapter = (parent.adapter as? HomeAdapter)
        val showOverview = adapter?.showOverview == true
        val actualPosition = adapter?.getRelativePosition(absolutePosition)
        val relativePosition = actualPosition?.relativePos() ?: -1
        val section = actualPosition?.section() ?: 0

        if (section == HomeAdapter.OVERVIEW_SECTION && relativePosition >= 0 && showOverview) {
            val hasCoverage = adapter.hasCoverageRow
            if (hasCoverage && relativePosition == 0) {
                outRect.left = 0
                outRect.right = 0
                return
            }

            val counterPos = if (hasCoverage) relativePosition - 1 else relativePosition
            val counterCount = (adapter.getItemCount(HomeAdapter.OVERVIEW_SECTION) - if (hasCoverage) 1 else 0)
                .coerceAtLeast(1)
            val column = counterPos % spanCount
            val edge = spacing * 2
            val gutter = (spacing * 5) / 4
            val spanDiff = 2 * edge - gutter
            val startInset = edge - column * spanDiff / spanCount
            val endInset = (column + 1) * spanDiff / spanCount - (edge - gutter)
            val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            outRect.left = if (isRtl) endInset else startInset
            outRect.right = if (isRtl) startInset else endInset

            val rowCount = (counterCount + spanCount - 1) / spanCount
            val currentRow = counterPos / spanCount
            val isInLastRow = currentRow >= (rowCount - 1)

            if (!isInLastRow) outRect.bottom = gutter
        } else if (section == HomeAdapter.COMMUNITY_SECTION && relativePosition >= 0 && adapter != null) {
            val count = adapter.communityItems.size.coerceAtLeast(1)
            val edge = spacing * 2
            val gutter = (spacing * 5) / 4
            val isOddLastFullWidth = (count % spanCount == 1) && (relativePosition == count - 1)
            if (isOddLastFullWidth) {
                outRect.left = edge
                outRect.right = edge
            } else {
                val column = relativePosition % spanCount
                val spanDiff = 2 * edge - gutter
                val startInset = edge - column * spanDiff / spanCount
                val endInset = (column + 1) * spanDiff / spanCount - (edge - gutter)
                val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
                outRect.left = if (isRtl) endInset else startInset
                outRect.right = if (isRtl) startInset else endInset
            }

            val rowCount = (count + spanCount - 1) / spanCount
            val currentRow = relativePosition / spanCount
            val isInLastRow = currentRow >= (rowCount - 1)
            if (!isInLastRow) outRect.bottom = gutter
        }
    }
}