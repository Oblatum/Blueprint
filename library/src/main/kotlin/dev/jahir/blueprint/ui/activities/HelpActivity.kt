package dev.jahir.blueprint.ui.activities

import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.simplecityapps.recyclerview_fastscroll.views.FastScrollRecyclerView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.ExtraChannelItem
import dev.jahir.blueprint.data.models.ExtraChannelSection
import dev.jahir.blueprint.data.models.HelpAction
import dev.jahir.blueprint.data.models.HelpItem
import dev.jahir.blueprint.data.models.HelpSection
import dev.jahir.blueprint.data.models.filterHelpSections
import dev.jahir.blueprint.data.models.loadHelpExtraChannels
import dev.jahir.blueprint.extensions.sendEmail
import dev.jahir.blueprint.ui.adapters.ExtraChannelsAdapter
import dev.jahir.blueprint.ui.adapters.HelpAdapter
import dev.jahir.frames.data.Preferences
import dev.jahir.frames.extensions.context.findView
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.context.string
import dev.jahir.frames.extensions.context.stringArray
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.extensions.resources.hasContent
import dev.jahir.frames.extensions.views.tint
import dev.jahir.frames.ui.activities.base.BaseSearchableActivity

@Suppress("RemoveExplicitTypeArguments")
open class HelpActivity : BaseSearchableActivity<Preferences>() {

    private val helpAdapter: HelpAdapter by lazy {
        HelpAdapter(
            animationsEnabled = preferences.animationsEnabled,
            onActionClick = ::onHelpActionClick,
        )
    }

    private val supportAdapter: ExtraChannelsAdapter by lazy {
        ExtraChannelsAdapter(
            onItemIntercept = { _, item ->
                if (item.id == HELP_SUPPORT_EMAIL_ID) {
                    openSupportEmail()
                    true
                } else {
                    false
                }
            },
        )
    }

    private val helpSections: List<HelpSection> by lazy {
        loadHelpSections()
    }

    private var activeQuery: String = ""

    protected open fun loadHelpItems(): List<Pair<String, String>> {
        val questions = stringArray(R.array.questions)
        val answers = stringArray(R.array.answers)
        return try {
            questions.mapIndexed { i, s -> Pair(s, answers[i]) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    protected open fun loadHelpSections(): List<HelpSection> {
        val items = loadHelpItems().mapIndexedNotNull { index, (q, a) ->
            val trimmedQ = q.trim()
            val trimmedA = a.trim()
            if (trimmedQ.isEmpty() || trimmedA.isEmpty()) null
            else HelpItem(id = "legacy_$index", question = trimmedQ, answer = trimmedA)
        }
        return if (items.isEmpty()) emptyList()
        else listOf(HelpSection(id = "default", title = "", items = items))
    }

    protected open fun loadHelpSupportSection(): ExtraChannelSection {
        val email = string(R.string.email).trim()
        val extra = loadHelpExtraChannels()
        val items = buildList {
            if (email.isNotEmpty()) {
                add(
                    ExtraChannelItem(
                        id = HELP_SUPPORT_EMAIL_ID,
                        title = string(R.string.help_email_title),
                        description = email,
                    ),
                )
            }
            addAll(extra.items)
        }
        val title = extra.sectionTitle.ifBlank { string(R.string.help_support_section) }
        return ExtraChannelSection(sectionTitle = title, items = items)
    }

    protected open fun onHelpActionClick(action: HelpAction) = Unit

    protected open fun openSupportEmail() {
        val email = string(R.string.email).trim()
        val subject = string(R.string.email_subject).takeIf { it.hasContent() }
            ?: "${getAppName()} Support"
        if (email.hasContent()) sendEmail(email, subject)
    }

    override val preferences: Preferences by lazy { Preferences(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_icons_category)

        val toolbar: Toolbar? by findView(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.let {
            it.setHomeButtonEnabled(true)
            it.setDisplayHomeAsUpEnabled(true)
            it.setDisplayShowHomeEnabled(true)
        }
        toolbar?.title = string(R.string.help)
        toolbar?.tint()

        savedInstanceState?.getStringArrayList(KEY_EXPANDED_IDS)?.let {
            helpAdapter.restoreExpandedIds(it)
        }
        helpAdapter.submitSections(
            sections = helpSections,
            searching = false,
            emptyMessage = string(R.string.help_empty_results),
        )
        supportAdapter.update(loadHelpSupportSection(), isVisible = true)

        val recyclerView: FastScrollRecyclerView? by findView(R.id.recycler_view)
        recyclerView?.tint()
        recyclerView?.clipToPadding = false
        recyclerView?.setPadding(0, 8.dpToPx, 0, 24.dpToPx)
        recyclerView?.layoutManager = LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false)
        recyclerView?.adapter = ConcatAdapter(helpAdapter, supportAdapter)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList(KEY_EXPANDED_IDS, helpAdapter.getExpandedIds())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        supportAdapter.dismissActiveDialog()
        super.onDestroy()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) finish()
        else if (item.itemId == R.id.contact) openSupportEmail()
        return super.onOptionsItemSelected(item)
    }

    override fun getMenuRes(): Int = R.menu.help_menu

    override fun internalDoSearch(filter: String, closed: Boolean) {
        super.internalDoSearch(filter, closed)
        val nextQuery = if (closed) "" else filter.trim()
        val queryChanged = nextQuery != activeQuery
        activeQuery = nextQuery
        val searching = nextQuery.isNotEmpty()
        helpAdapter.submitSections(
            sections = if (searching) filterHelpSections(helpSections, nextQuery) else helpSections,
            searching = searching,
            emptyMessage = string(R.string.help_empty_results),
            resetSearchCollapse = queryChanged,
        )
    }

    companion object {
        const val HELP_SUPPORT_EMAIL_ID = "help_support_email"
        private const val KEY_EXPANDED_IDS = "help_expanded_ids"
    }
}
