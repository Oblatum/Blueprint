package dev.jahir.blueprint.extensions

import android.content.Context

/**
 * Shared icon preview stage backdrop mode persisted uniformly across all three appearance styles
 * (Oblatum Paper, HyperOS, and Blueprint Material).
 */
enum class IconPreviewBackdropMode(val key: String) {
    WALLPAPER("wallpaper"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromKey(key: String?): IconPreviewBackdropMode? =
            entries.firstOrNull { it.key == key }
    }
}

object IconPreviewBackdropPrefs {
    private const val PREFS_NAME = "oblatum_icon_preview_prefs"
    private const val KEY_BACKDROP = "stage_backdrop"

    fun saved(context: Context): IconPreviewBackdropMode? {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return IconPreviewBackdropMode.fromKey(sp.getString(KEY_BACKDROP, null))
    }

    fun load(
        context: Context,
        hasWallpaper: Boolean,
        isDarkSurface: Boolean,
    ): IconPreviewBackdropMode {
        val persisted = saved(context)
        if (persisted != null) {
            return if (persisted == IconPreviewBackdropMode.WALLPAPER && !hasWallpaper) {
                if (isDarkSurface) IconPreviewBackdropMode.DARK else IconPreviewBackdropMode.LIGHT
            } else {
                persisted
            }
        }
        return when {
            hasWallpaper -> IconPreviewBackdropMode.WALLPAPER
            isDarkSurface -> IconPreviewBackdropMode.DARK
            else -> IconPreviewBackdropMode.LIGHT
        }
    }

    fun save(context: Context, mode: IconPreviewBackdropMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BACKDROP, mode.key)
            .apply()
    }

    fun cycleNext(
        current: IconPreviewBackdropMode,
        hasWallpaper: Boolean,
    ): IconPreviewBackdropMode = when (current) {
        IconPreviewBackdropMode.WALLPAPER -> IconPreviewBackdropMode.LIGHT
        IconPreviewBackdropMode.LIGHT -> IconPreviewBackdropMode.DARK
        IconPreviewBackdropMode.DARK ->
            if (hasWallpaper) IconPreviewBackdropMode.WALLPAPER else IconPreviewBackdropMode.LIGHT
    }
}
