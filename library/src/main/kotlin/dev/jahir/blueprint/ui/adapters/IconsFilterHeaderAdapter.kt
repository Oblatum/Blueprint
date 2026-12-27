package dev.jahir.blueprint.ui.adapters

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.ChangelogIconChange
import dev.jahir.blueprint.data.models.ChangelogRelease
import dev.jahir.blueprint.data.models.IconBreakdownSegment
import dev.jahir.blueprint.data.models.IconLibraryBreakdown
import dev.jahir.blueprint.data.models.IconsCategory
import dev.jahir.blueprint.data.models.iconBreakdownSegmentColor
import dev.jahir.blueprint.data.models.localizedIconCategoryTitle
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.blueprint.ui.widgets.SegmentedBreakdownBarView
import dev.jahir.frames.extensions.resources.dpToPx
import java.text.NumberFormat

internal class IconsFilterHeaderAdapter(
    private val onSelectCategory: (String) -> Unit,
    private val onSelectSubCategory: (String) -> Unit = {},
    private val onSelectRelease: (String) -> Unit = {},
    private val onSelectChangeFilter: (ChangelogIconChange?) -> Unit = {},
    private val onOpenFullChangelog: () -> Unit = {},
) : RecyclerView.Adapter<IconsFilterHeaderAdapter.Holder>() {

    private var categories: List<IconsCategory> = emptyList()
    private var selectedTitle: String? = null
    private var subCategories: List<IconsCategory> = emptyList()
    private var selectedSubTitle: String? = null
    private var breakdown: IconLibraryBreakdown? = null
    private var showBreakdown: Boolean = true
    private var releases: List<ChangelogRelease> = emptyList()
    private var activeRelease: ChangelogRelease? = null
    private var selectedChangeFilter: ChangelogIconChange? = null
    private var showReleaseCard: Boolean = false
    private var searching: Boolean = false

    fun update(
        categories: List<IconsCategory>,
        selectedTitle: String?,
        subCategories: List<IconsCategory> = emptyList(),
        selectedSubTitle: String? = null,
        breakdown: IconLibraryBreakdown?,
        showBreakdown: Boolean,
        releases: List<ChangelogRelease> = emptyList(),
        activeRelease: ChangelogRelease? = null,
        selectedChangeFilter: ChangelogIconChange? = null,
        showReleaseCard: Boolean = false,
        searching: Boolean,
    ) {
        val wasVisible = itemCount > 0
        this.categories = categories
        this.selectedTitle = selectedTitle
        this.subCategories = subCategories
        this.selectedSubTitle = selectedSubTitle
        this.breakdown = breakdown
        this.showBreakdown = showBreakdown
        this.releases = releases
        this.activeRelease = activeRelease
        this.selectedChangeFilter = selectedChangeFilter
        this.showReleaseCard = showReleaseCard
        this.searching = searching
        val nowVisible = itemCount > 0
        when {
            wasVisible && nowVisible -> notifyItemChanged(0, PAYLOAD_STATE)
            !wasVisible && nowVisible -> notifyItemInserted(0)
            wasVisible && !nowVisible -> notifyItemRemoved(0)
        }
    }

    companion object {
        private const val PAYLOAD_STATE = "icons_header_state"
        private const val LEGEND_COLUMNS = 3
    }

    override fun getItemCount(): Int =
        if (
            !searching && (
                categories.size > 1 ||
                    (showBreakdown && breakdown?.hasData == true) ||
                    (showReleaseCard && activeRelease != null)
                )
        ) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_icons_header_m3, parent, false),
            onSelectCategory,
            onSelectSubCategory,
            onSelectRelease,
            onSelectChangeFilter,
            onOpenFullChangelog,
        )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(
            categories = categories,
            selectedTitle = selectedTitle,
            subCategories = subCategories,
            selectedSubTitle = selectedSubTitle,
            breakdown = breakdown,
            showBreakdown = showBreakdown,
            releases = releases,
            activeRelease = activeRelease,
            selectedChangeFilter = selectedChangeFilter,
            showReleaseCard = showReleaseCard,
        )
    }

    class Holder(
        view: View,
        private val onSelectCategory: (String) -> Unit,
        private val onSelectSubCategory: (String) -> Unit,
        private val onSelectRelease: (String) -> Unit,
        private val onSelectChangeFilter: (ChangelogIconChange?) -> Unit,
        private val onOpenFullChangelog: () -> Unit,
    ) : RecyclerView.ViewHolder(view) {
        private val tabLayout: TabLayout = view.findViewById(R.id.icons_tab_layout)
        private val tabDivider: View = view.findViewById(R.id.icons_tab_divider)
        private val subTabsScroll: HorizontalScrollView = view.findViewById(R.id.icons_sub_tabs_container)
        private val subChipGroup: ChipGroup = view.findViewById(R.id.icons_sub_chip_group)

        private val releaseCard: MaterialCardView = view.findViewById(R.id.icons_release_card)
        private val releaseVersionsScroll: HorizontalScrollView = view.findViewById(R.id.release_versions_scroll)
        private val releaseVersionsGroup: ChipGroup = view.findViewById(R.id.release_versions_group)
        private val releaseSummaryRow: View = view.findViewById(R.id.release_summary_row)
        private val releaseTitle: MaterialTextView = view.findViewById(R.id.release_title)
        private val releaseDate: MaterialTextView = view.findViewById(R.id.release_date)
        private val releaseSummary: MaterialTextView = view.findViewById(R.id.release_summary)
        private val releaseFullLabel: MaterialTextView = view.findViewById(R.id.release_full_changelog)
        private val releaseFullChevron: AppCompatImageView = view.findViewById(R.id.release_full_chevron)
        private val releaseFilterScroll: HorizontalScrollView = view.findViewById(R.id.release_filter_scroll)
        private val releaseFilterGroup: ChipGroup = view.findViewById(R.id.release_filter_group)

        private val breakdownCard: MaterialCardView = view.findViewById(R.id.icons_breakdown_card)
        private val breakdownTotal: MaterialTextView = view.findViewById(R.id.breakdown_total)
        private val breakdownCategoryCount: MaterialTextView = view.findViewById(R.id.breakdown_recent_share)
        private val breakdownBar: SegmentedBreakdownBarView = view.findViewById(R.id.breakdown_bar)
        private val breakdownLegend: LinearLayout = view.findViewById(R.id.breakdown_legend)

        private var updatingTabs = false
        private var lastCategorySignature: List<String> = emptyList()
        private var lastSubCategorySignature: List<String> = emptyList()
        private var lastReleaseSignature: List<String> = emptyList()
        private var lastFilterSignature: Triple<String?, Int, Int>? = null
        private var lastLegendSignature: List<IconBreakdownSegment> = emptyList()
        private var lastLegendDark: Boolean? = null

        init {
            tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    updateTabTypefaces(tabLayout)
                    if (updatingTabs) return
                    val title = tab?.tag as? String ?: return
                    onSelectCategory(title)
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {
                    updateTabTypefaces(tabLayout)
                }

                override fun onTabReselected(tab: TabLayout.Tab?) = Unit
            })
            releaseSummaryRow.setOnClickListener { onOpenFullChangelog() }
        }

        private fun updateTabTypefaces(tabs: TabLayout) {
            val strip = tabs.getChildAt(0) as? ViewGroup ?: return
            val selectedPos = tabs.selectedTabPosition
            for (i in 0 until strip.childCount) {
                val tabView = strip.getChildAt(i) as? ViewGroup ?: continue
                for (j in 0 until tabView.childCount) {
                    val tv = tabView.getChildAt(j) as? TextView ?: continue
                    tv.isAllCaps = false
                    tv.typeface = if (i == selectedPos) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                }
            }
        }

        private fun createM3FilterChip(
            label: String,
            tagValue: Any?,
            checked: Boolean,
            accent: Int,
            secContainer: Int,
            onSecContainer: Int,
            onSurfaceVariant: Int,
            outline: Int,
            onClick: () -> Unit,
        ): Chip {
            val ctx = itemView.context
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            val bgCsl = ColorStateList(states, intArrayOf(secContainer, Color.TRANSPARENT))
            val textCsl = ColorStateList(states, intArrayOf(onSecContainer, onSurfaceVariant))
            val strokeCsl = ColorStateList(states, intArrayOf(Color.TRANSPARENT, outline))
            val rippleCsl = BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(accent, 30))

            return Chip(ctx).apply {
                id = View.generateViewId()
                text = label
                tag = tagValue
                isCheckable = true
                isChecked = checked
                isChipIconVisible = false
                isCloseIconVisible = false
                isCheckedIconVisible = true
                checkedIcon = AppCompatResources.getDrawable(ctx, R.drawable.ic_m3_check)?.mutate()
                checkedIconTint = BlueprintMaterialTheme.csl(onSecContainer)
                shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                    .setAllCornerSizes(8.dpToPx.toFloat())
                    .build()
                chipMinHeight = 32.dpToPx.toFloat()
                setEnsureMinTouchTargetSize(false)
                chipStartPadding = 10.dpToPx.toFloat()
                chipEndPadding = 12.dpToPx.toFloat()
                textStartPadding = 4.dpToPx.toFloat()
                textEndPadding = 2.dpToPx.toFloat()
                chipBackgroundColor = bgCsl
                setTextColor(textCsl)
                chipStrokeColor = strokeCsl
                chipStrokeWidth = if (checked) 0f else 1.dpToPx.toFloat()
                rippleColor = rippleCsl
                elevation = 0f
                stateListAnimator = null
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = if (checked) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setOnClickListener { onClick() }
            }
        }

        private fun updateChipCheckedState(chip: Chip, selected: Boolean) {
            chip.isChecked = selected
            chip.chipStrokeWidth = if (selected) 0f else 1.dpToPx.toFloat()
            chip.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

        private fun scrollSelectedIntoView(scroll: HorizontalScrollView, target: View?) {
            target ?: return
            scroll.post {
                val targetLeft = target.left - 16.dpToPx
                val targetRight = target.right + 16.dpToPx
                val curX = scroll.scrollX
                val visibleW = scroll.width
                if (visibleW <= 0) return@post
                if (targetLeft < curX) {
                    scroll.smoothScrollTo(targetLeft.coerceAtLeast(0), 0)
                } else if (targetRight > curX + visibleW) {
                    scroll.smoothScrollTo((targetRight - visibleW).coerceAtLeast(0), 0)
                }
            }
        }

        fun bind(
            categories: List<IconsCategory>,
            selectedTitle: String?,
            subCategories: List<IconsCategory>,
            selectedSubTitle: String?,
            breakdown: IconLibraryBreakdown?,
            showBreakdown: Boolean,
            releases: List<ChangelogRelease>,
            activeRelease: ChangelogRelease?,
            selectedChangeFilter: ChangelogIconChange?,
            showReleaseCard: Boolean,
        ) {
            val ctx = itemView.context
            val accent = BlueprintMaterialTheme.accent(ctx)
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
            val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
            val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
            val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)
            val outline = BlueprintMaterialTheme.outlineVariant(ctx)

            // 1. Authentic Material 3 Primary Scrollable TabLayout
            val showTabs = categories.size > 1
            tabLayout.isVisible = showTabs
            tabDivider.isVisible = showTabs
            if (showTabs) {
                tabLayout.setSelectedTabIndicatorColor(accent)
                tabLayout.setTabTextColors(onSurfaceVariant, accent)
                tabLayout.tabRippleColor = BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(accent, 28))
                tabDivider.setBackgroundColor(outline)

                val titles = categories.map { it.title }
                if (titles != lastCategorySignature) {
                    lastCategorySignature = titles
                    updatingTabs = true
                    tabLayout.removeAllTabs()
                    categories.forEach { cat ->
                        val tab = tabLayout.newTab().apply {
                            text = ctx.localizedIconCategoryTitle(cat.title)
                            tag = cat.title
                        }
                        tabLayout.addTab(tab, false)
                    }
                    updatingTabs = false
                }
                val targetIdx = categories.indexOfFirst {
                    it.title.equals(selectedTitle, ignoreCase = true)
                }.coerceAtLeast(0)
                if (tabLayout.selectedTabPosition != targetIdx && targetIdx < tabLayout.tabCount) {
                    updatingTabs = true
                    tabLayout.getTabAt(targetIdx)?.select()
                    updatingTabs = false
                }
                tabLayout.post { updateTabTypefaces(tabLayout) }
            }

            // 1b. Authentic Material 3 Filter Chips (System Brand Sub-Categories)
            val showSub = subCategories.size > 1
            subTabsScroll.isVisible = showSub
            if (showSub) {
                val subTitles = subCategories.map { it.title }
                val activeSub = selectedSubTitle ?: subCategories.firstOrNull()?.title
                if (subTitles != lastSubCategorySignature) {
                    lastSubCategorySignature = subTitles
                    subChipGroup.removeAllViews()
                    subCategories.forEach { sub ->
                        val label = "${ctx.localizedIconCategoryTitle(sub.title)} ${sub.count}"
                        val isSel = sub.title.equals(activeSub, ignoreCase = true)
                        val chip = createM3FilterChip(
                            label = label,
                            tagValue = sub.title,
                            checked = isSel,
                            accent = accent,
                            secContainer = secContainer,
                            onSecContainer = onSecContainer,
                            onSurfaceVariant = onSurfaceVariant,
                            outline = outline,
                            onClick = { onSelectSubCategory(sub.title) },
                        )
                        subChipGroup.addView(chip)
                    }
                }
                var selectedSubChild: View? = null
                for (i in 0 until subChipGroup.childCount) {
                    val chip = subChipGroup.getChildAt(i) as? Chip ?: continue
                    val isSel = (chip.tag as? String).equals(activeSub, ignoreCase = true)
                    updateChipCheckedState(chip, isSel)
                    if (isSel) selectedSubChild = chip
                }
                scrollSelectedIntoView(subTabsScroll, selectedSubChild)
            }

            // 2. Material 3 Release Control Card (shown in New & Updated tab, aligned with HyperOS)
            val release = activeRelease?.takeIf { showReleaseCard }
            releaseCard.isVisible = release != null
            if (release != null) {
                releaseCard.setCardBackgroundColor(cardBg)
                releaseTitle.text = release.title
                releaseTitle.setTextColor(onSurface)
                releaseDate.text = release.date
                releaseDate.isVisible = release.date.isNotBlank()
                releaseDate.setTextColor(onSurfaceVariant)
                releaseSummary.text = release.displaySummary
                releaseSummary.isVisible = release.displaySummary.isNotBlank()
                releaseSummary.setTextColor(onSurfaceVariant)
                releaseFullLabel.setTextColor(accent)
                releaseFullChevron.imageTintList = BlueprintMaterialTheme.csl(accent)

                // Release version switcher chips (when 2+ versions have icons)
                val showVersions = releases.size > 1
                releaseVersionsScroll.isVisible = showVersions
                if (showVersions) {
                    val verSig = releases.map { it.title }
                    if (verSig != lastReleaseSignature) {
                        lastReleaseSignature = verSig
                        releaseVersionsGroup.removeAllViews()
                        releases.forEach { rel ->
                            val isSel = rel.title.equals(release.title, ignoreCase = true)
                            val chip = createM3FilterChip(
                                label = rel.title,
                                tagValue = rel.title,
                                checked = isSel,
                                accent = accent,
                                secContainer = secContainer,
                                onSecContainer = onSecContainer,
                                onSurfaceVariant = onSurfaceVariant,
                                outline = outline,
                                onClick = { onSelectRelease(rel.title) },
                            )
                            releaseVersionsGroup.addView(chip)
                        }
                    }
                    var selectedVerChild: View? = null
                    for (i in 0 until releaseVersionsGroup.childCount) {
                        val chip = releaseVersionsGroup.getChildAt(i) as? Chip ?: continue
                        val isSel = (chip.tag as? String).equals(release.title, ignoreCase = true)
                        updateChipCheckedState(chip, isSel)
                        if (isSel) selectedVerChild = chip
                    }
                    scrollSelectedIntoView(releaseVersionsScroll, selectedVerChild)
                }

                // Added / Updated filter chips (when a release has both)
                val showChangeFilters = release.addedCount > 0 && release.updatedCount > 0
                releaseFilterScroll.isVisible = showChangeFilters
                if (showChangeFilters) {
                    val filterSig = Triple(release.title, release.addedCount, release.updatedCount)
                    if (filterSig != lastFilterSignature) {
                        lastFilterSignature = filterSig
                        releaseFilterGroup.removeAllViews()
                        val total = release.addedCount + release.updatedCount
                        val options = listOf<Pair<String, ChangelogIconChange?>>(
                            ctx.getString(R.string.changelog_all_count, total) to null,
                            ctx.getString(R.string.changelog_added_count, release.addedCount) to ChangelogIconChange.ADDED,
                            ctx.getString(R.string.changelog_updated_count, release.updatedCount) to ChangelogIconChange.UPDATED,
                        )
                        options.forEach { (label, filterValue) ->
                            val chip = createM3FilterChip(
                                label = label,
                                tagValue = filterValue ?: "ALL",
                                checked = selectedChangeFilter == filterValue,
                                accent = accent,
                                secContainer = secContainer,
                                onSecContainer = onSecContainer,
                                onSurfaceVariant = onSurfaceVariant,
                                outline = outline,
                                onClick = { onSelectChangeFilter(filterValue) },
                            )
                            releaseFilterGroup.addView(chip)
                        }
                    }
                    val targetTag: Any = selectedChangeFilter ?: "ALL"
                    for (i in 0 until releaseFilterGroup.childCount) {
                        val chip = releaseFilterGroup.getChildAt(i) as? Chip ?: continue
                        updateChipCheckedState(chip, chip.tag == targetTag)
                    }
                }
            }

            // 3. Material 3 Large-Rounded Tonal Card for Icon Library Breakdown
            val data = breakdown?.takeIf { showBreakdown && it.hasData }
            breakdownCard.isVisible = data != null
            if (data != null) {
                breakdownCard.setCardBackgroundColor(cardBg)
                val darkSurface = BlueprintMaterialTheme.isDarkSurface(ctx)
                val otherColor = ColorUtils.setAlphaComponent(
                    onSurfaceVariant,
                    if (darkSurface) 170 else 155,
                )
                val segments = data.segments.filter { it.count > 0 }

                breakdownTotal.setTextColor(onSurface)
                breakdownCategoryCount.setTextColor(onSurfaceVariant)

                val formattedTotal = NumberFormat.getIntegerInstance().format(data.total)
                breakdownTotal.text = ctx.getString(R.string.icon_library_count_unit, formattedTotal)
                val catCount = data.categoryCount
                breakdownCategoryCount.isVisible = catCount > 0
                if (catCount > 0) {
                    breakdownCategoryCount.text = ctx.getString(R.string.icon_library_category_count, catCount)
                }

                val coloredSegments = segments.mapIndexed { idx, seg ->
                    seg to iconBreakdownSegmentColor(
                        index = idx,
                        isOther = seg.isOther,
                        darkSurface = darkSurface,
                        accentColor = accent,
                        otherColor = otherColor,
                    )
                }

                breakdownBar.setSegments(
                    coloredSegments.map { (seg, color) ->
                        SegmentedBreakdownBarView.Segment(seg.count.toFloat(), color)
                    },
                )

                if (segments != lastLegendSignature || lastLegendDark != darkSurface) {
                    lastLegendSignature = segments
                    lastLegendDark = darkSurface
                    breakdownLegend.removeAllViews()
                    val rowSpacing = 5.dpToPx
                    val cellGap = 6.dpToPx
                    coloredSegments.chunked(LEGEND_COLUMNS).forEachIndexed { rowIdx, rowItems ->
                        val row = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            ).apply {
                                if (rowIdx > 0) topMargin = rowSpacing
                            }
                        }
                        for (col in 0 until LEGEND_COLUMNS) {
                            val cellLp = LinearLayout.LayoutParams(
                                0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                1f,
                            )
                            val item = rowItems.getOrNull(col)
                            if (item != null) {
                                val (seg, dotColor) = item
                                val localizedTitle = ctx.localizedIconCategoryTitle(seg.title)
                                val label = ctx.getString(R.string.icon_library_seg_item, localizedTitle, seg.count)
                                val tv = MaterialTextView(ctx).apply {
                                    layoutParams = cellLp
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                                    setTextColor(onSurfaceVariant)
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                    if (col < LEGEND_COLUMNS - 1) setPaddingRelative(0, 0, cellGap, 0)
                                    text = SpannableStringBuilder("● $label").apply {
                                        setSpan(ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    }
                                }
                                row.addView(tv)
                            } else {
                                row.addView(View(ctx).apply { layoutParams = cellLp })
                            }
                        }
                        breakdownLegend.addView(row)
                    }
                }
            }
        }
    }
}
