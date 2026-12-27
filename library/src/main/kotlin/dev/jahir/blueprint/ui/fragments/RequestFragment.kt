package dev.jahir.blueprint.ui.fragments

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.data.models.ExtraChannelSection
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.data.models.loadRequestExtraChannels
import dev.jahir.blueprint.ui.activities.BlueprintActivity
import dev.jahir.blueprint.ui.adapters.ExtraChannelsAdapter
import dev.jahir.blueprint.ui.adapters.RequestAppsAdapter
import dev.jahir.blueprint.ui.adapters.RequestCoverageAdapter
import dev.jahir.frames.extensions.context.boolean
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.resources.lower
import dev.jahir.frames.extensions.views.setPaddingBottom
import dev.jahir.frames.ui.activities.base.BaseSystemUIVisibilityActivity
import dev.jahir.frames.ui.fragments.base.BaseFramesFragment

class RequestFragment : BaseFramesFragment<RequestApp>() {

    private val coverageAdapter: RequestCoverageAdapter by lazy { RequestCoverageAdapter() }
    private val requestAppsAdapter: RequestAppsAdapter by lazy { RequestAppsAdapter(::onCheckChange) }
    private val extraChannelsAdapter: ExtraChannelsAdapter by lazy { ExtraChannelsAdapter() }
    private var concatAdapter: ConcatAdapter? = null
    private var customFooter: RecyclerView.Adapter<*>? = null
    private var latestCoverage: AdaptationCoverage = AdaptationCoverage()
    private var cachedExtraChannels: ExtraChannelSection? = null

    private val fabHeight: Int
        get() = (activity as? BlueprintActivity)?.fabBtn?.measuredHeight ?: 0

    private val extraHeight: Int
        get() = if (fabHeight > 0) 16.dpToPx else 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView?.layoutManager =
            LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)

        val ctx = context
        if (ctx != null) {
            val section = ctx.loadRequestExtraChannels()
            cachedExtraChannels = section
            extraChannelsAdapter.update(section, isVisible = true)
            val showCov = ctx.boolean(R.bool.show_device_coverage, true)
            coverageAdapter.update(latestCoverage, isVisible = showCov)
        }
        customFooter = (activity as? BlueprintActivity)?.createRequestFooter()

        val adapters = buildList<RecyclerView.Adapter<*>> {
            add(coverageAdapter)
            add(requestAppsAdapter)
            add(extraChannelsAdapter)
            customFooter?.let(::add)
        }
        val concat = ConcatAdapter(adapters)
        concatAdapter = concat
        recyclerView?.adapter = concat
        recyclerView?.setHasFixedSize(false)
        val cached = (activity as? BlueprintActivity)?.requestsViewModel?.appsToRequest
        if (!cached.isNullOrEmpty()) {
            updateItemsPreservingSearch(cached)
        }
        loadData()
    }

    override fun onDestroyView() {
        val concat = concatAdapter
        recyclerView?.adapter = null
        recyclerView?.layoutManager = null
        concat?.adapters?.toList()?.forEach { concat.removeAdapter(it) }
        recyclerView = null
        concatAdapter = null
        customFooter = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        if (isVisible) (activity as? BlueprintActivity)?.showConsentDisclaimer()
    }

    override fun setupContentBottomOffset(view: View?) {
        (view ?: getView())?.let { v ->
            v.post {
                val bottomNavigationHeight =
                    (context as? BaseSystemUIVisibilityActivity<*>)?.bottomNavigation?.measuredHeight
                        ?: 0
                v.setPaddingBottom(bottomNavigationHeight)
                recyclerView?.setupBottomOffset(fabHeight + extraHeight)
            }
        }
    }

    internal fun updateAdaptationCoverage(coverage: AdaptationCoverage) {
        latestCoverage = coverage
        val ctx = context ?: return
        val searching = activeFilter.hasContent() || recyclerView?.searching == true
        val showCov = ctx.boolean(R.bool.show_device_coverage, true) && !searching
        coverageAdapter.update(coverage, isVisible = showCov)
    }

    override fun updateItemsInAdapter(items: List<RequestApp>) {
        val searching = activeFilter.hasContent() || recyclerView?.searching == true
        val showCov = (context?.boolean(R.bool.show_device_coverage, true) == true) && !searching
        coverageAdapter.update(latestCoverage, isVisible = showCov)
        context?.let { ctx ->
            val section = cachedExtraChannels ?: ctx.loadRequestExtraChannels().also { cachedExtraChannels = it }
            extraChannelsAdapter.update(section, isVisible = !searching)
        }
        customFooter?.let { footer ->
            concatAdapter?.let { concat ->
                if (searching && footer in concat.adapters) {
                    concat.removeAdapter(footer)
                } else if (!searching && footer !in concat.adapters) {
                    concat.addAdapter(footer)
                }
            }
        }
        val query = activeFilter.trim()
        val displayItems = if (query.isNotEmpty()) getFilteredItems(ArrayList(items), query) else items
        requestAppsAdapter.appsToRequest = displayItems
    }

    internal fun updateSelectedApps(selectedApps: ArrayList<RequestApp>?) {
        requestAppsAdapter.selectedApps = ArrayList(selectedApps.orEmpty())
    }

    internal fun scrollToTopSmoothly() {
        recyclerView?.smoothScrollToTopSmart(jumpThreshold = 18, jumpAnchor = 10)
    }

    override fun loadData() {
        (activity as? BlueprintActivity)?.loadAppsToRequest()
    }

    override fun getFilteredItems(
        originalItems: ArrayList<RequestApp>,
        filter: String
    ): ArrayList<RequestApp> {
        val query = filter.lower()
        return ArrayList(
            originalItems.filter {
                it.name.lower().contains(query) ||
                    it.packageName.lower().contains(query) ||
                    it.component.lower().contains(query) ||
                    it.shortcutId.orEmpty().lower().contains(query)
            }
        )
    }

    private fun onCheckChange(app: RequestApp, checked: Boolean) {
        if ((activity as? BlueprintActivity)?.changeRequestAppState(app, checked) == true)
            requestAppsAdapter.changeAppState(app, checked)
        else requestAppsAdapter.untoggle(app)
    }

    companion object {
        const val TAG = "requests_fragment"
    }
}
