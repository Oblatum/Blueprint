package dev.jahir.blueprint.extensions

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates a lightweight, true-contour soft drop-shadow bitmap from any icon Drawable
 * so the thin floating paper icon casts a realistic parallax shadow onto the tilting backdrop card
 * across all Android API levels without square clipping or RenderScript dependencies.
 */
object PaperShadowBuilder {

    /**
     * Renders [drawable] centered inside a padded canvas (content occupies ~[CONTENT_RATIO] of the
     * output width/height), converts to an alpha-tinted shadow color, and applies a fast 3-pass
     * separable box blur approximating a Gaussian soft shadow.
     */
    fun buildSoftShadow(
        drawable: Drawable?,
        canvasSizePx: Int = 160,
        blurRadiusPx: Int = 9,
        shadowColor: Int = Color.rgb(12, 20, 34),
    ): Bitmap? {
        drawable ?: return null
        val size = canvasSizePx.coerceIn(64, 256)
        val contentSize = (size * CONTENT_RATIO).roundToInt().coerceAtLeast(32)
        val pad = (size - contentSize) / 2

        val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        val prevBounds = drawable.copyBounds()
        try {
            drawable.setBounds(pad, pad, pad + contentSize, pad + contentSize)
            drawable.draw(canvas)
        } finally {
            drawable.bounds = prevBounds
        }

        // Convert to monochrome shadow silhouette preserving exact icon alpha
        val silhouette = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val silCanvas = Canvas(silhouette)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(shadowColor, PorterDuff.Mode.SRC_IN)
        }
        silCanvas.drawBitmap(raw, 0f, 0f, paint)
        raw.recycle()

        val radius = blurRadiusPx.coerceIn(2, size / 6)
        val pixels = IntArray(size * size)
        silhouette.getPixels(pixels, 0, size, 0, 0, size, size)

        val alpha = IntArray(size * size) { (pixels[it] ushr 24) and 0xFF }
        val scratch = IntArray(size * size)

        // 3 separable box blur passes ≈ true Gaussian blur on the alpha channel only
        val passRadii = intArrayOf(radius, max(2, (radius * 0.8f).roundToInt()), max(2, (radius * 0.6f).roundToInt()))
        for (r in passRadii) {
            boxBlurHorizontal(alpha, scratch, size, size, r)
            boxBlurVertical(scratch, alpha, size, size, r)
        }

        val rgb = shadowColor and 0x00FFFFFF
        for (i in pixels.indices) {
            pixels[i] = (alpha[i] shl 24) or rgb
        }
        silhouette.setPixels(pixels, 0, size, 0, 0, size, size)
        return silhouette
    }

    /** Ratio of the icon's drawn size to the padded shadow bitmap's outer size. */
    const val CONTENT_RATIO = 0.72f

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val rowOffset = y * w
            var sum = 0
            for (k in -radius..radius) {
                val x = min(w - 1, max(0, k))
                sum += src[rowOffset + x]
            }
            for (x in 0 until w) {
                dst[rowOffset + x] = sum / window
                val removeX = max(0, x - radius)
                val addX = min(w - 1, x + radius + 1)
                sum += src[rowOffset + addX] - src[rowOffset + removeX]
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until w) {
            var sum = 0
            for (k in -radius..radius) {
                val y = min(h - 1, max(0, k))
                sum += src[y * w + x]
            }
            for (y in 0 until h) {
                dst[y * w + x] = sum / window
                val removeY = max(0, y - radius)
                val addY = min(h - 1, y + radius + 1)
                sum += src[addY * w + x] - src[removeY * w + x]
            }
        }
    }
}
