package dev.jahir.blueprint.extensions

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import dev.jahir.blueprint.R
import dev.jahir.frames.extensions.context.boolean
import dev.jahir.frames.extensions.context.drawable
import dev.jahir.frames.extensions.context.string
import java.io.File
import java.io.FileOutputStream

/**
 * Resolves the wallpaper shown behind icon previews (Home Hero and Icon detail stage)
 * without ever falling back to Android's unchanging ROM factory default (`getBuiltInDrawable()`):
 *
 * 1. User-selected custom preview photo (picked via zero-permission Photo Picker).
 * 2. Static drawable configured via `static_icons_preview_picture_by_default = true`.
 * 3. Direct system desktop wallpaper drawable when OS permissions allow it (Android <= 12 or
 *    ROMs permitting `WallpaperManager.peekDrawable()`, skipping live wallpapers so ROM static
 *    factory defaults are never returned).
 * 4. Bundled default preview wallpaper (`static_icons_preview_picture`, or `R.drawable.drawer_header`)
 *    whenever the device wallpaper cannot be read.
 * 5. Real-time desktop wallpaper palette only as a final fallback if no default drawable exists.
 */
object DesktopWallpaperResolver {
    private const val CUSTOM_FILE_NAME = "preview_wallpaper.jpg"
    private const val MAX_CUSTOM_DIM = 1440

    private data class CachedCustomBitmap(
        val bitmap: Bitmap,
        val stamp: Long,
    )

    private val customLock = Any()

    @Volatile
    private var cachedCustom: CachedCustomBitmap? = null

    private fun customFile(context: Context): File = File(context.filesDir, CUSTOM_FILE_NAME)

    fun hasCustomPreviewWallpaper(context: Context): Boolean =
        customFile(context).let { it.isFile && it.length() > 0L }

    fun saveCustomPreviewWallpaper(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsRead = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
                true
            } ?: false
        }.getOrDefault(false)
        if (!boundsRead || bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        val exifOrientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        var sample = 1
        while (bounds.outWidth / sample > MAX_CUSTOM_DIM * 2 ||
            bounds.outHeight / sample > MAX_CUSTOM_DIM * 2
        ) {
            sample *= 2
        }
        val decoded = runCatching {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return false

        val oriented = applyExifOrientation(decoded, exifOrientation)
        if (oriented !== decoded) decoded.recycle()

        val scaled = scaleDownIfNeeded(oriented, MAX_CUSTOM_DIM)
        if (scaled !== oriented) oriented.recycle()

        val target = customFile(context)
        val tmp = runCatching {
            File.createTempFile("preview_wallpaper_", ".tmp", context.filesDir)
        }.getOrNull() ?: run {
            scaled.recycle()
            return false
        }

        val written = synchronized(customLock) {
            val ok = runCatching {
                val compressed = FileOutputStream(tmp).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
                if (!compressed || tmp.length() <= 0L) return@runCatching false
                tmp.renameTo(target)
            }.getOrDefault(false)
            if (!ok) {
                tmp.delete()
            } else {
                cachedCustom = CachedCustomBitmap(scaled, target.lastModified())
            }
            ok
        }
        if (!written) scaled.recycle()
        return written
    }

    fun clearCustomPreviewWallpaper(context: Context) {
        synchronized(customLock) {
            customFile(context).delete()
            cachedCustom = null
        }
    }

    fun hasDirectDesktopWallpaperAccess(context: Context): Boolean =
        readRealDesktopWallpaperDrawable(context) != null

    fun resolve(context: Context): Drawable? {
        loadCustomDrawable(context)?.let { return it }

        val defaultWallpaper = resolveDefaultPreviewWallpaper(context)
        val preferStatic = runCatching {
            context.boolean(R.bool.static_icons_preview_picture_by_default)
        }.getOrDefault(false)
        if (preferStatic && defaultWallpaper != null) return defaultWallpaper

        readRealDesktopWallpaperDrawable(context)?.let { return it }

        // Fall back to the bundled default preview wallpaper when OS restrictions block
        // reading the user's actual desktop wallpaper.
        defaultWallpaper?.let { return it }
        return buildDesktopPaletteDrawable(context)
    }

    private fun resolveDefaultPreviewWallpaper(context: Context): Drawable? {
        val configured = runCatching {
            context.string(R.string.static_icons_preview_picture)
                .takeIf { it.isNotBlank() }
                ?.let { context.drawable(it) }
        }.getOrNull()
        if (configured != null) return configured
        return runCatching { context.drawable(R.drawable.drawer_header) }.getOrNull()
    }

    private fun loadCustomDrawable(context: Context): Drawable? {
        val file = customFile(context)
        if (!file.isFile || file.length() <= 0L) return null
        val stamp = file.lastModified()
        cachedCustom?.let { cached ->
            if (!cached.bitmap.isRecycled && cached.stamp == stamp) {
                return CustomWallpaperDrawable(context.resources, cached.bitmap, stamp)
            }
        }
        return synchronized(customLock) {
            if (!file.isFile || file.length() <= 0L) return@synchronized null
            val currentStamp = file.lastModified()
            cachedCustom?.let { cached ->
                if (!cached.bitmap.isRecycled && cached.stamp == currentStamp) {
                    return@synchronized CustomWallpaperDrawable(context.resources, cached.bitmap, currentStamp)
                }
            }
            val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                ?: return@synchronized null
            cachedCustom = CachedCustomBitmap(decoded, currentStamp)
            CustomWallpaperDrawable(context.resources, decoded, currentStamp)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readRealDesktopWallpaperDrawable(context: Context): Drawable? {
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull() ?: return null
        // Live wallpapers have no static bitmap; querying getFastDrawable()/drawable would return
        // Android's unchanging ROM built-in default instead of falling through to live WallpaperColors.
        if (runCatching { wm.wallpaperInfo }.getOrNull() != null) return null
        return runCatching { wm.peekDrawable() }.getOrNull()
    }

    private fun buildDesktopPaletteDrawable(context: Context): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull() ?: return null
        val colors = runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            ?: return null

        val primary = colors.primaryColor.toArgb()
        val secondary = colors.secondaryColor?.toArgb() ?: deriveCompanionColor(primary, darken = true)
        val tertiary = colors.tertiaryColor?.toArgb() ?: deriveCompanionColor(primary, darken = false)
        return DesktopPaletteDrawable(primary, secondary, tertiary)
    }

    @ColorInt
    private fun deriveCompanionColor(@ColorInt base: Int, darken: Boolean): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(base, hsl)
        hsl[0] = (hsl[0] + if (darken) 24f else -20f + 360f) % 360f
        hsl[1] = (hsl[1] * if (darken) 0.92f else 1.05f).coerceIn(0.08f, 0.85f)
        hsl[2] = if (darken) (hsl[2] * 0.68f).coerceIn(0.12f, 0.65f)
        else (hsl[2] + 0.14f).coerceIn(0.24f, 0.86f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return src
        }
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }.getOrDefault(src)
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxDim) return src
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return src.scale(w, h)
    }
}

fun Context.resolveDesktopPreviewWallpaper(): Drawable? = DesktopWallpaperResolver.resolve(this)

/**
 * Returns an independent [Drawable] instance sharing the underlying immutable pixel/color data
 * so two simultaneous [android.widget.ImageView]s (e.g. Home Hero behind a live-blurred modal
 * sheet and the sheet's own preview stage) never fight over bounds, callbacks, or cached shaders.
 */
fun Drawable.detachedCopy(resources: Resources): Drawable = when (this) {
    is CustomWallpaperDrawable -> copy(resources)
    else -> constantState?.newDrawable(resources)?.mutate() ?: this
}

private class CustomWallpaperDrawable(
    res: Resources,
    private val sourceBitmap: Bitmap,
    private val stamp: Long,
) : BitmapDrawable(res, sourceBitmap) {

    fun copy(resources: Resources): CustomWallpaperDrawable =
        CustomWallpaperDrawable(resources, sourceBitmap, stamp)

    override fun equals(other: Any?): Boolean =
        this === other || (other is CustomWallpaperDrawable &&
            stamp == other.stamp &&
            sourceBitmap === other.sourceBitmap)

    override fun hashCode(): Int = 31 * stamp.hashCode() + System.identityHashCode(sourceBitmap)
}

/**
 * Atmospheric multi-layer gradient drawable synthesized from the device's live
 * `WallpaperColors` so icon preview stages follow desktop wallpaper changes in real time
 * even on Android 13–17 where raw wallpaper bitmap access is OS-restricted.
 */
private class DesktopPaletteDrawable(
    @ColorInt private val primary: Int,
    @ColorInt private val secondary: Int,
    @ColorInt private val tertiary: Int,
) : Drawable() {

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val depthPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private var lastShaderBounds: Rect = Rect()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rebuildShaders(bounds)
    }

    private fun rebuildShaders(b: Rect) {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        lastShaderBounds.set(b)

        val mid = ColorUtils.blendARGB(primary, secondary, 0.48f)
        basePaint.shader = LinearGradient(
            b.left.toFloat(),
            b.top.toFloat(),
            b.right.toFloat(),
            b.bottom.toFloat(),
            intArrayOf(primary, mid, secondary),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )

        // Soft off-center atmospheric highlight using tertiary desktop color
        val glowCenter = ColorUtils.setAlphaComponent(tertiary, 148)
        val glowEdge = ColorUtils.setAlphaComponent(tertiary, 0)
        glowPaint.shader = RadialGradient(
            b.left + w * 0.78f,
            b.top + h * 0.24f,
            maxOf(w, h) * 0.82f,
            intArrayOf(glowCenter, glowEdge),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )

        // Gentle bottom-left ambient depth for crisp icon separation
        val deepTint = ColorUtils.blendARGB(secondary, Color.BLACK, 0.35f)
        depthPaint.shader = RadialGradient(
            b.left + w * 0.16f,
            b.top + h * 0.88f,
            maxOf(w, h) * 0.78f,
            intArrayOf(
                ColorUtils.setAlphaComponent(deepTint, 110),
                ColorUtils.setAlphaComponent(deepTint, 0),
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        if (b != lastShaderBounds || basePaint.shader == null) {
            rebuildShaders(b)
        }
        canvas.drawRect(b, basePaint)
        canvas.drawRect(b, glowPaint)
        canvas.drawRect(b, depthPaint)
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = alpha
        glowPaint.alpha = alpha
        depthPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        basePaint.colorFilter = colorFilter
        glowPaint.colorFilter = colorFilter
        depthPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android API 29", ReplaceWith("PixelFormat.OPAQUE"))
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    private class PaletteState(
        @ColorInt private val primary: Int,
        @ColorInt private val secondary: Int,
        @ColorInt private val tertiary: Int,
    ) : ConstantState() {
        override fun newDrawable(): Drawable = DesktopPaletteDrawable(primary, secondary, tertiary)
        override fun newDrawable(res: Resources?): Drawable =
            DesktopPaletteDrawable(primary, secondary, tertiary)
        override fun getChangingConfigurations(): Int = 0
    }

    override fun getConstantState(): ConstantState = PaletteState(primary, secondary, tertiary)

    override fun equals(other: Any?): Boolean =
        this === other || (other is DesktopPaletteDrawable &&
            primary == other.primary &&
            secondary == other.secondary &&
            tertiary == other.tertiary)

    override fun hashCode(): Int {
        var result = primary
        result = 31 * result + secondary
        result = 31 * result + tertiary
        return result
    }
}
