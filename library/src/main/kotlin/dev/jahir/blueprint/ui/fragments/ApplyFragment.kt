package dev.jahir.blueprint.ui.fragments

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.data.models.DEFAULT_PLANNED_THEME_APPS
import dev.jahir.blueprint.data.models.Launcher
import dev.jahir.blueprint.data.models.PlannedThemeApp
import dev.jahir.blueprint.data.models.buildApplyPageGroups
import dev.jahir.blueprint.extensions.executeLauncherIntent
import dev.jahir.blueprint.extensions.resolveDefaultLauncher
import dev.jahir.blueprint.extensions.showLauncherNotInstalledDialog
import dev.jahir.blueprint.ui.adapters.ApplyPageAdapter
import dev.jahir.frames.extensions.context.drawable
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.resources.lower
import dev.jahir.frames.extensions.views.setPaddingBottom
import dev.jahir.frames.ui.activities.base.BaseSystemUIVisibilityActivity
import dev.jahir.frames.ui.fragments.base.BaseFramesFragment

class ApplyFragment : BaseFramesFragment<Pair<Launcher, Boolean>>() {

    private val applyAdapter: ApplyPageAdapter by lazy {
        ApplyPageAdapter(
            onLauncherClick = ::onLauncherClicked,
            onPlannedThemeClick = ::onPlannedThemeClicked,
        )
    }

    private var cachedDefaultLauncher: Launcher? = null
    private var cachedLaunchers: List<Pair<Launcher, Boolean>> = emptyList()
    private var coverage: AdaptationCoverage = AdaptationCoverage()
    private var pausedOnce: Boolean = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView?.layoutManager =
            LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false).apply {
                isItemPrefetchEnabled = true
            }
        recyclerView?.adapter = applyAdapter
        recyclerView?.setHasFixedSize(false)
        setupContentBottomOffset(view)
        pausedOnce = false
        refreshLaunchers()
    }

    override fun onDestroyView() {
        recyclerView?.adapter = null
        recyclerView?.layoutManager = null
        recyclerView = null
        super.onDestroyView()
    }

    override fun onPause() {
        pausedOnce = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (pausedOnce && isAdded && view != null) {
            pausedOnce = false
            refreshLaunchers()
        }
    }

    private fun refreshLaunchers() {
        val ctx = context ?: return
        val all = Launcher.getSupportedLaunchers(ctx)
        cachedDefaultLauncher = ctx.resolveDefaultLauncher(all)
        cachedLaunchers = all
        updateItemsPreservingSearch(all)
    }

    override fun setupContentBottomOffset(view: View?) {
        (view ?: getView())?.let { v ->
            v.post {
                val bottomNavigationHeight =
                    (context as? BaseSystemUIVisibilityActivity<*>)?.bottomNavigation?.measuredHeight
                        ?: 0
                v.setPaddingBottom(bottomNavigationHeight)
                recyclerView?.setupBottomOffset(16.dpToPx)
            }
        }
    }

    override fun getFilteredItems(
        originalItems: ArrayList<Pair<Launcher, Boolean>>,
        filter: String
    ): ArrayList<Pair<Launcher, Boolean>> {
        val q = filter.lower()
        return ArrayList(
            originalItems.filter {
                it.first.cleanAppName.lower().contains(q) ||
                    it.first.appName.lower().contains(q)
            },
        )
    }

    override fun loadData() {
        refreshLaunchers()
    }

    internal fun updateAdaptationCoverage(nextCoverage: AdaptationCoverage) {
        if (coverage == nextCoverage) return
        coverage = nextCoverage
        if (isAdded && view != null && cachedLaunchers.isNotEmpty()) {
            updateItemsInAdapter(cachedLaunchers)
        }
    }

    override fun updateItemsInAdapter(items: List<Pair<Launcher, Boolean>>) {
        val searching = activeFilter.hasContent() || recyclerView?.searching == true
        if (!searching) {
            cachedLaunchers = items
        }
        val displayItems = if (activeFilter.hasContent()) {
            getFilteredItems(ArrayList(items), activeFilter)
        } else {
            items
        }
        bindApplyEntries(displayItems)
    }

    private fun bindApplyEntries(items: List<Pair<Launcher, Boolean>>) {
        val ctx = context ?: return
        val query = activeFilter.trim()
        val searching = query.isNotEmpty()
        val planned = if (searching) {
            val q = query.lower()
            DEFAULT_PLANNED_THEME_APPS.filter { app ->
                ctx.getString(app.titleRes).lower().contains(q) ||
                    ctx.getString(app.subtitleRes).lower().contains(q)
            }
        } else {
            DEFAULT_PLANNED_THEME_APPS
        }
        val groups = buildApplyPageGroups(
            launchers = items,
            defaultLauncher = cachedDefaultLauncher,
            plannedThemeApps = planned,
        )
        applyAdapter.submit(
            context = ctx,
            groups = groups,
            defaultLauncher = cachedDefaultLauncher,
            coverage = coverage,
            searching = searching,
        )
    }

    private fun onLauncherClicked(launcher: Launcher, installed: Boolean) {
        if (installed) context?.executeLauncherIntent(launcher)
        else context?.showLauncherNotInstalledDialog(launcher)
    }

    private fun onPlannedThemeClicked(themeApp: PlannedThemeApp) {
        val ctx = context ?: return
        val title = ctx.getString(themeApp.titleRes)
        Toast.makeText(ctx, ctx.getString(themeApp.toastRes, title), Toast.LENGTH_SHORT).show()
    }

    internal fun scrollToTopSmoothly() {
        recyclerView?.smoothScrollToTopSmart(jumpThreshold = 18, jumpAnchor = 10)
    }

    companion object {
        const val TAG = "apply_fragment"
    }
}

internal fun RecyclerView.smoothScrollToTopSmart(
    jumpThreshold: Int = 24,
    jumpAnchor: Int = 16,
) {
    val lm = layoutManager
    val firstVisible = when (lm) {
        is GridLayoutManager -> lm.findFirstVisibleItemPosition()
        is LinearLayoutManager -> lm.findFirstVisibleItemPosition()
        else -> 0
    }
    if (firstVisible > jumpThreshold) {
        scrollToPosition(jumpAnchor)
    }
    smoothScrollToPosition(0)
}

internal fun <T> BaseFramesFragment<T>.updateItemsPreservingSearch(items: List<T>) {
    val hasSearch = activeFilter.hasContent() || recyclerView?.searching == true
    val isLoading = recyclerView?.loading == true
    updateItems(items, hasSearch && !isLoading)
    if (hasSearch && isLoading) {
        // BaseFramesFragment.stopRefreshing() posts loading = false (which clears searching = false);
        // posting on the main Looper strictly after updateItems() restores searching in the same pass.
        Handler(Looper.getMainLooper()).post {
            if (isAdded && activeFilter.hasContent()) {
                val rv = recyclerView
                rv?.searching = true
                if (rv?.adapter?.itemCount == 0) {
                    view?.findViewById<TextView>(dev.jahir.frames.R.id.state_text)
                        ?.setText(getNoSearchResultsText())
                    val drawable = context?.drawable(getNoSearchResultsDrawable())
                    view?.findViewById<ImageView>(dev.jahir.frames.R.id.state_image)
                        ?.setImageDrawable(drawable?.let(::modifyDrawable))
                }
            }
        }
    }
}
