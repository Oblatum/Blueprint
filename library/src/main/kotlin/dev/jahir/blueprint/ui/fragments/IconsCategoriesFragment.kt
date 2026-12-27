package dev.jahir.blueprint.ui.fragments

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.floatingactionbutton.FloatingActionButton
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.ChangelogIconChange
import dev.jahir.blueprint.data.models.ChangelogRelease
import dev.jahir.blueprint.data.models.GroupedIconCategories
import dev.jahir.blueprint.data.models.ICON_CATEGORY_RECENT
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.blueprint.data.models.IconLibraryBreakdown
import dev.jahir.blueprint.data.models.IconsCategory
import dev.jahir.blueprint.data.models.computeIconLibraryBreakdown
import dev.jahir.blueprint.data.models.groupIconCategories
import dev.jahir.blueprint.data.models.isAllCategoryTitle
import dev.jahir.blueprint.data.models.isRecentCategoryTitle
import dev.jahir.blueprint.data.models.isSystemGroupTitle
import dev.jahir.blueprint.data.models.loadDefaultChangelogReleases
import dev.jahir.blueprint.data.models.localizedIconCategoryTitle
import dev.jahir.blueprint.extensions.buildIconSearchIndex
import dev.jahir.blueprint.extensions.defaultLauncher
import dev.jahir.blueprint.extensions.matchesIconQuery
import dev.jahir.blueprint.extensions.pickIcon
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.blueprint.ui.activities.BlueprintActivity
import dev.jahir.blueprint.ui.activities.IconsCategoryActivity
import dev.jahir.blueprint.ui.adapters.IconsAdapter
import dev.jahir.blueprint.ui.adapters.IconsCategoriesAdapter
import dev.jahir.blueprint.ui.adapters.IconsFilterHeaderAdapter
import dev.jahir.frames.extensions.context.boolean
import dev.jahir.frames.extensions.context.integer
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.resources.lower
import dev.jahir.frames.extensions.views.setPaddingBottom
import dev.jahir.frames.ui.activities.base.BaseSystemUIVisibilityActivity
import dev.jahir.frames.ui.activities.base.BaseThemedActivity
import dev.jahir.frames.ui.fragments.base.BaseFramesFragment

class IconsCategoriesFragment : BaseFramesFragment<IconsCategory>() {

    private val pickIconIntentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            activity?.let {
                it.setResult(result.resultCode, result.data)
                it.finish()
            }
        }

    // Preserved for external launcher icon pickers (pickerKey != 0) & upstream compatibility
    private val iconsCategoriesAdapter: IconsCategoriesAdapter by lazy {
        IconsCategoriesAdapter(::onOpenCategory, ::onIconClick)
    }

    // Modern M3 direct gallery adapters (normal browsing when pickerKey == 0).
    // directIconsAdapter is created in onViewCreated so accessing Fragment.preferences / context
    // never runs while the fragment is still detached (e.g. when BlueprintActivity observes
    // iconsViewModel or calls notifyShapeChange while HomeFragment is the active tab).
    private val filterHeaderAdapter: IconsFilterHeaderAdapter by lazy {
        IconsFilterHeaderAdapter(
            onSelectCategory = ::onCategoryChipSelected,
            onSelectSubCategory = ::onSystemSubCategorySelected,
            onSelectRelease = ::onReleaseVersionSelected,
            onSelectChangeFilter = ::onReleaseChangeFilterSelected,
            onOpenFullChangelog = { (activity as? BlueprintActivity)?.showBlueprintChangelog() },
        )
    }

    private var directIconsAdapter: IconsAdapter? = null
    private var header: RecyclerView.Adapter<*>? = null
    private var scrollTopFab: FloatingActionButton? = null
    private var scrollTopListener: RecyclerView.OnScrollListener? = null
    private var scrollTopFabVisible: Boolean = false
    private var pendingCategories: List<IconsCategory>? = null
    private var groupedCategories: GroupedIconCategories = GroupedIconCategories(emptyList(), emptyList(), emptyList())
    private var allOrderedCategories: List<IconsCategory> = emptyList()
    private var selectedCategoryTitle: String? = null
    private var selectedSystemSubTitle: String? = null
    private var selectedChangelogVersion: String? = null
    private var selectedChangeFilter: ChangelogIconChange? = null
    private var changelogReleases: List<ChangelogRelease> = emptyList()
    private var catalogByResId: Map<Int, Icon> = emptyMap()
    private var cachedBreakdown: IconLibraryBreakdown? = null
    private var iconToCategoryMap: Map<Int, String> = emptyMap()
    private var iconSearchIndex: Map<Int, String> = emptyMap()

    private val isPickerMode: Boolean
        get() = (activity as? BlueprintActivity)?.isIconsPicker == true

    private val fabHeight: Int
        get() {
            (activity as? BlueprintActivity)?.let {
                return if (!it.isIconsPicker && it.initialItemId == R.id.icons && it.defaultLauncher != null)
                    it.fabBtn?.measuredHeight ?: 0
                else 0
            } ?: return 0
        }

    private val extraHeight: Int
        get() = if (fabHeight > 0) 16.dpToPx else 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState != null) {
            if (selectedCategoryTitle == null) {
                selectedCategoryTitle = savedInstanceState.getString(KEY_SELECTED_CATEGORY)
            }
            if (selectedSystemSubTitle == null) {
                selectedSystemSubTitle = savedInstanceState.getString(KEY_SELECTED_SYSTEM_SUB)
            }
            if (selectedChangelogVersion == null) {
                selectedChangelogVersion = savedInstanceState.getString(KEY_SELECTED_RELEASE)
            }
            if (selectedChangeFilter == null) {
                selectedChangeFilter = savedInstanceState.getString(KEY_SELECTED_CHANGE_FILTER)?.let {
                    runCatching { ChangelogIconChange.valueOf(it) }.getOrNull()
                }
            }
        }
        changelogReleases = context?.loadDefaultChangelogReleases().orEmpty()

        if (isPickerMode) {
            recyclerView?.layoutManager =
                LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false).apply {
                    isItemPrefetchEnabled = true
                }
            recyclerView?.adapter = iconsCategoriesAdapter
        } else {
            val columns = (context?.integer(R.integer.icons_columns_count, 4) ?: 4).coerceAtLeast(1)
            val animationsEnabled = (activity as? BaseThemedActivity<*>)?.preferences?.animationsEnabled ?: true
            val iconsAdapter = IconsAdapter(
                animate = animationsEnabled,
                onClick = ::onIconClick,
                showIconName = context?.boolean(R.bool.icon_name_in_grid_list, false) == true,
            )
            directIconsAdapter = iconsAdapter
            header = (activity as? BlueprintActivity)?.createIconsHeader()
            val concat = ConcatAdapter(
                buildList<RecyclerView.Adapter<*>> {
                    add(filterHeaderAdapter)
                    header?.let(::add)
                    add(iconsAdapter)
                },
            )
            val glm = GridLayoutManager(context, columns, GridLayoutManager.VERTICAL, false).apply {
                isItemPrefetchEnabled = true
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        val headerCount = filterHeaderAdapter.itemCount +
                            if (header != null && header in concat.adapters) header!!.itemCount else 0
                        return if (position < headerCount) columns else 1
                    }
                }
            }
            recyclerView?.layoutManager = glm
            recyclerView?.adapter = concat
            val edgePad = 14.dpToPx
            val gap = 8.dpToPx
            recyclerView?.addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(
                    outRect: Rect,
                    itemView: View,
                    parent: RecyclerView,
                    state: RecyclerView.State,
                ) {
                    val pos = parent.getChildAdapterPosition(itemView)
                    if (pos == RecyclerView.NO_POSITION) return
                    val headerCount = filterHeaderAdapter.itemCount +
                        if (header != null && header in concat.adapters) header!!.itemCount else 0
                    if (pos < headerCount) return
                    val gridIndex = pos - headerCount
                    val col = gridIndex % columns
                    val spanDiff = 2 * edgePad - gap
                    val startInset = edgePad - col * spanDiff / columns
                    val endInset = (col + 1) * spanDiff / columns - (edgePad - gap)
                    val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    outRect.left = if (isRtl) endInset else startInset
                    outRect.right = if (isRtl) startInset else endInset
                    outRect.top = if (gridIndex < columns) 8.dpToPx else gap / 2
                    outRect.bottom = gap / 2
                }
            })
        }
        recyclerView?.setHasFixedSize(false)
        setupScrollTopFab()
        val cachedPending = pendingCategories
        if (cachedPending != null) {
            pendingCategories = null
            updateItemsInAdapter(cachedPending)
        } else if (!isPickerMode && allOrderedCategories.isNotEmpty()) {
            refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
        }
        loadData()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        selectedCategoryTitle?.let { outState.putString(KEY_SELECTED_CATEGORY, it) }
        selectedSystemSubTitle?.let { outState.putString(KEY_SELECTED_SYSTEM_SUB, it) }
        selectedChangelogVersion?.let { outState.putString(KEY_SELECTED_RELEASE, it) }
        selectedChangeFilter?.let { outState.putString(KEY_SELECTED_CHANGE_FILTER, it.name) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        scrollTopListener?.let { recyclerView?.removeOnScrollListener(it) }
        scrollTopListener = null
        scrollTopFab?.let { fab ->
            fab.animate().cancel()
            (fab.parent as? ViewGroup)?.removeView(fab)
        }
        scrollTopFab = null
        scrollTopFabVisible = false
        val concat = recyclerView?.adapter as? ConcatAdapter
        recyclerView?.adapter = null
        recyclerView?.layoutManager = null
        concat?.adapters?.toList()?.forEach { concat.removeAdapter(it) }
        recyclerView = null
        directIconsAdapter = null
        header = null
        super.onDestroyView()
    }

    internal fun openRecentRelease(versionTitle: String?) {
        selectedCategoryTitle = ICON_CATEGORY_RECENT
        selectedChangelogVersion = versionTitle
        selectedChangeFilter = null
        if (isAdded && view != null && !isPickerMode && allOrderedCategories.isNotEmpty()) {
            refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
            scrollToTopSmoothly()
        }
    }

    internal fun currentCatalogByResId(): Map<Int, Icon> = catalogByResId

    private fun setupScrollTopFab() {
        val ctx = context ?: return
        val host = recyclerView?.parent as? FrameLayout ?: return
        val fab = FloatingActionButton(ctx).apply {
            size = FloatingActionButton.SIZE_MINI
            setImageResource(R.drawable.ic_arrow_up)
            contentDescription = ctx.getString(R.string.scroll_to_top)
            backgroundTintList = BlueprintMaterialTheme.csl(BlueprintMaterialTheme.accent(ctx))
            imageTintList = BlueprintMaterialTheme.csl(BlueprintMaterialTheme.onAccent(ctx))
            compatElevation = 4.dpToPx.toFloat()
            visibility = View.GONE
            setOnClickListener { scrollToTopSmoothly() }
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END,
        ).apply {
            marginEnd = 16.dpToPx
            bottomMargin = 16.dpToPx + fabHeight + extraHeight
        }
        host.addView(fab, lp)
        scrollTopFab = fab
        scrollTopFabVisible = false

        val listener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                updateScrollTopFabVisibility()
            }
        }
        scrollTopListener = listener
        recyclerView?.addOnScrollListener(listener)
    }

    private fun updateScrollTopFabVisibility() {
        val fab = scrollTopFab ?: return
        val rv = recyclerView ?: return
        val lm = rv.layoutManager
        val firstVisible = when (lm) {
            is GridLayoutManager -> lm.findFirstVisibleItemPosition()
            is LinearLayoutManager -> lm.findFirstVisibleItemPosition()
            else -> 0
        }
        val threshold = if (isPickerMode) 4 else 17
        val shouldShow = firstVisible >= threshold
        if (shouldShow && !scrollTopFabVisible) {
            scrollTopFabVisible = true
            fab.show()
        } else if (!shouldShow && scrollTopFabVisible) {
            scrollTopFabVisible = false
            fab.hide()
        }
    }

    internal fun scrollToTopSmoothly() {
        val rv = recyclerView ?: return
        val jumpThreshold = if (isPickerMode) 10 else 24
        val jumpAnchor = if (isPickerMode) 4 else 16
        rv.smoothScrollToTopSmart(jumpThreshold = jumpThreshold, jumpAnchor = jumpAnchor)
        (activity?.findViewById<View>(R.id.toolbar)?.parent as? AppBarLayout)?.setExpanded(true, true)
    }

    override fun setupContentBottomOffset(view: View?) {
        (view ?: getView())?.let { v ->
            v.post {
                val bottomNavigationHeight =
                    (context as? BaseSystemUIVisibilityActivity<*>)?.bottomNavigation?.measuredHeight
                        ?: 0
                v.setPaddingBottom(bottomNavigationHeight)
                recyclerView?.setupBottomOffset(fabHeight + extraHeight)
                scrollTopFab?.let { fab ->
                    val lp = fab.layoutParams as? FrameLayout.LayoutParams
                    if (lp != null) {
                        val targetBottom = 16.dpToPx + fabHeight + extraHeight
                        if (lp.bottomMargin != targetBottom) {
                            lp.bottomMargin = targetBottom
                            fab.layoutParams = lp
                        }
                    }
                }
            }
        }
    }

    override fun loadData() {
        (activity as? BlueprintActivity)?.loadIconsCategories()
    }

    override fun getFilteredItems(
        originalItems: ArrayList<IconsCategory>,
        filter: String
    ): ArrayList<IconsCategory> {
        if (!filter.hasContent()) return originalItems
        val ctx = context
        val index = if (ctx != null) {
            if (iconSearchIndex.isEmpty()) {
                val all = originalItems.flatMap { it.getIcons() }
                ctx.buildIconSearchIndex(all).also { iconSearchIndex = it }
            } else iconSearchIndex
        } else null
        val filteredItems: ArrayList<IconsCategory> = ArrayList()
        val q = filter.lower()
        originalItems.forEach {
            val localizedTitle = ctx?.localizedIconCategoryTitle(it.title).orEmpty().lower()
            val filteredIcons = it.getIcons().filter { icon ->
                if (ctx != null) ctx.matchesIconQuery(icon, filter, index)
                else icon.name.lower().contains(q)
            }
            if (it.title.lower().contains(q) || localizedTitle.contains(q) || filteredIcons.isNotEmpty()) {
                val pair: Pair<ArrayList<Icon>, Boolean> =
                    if (filteredIcons.isNotEmpty())
                        Pair(ArrayList(filteredIcons), true)
                    else Pair(it.getIcons(), false)
                filteredItems.add(IconsCategory(it.title, pair.first, pair.second))
            }
        }
        return filteredItems
    }

    override fun updateItemsInAdapter(items: List<IconsCategory>) {
        if (isPickerMode) {
            val query = activeFilter.trim()
            iconsCategoriesAdapter.categories =
                if (query.isNotEmpty()) getFilteredItems(ArrayList(items), query) else items
            return
        }

        if (!isAdded || view == null || directIconsAdapter == null) {
            pendingCategories = items
            return
        }

        val ctx = context
        if (changelogReleases.isEmpty() && ctx != null) {
            changelogReleases = ctx.loadDefaultChangelogReleases()
        }

        val list = recyclerView
        val searching = activeFilter.hasContent() || list?.searching == true
        val effectiveItems = if (!searching) {
            val nextCatalog = HashMap<Int, Icon>()
            items.forEach { cat ->
                cat.getIcons().forEach { icon -> nextCatalog.putIfAbsent(icon.resId, icon) }
            }
            catalogByResId = nextCatalog

            val latestWithIcons = changelogReleases.firstOrNull { it.hasIcons }
            val recentOverride = if (ctx != null && latestWithIcons != null) {
                latestWithIcons.resolveIcons(ctx, catalogByResId).takeIf { it.isNotEmpty() }
            } else null

            groupedCategories = groupIconCategories(items, recentOverrideIcons = recentOverride)
            allOrderedCategories = groupedCategories.primary
            cachedBreakdown = ctx?.computeIconLibraryBreakdown(items)
            iconToCategoryMap = buildIconCategoryLookup(items)
            iconSearchIndex = ctx?.buildIconSearchIndex(groupedCategories.allUniqueIcons).orEmpty()
            if (selectedCategoryTitle == null ||
                allOrderedCategories.none { it.title.equals(selectedCategoryTitle, ignoreCase = true) }
            ) {
                selectedCategoryTitle = allOrderedCategories.firstOrNull()?.title
            }
            if (selectedSystemSubTitle == null ||
                groupedCategories.systemSubCategories.none { it.title.equals(selectedSystemSubTitle, ignoreCase = true) }
            ) {
                selectedSystemSubTitle = groupedCategories.systemSubCategories.firstOrNull()?.title
            }
            items
        } else {
            val query = activeFilter.trim()
            if (query.isNotEmpty()) getFilteredItems(ArrayList(items), query) else items
        }
        refreshModernGallery(filteredCategories = effectiveItems, searching = searching)
    }

    private fun buildIconCategoryLookup(categories: List<IconsCategory>): Map<Int, String> {
        val map = HashMap<Int, String>()
        val prioritized = categories.filter {
            !it.title.equals("All", ignoreCase = true) &&
                !it.title.equals("New and Update", ignoreCase = true)
        } + categories.filter { it.title.equals("New and Update", ignoreCase = true) }
        prioritized.forEach { cat ->
            cat.getIcons().forEach { icon ->
                map.putIfAbsent(icon.resId, cat.title)
            }
        }
        return map
    }

    private fun onCategoryChipSelected(categoryTitle: String) {
        if (selectedCategoryTitle.equals(categoryTitle, ignoreCase = true)) return
        selectedCategoryTitle = categoryTitle
        refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
    }

    private fun onSystemSubCategorySelected(subTitle: String) {
        if (selectedSystemSubTitle.equals(subTitle, ignoreCase = true)) return
        selectedSystemSubTitle = subTitle
        refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
    }

    private fun onReleaseVersionSelected(versionTitle: String) {
        if (selectedChangelogVersion.equals(versionTitle, ignoreCase = true)) return
        selectedChangelogVersion = versionTitle
        selectedChangeFilter = null
        refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
    }

    private fun onReleaseChangeFilterSelected(change: ChangelogIconChange?) {
        if (selectedChangeFilter == change) return
        selectedChangeFilter = change
        refreshModernGallery(filteredCategories = allOrderedCategories, searching = false)
    }

    private fun refreshModernGallery(
        filteredCategories: List<IconsCategory>,
        searching: Boolean,
    ) {
        val ctx = context
        val concat = recyclerView?.adapter as? ConcatAdapter
        val showBreakdown = ctx?.boolean(R.bool.show_icon_library_breakdown, true) == true
        val activeCategory = allOrderedCategories.firstOrNull {
            it.title.equals(selectedCategoryTitle, ignoreCase = true)
        } ?: allOrderedCategories.firstOrNull()
        val isAllSelected = activeCategory == null ||
            isAllCategoryTitle(activeCategory.title) ||
            allOrderedCategories.indexOf(activeCategory) == 0
        val isRecentSelected = activeCategory != null && isRecentCategoryTitle(activeCategory.title)
        val isSystemSelected = activeCategory != null && isSystemGroupTitle(activeCategory.title)

        val releasesWithIcons = changelogReleases.filter { it.hasIcons }
        val activeRelease = releasesWithIcons.firstOrNull {
            it.title.equals(selectedChangelogVersion, ignoreCase = true)
        } ?: releasesWithIcons.firstOrNull() ?: changelogReleases.firstOrNull()

        val activeReleaseIcons = if (ctx != null && isRecentSelected && activeRelease?.hasIcons == true) {
            activeRelease.resolveIcons(ctx, catalogByResId, selectedChangeFilter)
        } else emptyList()

        filterHeaderAdapter.update(
            categories = allOrderedCategories,
            selectedTitle = activeCategory?.title,
            subCategories = if (isSystemSelected) groupedCategories.systemSubCategories else emptyList(),
            selectedSubTitle = if (isSystemSelected) selectedSystemSubTitle else null,
            breakdown = cachedBreakdown,
            showBreakdown = showBreakdown && isAllSelected,
            releases = releasesWithIcons.ifEmpty { listOfNotNull(activeRelease) },
            activeRelease = activeRelease,
            selectedChangeFilter = selectedChangeFilter,
            showReleaseCard = isRecentSelected && activeRelease != null,
            searching = searching,
        )

        header?.let { row ->
            if (concat != null) {
                val shouldShowHeader = !searching && (isAllSelected || isSystemSelected)
                if (!shouldShowHeader && row in concat.adapters) {
                    concat.removeAdapter(row)
                } else if (shouldShowHeader && row !in concat.adapters) {
                    val insertAt = if (filterHeaderAdapter in concat.adapters) 1 else 0
                    concat.addAdapter(insertAt, row)
                }
            }
        }

        val visibleIcons: ArrayList<Icon> = if (searching) {
            val seen = HashSet<Int>()
            ArrayList<Icon>().apply {
                filteredCategories.forEach { cat ->
                    cat.getIcons().forEach { icon ->
                        if (seen.add(icon.resId)) add(icon)
                    }
                }
            }
        } else if (isSystemSelected) {
            ArrayList(groupedCategories.resolveSystemIcons(selectedSystemSubTitle))
        } else if (isRecentSelected && activeReleaseIcons.isNotEmpty()) {
            ArrayList(activeReleaseIcons)
        } else {
            ArrayList(activeCategory?.getIcons().orEmpty())
        }
        directIconsAdapter?.icons = visibleIcons
        recyclerView?.post { updateScrollTopFabVisibility() }
    }

    @SuppressLint("NotifyDataSetChanged")
    internal fun notifyShapeChange() {
        if (!isAdded || view == null) return
        if (isPickerMode) iconsCategoriesAdapter.notifyDataSetChanged()
        else directIconsAdapter?.notifyDataSetChanged()
    }

    private fun onOpenCategory(category: IconsCategory) {
        val pickerKey = (activity as? BlueprintActivity)?.pickerKey ?: 0
        val pickIconIntent = Intent(context, IconsCategoryActivity::class.java).apply {
            putExtra(IconsCategoryActivity.CATEGORY_KEY, category)
            putExtra(IconsCategoryActivity.PICKER_KEY, pickerKey)
        }
        if (pickerKey != 0) pickIconIntentLauncher.launch(pickIconIntent)
        else startActivity(pickIconIntent)
    }

    private fun onIconClick(icon: Icon, drawable: Drawable?) {
        val pickerKey = (activity as? BlueprintActivity)?.pickerKey ?: 0
        if (pickerKey != 0) {
            activity?.pickIcon(icon, drawable, pickerKey)
        } else {
            val searching = activeFilter.hasContent() || recyclerView?.searching == true
            val activeCat = if (searching) null
            else selectedCategoryTitle?.takeIf { !it.equals("All", ignoreCase = true) }
            val resolvedCategory = activeCat ?: iconToCategoryMap[icon.resId]
            (activity as? BlueprintActivity)?.showIconDialog(icon, resolvedCategory)
        }
    }

    companion object {
        const val TAG = "icons_categories_fragment"
        private const val KEY_SELECTED_CATEGORY = "selected_category_title"
        private const val KEY_SELECTED_SYSTEM_SUB = "selected_system_sub_title"
        private const val KEY_SELECTED_RELEASE = "selected_changelog_release"
        private const val KEY_SELECTED_CHANGE_FILTER = "selected_change_filter"
    }
}
