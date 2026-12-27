package dev.jahir.blueprint.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors

/**
 * Resolves Material 3 tonal colors safely across all Blueprint themes
 * (Classic Light, Dark, AMOLED, and Material You Dynamic Color) without crashing
 * when non-M3 themes omit newer M3 surface-container attributes.
 */
internal object BlueprintMaterialTheme {

    @ColorInt
    fun accent(context: Context): Int =
        MaterialColors.getColor(
            context,
            MaterialR.attr.colorSecondary,
            MaterialColors.getColor(context, android.R.attr.colorAccent, "#0B57D0".toColorInt()),
        )

    @ColorInt
    fun onAccent(context: Context): Int {
        val accentColor = accent(context)
        val fromTheme = MaterialColors.getColor(context, MaterialR.attr.colorOnSecondary, Color.TRANSPARENT)
        if (fromTheme != Color.TRANSPARENT) return fromTheme
        return if (ColorUtils.calculateLuminance(accentColor) > 0.5) Color.BLACK else Color.WHITE
    }

    @ColorInt
    fun surface(context: Context): Int =
        MaterialColors.getColor(context, MaterialR.attr.colorSurface, Color.WHITE)

    @ColorInt
    fun onSurface(context: Context): Int =
        MaterialColors.getColor(context, MaterialR.attr.colorOnSurface, "#1F1F1F".toColorInt())

    @ColorInt
    fun onSurfaceVariant(context: Context): Int {
        val fallback = ColorUtils.setAlphaComponent(onSurface(context), 166)
        return MaterialColors.getColor(context, MaterialR.attr.colorOnSurfaceVariant, fallback)
    }

    fun isDarkSurface(context: Context): Boolean =
        ColorUtils.calculateLuminance(surface(context)) < 0.35

    @ColorInt
    fun surfaceContainerLow(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorSurfaceContainerLow, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        val base = surface(context)
        val fg = ColorUtils.setAlphaComponent(onSurface(context), 255)
        val ratio = if (isDarkSurface(context)) 0.08f else 0.045f
        return ColorUtils.blendARGB(base, fg, ratio)
    }

    @ColorInt
    fun surfaceContainer(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorSurfaceContainer, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        val base = surface(context)
        val fg = ColorUtils.setAlphaComponent(onSurface(context), 255)
        val ratio = if (isDarkSurface(context)) 0.11f else 0.06f
        return ColorUtils.blendARGB(base, fg, ratio)
    }

    @ColorInt
    fun surfaceContainerHigh(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorSurfaceContainerHigh, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        val base = surface(context)
        val fg = ColorUtils.setAlphaComponent(onSurface(context), 255)
        val ratio = if (isDarkSurface(context)) 0.14f else 0.075f
        return ColorUtils.blendARGB(base, fg, ratio)
    }

    @ColorInt
    fun secondaryContainer(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorSecondaryContainer, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        return ColorUtils.blendARGB(surface(context), accent(context), if (isDarkSurface(context)) 0.28f else 0.16f)
    }

    @ColorInt
    fun onSecondaryContainer(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorOnSecondaryContainer, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        return if (isDarkSurface(context)) Color.WHITE else ColorUtils.blendARGB(accent(context), Color.BLACK, 0.35f)
    }

    @ColorInt
    fun outlineVariant(context: Context): Int {
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorOutlineVariant, Color.TRANSPARENT)
        if (resolved != Color.TRANSPARENT) return resolved
        return ColorUtils.setAlphaComponent(onSurface(context), if (isDarkSurface(context)) 46 else 36)
    }

    @ColorInt
    fun progressTrack(context: Context): Int =
        ColorUtils.blendARGB(surfaceContainer(context), accent(context), if (isDarkSurface(context)) 0.22f else 0.18f)

    fun csl(@ColorInt color: Int): ColorStateList = ColorStateList.valueOf(color)
}
