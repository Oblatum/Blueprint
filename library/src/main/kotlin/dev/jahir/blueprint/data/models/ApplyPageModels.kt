package dev.jahir.blueprint.data.models

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.jahir.blueprint.R

data class PlannedThemeApp(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    @DrawableRes val iconRes: Int,
    @StringRes val badgeRes: Int = R.string.apply_badge_planned,
    @StringRes val toastRes: Int = R.string.apply_planned_toast,
)

data class ApplyPageGroups(
    val hero: Launcher?,
    val secondaryInstalled: List<Launcher>,
    val plannedThemeApps: List<PlannedThemeApp>,
    val uninstalledModules: List<Launcher>,
    val thirdPartyLaunchers: List<Launcher>,
)

fun Launcher.isSystemIconModule(): Boolean =
    this == Launcher.HYPERCHANGER || this == Launcher.GIP

@StringRes
fun Launcher.supportedApplyDescriptionRes(): Int = when (this) {
    Launcher.HYPERCHANGER -> R.string.apply_desc_hyperchanger
    Launcher.GIP -> R.string.apply_desc_gip
    Launcher.COLOROS -> R.string.apply_desc_coloros
    else -> R.string.apply_desc_launcher
}

val DEFAULT_PLANNED_THEME_APPS: List<PlannedThemeApp> = listOf(
    PlannedThemeApp(
        key = "xiaomi_themes",
        titleRes = R.string.apply_theme_xiaomi,
        subtitleRes = R.string.apply_theme_xiaomi_sub,
        iconRes = R.drawable.ic_theme_xiaomi,
        badgeRes = R.string.apply_badge_coming_soon,
        toastRes = R.string.apply_coming_soon_toast,
    ),
    PlannedThemeApp(
        key = "oppo_themes",
        titleRes = R.string.apply_theme_oppo,
        subtitleRes = R.string.apply_theme_oppo_sub,
        iconRes = R.drawable.ic_theme_oppo,
        badgeRes = R.string.apply_badge_planned,
        toastRes = R.string.apply_planned_toast,
    ),
    PlannedThemeApp(
        key = "huawei_themes",
        titleRes = R.string.apply_theme_huawei,
        subtitleRes = R.string.apply_theme_huawei_sub,
        iconRes = R.drawable.ic_theme_huawei,
        badgeRes = R.string.apply_badge_coming_soon,
        toastRes = R.string.apply_coming_soon_toast,
    ),
)

fun buildApplyPageGroups(
    launchers: List<Pair<Launcher, Boolean>>,
    defaultLauncher: Launcher?,
    plannedThemeApps: List<PlannedThemeApp> = DEFAULT_PLANNED_THEME_APPS,
): ApplyPageGroups {
    val installedSupported = launchers
        .filter { (launcher, installed) -> installed && launcher.isActuallySupported }
        .map { it.first }
        .sortedWith(
            compareByDescending<Launcher> { defaultLauncher != null && it == defaultLauncher }
                .thenByDescending { it == Launcher.HYPERCHANGER }
                .thenByDescending { it == Launcher.GIP }
                .thenBy { it.appName },
        )
    val installedUnsupported = launchers
        .filter { (launcher, installed) -> installed && !launcher.isActuallySupported }
        .map { it.first }

    val hero = installedSupported.firstOrNull()
    val otherInstalled = installedSupported.drop(1) + installedUnsupported

    val modulesNotInstalled = launchers
        .filter { (launcher, installed) -> !installed && launcher.isSystemIconModule() }
        .map { it.first }
        .sortedByDescending { it == Launcher.HYPERCHANGER }

    val thirdParty = launchers
        .filter { (launcher, _) ->
            !launcher.isSystemIconModule() && launcher != hero && launcher !in otherInstalled
        }
        .map { it.first }

    return ApplyPageGroups(
        hero = hero,
        secondaryInstalled = otherInstalled,
        plannedThemeApps = plannedThemeApps,
        uninstalledModules = modulesNotInstalled,
        thirdPartyLaunchers = thirdParty,
    )
}
