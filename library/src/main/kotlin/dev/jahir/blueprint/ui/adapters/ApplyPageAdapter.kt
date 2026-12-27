package dev.jahir.blueprint.ui.adapters

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.data.models.ApplyPageGroups
import dev.jahir.blueprint.data.models.Launcher
import dev.jahir.blueprint.data.models.PlannedThemeApp
import dev.jahir.blueprint.data.models.isSystemIconModule
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.resources.dpToPx

internal class ApplyPageAdapter(
    private val onLauncherClick: (Launcher, Boolean) -> Unit,
    private val onPlannedThemeClick: (PlannedThemeApp) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed class Entry {
        data class Hero(
            val launcher: Launcher?,
            val isDefault: Boolean,
            val coverage: AdaptationCoverage,
        ) : Entry()

        data class SectionHeader(
            val title: String,
            val trailing: String? = null,
        ) : Entry()

        data class LauncherRow(
            val launcher: Launcher,
            val installed: Boolean,
            val subtitle: String?,
            val pillLabel: String?,
            val pillEmphasized: Boolean,
            val positionInGroup: GroupPosition,
        ) : Entry()

        data class PlannedThemeRow(
            val themeApp: PlannedThemeApp,
            val title: String,
            val subtitle: String,
            val badgeLabel: String,
            val positionInGroup: GroupPosition,
        ) : Entry()
    }

    private enum class GroupPosition { SINGLE, FIRST, MIDDLE, LAST }

    private var entries: List<Entry> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(
        context: android.content.Context,
        groups: ApplyPageGroups,
        defaultLauncher: Launcher?,
        coverage: AdaptationCoverage,
        searching: Boolean,
    ) {
        val appName = context.getAppName()
        val list = ArrayList<Entry>()

        if (!searching) {
            list.add(
                Entry.Hero(
                    launcher = groups.hero,
                    isDefault = defaultLauncher != null && groups.hero == defaultLauncher,
                    coverage = coverage,
                ),
            )
        }

        // 1. Secondary installed launchers/modules (or all installed when searching)
        val installedList = if (searching) {
            listOfNotNull(groups.hero) + groups.secondaryInstalled
        } else {
            groups.secondaryInstalled
        }
        if (installedList.isNotEmpty()) {
            list.add(
                Entry.SectionHeader(
                    title = context.getString(R.string.apply_section_other_installed),
                ),
            )
            installedList.forEachIndexed { idx, launcher ->
                val subtitle = when {
                    !launcher.isActuallySupported -> context.getString(R.string.apply_desc_unsupported)
                    launcher == Launcher.HYPERCHANGER ->
                        context.getString(R.string.apply_desc_hyperchanger, appName)
                    launcher == Launcher.GIP ->
                        context.getString(R.string.apply_desc_gip, appName)
                    else -> context.getString(R.string.apply_desc_launcher, appName)
                }
                list.add(
                    Entry.LauncherRow(
                        launcher = launcher,
                        installed = true,
                        subtitle = subtitle,
                        pillLabel = if (launcher.isActuallySupported) {
                            context.getString(R.string.apply_action_short)
                        } else null,
                        pillEmphasized = true,
                        positionInGroup = groupPos(idx, installedList.size),
                    ),
                )
            }
        }

        // 2. Planned System Theme Stores (Xiaomi Themes, OPPO Theme Store, Huawei Themes)
        if (groups.plannedThemeApps.isNotEmpty()) {
            list.add(
                Entry.SectionHeader(
                    title = context.getString(R.string.apply_section_theme_stores),
                ),
            )
            groups.plannedThemeApps.forEachIndexed { idx, themeApp ->
                list.add(
                    Entry.PlannedThemeRow(
                        themeApp = themeApp,
                        title = context.getString(themeApp.titleRes),
                        subtitle = context.getString(themeApp.subtitleRes),
                        badgeLabel = context.getString(themeApp.badgeRes),
                        positionInGroup = groupPos(idx, groups.plannedThemeApps.size),
                    ),
                )
            }
        }

        // 3. Uninstalled System Icon Modules (HyperChanger / Global Icon Pack)
        if (groups.uninstalledModules.isNotEmpty()) {
            list.add(
                Entry.SectionHeader(
                    title = context.getString(R.string.apply_section_system_modules),
                ),
            )
            val getLabel = context.getString(R.string.apply_get_action)
            groups.uninstalledModules.forEachIndexed { idx, module ->
                val sub = if (module == Launcher.HYPERCHANGER) {
                    context.getString(R.string.apply_module_hyperchanger_sub)
                } else {
                    context.getString(R.string.apply_module_gip_sub)
                }
                list.add(
                    Entry.LauncherRow(
                        launcher = module,
                        installed = false,
                        subtitle = sub,
                        pillLabel = getLabel,
                        pillEmphasized = true,
                        positionInGroup = groupPos(idx, groups.uninstalledModules.size),
                    ),
                )
            }
        }

        // 4. Third-party launchers
        if (groups.thirdPartyLaunchers.isNotEmpty()) {
            list.add(
                Entry.SectionHeader(
                    title = context.getString(R.string.apply_section_third_party),
                    trailing = groups.thirdPartyLaunchers.size.toString(),
                ),
            )
            groups.thirdPartyLaunchers.forEachIndexed { idx, launcher ->
                list.add(
                    Entry.LauncherRow(
                        launcher = launcher,
                        installed = false,
                        subtitle = if (!launcher.isActuallySupported) {
                            context.getString(R.string.apply_desc_unsupported)
                        } else null,
                        pillLabel = null,
                        pillEmphasized = false,
                        positionInGroup = groupPos(idx, groups.thirdPartyLaunchers.size),
                    ),
                )
            }
        }

        entries = list
        notifyDataSetChanged()
    }

    private fun groupPos(index: Int, total: Int): GroupPosition = when {
        total <= 1 -> GroupPosition.SINGLE
        index == 0 -> GroupPosition.FIRST
        index == total - 1 -> GroupPosition.LAST
        else -> GroupPosition.MIDDLE
    }

    override fun getItemCount(): Int = entries.size

    override fun getItemViewType(position: Int): Int = when (entries[position]) {
        is Entry.Hero -> TYPE_HERO
        is Entry.SectionHeader -> TYPE_SECTION
        is Entry.LauncherRow, is Entry.PlannedThemeRow -> TYPE_ROW
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HERO -> HeroHolder(inflater.inflate(R.layout.item_apply_hero_m3, parent, false))
            TYPE_SECTION -> SectionHolder(inflater.inflate(R.layout.item_apply_section_header_m3, parent, false))
            else -> RowHolder(inflater.inflate(R.layout.item_apply_row_m3, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = entries[position]) {
            is Entry.Hero -> (holder as HeroHolder).bind(item, onLauncherClick)
            is Entry.SectionHeader -> (holder as SectionHolder).bind(item)
            is Entry.LauncherRow -> (holder as RowHolder).bindLauncher(item, onLauncherClick)
            is Entry.PlannedThemeRow -> (holder as RowHolder).bindPlannedTheme(item, onPlannedThemeClick)
        }
    }

    private class HeroHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view.findViewById(R.id.apply_hero_card)
        private val iconBox: View = view.findViewById(R.id.apply_hero_icon_box)
        private val iconView: AppCompatImageView = view.findViewById(R.id.apply_hero_icon)
        private val badgeView: MaterialTextView = view.findViewById(R.id.apply_hero_badge)
        private val titleView: MaterialTextView = view.findViewById(R.id.apply_hero_title)
        private val descView: MaterialTextView = view.findViewById(R.id.apply_hero_desc)
        private val ctaBtn: MaterialButton = view.findViewById(R.id.apply_hero_cta)

        fun bind(item: Entry.Hero, onLauncherClick: (Launcher, Boolean) -> Unit) {
            val ctx = itemView.context
            val accent = BlueprintMaterialTheme.accent(ctx)
            val onAccent = BlueprintMaterialTheme.onAccent(ctx)
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
            val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
            val iconTileBg = ColorUtils.setAlphaComponent(onSurface, 14)

            card.setCardBackgroundColor(cardBg)
            iconBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 17.dpToPx.toFloat()
                setColor(iconTileBg)
            }
            badgeView.setTextColor(accent)
            titleView.setTextColor(onSurface)
            descView.setTextColor(onSurfaceVariant)
            ctaBtn.backgroundTintList = BlueprintMaterialTheme.csl(accent)
            ctaBtn.setTextColor(onAccent)
            ctaBtn.stateListAnimator = null

            val launcher = item.launcher
            if (launcher != null) {
                iconView.setImageResource(launcher.icon)
                badgeView.isVisible = true
                badgeView.text = when {
                    item.isDefault -> ctx.getString(R.string.apply_badge_current_launcher)
                    launcher.isSystemIconModule() -> ctx.getString(R.string.apply_badge_system_module)
                    else -> ctx.getString(R.string.apply_badge_installed)
                }
                titleView.text = launcher.appName
                val appName = ctx.getAppName()
                descView.text = if (item.coverage.hasData && item.coverage.adapted > 0) {
                    ctx.getString(
                        R.string.apply_desc_coverage_replace,
                        item.coverage.adapted,
                        item.coverage.percent,
                    )
                } else {
                    when (launcher) {
                        Launcher.HYPERCHANGER -> ctx.getString(R.string.apply_desc_hyperchanger, appName)
                        Launcher.GIP -> ctx.getString(R.string.apply_desc_gip, appName)
                        else -> ctx.getString(R.string.apply_desc_launcher, appName)
                    }
                }
                ctaBtn.isVisible = true
                ctaBtn.setOnClickListener { onLauncherClick(launcher, true) }
            } else {
                val appIconRes = ctx.applicationInfo.icon
                if (appIconRes != 0) iconView.setImageResource(appIconRes)
                else iconView.setImageResource(R.drawable.ic_icons)
                badgeView.isVisible = false
                titleView.text = ctx.getString(R.string.apply_empty_hero_title)
                descView.text = ctx.getString(R.string.apply_empty_hero_desc)
                ctaBtn.isVisible = false
                ctaBtn.setOnClickListener(null)
            }
        }
    }

    private class SectionHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val titleView: MaterialTextView = view.findViewById(R.id.apply_section_title)
        private val trailingView: MaterialTextView = view.findViewById(R.id.apply_section_trailing)

        fun bind(item: Entry.SectionHeader) {
            val ctx = itemView.context
            val muted = BlueprintMaterialTheme.onSurfaceVariant(ctx)
            titleView.text = item.title
            titleView.setTextColor(muted)
            trailingView.text = item.trailing.orEmpty()
            trailingView.isVisible = !item.trailing.isNullOrBlank()
            trailingView.setTextColor(muted)
        }
    }

    private class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val surface: View = view.findViewById(R.id.apply_row_surface)
        private val content: View = view.findViewById(R.id.apply_row_content)
        private val iconBox: View = view.findViewById(R.id.apply_row_icon_box)
        private val iconView: AppCompatImageView = view.findViewById(R.id.apply_row_icon)
        private val titleView: MaterialTextView = view.findViewById(R.id.apply_row_title)
        private val subtitleView: MaterialTextView = view.findViewById(R.id.apply_row_subtitle)
        private val pillView: MaterialTextView = view.findViewById(R.id.apply_row_pill)
        private val chevronView: AppCompatImageView = view.findViewById(R.id.apply_row_chevron)
        private val dividerView: View = view.findViewById(R.id.apply_row_divider)

        fun bindLauncher(
            item: Entry.LauncherRow,
            onLauncherClick: (Launcher, Boolean) -> Unit,
        ) {
            bindCommon(
                iconRes = item.launcher.icon,
                iconAlpha = if (item.launcher.isActuallySupported) 1f else 0.45f,
                title = item.launcher.appName,
                subtitle = item.subtitle,
                pillLabel = item.pillLabel,
                pillEmphasized = item.pillEmphasized,
                showChevron = item.pillLabel.isNullOrBlank(),
                position = item.positionInGroup,
                onClick = { onLauncherClick(item.launcher, item.installed) },
            )
        }

        fun bindPlannedTheme(
            item: Entry.PlannedThemeRow,
            onPlannedThemeClick: (PlannedThemeApp) -> Unit,
        ) {
            bindCommon(
                iconRes = item.themeApp.iconRes,
                iconAlpha = 0.92f,
                title = item.title,
                subtitle = item.subtitle,
                pillLabel = item.badgeLabel,
                pillEmphasized = false,
                showChevron = false,
                position = item.positionInGroup,
                onClick = { onPlannedThemeClick(item.themeApp) },
            )
        }

        private fun bindCommon(
            @DrawableRes iconRes: Int,
            iconAlpha: Float,
            title: String,
            subtitle: String?,
            pillLabel: String?,
            pillEmphasized: Boolean,
            showChevron: Boolean,
            position: GroupPosition,
            onClick: () -> Unit,
        ) {
            val ctx = itemView.context
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
            val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
            val surfaceHigh = BlueprintMaterialTheme.surfaceContainerHigh(ctx)
            val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
            val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)
            val outline = BlueprintMaterialTheme.outlineVariant(ctx)

            val r = 20.dpToPx.toFloat()
            val radii = when (position) {
                GroupPosition.SINGLE -> floatArrayOf(r, r, r, r, r, r, r, r)
                GroupPosition.FIRST -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                GroupPosition.MIDDLE -> floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                GroupPosition.LAST -> floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            }
            val bgShape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(cardBg)
                cornerRadii = radii
            }
            surface.background = bgShape
            val rippleMask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(onSurface)
                cornerRadii = radii
            }
            content.background = RippleDrawable(
                BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(onSurface, 22)),
                null,
                rippleMask,
            )
            content.setOnClickListener { onClick() }

            val bottomGap = if (position == GroupPosition.SINGLE || position == GroupPosition.LAST) {
                14.dpToPx
            } else 0
            itemView.setPadding(
                itemView.paddingLeft,
                0,
                itemView.paddingRight,
                bottomGap,
            )

            dividerView.isVisible = position == GroupPosition.FIRST || position == GroupPosition.MIDDLE
            dividerView.setBackgroundColor(ColorUtils.setAlphaComponent(outline, 130))

            iconBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 11.dpToPx.toFloat()
                setColor(ColorUtils.setAlphaComponent(onSurface, 13))
            }
            iconView.setImageResource(iconRes)
            iconView.alpha = iconAlpha

            titleView.text = title
            titleView.setTextColor(onSurface)
            titleView.typeface = if (!subtitle.isNullOrBlank()) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

            subtitleView.text = subtitle.orEmpty()
            subtitleView.isVisible = !subtitle.isNullOrBlank()
            subtitleView.setTextColor(onSurfaceVariant)

            pillView.isVisible = !pillLabel.isNullOrBlank()
            if (!pillLabel.isNullOrBlank()) {
                pillView.text = pillLabel
                val pillBg = if (pillEmphasized) secContainer else surfaceHigh
                val pillFg = if (pillEmphasized) onSecContainer else onSurfaceVariant
                pillView.setTextColor(pillFg)
                pillView.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16.dpToPx.toFloat()
                    setColor(pillBg)
                }
            }

            chevronView.isVisible = showChevron
            chevronView.imageTintList = BlueprintMaterialTheme.csl(onSurfaceVariant)
        }
    }

    companion object {
        private const val TYPE_HERO = 0
        private const val TYPE_SECTION = 1
        private const val TYPE_ROW = 2
    }
}
