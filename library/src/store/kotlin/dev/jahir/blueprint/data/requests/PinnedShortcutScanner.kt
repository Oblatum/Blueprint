package dev.jahir.blueprint.data.requests

import android.content.Context
import android.graphics.drawable.Drawable

/**
 * Store-channel stub: omits all shell / privileged command execution from compiled bytecode
 * so app-store static scanners never encounter privileged shortcut-dump helpers.
 */
internal fun loadPinnedShortcutBitmap(
    context: Context,
    bitmapPath: String?
): Drawable? = null

internal object PinnedShortcutScanner {
    fun scan(
        context: Context,
        allowHiddenMainFallback: Boolean = false
    ): ShortcutScanResult = ShortcutScanResult(ShortcutScanSource.UNAVAILABLE, emptyList())
}
