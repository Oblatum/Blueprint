package dev.jahir.blueprint.extensions

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Configuration
import androidx.annotation.DrawableRes
import dev.jahir.blueprint.R
import dev.jahir.frames.extensions.resources.lower
import java.util.concurrent.TimeUnit

@SuppressLint("DiscouragedApi")
@DrawableRes
fun Context.drawableRes(name: String): Int =
    try {
        resources.getIdentifier(name, "drawable", packageName)
    } catch (e: Exception) {
        0
    }

fun Context.isRunningOnTv(): Boolean {
    // Detects if the device is a TV via UiModeManager
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
    val isTvMode = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

    // Some TVs might not properly set the UI mode
    // So we check for the LEANBACK feature and the absence of TOUCHSCREEN
    val hasTouchscreen = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    return isTvMode || (hasLeanback && !hasTouchscreen)
}

// Use the device locale for app labels without changing this app's language.
@SuppressLint("AppBundleLocaleChanges")
private fun Context.resolveLocalizedString(packageName: String, labelRes: Int): String? {
    if (labelRes == 0) return null
    return try {
        val res = packageManager.getResourcesForApplication(packageName)
        val altCntxt = createPackageContext(packageName, Context.CONTEXT_IGNORE_SECURITY)
        altCntxt.createConfigurationContext(res.configuration)
            .getString(labelRes)
            .takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

/**
 * Resolves the localized label of a specific launcher entry (activity or activity-alias) in the
 * device locale, preserving distinct names for multi-entry apps (e.g. Phone vs Contacts) before
 * falling back to the application label.
 */
internal fun Context.getLocalizedEntryName(ri: ResolveInfo, defaultName: String): String {
    val pkg = ri.activityInfo.packageName
    val entryFallback = defaultName.takeIf { it.isNotBlank() && it != pkg }

    ri.nonLocalizedLabel?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
    if (ri.labelRes != 0) {
        val resPkg = ri.resolvePackageName?.takeIf { it.isNotBlank() } ?: pkg
        resolveLocalizedString(resPkg, ri.labelRes)?.let { return it }
        entryFallback?.let { return it }
    }

    ri.activityInfo.nonLocalizedLabel?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
    if (ri.activityInfo.labelRes != 0) {
        resolveLocalizedString(pkg, ri.activityInfo.labelRes)?.let { return it }
        entryFallback?.let { return it }
    }

    val targetActivity = ri.activityInfo.targetActivity?.takeIf { it.isNotBlank() }
    if (targetActivity != null) {
        val targetClass = if (targetActivity.startsWith(".")) "$pkg$targetActivity" else targetActivity
        val targetInfo = runCatching {
            packageManager.getActivityInfoCompat(ComponentName(pkg, targetClass), 0)
        }.getOrNull()
        targetInfo?.nonLocalizedLabel?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        if (targetInfo != null && targetInfo.labelRes != 0) {
            resolveLocalizedString(pkg, targetInfo.labelRes)?.let { return it }
            entryFallback?.let { return it }
        }
    }

    return getLocalizedName(pkg, defaultName)
}

// Use the device locale for app labels without changing this app's language.
@SuppressLint("AppBundleLocaleChanges")
internal fun Context.getLocalizedName(packageName: String, defaultName: String): String {
    var appName: String? = null
    try {
        val appInfo = packageManager.getApplicationInfoCompat(
            packageName, android.content.pm.PackageManager.GET_META_DATA
        )
        appName = resolveLocalizedString(packageName, appInfo.labelRes)
        if (appName == null) appName = packageManager.getApplicationLabel(appInfo).toString()
    } catch (_: Exception) {
    }
    return appName ?: defaultName
}

fun Context.millisToText(millis: Long): String =
    when {
        TimeUnit.MILLISECONDS.toSeconds(millis) < 60 ->
            (TimeUnit.MILLISECONDS.toSeconds(millis)
                .toString() + " " + getString(R.string.seconds).lower())

        TimeUnit.MILLISECONDS.toMinutes(millis) < 60 ->
            (TimeUnit.MILLISECONDS.toMinutes(millis)
                .toString() + " " + getString(R.string.minutes).lower())

        TimeUnit.MILLISECONDS.toHours(millis) < 24 ->
            (TimeUnit.MILLISECONDS.toHours(millis)
                .toString() + " " + getString(R.string.hours).lower())

        TimeUnit.MILLISECONDS.toDays(millis) < 7 ->
            (TimeUnit.MILLISECONDS.toDays(millis)
                .toString() + " " + getString(R.string.days)).lower()

        millis.toWeeks() < 4 ->
            (millis.toWeeks().toString() + " " + getString(R.string.weeks).lower())

        else -> (millis.toMonths().toString() + " " + getString(R.string.months).lower())
    }

private fun Long.toWeeks() = TimeUnit.MILLISECONDS.toDays(this) / 7
private fun Long.toMonths() = toWeeks() / 4
