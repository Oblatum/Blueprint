package dev.jahir.blueprint.ui.activities

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.annotation.IdRes
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import dev.jahir.blueprint.BuildConfig
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.BlueprintPreferences
import dev.jahir.blueprint.data.models.HomeCommunityItem
import dev.jahir.blueprint.data.models.HomeCommunitySection
import dev.jahir.blueprint.data.models.HomeDonationCard
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.blueprint.data.models.Launcher
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.data.requests.RequestCallback
import dev.jahir.blueprint.data.requests.RequestState
import dev.jahir.blueprint.data.requests.RequestStateManager
import dev.jahir.blueprint.data.requests.SendIconRequest
import dev.jahir.blueprint.data.requests.ShortcutScanSource
import dev.jahir.blueprint.data.requests.ShortcutScanSupport
import dev.jahir.blueprint.data.requests.ShortcutScanSummary
import dev.jahir.blueprint.data.viewmodels.HomeViewModel
import dev.jahir.blueprint.data.viewmodels.IconsCategoriesViewModel
import dev.jahir.blueprint.data.viewmodels.RequestsViewModel
import dev.jahir.blueprint.extensions.ADW_ACTION
import dev.jahir.blueprint.extensions.APPLY_ACTION
import dev.jahir.blueprint.extensions.ICONS_APPLIER
import dev.jahir.blueprint.extensions.ICONS_PICKER
import dev.jahir.blueprint.extensions.IMAGE_PICKER
import dev.jahir.blueprint.extensions.NOVA_ACTION
import dev.jahir.blueprint.extensions.PROJECTIVY_ACTION
import dev.jahir.blueprint.extensions.TURBO_ACTION
import dev.jahir.blueprint.extensions.WALLS_PICKER
import dev.jahir.blueprint.extensions.defaultLauncher
import dev.jahir.blueprint.extensions.executeLauncherIntent
import dev.jahir.blueprint.extensions.millisToText
import dev.jahir.blueprint.extensions.setup
import dev.jahir.blueprint.ui.fragments.ApplyFragment
import dev.jahir.blueprint.ui.fragments.HomeFragment
import dev.jahir.blueprint.ui.fragments.IconsCategoriesFragment
import dev.jahir.blueprint.ui.fragments.RequestFragment
import dev.jahir.blueprint.ui.fragments.smoothScrollToTopSmart
import dev.jahir.blueprint.ui.fragments.updateItemsPreservingSearch
import dev.jahir.blueprint.ui.fragments.dialogs.ChangelogBottomSheetDialogFragment
import dev.jahir.blueprint.ui.fragments.dialogs.IconDialog
import dev.jahir.frames.extensions.context.boolean
import dev.jahir.frames.extensions.context.findView
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.context.integer
import dev.jahir.frames.extensions.context.openLink
import dev.jahir.frames.extensions.context.string
import dev.jahir.frames.extensions.fragments.cancelable
import dev.jahir.frames.extensions.fragments.mdDialog
import dev.jahir.frames.extensions.fragments.message
import dev.jahir.frames.extensions.fragments.neutralButton
import dev.jahir.frames.extensions.fragments.positiveButton
import dev.jahir.frames.extensions.fragments.singleChoiceItems
import dev.jahir.frames.extensions.fragments.title
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.utils.lazyViewModel
import dev.jahir.frames.extensions.utils.postDelayed
import dev.jahir.frames.extensions.views.isVisible
import dev.jahir.frames.extensions.views.setMarginBottom
import dev.jahir.frames.ui.activities.FramesActivity
import dev.jahir.frames.ui.fragments.CollectionsFragment
import dev.jahir.frames.ui.fragments.WallpapersFragment
import dev.jahir.kuper.data.models.Component
import dev.jahir.kuper.data.viewmodels.ComponentsViewModel
import dev.jahir.kuper.ui.fragments.KuperWallpapersFragment
import java.util.concurrent.TimeUnit

abstract class BlueprintActivity : FramesActivity(), RequestCallback {

    open val isDebug: Boolean = BuildConfig.DEBUG

    /** Set to true when a subclass mounts its own full UI shell instead of Blueprint XML chrome. */
    protected open val useCustomContentShell: Boolean = false

    /**
     * Whether this activity may scan installed apps/packages on startup (e.g. for icon request
     * coverage). Subclasses that require explicit privacy-policy consent before reading installed
     * app lists should override this to return false until consent is granted, then call
     * [refreshInstalledAppsAfterConsent].
     */
    protected open val allowInstalledAppsScan: Boolean
        get() = true

    protected val currentDefaultLauncher: Launcher?
        get() = defaultLauncher

    protected val blueprintPreferences: BlueprintPreferences
        get() = blueprintPrefs

    override val collectionsFragment: CollectionsFragment? = null
    override val favoritesFragment: WallpapersFragment? = null

    override val wallpapersFragment: WallpapersFragment? by lazy {
        KuperWallpapersFragment.create(ArrayList(wallpapersViewModel.wallpapers))
    }

    var pickerKey: Int = 0
        private set
        get() {
            return intent?.let {
                when (it.action) {
                    APPLY_ACTION -> ICONS_APPLIER
                    ADW_ACTION, TURBO_ACTION, NOVA_ACTION, PROJECTIVY_ACTION -> ICONS_PICKER
                    Intent.ACTION_PICK, Intent.ACTION_GET_CONTENT -> IMAGE_PICKER
                    Intent.ACTION_SET_WALLPAPER -> WALLS_PICKER
                    else -> field
                }
            } ?: field
        }

    val isIconsPicker: Boolean
        get() = (pickerKey == ICONS_PICKER || pickerKey == IMAGE_PICKER || pickerKey == ICONS_APPLIER)

    open val homeFragment: HomeFragment? by lazy { HomeFragment() }
    private val iconsCategoriesFragment: IconsCategoriesFragment by lazy { IconsCategoriesFragment() }
    private val applyFragment: ApplyFragment by lazy { ApplyFragment() }
    /** Optional row above categories in normal browsing. External pickers never receive it. */
    open fun createIconsHeader(): RecyclerView.Adapter<*>? = null

    /** Optional footer below the request list (in addition to XML-configured request_extra_* channels). */
    open fun createRequestFooter(): RecyclerView.Adapter<*>? = null

    /** Optional Official Community section shown on the Home screen (configured by the app). */
    open fun createHomeCommunitySection(): HomeCommunitySection? = null

    /** Optional Support / Donation entry card shown on the Home screen (configured by the app). */
    open fun createHomeDonationCard(): HomeDonationCard? = null

    open fun onHomeCommunityItemClicked(item: HomeCommunityItem) {
        if (item.url.isNotBlank()) {
            openLink(item.url)
        }
    }

    open fun onHomeDonationCardClicked(card: HomeDonationCard) {
        showDonationsDialog()
    }

    open val requestFragment: RequestFragment? by lazy { RequestFragment() }

    open val homeViewModel: HomeViewModel? by lazyViewModel()
    private val iconsViewModel: IconsCategoriesViewModel by lazyViewModel()
    private val templatesViewModel: ComponentsViewModel by lazyViewModel()
    open val requestsViewModel: RequestsViewModel? by lazyViewModel()

    internal val fabBtn: ExtendedFloatingActionButton? by findView(R.id.fab_btn)
    private var iconDialog: IconDialog? = null
    private var changelogDialog: ChangelogBottomSheetDialogFragment? = null

    private var requestDialog: AlertDialog? = null
    private var consentDialog: AlertDialog? = null
    private var iconsShapePickerDialog: AlertDialog? = null
    private var isScanningShortcuts: Boolean = false
    private var isShowingShortcutScanDialog: Boolean = false
    private val blueprintPrefs: BlueprintPreferences by lazy { BlueprintPreferences(this) }

    private var internalMenu: Menu? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!useCustomContentShell) {
            bottomNavigation?.setOnItemSelectedListener {
                if (isIconsPicker && it.itemId != R.id.icons) false
                else {
                    updateFab(it.itemId, true) {
                        val fragmentChanged = changeFragment(it.itemId)
                        enableOnBackPressedCallback(fragmentChanged && isBackPressedCallbackEnabled())
                    }
                    true
                }
            }
            bottomNavigation?.setOnItemReselectedListener { item ->
                scrollTabToTop(item.itemId)
            }
            fabBtn?.setOnClickListener { onFabClick() }
        }

        wallpapersViewModel.observeWallpapers(this) {
            if (!useCustomContentShell) {
                wallpapersFragment?.updateItems(ArrayList(it))
                homeFragment?.updateWallpapersCount(it.size)
            }
            homeViewModel?.postWallpapersCount(it.size)
        }
        templatesViewModel.observe(this) { components ->
            onTemplatesLoaded(components)
            val kustomCount = components.filter { it.type != Component.Type.UNKNOWN }.size
            if (!useCustomContentShell) homeFragment?.updateKustomCount(kustomCount)
            homeViewModel?.postKustomCount(kustomCount)
        }
        iconsViewModel.observe(this) {
            if (!useCustomContentShell) {
                iconsCategoriesFragment.updateItemsPreservingSearch(it)
                homeFragment?.updateIconsCount(iconsViewModel.iconsCount)
            }
            homeViewModel?.postIconsCount(iconsViewModel.iconsCount)
        }
        requestsViewModel?.requestsCallback = this
        if (!useCustomContentShell) {
            requestsViewModel?.observeAppsToRequest(this) { requestFragment?.updateItemsPreservingSearch(it) }
            requestsViewModel?.observeAdaptationCoverage(this) { coverage ->
                homeFragment?.updateAdaptationCoverage(coverage)
                applyFragment.updateAdaptationCoverage(coverage)
                requestFragment?.updateAdaptationCoverage(coverage)
            }
            requestsViewModel?.observeSelectedApps(this) {
                updateFabText()
                requestFragment?.updateSelectedApps(it)
            }
            requestsViewModel?.observeShortcutScanRunning(this) { running ->
                val wasScanning = isScanningShortcuts
                isScanningShortcuts = running
                if (running) {
                    if (requestDialog?.isShowing != true) {
                        showRequestDialog(showOK = false) {
                            message(R.string.scanning_shortcuts_dialog)
                            cancelable(false)
                        }
                        isShowingShortcutScanDialog = true
                    }
                } else if (wasScanning && isShowingShortcutScanDialog) {
                    dismissRequestDialog()
                }
            }
            requestsViewModel?.observeShortcutScanSummary(this) { summary ->
                isScanningShortcuts = false
                isShowingShortcutScanDialog = false
                handleShortcutScanSummary(summary)
            }

            homeViewModel?.observeCounters(this, homeFragment)
            homeViewModel?.observeIconsPreviewList(this) { homeFragment?.updateIconsPreview(it) }
            homeViewModel?.observeHomeItems(this) { homeFragment?.updateHomeItems(it) }
            homeFragment?.showDonation(isBillingClientReady && getDonationItemsIds().isNotEmpty())
        }
        homeViewModel?.loadHomeItems()

        loadIconsCategories()
        if (isIconsPicker) {
            if (currentItemId != R.id.icons) selectNavigationItem(R.id.icons)
        } else {
            loadPreviewIcons()
            templatesViewModel.loadComponents()
            if (allowInstalledAppsScan) {
                loadAppsToRequest()
            }
        }
    }

    internal open fun selectNavigationItem(itemId: Int) {
        bottomNavigation?.setSelectedItemId(itemId, true)
    }

    private fun scrollTabToTop(itemId: Int) {
        when (itemId) {
            R.id.home -> homeFragment?.scrollToTopSmoothly()
            R.id.icons -> iconsCategoriesFragment.scrollToTopSmoothly()
            R.id.apply -> applyFragment.scrollToTopSmoothly()
            R.id.request -> requestFragment?.scrollToTopSmoothly()
            R.id.wallpapers -> wallpapersFragment?.recyclerView?.smoothScrollToTopSmart(jumpThreshold = 24, jumpAnchor = 16)
        }
        (findViewById<View>(R.id.toolbar)?.parent as? AppBarLayout)?.setExpanded(true, true)
    }

    override fun handleOnBackPressed() {
        val searchItem = internalMenu?.findItem(dev.jahir.frames.R.id.search)
        if (searchItem?.isActionViewExpanded == true) {
            searchItem.collapseActionView()
            return
        }
        if (!isIconsPicker && currentItemId != initialItemId) selectNavigationItem(initialItemId)
        else super.handleOnBackPressed()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val created = super.onCreateOptionsMenu(menu)
        menu.findItem(R.id.templates)?.isVisible = templatesViewModel.components.isNotEmpty()
        menu.findItem(R.id.select_all)?.isVisible = currentItemId == R.id.request
        menu.findItem(R.id.scan_shortcuts)?.isVisible =
            ShortcutScanSupport.enabled && currentItemId == R.id.request
        menu.findItem(R.id.icons_shape)?.isVisible =
            currentItemId == R.id.icons && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && boolean(R.bool.includes_adaptive_icons)
        this.internalMenu = menu
        return created
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        var shouldCallSuper = true
        when (item.itemId) {
            R.id.changelog -> {
                shouldCallSuper = false
                showBlueprintChangelog()
            }
            R.id.icons_shape -> showIconsShapePickerDialog()
            R.id.select_all -> toggleSelectAll()
            R.id.scan_shortcuts -> {
                if (ShortcutScanSupport.enabled) {
                    startShortcutScan(allowHiddenMainFallback = false)
                }
            }
            R.id.templates -> startActivity(Intent(this, BlueprintKuperActivity::class.java))
            R.id.help -> startActivity(Intent(this, HelpActivity::class.java))
            R.id.settings -> {
                shouldCallSuper = false
                startActivity(Intent(this, BlueprintSettingsActivity::class.java))
            }

            R.id.about -> {
                shouldCallSuper = false
                startActivity(Intent(this, BlueprintAboutActivity::class.java))
            }
        }
        return if (shouldCallSuper) super.onOptionsItemSelected(item) else true
    }

    internal fun clickMenuItem(@IdRes itemId: Int) {
        if (itemId == R.id.changelog) {
            showBlueprintChangelog()
            return
        }
        internalMenu?.findItem(itemId)?.let { onOptionsItemSelected(it) }
    }

    override fun onResume() {
        super.onResume()
        notifyIconShapeChanged()
        updateFab(force = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        dismissIconsShapesDialog()
        dismissRequestDialog()
        dismissConsentDialog()
        dismissIconDialog()
        dismissChangelogDialog()
        homeViewModel?.destroy(this)
        iconsViewModel.destroy(this)
        templatesViewModel.destroy(this)
        requestsViewModel?.destroy(this)
    }

    private fun dismissIconDialog() {
        try {
            iconDialog?.dismissAllowingStateLoss()
            iconDialog = null
            (supportFragmentManager.findFragmentByTag(IconDialog.TAG) as? IconDialog)
                ?.dismissAllowingStateLoss()
        } catch (_: Exception) {
        }
    }

    private fun dismissChangelogDialog() {
        try {
            changelogDialog?.dismissAllowingStateLoss()
            changelogDialog = null
            (supportFragmentManager.findFragmentByTag(ChangelogBottomSheetDialogFragment.TAG) as? ChangelogBottomSheetDialogFragment)
                ?.dismissAllowingStateLoss()
        } catch (_: Exception) {
        }
    }

    open fun showBlueprintChangelog() {
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        if (isBlueprintChangelogShowing()) return
        dismissChangelogDialog()
        runCatching { supportFragmentManager.executePendingTransactions() }
        changelogDialog = ChangelogBottomSheetDialogFragment.create().also {
            it.show(this)
            runCatching { supportFragmentManager.executePendingTransactions() }
        }
    }

    protected fun isBlueprintChangelogShowing(): Boolean {
        val existing = supportFragmentManager.findFragmentByTag(ChangelogBottomSheetDialogFragment.TAG)
        return existing is ChangelogBottomSheetDialogFragment &&
            !existing.isRemoving &&
            !existing.hasBeenDismissed
    }

    internal fun dispatchChangelogDismissed() {
        changelogDialog = null
        onChangelogDismissed()
    }

    protected open fun onChangelogDismissed() {}

    internal fun currentIconCatalogByResId(): Map<Int, Icon> {
        val fromFragment = iconsCategoriesFragment.currentCatalogByResId()
        if (fromFragment.isNotEmpty()) return fromFragment
        val map = HashMap<Int, Icon>()
        iconsViewModel.iconsCategories.forEach { cat ->
            cat.getIcons().forEach { icon -> map.putIfAbsent(icon.resId, icon) }
        }
        return map
    }

    internal fun openRecentChangelogIcons(versionTitle: String?) {
        val searchItem = internalMenu?.findItem(dev.jahir.frames.R.id.search)
        if (searchItem?.isActionViewExpanded == true) {
            searchItem.collapseActionView()
        }
        internalDoSearch("", true)
        iconsCategoriesFragment.openRecentRelease(versionTitle)
        if (currentItemId != R.id.icons) {
            selectNavigationItem(R.id.icons)
        }
    }

    internal fun hasChangelogDonateEntry(): Boolean = createHomeDonationCard() != null

    internal fun openDonateFromChangelog() {
        val card = createHomeDonationCard() ?: return
        onHomeDonationCardClicked(card)
    }

    private fun dismissConsentDialog() {
        try {
            consentDialog?.dismiss()
            consentDialog = null
        } catch (_: Exception) {
        }
    }

    private fun dismissRequestDialog() {
        isShowingShortcutScanDialog = false
        try {
            requestDialog?.dismiss()
            requestDialog = null
        } catch (_: Exception) {
        }
    }

    private fun dismissIconsShapesDialog() {
        try {
            iconsShapePickerDialog?.dismiss()
            iconsShapePickerDialog = null
        } catch (_: Exception) {
        }
    }

    override fun getToolbarTitleForItem(itemId: Int): String? =
        when (itemId) {
            R.id.home -> getAppName()
            R.id.icons -> string(R.string.icons)
            R.id.wallpapers -> string(dev.jahir.frames.R.string.wallpapers)
            R.id.apply -> string(dev.jahir.frames.R.string.apply)
            R.id.request -> string(R.string.request)
            else -> super.getToolbarTitleForItem(itemId)
        }

    override fun getNextFragment(itemId: Int): Pair<Pair<String?, Fragment?>?, Boolean>? {
        if (itemId != currentItemId) {
            internalDoSearch("", true)
        }
        return when (itemId) {
            R.id.home -> Pair(Pair(HomeFragment.TAG, homeFragment), true)
            R.id.icons -> Pair(Pair(IconsCategoriesFragment.TAG, iconsCategoriesFragment), true)
            R.id.apply -> Pair(Pair(ApplyFragment.TAG, applyFragment), true)
            R.id.request -> Pair(Pair(RequestFragment.TAG, requestFragment), true)
            else -> super.getNextFragment(itemId)
        }
    }

    override fun internalOnPermissionsGranted(permission: String) {
        super.internalOnPermissionsGranted(permission)
    }

    override fun canShowSearch(itemId: Int): Boolean =
        when (itemId) {
            R.id.home -> false
            else -> super.canShowSearch(itemId)
        }

    override fun getSearchHint(itemId: Int): String = when (itemId) {
        R.id.icons -> string(R.string.search_icons)
        R.id.request -> string(R.string.search_apps)
        R.id.apply -> string(R.string.search_launchers)
        R.id.wallpapers -> string(dev.jahir.frames.R.string.search_wallpapers)
        else -> string(dev.jahir.frames.R.string.search_x)
    }

    override fun getLayoutRes(): Int = R.layout.activity_blueprint
    override val initialFragmentTag: String
        get() = if (isIconsPicker) IconsCategoriesFragment.TAG else HomeFragment.TAG
    override val initialItemId: Int
        get() = if (isIconsPicker) R.id.icons else R.id.home
    override fun getMenuRes(): Int =
        if (isIconsPicker) dev.jahir.frames.R.menu.toolbar_menu_simple
        else R.menu.blueprint_toolbar_menu

    override fun shouldLoadCollections(): Boolean = false
    override fun shouldLoadFavorites(): Boolean = false

    protected open fun onWallpaperPermissionGranted() {}

    protected fun refreshInstalledAppsAfterConsent() {
        if (!isIconsPicker && allowInstalledAppsScan) {
            loadAppsToRequest()
        }
    }

    protected fun triggerQuickApply() {
        executeLauncherIntent(defaultLauncher)
    }

    protected fun triggerSendIconRequest() {
        buildRequest()
    }

    protected fun triggerToggleSelectAll() {
        toggleSelectAll()
    }

    protected fun openHelpActivity() {
        startActivity(Intent(this, HelpActivity::class.java))
    }

    protected fun openAboutActivity() {
        startActivity(Intent(this, BlueprintAboutActivity::class.java))
    }

    protected fun openTemplatesActivity() {
        startActivity(Intent(this, BlueprintKuperActivity::class.java))
    }

    protected fun refreshIconsShape() {
        notifyIconShapeChanged()
    }

    protected fun refreshHomeWallpaper() {
        if (!useCustomContentShell) homeFragment?.updateWallpaper()
    }

    internal fun repostCounters() {
        homeViewModel?.repostCounters()
    }

    internal fun loadPreviewIcons(force: Boolean = false) {
        homeViewModel?.loadPreviewIcons(force)
    }

    internal fun loadIconsCategories() {
        iconsViewModel.loadIconsCategories()
    }

    private fun showIconsShapePickerDialog() {
        dismissIconsShapesDialog()
        iconsShapePickerDialog = mdDialog {
            title(R.string.icon_shape)
            singleChoiceItems(R.array.icon_shapes_options, blueprintPrefs.iconShape) { _, _ -> }
            positiveButton(android.R.string.ok) {
                val listView = (it as? AlertDialog)?.listView
                if ((listView?.checkedItemCount ?: 0) > 0) {
                    val prevOption = blueprintPrefs.iconShape
                    val selectedOption = listView?.checkedItemPosition ?: -1
                    if (selectedOption != prevOption) {
                        blueprintPrefs.iconShape = selectedOption
                        notifyIconShapeChanged()
                    }
                }
                it.dismiss()
            }
        }
        iconsShapePickerDialog?.show()
    }

    private fun notifyIconShapeChanged() {
        if (useCustomContentShell) return
        iconsCategoriesFragment.notifyShapeChange()
        homeFragment?.notifyShapeChange()
    }

    internal fun showIconDialog(icon: Icon?) {
        showIconDialog(icon, null)
    }

    internal fun showIconDialog(icon: Icon?, categoryTitle: String?) {
        icon ?: return
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        dismissIconDialog()
        iconDialog = IconDialog.create(icon, categoryTitle)
        iconDialog?.show(this)
    }

    internal fun loadAppsToRequest() {
        requestsViewModel?.loadApps(isDebug)
    }

    internal fun changeRequestAppState(app: RequestApp, selected: Boolean): Boolean {
        return requestsViewModel?.let {
            return@let if (selected) it.selectApp(app) else it.deselectApp(app)
        } ?: false
    }


    private fun toggleSelectAll() {
        val currentState =
            RequestStateManager.getRequestState(this, requestsViewModel?.selectedApps)
        if (currentState.state == RequestState.State.TIME_LIMITED) {
            onRequestLimited(currentState)
        } else {
            if (requestsViewModel?.toggleSelectAll() == true && !useCustomContentShell)
                requestFragment?.updateSelectedApps(requestsViewModel?.selectedApps)
        }
    }

    private fun startShortcutScan(allowHiddenMainFallback: Boolean) {
        if (!ShortcutScanSupport.enabled) return
        val vm = requestsViewModel ?: return
        if (isScanningShortcuts || vm.isShortcutScanRunning) return
        vm.scanPinnedShortcuts(
            allowHiddenMainFallback = allowHiddenMainFallback,
            debug = isDebug,
        )
    }

    private fun handleShortcutScanSummary(summary: ShortcutScanSummary) {
        if (isFinishing || isDestroyed) return
        when (summary.source) {
            ShortcutScanSource.DUMPSYS_ROOT -> {
                showRequestDialog {
                    title(R.string.scan_shortcuts)
                    message(
                        when {
                            summary.addedCount > 0 ->
                                string(R.string.scan_shortcuts_added, summary.addedCount.toString())

                            summary.totalFoundCount > 0 ->
                                string(
                                    R.string.scan_shortcuts_all_themed,
                                    summary.totalFoundCount.toString()
                                )

                            else ->
                                string(R.string.scan_shortcuts_none)
                        }
                    )
                }
            }

            ShortcutScanSource.HIDDEN_MAIN_FALLBACK -> {
                showRequestDialog {
                    title(R.string.scan_hidden_entries)
                    message(
                        if (summary.addedCount > 0) {
                            string(R.string.scan_hidden_entries_added, summary.addedCount.toString())
                        } else {
                            string(R.string.scan_hidden_entries_none)
                        }
                    )
                }
            }

            ShortcutScanSource.UNAVAILABLE -> {
                showRequestDialog(showOK = false) {
                    title(R.string.scan_shortcuts)
                    message(R.string.scan_shortcuts_root_unavailable)
                    positiveButton(R.string.scan_hidden_entries) {
                        it.dismiss()
                        startShortcutScan(allowHiddenMainFallback = true)
                    }
                    neutralButton(android.R.string.cancel)
                }
            }
        }
    }

    private fun updateFabText(itemId: Int = currentItemId) {
        if (useCustomContentShell) return
        when {
            !isIconsPicker && itemId == initialItemId -> {
                val canShowText = boolean(R.bool.show_quick_apply_text, true)
                val customText = string(R.string.quick_apply_custom_text)
                val defText = string(R.string.quick_apply)
                fabBtn?.setup(
                    if (customText.hasContent()) customText else defText,
                    dev.jahir.frames.R.drawable.ic_apply,
                    defaultLauncher != null,
                    !canShowText
                )
            }

            !isIconsPicker && itemId == R.id.request -> {
                val selectedAppsCount = requestsViewModel?.selectedApps?.size ?: 0
                fabBtn?.setup(
                    string(
                        when (selectedAppsCount) {
                            0 -> R.string.request_none
                            1 -> R.string.request_icon
                            else -> R.string.request_x_icons
                        }, selectedAppsCount
                    ),
                    R.drawable.ic_send_request,
                    selectedAppsCount > 0
                )
            }

            else -> fabBtn?.hide()
        }
        bottomNavigation?.post {
            fabBtn?.setMarginBottom((bottomNavigation?.measuredHeight ?: 0) + 16.dpToPx)
        }
        homeFragment?.setupContentBottomOffset()
        iconsCategoriesFragment.setupContentBottomOffset()
        requestFragment?.setupContentBottomOffset()
    }

    internal fun updateFab(
        itemId: Int = currentItemId,
        force: Boolean = false,
        afterHidden: () -> Unit = {}
    ) {
        if (useCustomContentShell) {
            afterHidden()
            return
        }
        if (itemId != currentItemId || force) {
            if (fabBtn?.isVisible == true) {
                fabBtn?.hide(object : ExtendedFloatingActionButton.OnChangedCallback() {
                    override fun onHidden(extendedFab: ExtendedFloatingActionButton?) {
                        super.onHidden(extendedFab)
                        updateFabText(itemId)
                    }
                })
            } else updateFabText(itemId)
        }
        afterHidden()
    }

    private fun onFabClick() {
        if (isIconsPicker) return
        when (currentItemId) {
            initialItemId -> executeLauncherIntent(defaultLauncher)
            R.id.request -> buildRequest()
        }
    }

    private fun buildRequest() {
        showConsentDisclaimer {
            SendIconRequest.sendIconRequest(this, requestsViewModel?.selectedApps, this)
        }
    }

    override fun onBillingClientReady() {
        super.onBillingClientReady()
        if (!useCustomContentShell) {
            homeFragment?.showDonation(isBillingClientReady && getDonationItemsIds().isNotEmpty())
        }
    }

    override val snackbarAnchorId: Int
        get() = if (fabBtn?.isVisible == true) R.id.fab_btn else R.id.bottom_navigation

    private fun showRequestDialog(
        showOK: Boolean = true,
        options: MaterialAlertDialogBuilder.() -> MaterialAlertDialogBuilder
    ) {
        if (isFinishing || isDestroyed) return
        dismissRequestDialog()
        requestDialog = mdDialog {
            options().apply {
                if (showOK) positiveButton(android.R.string.ok) { it.dismiss() }
            }
        }
        requestDialog?.show()
    }

    override fun onRequestRunning() {
        super.onRequestRunning()
        showRequestDialog {
            title(R.string.request_in_progress)
            message(R.string.request_in_progress_content)
        }
    }

    override fun onRequestStarted() {
        super.onRequestStarted()
        showRequestDialog {
            message(R.string.building_request_dialog)
            cancelable(false)
        }
    }

    override fun onRequestEmpty() {
        super.onRequestEmpty()
        showRequestDialog {
            title(R.string.no_selected_apps)
            message(R.string.no_selected_apps_content)
        }
    }

    override fun onRequestError(reason: String?, e: Throwable?) {
        super.onRequestError(reason, e)
        showRequestDialog {
            message(
                if (reason != null) {
                    string(R.string.requests_upload_error, reason)
                } else {
                    string(R.string.requests_upload_error_unknown)
                }
            )
        }
    }

    override fun onRequestLimited(state: RequestState, building: Boolean) {
        super.onRequestLimited(state, building)
        val content = if (state.state == RequestState.State.TIME_LIMITED) {
            val preContent = string(
                R.string.apps_limit_dialog_day,
                millisToText(TimeUnit.MINUTES.toMillis(integer(R.integer.time_limit_in_minutes).toLong()))
            )

            val contentExtra = when {
                TimeUnit.MILLISECONDS.toSeconds(state.timeLeft) >= 60 ->
                    string(R.string.apps_limit_dialog_day_extra, millisToText(state.timeLeft))

                else -> string(R.string.apps_limit_dialog_day_extra_sec)
            }
            "$preContent $contentExtra"
        } else {
            val maxAppsToRequest = integer(R.integer.max_apps_to_request, -1)
            when (val requestsLeft = state.requestsLeft) {
                maxAppsToRequest, -1 ->
                    string(R.string.apps_limit_dialog, maxAppsToRequest.toString())

                else -> string(R.string.apps_limit_dialog_more, requestsLeft.toString())
            }
        }
        if (!content.hasContent()) return
        postDelayed(25) {
            showRequestDialog {
                title(R.string.request)
                message(content)
            }
        }
    }

    override fun onRequestUploadFinished(success: Boolean) {
        super.onRequestUploadFinished(success)
        requestsViewModel?.deselectAll()
        showRequestDialog {
            message(R.string.request_upload_success_content)
        }
    }

    override fun onRequestEmailIntent(intent: Intent?) {
        super.onRequestEmailIntent(intent)
        requestsViewModel?.deselectAll()
        dismissRequestDialog()
        if (intent == null) return
        runCatching { startActivity(intent) }.onFailure {
            showRequestDialog {
                title(R.string.request)
                message(R.string.requests_upload_error_unknown)
            }
        }
    }

    open fun onTemplatesLoaded(templates: ArrayList<Component>) {
        invalidateOptionsMenu()
    }

    open fun showConsentDisclaimer(onConsentAccepted: () -> Unit = { }) {
        if (blueprintPrefs.iconsRequestConsentAccepted) {
            onConsentAccepted()
        } else {
            if (isFinishing || isDestroyed || consentDialog?.isShowing == true) return
            dismissConsentDialog()
            consentDialog = mdDialog {
                title(R.string.icon_request_consent_title)
                message(string(R.string.icon_request_consent, context.getAppName()))
                positiveButton(R.string.icon_request_consent_accept) {
                    blueprintPrefs.iconsRequestConsentAccepted = true
                    consentDialog = null
                    onConsentAccepted()
                }
                neutralButton(R.string.icon_request_consent_deny) {
                    consentDialog = null
                }
            }.apply {
                setOnDismissListener { consentDialog = null }
                show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pickerKey", pickerKey)
        super.onSaveInstanceState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        pickerKey = savedInstanceState.getInt("pickerKey", 0)
    }
}
