package dev.jahir.blueprint.data.viewmodels

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.AdaptationCoverage
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.data.requests.PinnedShortcutScanner
import dev.jahir.blueprint.data.requests.RequestCallback
import dev.jahir.blueprint.data.requests.RequestState
import dev.jahir.blueprint.data.requests.RequestStateManager.getRequestState
import dev.jahir.blueprint.data.requests.ShortcutScanSource
import dev.jahir.blueprint.data.requests.ShortcutScanSupport
import dev.jahir.blueprint.data.requests.ShortcutScanSummary
import dev.jahir.blueprint.data.requests.filterUnthemedShortcuts
import dev.jahir.blueprint.extensions.InstalledAppsComparator
import dev.jahir.blueprint.extensions.blueprintFormat
import dev.jahir.blueprint.extensions.clean
import dev.jahir.blueprint.extensions.drawableRes
import dev.jahir.blueprint.extensions.getLocalizedEntryName
import dev.jahir.blueprint.extensions.isRunningOnTv
import dev.jahir.blueprint.extensions.normalizeComponent
import dev.jahir.blueprint.extensions.normalizeShortcutKey
import dev.jahir.blueprint.extensions.parseAppFilterEntry
import dev.jahir.blueprint.extensions.queryIntentActivitiesCompat
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.context.integer
import dev.jahir.frames.extensions.context.withXml
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.resources.nextOrNull
import dev.jahir.frames.extensions.utils.context
import dev.jahir.frames.extensions.utils.lazyMutableLiveData
import dev.jahir.frames.extensions.utils.tryToObserve
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

class RequestsViewModel(application: Application) : AndroidViewModel(application) {

    var requestsCallback: RequestCallback? = null

    private val themedComponentsData: MutableLiveData<ArrayList<String>> by lazyMutableLiveData()
    private val themedComponents: ArrayList<String>
        get() = ArrayList(themedComponentsData.value.orEmpty())

    private val appsToRequestData: MutableLiveData<ArrayList<RequestApp>> by lazyMutableLiveData()
    val appsToRequest: ArrayList<RequestApp>
        get() = ArrayList(appsToRequestData.value.orEmpty())

    private val selectedAppsData: MutableLiveData<ArrayList<RequestApp>> by lazyMutableLiveData()
    val selectedApps: ArrayList<RequestApp>
        get() = ArrayList(selectedAppsData.value.orEmpty())

    private val appsMutex = Mutex()

    private val adaptationCoverageData: MutableLiveData<AdaptationCoverage> by lazyMutableLiveData()
    val adaptationCoverage: AdaptationCoverage
        get() = adaptationCoverageData.value ?: AdaptationCoverage()

    private val shortcutScanRunningData: MutableLiveData<Boolean> by lazyMutableLiveData()
    val isShortcutScanRunning: Boolean
        get() = shortcutScanRunningData.value == true

    private val pendingShortcutScanSummaryData: MutableLiveData<ShortcutScanSummary?> by lazyMutableLiveData()

    private fun getComponentInAppFilter(
        parser: XmlPullParser?,
        debug: Boolean = false,
        onSuccess: ((String) -> Unit)? = null
    ) {
        parser ?: return
        try {
            val tagName = parser.name
            val component = parser.getAttributeValue(null, "component").orEmpty()
            val drawable = parser.getAttributeValue(null, "drawable").orEmpty()
            val prefix = parser.getAttributeValue(null, "prefix").orEmpty()

            if (component.hasContent() && !component.startsWith(":")) {
                val actualComponent = parseAppFilterEntry(component)
                if (actualComponent != null) {
                    if (debug && tagName == "item") {
                        if (drawable.hasContent()) {
                            val res = context.drawableRes(drawable)
                            if (res == 0)
                                Log.w(
                                    context.getAppName(),
                                    "Drawable \"$drawable\" NOT found for component: \"$actualComponent\""
                                )
                        } else if (!prefix.hasContent()) {
                            Log.w(
                                context.getAppName(),
                                "No drawable found for component: \"$actualComponent\""
                            )
                        }
                    }
                    onSuccess?.invoke(actualComponent)
                } else {
                    if (debug)
                        Log.w(
                            context.getAppName(),
                            "Found invalid component: \"$component\""
                        )
                }
            }
        } catch (e: Exception) {
            if (debug)
                Log.e(
                    context.getAppName(),
                    "Error adding parsed appfilter item! Due to Exception: ${e.message}"
                )
        }
    }

    private suspend fun loadThemedComponents(debug: Boolean = false): ArrayList<String> {
        if (themedComponents.isNotEmpty()) return themedComponents
        return withContext(IO) {
            val themedComponents = ArrayList<String>()
            val componentsCount = HashMap<String, Int>()
            context.withXml(R.xml.appfilter) { parser ->
                var eventType: Int? = parser.eventType
                while (eventType != XmlPullParser.END_DOCUMENT) {
                    if (eventType == XmlPullParser.START_TAG) {
                        if (parser.name == "item" || parser.name == "calendar") {
                            getComponentInAppFilter(parser, debug) { component ->
                                themedComponents.add(component)
                                componentsCount[component] = (componentsCount[component] ?: 0) + 1
                            }
                        }
                    }
                    eventType = parser.nextOrNull()
                }
            }
            if (debug) {
                componentsCount.forEach { (component, count) ->
                    if (count > 1)
                        Log.w(
                            context.getAppName(),
                            "Component \"$component\" is duplicated $count time(s)"
                        )
                }
            }
            ArrayList(themedComponents.distinct())
        }
    }

    internal fun getPackagesList(tvPackages: Boolean = false): List<ResolveInfo> {
        return try {
            context.packageManager.queryIntentActivitiesCompat(
                Intent(Intent.ACTION_MAIN).addCategory(if (tvPackages) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER),
                PackageManager.GET_RESOLVED_FILTER
            )
        } catch (e: Exception) {
            ArrayList()
        }
    }

    private suspend fun loadAppsToRequest(
        themed: Set<String> = themedComponents.toSet(),
        debug: Boolean = true
    ): ArrayList<RequestApp> {
        if (appsToRequest.isNotEmpty()) return appsToRequest
        return withContext(IO) {
            val installedApps = ArrayList<RequestApp>()

            val packagesList = getPackagesList(context.isRunningOnTv())

            var filtered = 0

            if (packagesList.isNotEmpty()) {
                val list = ArrayList(packagesList.distinct())
                list.sortWith(InstalledAppsComparator(context.packageManager))
                val seenComponents = HashSet<String>()

                for (ri in list) {
                    val riPkg = ri.activityInfo.packageName
                    val component = normalizeComponent("$riPkg/${ri.activityInfo.name}") ?: continue

                    if (context.packageName == riPkg) continue
                    if (!seenComponents.add(component)) continue
                    if (themed.contains(component)) {
                        filtered += 1
                        continue
                    }

                    val fallbackLabel = try {
                        ri.loadLabel(context.packageManager).toString()
                    } catch (e: Exception) {
                        ""
                    }.ifBlank { riPkg }

                    val app = RequestApp(
                        context.getLocalizedEntryName(ri, fallbackLabel).clean().blueprintFormat(),
                        riPkg,
                        component
                    )
                    installedApps.add(app)
                }
            }

            val result = finalizeRequestApps(installedApps)
            adaptationCoverageData.postValue(
                AdaptationCoverage(adapted = filtered, unadapted = result.size)
            )
            if (debug)
                Log.d(
                    "Blueprint",
                    "Apps (Entries: ${packagesList.size}, Themed: $filtered, Missing: ${result.size})"
                )

            result
        }
    }

    fun loadApps(debug: Boolean = false) {
        viewModelScope.launch {
            appsMutex.withLock {
                val themedComponents = loadThemedComponents(debug)
                themedComponentsData.value = themedComponents
                val existing = appsToRequest
                if (existing.isNotEmpty()) {
                    val preferBannerAppSetting = context.integer(R.integer.prefer_banner_for_icon_request, 0)
                    val preferBanner = preferBannerAppSetting == 2 || (preferBannerAppSetting == 0 && context.isRunningOnTv())
                    withContext(IO) {
                        existing.forEach { if (it.icon == null) it.loadIcon(context, preferBanner) }
                    }
                    appsToRequestData.value = existing
                    return@withLock
                }
                val loadedApps = loadAppsToRequest(themedComponents.toSet(), debug)
                val preferBannerAppSetting = context.integer(R.integer.prefer_banner_for_icon_request, 0)
                val preferBanner = preferBannerAppSetting == 2 || (preferBannerAppSetting == 0 && context.isRunningOnTv())
                withContext(IO) {
                    loadedApps.forEach { it.loadIcon(context, preferBanner) }
                }
                appsToRequestData.value = loadedApps
            }
        }
    }

    fun scanPinnedShortcuts(
        allowHiddenMainFallback: Boolean = false,
        debug: Boolean = false,
        onCompleted: ((ShortcutScanSummary) -> Unit)? = null
    ) {
        if (!ShortcutScanSupport.enabled) return
        if (isShortcutScanRunning) return
        shortcutScanRunningData.value = true
        viewModelScope.launch {
            try {
                val summary = appsMutex.withLock {
                    val themed = loadThemedComponents(debug)
                    themedComponentsData.value = themed
                    val currentApps = if (appsToRequest.isNotEmpty()) {
                        appsToRequest
                    } else {
                        loadAppsToRequest(themed.toSet(), debug)
                    }
                    val preferBannerAppSetting = context.integer(R.integer.prefer_banner_for_icon_request, 0)
                    val preferBanner = preferBannerAppSetting == 2 || (preferBannerAppSetting == 0 && context.isRunningOnTv())

                    val (merged, scanSummary) = withContext(IO) {
                        currentApps.forEach { if (it.icon == null) it.loadIcon(context, preferBanner) }
                        val scanResult = PinnedShortcutScanner.scan(context, allowHiddenMainFallback)
                        val launcherComponents = getPackagesList(context.isRunningOnTv()).mapNotNull { ri ->
                            normalizeComponent("${ri.activityInfo.packageName}/${ri.activityInfo.name}")
                        }.toSet()
                        val unthemedShortcuts = filterUnthemedShortcuts(
                            discovered = scanResult.items,
                            themedEntries = themed.toSet(),
                            selfPackageName = context.packageName,
                            launcherComponents = launcherComponents
                        )
                        val existingKeys = currentApps.map { requestAppDedupKey(it) }.toSet()
                        val newlyAdded = unthemedShortcuts.filter { requestAppDedupKey(it) !in existingKeys }
                        newlyAdded.forEach { it.loadIcon(context, preferBanner) }
                        val finalized = finalizeRequestApps(currentApps + newlyAdded)
                        if (debug) {
                            Log.d(
                                "Blueprint",
                                "Shortcuts (${scanResult.source}, Found: ${scanResult.items.size}, Added: ${newlyAdded.size})"
                            )
                        }
                        finalized to ShortcutScanSummary(
                            source = scanResult.source,
                            addedCount = newlyAdded.size,
                            totalFoundCount = scanResult.items.size
                        )
                    }
                    appsToRequestData.value = merged
                    scanSummary
                }
                shortcutScanRunningData.value = false
                if (onCompleted != null) {
                    onCompleted.invoke(summary)
                } else {
                    pendingShortcutScanSummaryData.value = summary
                }
            } catch (ce: CancellationException) {
                shortcutScanRunningData.value = false
                throw ce
            } catch (e: Exception) {
                Log.e("Blueprint", "Failed to scan pinned shortcuts", e)
                val fallback = ShortcutScanSummary(
                    source = ShortcutScanSource.UNAVAILABLE,
                    addedCount = 0,
                    totalFoundCount = 0
                )
                shortcutScanRunningData.value = false
                if (onCompleted != null) {
                    onCompleted.invoke(fallback)
                } else {
                    pendingShortcutScanSummaryData.value = fallback
                }
            }
        }
    }

    fun observeShortcutScanRunning(owner: LifecycleOwner, onUpdated: (Boolean) -> Unit) {
        shortcutScanRunningData.tryToObserve(owner, onUpdated)
    }

    fun observeShortcutScanSummary(owner: LifecycleOwner, onSummary: (ShortcutScanSummary) -> Unit) {
        pendingShortcutScanSummaryData.tryToObserve(owner) { summary ->
            if (summary != null) {
                pendingShortcutScanSummaryData.value = null
                onSummary(summary)
            }
        }
    }

    fun toggleSelectAll(): Boolean {
        val requestLimit = context.integer(R.integer.max_apps_to_request, -1)
        return if (selectedApps.size >= appsToRequest.size) deselectAll()
        else if (requestLimit > 0 && selectedApps.size >= requestLimit) deselectAll()
        else selectAll()
    }

    private fun selectAll(): Boolean {
        val requestLimit = context.integer(R.integer.max_apps_to_request, -1)
        if (requestLimit == 0) return false
        if (requestLimit < 0) {
            selectedAppsData.postValue(ArrayList(appsToRequest))
            return true
        }
        if (requestLimit > 0 && selectedApps.size >= requestLimit) {
            viewModelScope.launch {
                delay(50)
                requestsCallback?.onRequestLimited(RequestState.COUNT_LIMITED())
            }
            return false
        }
        val notSelectedApps = appsToRequest.filterNot { selectedApps.contains(it) }
        val requestsLeft = requestLimit - selectedApps.size
        val maxAppsToAdd =
            if (requestsLeft >= notSelectedApps.size) notSelectedApps.size else requestsLeft
        val appsToAdd = notSelectedApps.subList(0, maxAppsToAdd)
        selectedAppsData.postValue(ArrayList(selectedApps).apply { addAll(appsToAdd) })
        viewModelScope.launch {
            delay(50)
            requestsCallback?.onRequestLimited(RequestState.COUNT_LIMITED())
        }
        return true
    }

    fun deselectAll(): Boolean {
        selectedAppsData.postValue(ArrayList())
        return true
    }

    fun selectApp(app: RequestApp?): Boolean {
        app ?: return false
        if (selectedApps.size >= appsToRequest.size) return false
        val requestLimit = context.integer(R.integer.max_apps_to_request, -1)
        if (requestLimit == 0) return false
        if (requestLimit > 0 && selectedApps.size >= requestLimit) {
            viewModelScope.launch {
                delay(50)
                requestsCallback?.onRequestLimited(RequestState.COUNT_LIMITED())
            }
            return false
        }
        val index = try {
            appsToRequest.indexOf(app)
        } catch (e: Exception) {
            -1
        }
        if (index < 0) return false
        if (selectedApps.contains(app)) return false
        val currentState = getRequestState(context, selectedApps)
        if (currentState.state == RequestState.State.NORMAL) {
            selectedAppsData.postValue(ArrayList(selectedApps.apply { add(appsToRequest[index]) }))
            return true
        } else {
            viewModelScope.launch {
                delay(50)
                requestsCallback?.onRequestLimited(currentState)
            }
        }
        return false
    }

    fun deselectApp(app: RequestApp): Boolean {
        if (selectedApps.isEmpty()) return false
        if (selectedApps.contains(app))
            selectedAppsData.postValue(ArrayList(selectedApps.apply { remove(app) }))
        return true
    }

    fun observeAppsToRequest(owner: LifecycleOwner, onUpdated: (ArrayList<RequestApp>) -> Unit) {
        appsToRequestData.tryToObserve(owner, onUpdated)
    }

    fun observeSelectedApps(owner: LifecycleOwner, onUpdated: (ArrayList<RequestApp>) -> Unit) {
        selectedAppsData.tryToObserve(owner, onUpdated)
    }

    fun observeAdaptationCoverage(owner: LifecycleOwner, onUpdated: (AdaptationCoverage) -> Unit) {
        adaptationCoverageData.tryToObserve(owner, onUpdated)
    }

    fun destroy(owner: LifecycleOwner) {
        if (requestsCallback === owner) {
            requestsCallback = null
        }
        themedComponentsData.removeObservers(owner)
        appsToRequestData.removeObservers(owner)
        selectedAppsData.removeObservers(owner)
        adaptationCoverageData.removeObservers(owner)
        shortcutScanRunningData.removeObservers(owner)
        pendingShortcutScanSummaryData.removeObservers(owner)
    }
}

internal fun requestAppDedupKey(app: RequestApp): String =
    if (app.hasExplicitComponent) {
        normalizeComponent(app.component) ?: app.component
    } else {
        normalizeShortcutKey(app.packageName, app.shortcutId) ?: app.component
    }

internal fun finalizeRequestApps(apps: List<RequestApp>): ArrayList<RequestApp> =
    ArrayList(
        apps.distinctBy { requestAppDedupKey(it) }
            .sortedWith(
                compareByDescending<RequestApp> { it.isShortcut }
                    .thenBy { it.name }
                    .thenBy { it.component }
            )
    )
