package dev.jahir.blueprint.data.models

import kotlin.math.roundToInt

data class AdaptationCoverage(
    val adapted: Int = 0,
    val unadapted: Int = 0
) {
    val total: Int
        get() = (adapted + unadapted).coerceAtLeast(0)

    val hasData: Boolean
        get() = total > 0

    val ratio: Float
        get() = if (total > 0) (adapted.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    val percent: Int
        get() = (ratio * 100f).roundToInt().coerceIn(0, 100)
}
