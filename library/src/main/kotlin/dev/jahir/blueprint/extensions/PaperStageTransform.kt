package dev.jahir.blueprint.extensions

import kotlin.math.max

/**
 * Pure zoom, pan-clamping, and gentle gyroscope convergence math shared by both
 * HyperOS (Compose) and Blueprint Classic (View) icon preview stages.
 */
object PaperStageTransform {
    const val MIN_SETTLED_ZOOM = 1f
    const val MAX_SETTLED_ZOOM = 3.2f
    const val MIN_LIVE_ZOOM = 0.85f
    const val MAX_LIVE_ZOOM = 3.5f
    const val DOUBLE_TAP_ZOOM = 2.0f

    const val FULL_TILT_DEG = 10f
    const val ZOOMED_TILT_DEG = 5f

    /** Calm reference pedestal tilt (±3.5° at 1× -> ±1.75° zoomed). */
    const val PEDESTAL_FULL_TILT_DEG = 3.5f

    /** Independent 3D perspective tilt on the floating die-cut paper icon (±14° at 1× -> ±7° zoomed). */
    const val ICON_FULL_TILT_DEG = 14f

    /** Restrained independent tilt for the flat original app icon (±5.5° at 1× -> ±2.75° zoomed). */
    const val ORIGINAL_ICON_FULL_TILT_DEG = 5.5f

    /**
     * Gentle convergence factor (Option ①):
     * - 1.0x -> 1.0 (full thin 3D tilt)
     * - >= 2.2x -> 0.5 (restrained 50% 3D tilt, keeping sheen & subtle depth without distortion)
     */
    fun tiltConvergenceFactor(zoom: Float): Float {
        val t = ((zoom - 1f) / 1.2f).coerceIn(0f, 1f)
        // Smoothstep easing for seamless transition while pinching
        val smooth = t * t * (3f - 2f * t)
        return 1f - 0.5f * smooth
    }

    fun maxTiltDegrees(zoom: Float): Float =
        FULL_TILT_DEG * tiltConvergenceFactor(zoom)

    fun pedestalTiltDegrees(zoom: Float): Float =
        PEDESTAL_FULL_TILT_DEG * tiltConvergenceFactor(zoom)

    fun iconTiltDegrees(zoom: Float, isOriginal: Boolean = false): Float =
        (if (isOriginal) ORIGINAL_ICON_FULL_TILT_DEG else ICON_FULL_TILT_DEG) * tiltConvergenceFactor(zoom)

    fun clampLiveZoom(zoom: Float): Float =
        zoom.coerceIn(MIN_LIVE_ZOOM, MAX_LIVE_ZOOM)

    fun clampSettledZoom(zoom: Float): Float =
        zoom.coerceIn(MIN_SETTLED_ZOOM, MAX_SETTLED_ZOOM)

    fun isZoomedOrOffset(zoom: Float, offsetX: Float, offsetY: Float): Boolean =
        zoom > 1.02f || kotlin.math.hypot(offsetX.toDouble(), offsetY.toDouble()) > 4.0

    /**
     * Maximum allowed pan along one axis so at least ~35% of the zoomed icon always stays
     * visible inside the stage card and cannot be lost off-screen.
     */
    fun maxPanForAxis(stageExtentPx: Float, iconBaseSizePx: Float, zoom: Float): Float {
        if (stageExtentPx <= 0f || iconBaseSizePx <= 0f || zoom <= 1.005f) return 0f
        val zoomedIcon = iconBaseSizePx * zoom
        val overflow = (zoomedIcon - stageExtentPx) * 0.5f
        val slack = minOf(stageExtentPx * 0.28f, zoomedIcon * 0.30f)
        return max(0f, overflow + slack)
    }

    fun clampPan(
        offsetX: Float,
        offsetY: Float,
        stageWidthPx: Float,
        stageHeightPx: Float,
        iconBaseSizePx: Float,
        zoom: Float,
    ): Pair<Float, Float> {
        val maxX = maxPanForAxis(stageWidthPx, iconBaseSizePx, zoom)
        val maxY = maxPanForAxis(stageHeightPx, iconBaseSizePx, zoom)
        return offsetX.coerceIn(-maxX, maxX) to offsetY.coerceIn(-maxY, maxY)
    }
}
