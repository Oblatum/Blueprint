package dev.jahir.blueprint.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight Material 3 segmented horizontal distribution bar (Apple-Storage-inspired)
 * used for real icon library category breakdown.
 */
class SegmentedBreakdownBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    data class Segment(val weight: Float, val color: Int)

    private var segments: List<Segment> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val gapPx = 3f * resources.displayMetrics.density

    fun setSegments(items: List<Segment>) {
        segments = items.filter { it.weight > 0f }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || segments.isEmpty()) return

        val totalWeight = segments.sumOf { it.weight.toDouble() }.toFloat()
        if (totalWeight <= 0f) return

        val ordered = if (layoutDirection == LAYOUT_DIRECTION_RTL) segments.asReversed() else segments
        val radius = h / 2f
        val effectiveGap = if (ordered.size > 6) (2f * resources.displayMetrics.density) else gapPx
        val totalGap = effectiveGap * (ordered.size - 1).coerceAtLeast(0)
        val usableWidth = (w - totalGap).coerceAtLeast(1f)
        val minRatio = if (ordered.size > 6) 0.72f else 0.9f
        val minSegPx = (h * minRatio).coerceAtMost(usableWidth / ordered.size)

        var x = 0f
        ordered.forEachIndexed { index, seg ->
            val rawW = usableWidth * (seg.weight / totalWeight)
            val remainingCount = ordered.size - 1 - index
            val reservedAfter = remainingCount * (minSegPx + effectiveGap)
            val maxAllowed = (w - x - reservedAfter).coerceAtLeast(0f)
            val segW = if (index == ordered.lastIndex) {
                (w - x).coerceAtLeast(0f)
            } else {
                rawW.coerceAtLeast(minSegPx).coerceAtMost(maxAllowed)
            }
            if (segW > 0f) {
                paint.color = seg.color
                rect.set(x, 0f, x + segW, h)
                canvas.drawRoundRect(rect, radius, radius, paint)
                x += segW + effectiveGap
            }
        }
    }
}
