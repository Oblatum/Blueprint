package dev.jahir.blueprint.data.models

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Parcelable
import dev.jahir.blueprint.data.requests.loadPinnedShortcutBitmap
import dev.jahir.blueprint.extensions.getAppIcon
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize

@Parcelize
data class RequestApp(
    val name: String,
    val packageName: String,
    val component: String,
    val shortcutId: String? = null,
    val isShortcut: Boolean = false,
    val hasExplicitComponent: Boolean = true,
    val bitmapPath: String? = null
) : Parcelable {
    @IgnoredOnParcel
    @Volatile
    var icon: Drawable? = null
        private set

    fun loadIcon(context: Context?, preferBanner: Boolean = false) {
        context ?: return
        if (icon != null) return
        var loaded: Drawable? = null
        if (isShortcut && !bitmapPath.isNullOrBlank()) {
            loaded = loadPinnedShortcutBitmap(context, bitmapPath)
        }
        if (loaded == null) {
            loaded = context.getAppIcon(
                packageName,
                if (hasExplicitComponent) component else null,
                preferBanner
            )
        }
        if (loaded != null) {
            icon = loaded
        }
    }
}
