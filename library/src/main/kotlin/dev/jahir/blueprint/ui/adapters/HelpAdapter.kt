package dev.jahir.blueprint.ui.adapters

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.HelpAction
import dev.jahir.blueprint.data.models.HelpItem
import dev.jahir.blueprint.data.models.HelpSection
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.resources.dpToPx

class HelpAdapter(
    private val animationsEnabled: Boolean = true,
    private val onActionClick: (HelpAction) -> Unit = {},
) : ListAdapter<HelpAdapter.Entry, RecyclerView.ViewHolder>(DiffCallback) {

    enum class GroupPosition { SINGLE, FIRST, MIDDLE, LAST }

    sealed class Entry {
        data class SectionHeader(
            val id: String,
            val title: String,
        ) : Entry()

        data class FaqRow(
            val item: HelpItem,
            val expanded: Boolean,
            val positionInGroup: GroupPosition,
        ) : Entry()

        data class EmptyState(
            val message: String,
        ) : Entry()
    }

    private var currentSections: List<HelpSection> = emptyList()
    private var currentSearching: Boolean = false
    private var currentEmptyMessage: String = ""
    private val expandedIds = LinkedHashSet<String>()
    private val collapsedInSearchIds = LinkedHashSet<String>()

    fun submitSections(
        sections: List<HelpSection>,
        searching: Boolean,
        emptyMessage: String,
        resetSearchCollapse: Boolean = false,
    ) {
        currentSections = sections
        if (resetSearchCollapse || searching != currentSearching) {
            collapsedInSearchIds.clear()
        }
        currentSearching = searching
        currentEmptyMessage = emptyMessage
        rebuildAndSubmit()
    }

    fun getExpandedIds(): ArrayList<String> = ArrayList(expandedIds)

    fun restoreExpandedIds(ids: Collection<String>) {
        expandedIds.clear()
        expandedIds.addAll(ids)
        if (currentSections.isNotEmpty() || currentEmptyMessage.isNotEmpty()) {
            rebuildAndSubmit()
        }
    }

    private fun toggleItem(id: String) {
        if (currentSearching) {
            if (!collapsedInSearchIds.add(id)) {
                collapsedInSearchIds.remove(id)
            }
        } else {
            if (!expandedIds.add(id)) {
                expandedIds.remove(id)
            }
        }
        rebuildAndSubmit()
    }

    private fun rebuildAndSubmit() {
        val entries = ArrayList<Entry>()
        val nonEmptySections = currentSections.filter { it.items.isNotEmpty() }
        if (nonEmptySections.isEmpty()) {
            if (currentEmptyMessage.isNotBlank()) {
                entries.add(Entry.EmptyState(currentEmptyMessage))
            }
        } else {
            nonEmptySections.forEach { section ->
                if (section.title.isNotBlank()) {
                    entries.add(Entry.SectionHeader(section.id, section.title))
                }
                val total = section.items.size
                section.items.forEachIndexed { idx, item ->
                    val expanded = if (currentSearching) {
                        item.id !in collapsedInSearchIds
                    } else {
                        item.id in expandedIds
                    }
                    entries.add(
                        Entry.FaqRow(
                            item = item,
                            expanded = expanded,
                            positionInGroup = groupPos(idx, total),
                        ),
                    )
                }
            }
        }
        submitList(entries)
    }

    private fun groupPos(index: Int, total: Int): GroupPosition = when {
        total <= 1 -> GroupPosition.SINGLE
        index == 0 -> GroupPosition.FIRST
        index == total - 1 -> GroupPosition.LAST
        else -> GroupPosition.MIDDLE
    }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is Entry.SectionHeader -> TYPE_SECTION
        is Entry.FaqRow -> TYPE_ITEM
        is Entry.EmptyState -> TYPE_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SECTION -> SectionHolder(
                inflater.inflate(R.layout.item_apply_section_header_m3, parent, false),
            )
            TYPE_EMPTY -> {
                val tv = MaterialTextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding(24.dpToPx, 40.dpToPx, 24.dpToPx, 32.dpToPx)
                }
                EmptyHolder(tv)
            }
            else -> ItemHolder(
                inflater.inflate(R.layout.item_help, parent, false),
                animationsEnabled = animationsEnabled,
                onToggle = ::toggleItem,
                onActionClick = onActionClick,
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val entry = getItem(position)) {
            is Entry.SectionHeader -> (holder as SectionHolder).bind(entry)
            is Entry.FaqRow -> (holder as ItemHolder).bind(entry)
            is Entry.EmptyState -> (holder as EmptyHolder).bind(entry)
        }
    }

    private class SectionHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val titleView: MaterialTextView = view.findViewById(R.id.apply_section_title)
        private val trailingView: MaterialTextView = view.findViewById(R.id.apply_section_trailing)

        fun bind(entry: Entry.SectionHeader) {
            val ctx = itemView.context
            titleView.text = entry.title
            titleView.setTextColor(BlueprintMaterialTheme.onSurfaceVariant(ctx))
            trailingView.isVisible = false
        }
    }

    private class EmptyHolder(private val textView: MaterialTextView) : RecyclerView.ViewHolder(textView) {
        fun bind(entry: Entry.EmptyState) {
            textView.text = entry.message
            textView.setTextColor(BlueprintMaterialTheme.onSurfaceVariant(textView.context))
        }
    }

    private class ItemHolder(
        view: View,
        private val animationsEnabled: Boolean,
        private val onToggle: (String) -> Unit,
        private val onActionClick: (HelpAction) -> Unit,
    ) : RecyclerView.ViewHolder(view) {
        private val surface: View = view.findViewById(R.id.faq_surface)
        private val card: View = view.findViewById(R.id.faq_card)
        private val questionView: MaterialTextView = view.findViewById(R.id.help_question)
        private val chevronView: AppCompatImageView = view.findViewById(R.id.help_chevron)
        private val bodyView: View = view.findViewById(R.id.help_body)
        private val answerView: MaterialTextView = view.findViewById(R.id.help_answer)
        private val actionPillView: MaterialTextView = view.findViewById(R.id.help_action_pill)
        private val dividerView: View = view.findViewById(R.id.help_divider)

        fun bind(entry: Entry.FaqRow) {
            val ctx = itemView.context
            val onSurface = BlueprintMaterialTheme.onSurface(ctx)
            val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
            val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
            val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
            val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)
            val outline = BlueprintMaterialTheme.outlineVariant(ctx)

            val r = 20.dpToPx.toFloat()
            val radii = when (entry.positionInGroup) {
                GroupPosition.SINGLE -> floatArrayOf(r, r, r, r, r, r, r, r)
                GroupPosition.FIRST -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                GroupPosition.MIDDLE -> floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                GroupPosition.LAST -> floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            }
            surface.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(cardBg)
                cornerRadii = radii
            }
            val rippleMask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(onSurface)
                cornerRadii = radii
            }
            card.background = RippleDrawable(
                BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(onSurface, 22)),
                null,
                rippleMask,
            )
            card.setOnClickListener { onToggle(entry.item.id) }

            val bottomGap = if (
                entry.positionInGroup == GroupPosition.SINGLE ||
                entry.positionInGroup == GroupPosition.LAST
            ) {
                14.dpToPx
            } else {
                0
            }
            itemView.setPadding(
                itemView.paddingLeft,
                0,
                itemView.paddingRight,
                bottomGap,
            )

            dividerView.isVisible =
                entry.positionInGroup == GroupPosition.FIRST ||
                entry.positionInGroup == GroupPosition.MIDDLE
            dividerView.setBackgroundColor(ColorUtils.setAlphaComponent(outline, 130))

            questionView.text = entry.item.question
            questionView.setTextColor(onSurface)
            questionView.typeface = Typeface.DEFAULT_BOLD

            chevronView.imageTintList = BlueprintMaterialTheme.csl(onSurfaceVariant)
            val targetRotation = if (entry.expanded) 90f else 0f
            val sameItem = chevronView.tag == entry.item.id
            chevronView.tag = entry.item.id
            chevronView.animate().cancel()
            if (sameItem && animationsEnabled) {
                chevronView.animate().rotation(targetRotation).setDuration(180L).start()
            } else {
                chevronView.rotation = targetRotation
            }

            bodyView.isVisible = entry.expanded
            answerView.text = entry.item.answer
            answerView.setTextColor(onSurfaceVariant)

            val action = entry.item.action
            actionPillView.isVisible = entry.expanded && action != null
            if (entry.expanded && action != null) {
                actionPillView.text = action.label
                actionPillView.setTextColor(onSecContainer)
                val pillContent = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16.dpToPx.toFloat()
                    setColor(secContainer)
                }
                val pillMask = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16.dpToPx.toFloat()
                    setColor(onSecContainer)
                }
                actionPillView.background = RippleDrawable(
                    BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(onSecContainer, 28)),
                    pillContent,
                    pillMask,
                )
                actionPillView.setOnClickListener { onActionClick(action) }
            } else {
                actionPillView.setOnClickListener(null)
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<Entry>() {
        override fun areItemsTheSame(oldItem: Entry, newItem: Entry): Boolean = when {
            oldItem is Entry.SectionHeader && newItem is Entry.SectionHeader -> oldItem.id == newItem.id
            oldItem is Entry.FaqRow && newItem is Entry.FaqRow -> oldItem.item.id == newItem.item.id
            oldItem is Entry.EmptyState && newItem is Entry.EmptyState -> true
            else -> false
        }

        override fun areContentsTheSame(oldItem: Entry, newItem: Entry): Boolean = oldItem == newItem
    }

    companion object {
        private const val TYPE_SECTION = 0
        private const val TYPE_ITEM = 1
        private const val TYPE_EMPTY = 2
    }
}
