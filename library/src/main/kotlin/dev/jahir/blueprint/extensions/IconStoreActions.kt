package dev.jahir.blueprint.extensions

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.core.net.toUri
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.frames.ui.activities.base.BaseLicenseCheckerActivity.Companion.PLAY_STORE_LINK_PREFIX
import dev.jahir.kuper.extensions.isAppInstalled

data class IconPackageResolution(
    val installedPackage: String?,
    val storePackage: String?,
    val installedComponent: String? = null,
    val primaryPackage: String? = installedPackage ?: storePackage,
    val allPackages: List<String> = emptyList(),
)

internal fun Context.findFirstUninstalledMappedPackageForIcon(icon: Icon): String? {
    return resolveIconPackages(icon).storePackage
}

internal fun Context.findFirstInstalledMappedPackageForIcon(icon: Icon): String? {
    return resolveIconPackages(icon).installedPackage
}

fun Context.resolveIconPackages(icon: Icon): IconPackageResolution {
    val drawableName = try {
        resources.getResourceEntryName(icon.resId)
    } catch (_: Exception) {
        null
    }
    if (drawableName.isNullOrBlank()) return IconPackageResolution(null, null)

    val pkgs = AppFilterPackages.get(this)[drawableName].orEmpty()
    val components = AppFilterPackages.getComponents(this)[drawableName].orEmpty()
    if (pkgs.isEmpty() && components.isEmpty()) return IconPackageResolution(null, null)

    val installedComponent = findInstalledComponent(components)
    val installedPackage = installedComponent?.substringBefore('/') ?: try {
        pkgs.firstOrNull { isAppInstalled(it) }
    } catch (_: Exception) {
        null
    }
    val store = if (installedPackage == null) pkgs.firstOrNull() else null
    val primary = installedPackage ?: pkgs.firstOrNull()
    return IconPackageResolution(
        installedPackage = installedPackage,
        storePackage = store,
        installedComponent = installedComponent,
        primaryPackage = primary,
        allPackages = pkgs,
    )
}

private fun Context.findInstalledComponent(components: List<String>): String? {
    val pm = packageManager
    val parsed = components.mapNotNull { component ->
        parseComponentName(component)?.let { component to it }
    }
    if (parsed.isEmpty()) return null

    // Query actual launcher activities per distinct package (implicit component) so
    // ACTION_MAIN / CATEGORY_LAUNCHER filters are genuinely enforced by PackageManager.
    val launcherClassesByPkg = HashMap<String, Set<String>>()
    for ((component, cn) in parsed) {
        val launcherClasses = launcherClassesByPkg.getOrPut(cn.packageName) {
            runCatching {
                val intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(cn.packageName)
                pm.queryIntentActivitiesCompat(intent, 0)
                    .mapNotNull { it.activityInfo?.name }
                    .toSet()
            }.getOrDefault(emptySet())
        }
        if (cn.className in launcherClasses) return component
    }
    // Next fall back to any installed activity matching the mapped component.
    for ((component, cn) in parsed) {
        val info = runCatching { pm.getActivityInfoCompat(cn, 0) }.getOrNull()
        if (info != null) return component
    }
    return null
}

fun Context.tryLoadComponentIcon(packageName: String, component: String?): Drawable? {
    val cn = parseComponentName(component, packageName)
    if (cn != null) {
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(cn)
            packageManager.resolveActivityCompat(intent, 0)?.loadIcon(packageManager)
        }.getOrNull()?.let { return it }
        runCatching { packageManager.getActivityIcon(cn) }.getOrNull()?.let { return it }
    }
    return tryLoadApplicationIcon(packageName)
}

internal fun Context.tryLoadApplicationIcon(packageName: String): Drawable? {
    val pkg = packageName.trim()
    if (pkg.isBlank()) return null
    return try {
        packageManager.getApplicationIcon(pkg)
    } catch (_: Exception) {
        null
    }
}

fun Context.openInstalledApp(packageName: String, component: String? = null): Boolean {
    val pkg = packageName.trim()
    if (pkg.isBlank()) return false
    val cn = parseComponentName(component, pkg)
    if (cn != null) {
        val launched = runCatching {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }.isSuccess
        if (launched) return true
    }
    val launchIntent = runCatching {
        packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }.getOrNull() ?: return false
    return runCatching { startActivity(launchIntent) }.isSuccess
}

fun Context.openAppInStore(packageName: String) {
    val pkg = packageName.trim()
    if (pkg.isBlank()) return

    try {
        val marketIntent = Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(marketIntent)
        return
    } catch (_: Exception) {
    }

    val isZh = resources.configuration.locales.let { !it.isEmpty && it[0].language.equals("zh", ignoreCase = true) }
    val webUrl = if (isZh) "https://sj.qq.com/appdetail/$pkg" else PLAY_STORE_LINK_PREFIX + pkg
    try {
        val webIntent = Intent(Intent.ACTION_VIEW, webUrl.toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(webIntent)
    } catch (_: Exception) {
    }
}
