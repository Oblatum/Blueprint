package dev.jahir.blueprint.ui.fragments.dialogs

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.ChangelogContentBlock
import dev.jahir.blueprint.data.models.ChangelogImageEntry
import dev.jahir.blueprint.data.models.ChangelogImageLoader
import dev.jahir.blueprint.data.models.ChangelogRelease
import dev.jahir.blueprint.data.models.ICON_CATEGORY_RECENT
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.blueprint.data.models.loadDefaultChangelogReleases
import dev.jahir.blueprint.extensions.asAdaptive
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.blueprint.ui.activities.BlueprintActivity
import dev.jahir.frames.extensions.context.drawable
import dev.jahir.frames.extensions.resources.dpToPx
import java.lang.ref.WeakReference

class ChangelogBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var lightboxDialog: Dialog? = null
    private var animatedSheetView: View? = null
    private var shouldPlayEnterAnimation: Boolean = false
    private val expandedPositions = HashSet<Int>()
    internal var hasBeenDismissed: Boolean = false
        private set

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (expandedPositions.isNotEmpty()) {
            outState.putIntArray(KEY_EXPANDED_POSITIONS, expandedPositions.toIntArray())
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        shouldPlayEnterAnimation = savedInstanceState == null
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        val maxHeightPx = (resources.displayMetrics.heightPixels * 0.88f).toInt()
        dialog.behavior.apply {
            maxHeight = maxHeightPx
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
            isDraggable = true
        }
        dialog.setOnShowListener {
            val ctx = context ?: return@setOnShowListener
            val surfaceColor = BlueprintMaterialTheme.surface(ctx)
            val cornerPx = 28.dpToPx.toFloat()
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                animatedSheetView = sheet
                sheet.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(surfaceColor)
                    cornerRadii = floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
                }
                val liveMaxHeight = (ctx.resources.displayMetrics.heightPixels * 0.88f).toInt()
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.maxHeight = liveMaxHeight
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = true
                val animationsOn = runCatching {
                    Settings.Global.getFloat(
                        ctx.contentResolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    ) > 0f
                }.getOrDefault(true)
                if (shouldPlayEnterAnimation && animationsOn) {
                    shouldPlayEnterAnimation = false
                    sheet.alpha = 0f
                    sheet.translationY = 120.dpToPx.toFloat()
                    sheet.doOnPreDraw {
                        it.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(440L)
                            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                            .start()
                    }
                }
                sheet.requestLayout()
            }
            @Suppress("DEPRECATION")
            dialog.window?.navigationBarColor = surfaceColor
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.item_changelog_sheet_m3, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = context ?: return
        val onSurface = BlueprintMaterialTheme.onSurface(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
        val outline = BlueprintMaterialTheme.outlineVariant(ctx)
        val surfaceContainerHigh = BlueprintMaterialTheme.surfaceContainerHigh(ctx)

        view.findViewById<View>(R.id.changelog_sheet_drag_handle)?.background =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 2.dpToPx.toFloat()
                setColor(ColorUtils.setAlphaComponent(onSurfaceVariant, 96))
            }

        view.findViewById<MaterialTextView>(R.id.changelog_sheet_title)?.setTextColor(onSurface)
        view.findViewById<View>(R.id.changelog_sheet_close)?.apply {
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(surfaceContainerHigh)
            }
            background = RippleDrawable(
                BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(onSurface, 32)),
                circle,
                circle,
            )
            setOnClickListener { dismissAllowingStateLoss() }
        }
        view.findViewById<AppCompatImageView>(R.id.changelog_sheet_close_icon)?.imageTintList =
            BlueprintMaterialTheme.csl(onSurfaceVariant)
        view.findViewById<View>(R.id.changelog_sheet_divider)?.setBackgroundColor(
            ColorUtils.setAlphaComponent(outline, 160),
        )

        val list = view.findViewById<RecyclerView>(R.id.changelog_list)
        val emptyText = view.findViewById<MaterialTextView>(R.id.changelog_empty_text)
        emptyText?.setTextColor(onSurfaceVariant)

        val baseBottom = 24.dpToPx
        val emptyBaseBottom = 36.dpToPx
        ViewCompat.setOnApplyWindowInsetsListener(list) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baseBottom + navBottom)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(emptyText) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, emptyBaseBottom + navBottom)
            insets
        }

        expandedPositions.clear()
        savedInstanceState?.getIntArray(KEY_EXPANDED_POSITIONS)?.forEach { expandedPositions.add(it) }

        val releases = ctx.loadDefaultChangelogReleases()
        val blueprintActivity = activity as? BlueprintActivity
        val catalogByResId = blueprintActivity?.currentIconCatalogByResId().orEmpty()
        val hasDonateEntry = blueprintActivity?.hasChangelogDonateEntry() == true

        if (releases.isEmpty()) {
            list.isVisible = false
            emptyText.isVisible = true
        } else {
            list.isVisible = true
            emptyText.isVisible = false
            list.layoutManager = LinearLayoutManager(ctx)
            list.adapter = ChangelogVersionAdapter(
                releases = releases,
                catalogByResId = catalogByResId,
                expandedPositions = expandedPositions,
                hasDonateEntry = hasDonateEntry,
                onIconClick = { icon ->
                    blueprintActivity?.showIconDialog(icon, ICON_CATEGORY_RECENT)
                },
                onImageClick = { entry, bitmap ->
                    showIllustrationLightbox(ctx, entry, bitmap)
                },
                onViewAllClick = { release ->
                    dismissAllowingStateLoss()
                    blueprintActivity?.openRecentChangelogIcons(release.title)
                },
                onDonateClick = {
                    dismissAllowingStateLoss()
                    blueprintActivity?.openDonateFromChangelog()
                },
            )
        }
    }

    private fun dismissLightbox() {
        runCatching { lightboxDialog?.dismiss() }
        lightboxDialog = null
    }

    override fun onDestroyView() {
        animatedSheetView?.animate()?.cancel()
        animatedSheetView = null
        dismissLightbox()
        super.onDestroyView()
    }

    override fun onDismiss(dialog: DialogInterface) {
        hasBeenDismissed = true
        dismissLightbox()
        super.onDismiss(dialog)
        if (activity?.isChangingConfigurations != true) {
            (activity as? BlueprintActivity)?.dispatchChangelogDismissed()
        }
    }

    fun show(activity: FragmentActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isStateSaved) return
        val existing = fm.findFragmentByTag(TAG)
        if (existing is ChangelogBottomSheetDialogFragment && !existing.isRemoving && !existing.hasBeenDismissed) return
        show(fm, TAG)
    }

    private fun showIllustrationLightbox(
        ctx: Context,
        entry: ChangelogImageEntry,
        bitmap: Bitmap,
    ) {
        val act = activity ?: return
        if (act.isFinishing || act.isDestroyed || bitmap.isRecycled) return
        dismissLightbox()
        val lightbox = Dialog(ctx)
        lightboxDialog = lightbox
        lightbox.setOnDismissListener {
            if (lightboxDialog === lightbox) lightboxDialog = null
        }
        lightbox.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = FrameLayout(ctx).apply {
            setBackgroundColor(0xE6080B10.toInt())
            setOnClickListener { lightbox.dismiss() }
        }
        val contentCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val padH = 16.dpToPx
            val padV = 56.dpToPx
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        val imageView = AppCompatImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
            contentDescription = entry.caption.ifBlank { entry.src }
        }
        contentCol.addView(imageView)

        if (entry.caption.isNotBlank()) {
            val captionView = MaterialTextView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = 14.dpToPx }
                text = entry.caption
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(ColorUtils.setAlphaComponent(Color.WHITE, 224))
            }
            contentCol.addView(captionView)
        }
        root.addView(contentCol)

        val closeBtn = FrameLayout(ctx).apply {
            val sz = 40.dpToPx
            layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.TOP or Gravity.END).apply {
                topMargin = 18.dpToPx
                marginEnd = 16.dpToPx
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x66FFFFFF)
            }
            isClickable = true
            isFocusable = true
            contentDescription = ctx.getString(dev.jahir.frames.R.string.close)
            setOnClickListener { lightbox.dismiss() }
        }
        val closeIcon = AppCompatImageView(ctx).apply {
            val iconSz = 18.dpToPx
            layoutParams = FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER)
            setImageResource(R.drawable.ic_m3_close)
            imageTintList = BlueprintMaterialTheme.csl(Color.WHITE)
        }
        closeBtn.addView(closeIcon)
        root.addView(closeBtn)

        lightbox.setContentView(root)
        lightbox.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        lightbox.show()
    }

    private class ChangelogVersionAdapter(
        private val releases: List<ChangelogRelease>,
        private val catalogByResId: Map<Int, Icon>,
        private val expandedPositions: MutableSet<Int>,
        private val hasDonateEntry: Boolean,
        private val onIconClick: (Icon) -> Unit,
        private val onImageClick: (ChangelogImageEntry, Bitmap) -> Unit,
        private val onViewAllClick: (ChangelogRelease) -> Unit,
        private val onDonateClick: () -> Unit,
    ) : RecyclerView.Adapter<ChangelogVersionAdapter.Holder>() {

        private val sharedIconPool = RecyclerView.RecycledViewPool()

        override fun getItemCount(): Int = releases.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_changelog_version_m3, parent, false),
                sharedIconPool,
            )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val isLatest = position == 0
            val isExpanded = isLatest || expandedPositions.contains(position)
            holder.bind(
                release = releases[position],
                position = position,
                isLatest = isLatest,
                isExpanded = isExpanded,
                hasDonateEntry = isLatest && hasDonateEntry,
                catalogByResId = catalogByResId,
                onToggleExpand = {
                    val pos = holder.bindingAdapterPosition
                    if (pos > 0) {
                        if (!expandedPositions.add(pos)) {
                            expandedPositions.remove(pos)
                        }
                        notifyItemChanged(pos)
                    }
                },
                onIconClick = onIconClick,
                onImageClick = onImageClick,
                onViewAllClick = onViewAllClick,
                onDonateClick = onDonateClick,
            )
        }

        class Holder(
            view: View,
            sharedIconPool: RecyclerView.RecycledViewPool,
        ) : RecyclerView.ViewHolder(view) {
            private val earlierHeader: View = view.findViewById(R.id.changelog_earlier_header)
            private val earlierDivider: View = view.findViewById(R.id.changelog_earlier_divider)
            private val earlierLabel: MaterialTextView = view.findViewById(R.id.changelog_earlier_label)
            private val card: MaterialCardView = view.findViewById(R.id.changelog_version_card)
            private val cardInner: LinearLayout = view.findViewById(R.id.changelog_card_inner)
            private val headerRow: View = view.findViewById(R.id.changelog_header_row)
            private val titleView: MaterialTextView = view.findViewById(R.id.changelog_version_title)
            private val currentBadge: MaterialTextView = view.findViewById(R.id.changelog_current_badge)
            private val dateView: MaterialTextView = view.findViewById(R.id.changelog_version_date)
            private val expandChevron: AppCompatImageView = view.findViewById(R.id.changelog_expand_chevron)
            private val collapsedSummary: MaterialTextView = view.findViewById(R.id.changelog_collapsed_summary)
            private val detailContainer: LinearLayout = view.findViewById(R.id.changelog_detail_container)
            private val leadView: MaterialTextView = view.findViewById(R.id.changelog_version_lead)
            private val bulletsContainer: LinearLayout = view.findViewById(R.id.changelog_bullets_container)
            private val galleryCard: MaterialCardView = view.findViewById(R.id.changelog_gallery_card)
            private val galleryTitle: MaterialTextView = view.findViewById(R.id.changelog_gallery_title)
            private val iconsStrip: RecyclerView = view.findViewById(R.id.changelog_icons_strip)
            private val viewAllRow: View = view.findViewById(R.id.changelog_view_all_row)
            private val viewAllLabel: MaterialTextView = view.findViewById(R.id.changelog_view_all_label)
            private val viewAllChevron: AppCompatImageView = view.findViewById(R.id.changelog_view_all_chevron)
            private val donateFooter: View = view.findViewById(R.id.changelog_donate_footer)
            private val donatePrompt: MaterialTextView = view.findViewById(R.id.changelog_donate_prompt)
            private val donateAction: MaterialTextView = view.findViewById(R.id.changelog_donate_action)
            private val donateChevron: AppCompatImageView = view.findViewById(R.id.changelog_donate_chevron)

            init {
                iconsStrip.layoutManager =
                    LinearLayoutManager(view.context, LinearLayoutManager.HORIZONTAL, false)
                iconsStrip.setRecycledViewPool(sharedIconPool)
                iconsStrip.isNestedScrollingEnabled = false
            }

            fun bind(
                release: ChangelogRelease,
                position: Int,
                isLatest: Boolean,
                isExpanded: Boolean,
                hasDonateEntry: Boolean,
                catalogByResId: Map<Int, Icon>,
                onToggleExpand: () -> Unit,
                onIconClick: (Icon) -> Unit,
                onImageClick: (ChangelogImageEntry, Bitmap) -> Unit,
                onViewAllClick: (ChangelogRelease) -> Unit,
                onDonateClick: () -> Unit,
            ) {
                val ctx = itemView.context
                val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val accent = BlueprintMaterialTheme.accent(ctx)
                val onSurface = BlueprintMaterialTheme.onSurface(ctx)
                val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
                val outline = BlueprintMaterialTheme.outlineVariant(ctx)
                val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
                val surfaceHigh = BlueprintMaterialTheme.surfaceContainerHigh(ctx)

                // "Earlier versions" section header before position 1
                earlierHeader.isVisible = position == 1
                if (position == 1) {
                    earlierDivider.setBackgroundColor(ColorUtils.setAlphaComponent(outline, 140))
                    earlierLabel.setTextColor(onSurfaceVariant)
                }

                // Latest release is de-nested (full reading width); earlier releases are compact tonal cards
                if (isLatest) {
                    card.setCardBackgroundColor(Color.TRANSPARENT)
                    card.radius = 0f
                    cardInner.setPadding(4.dpToPx, 4.dpToPx, 4.dpToPx, 6.dpToPx)
                } else {
                    card.setCardBackgroundColor(cardBg)
                    card.radius = 18.dpToPx.toFloat()
                    cardInner.setPadding(16.dpToPx, 14.dpToPx, 16.dpToPx, 14.dpToPx)
                }

                titleView.text = release.title
                titleView.setTextColor(onSurface)
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLatest) 22f else 16.5f)

                currentBadge.isVisible = isLatest
                if (isLatest) {
                    currentBadge.setTextColor(accent)
                    currentBadge.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 6.dpToPx.toFloat()
                        setColor(ColorUtils.setAlphaComponent(accent, 28))
                    }
                }

                val metaLine = listOfNotNull(
                    release.date.takeIf { it.isNotBlank() },
                    if (release.addedCount > 0) ctx.getString(R.string.changelog_added_count, release.addedCount) else null,
                    if (release.updatedCount > 0) ctx.getString(R.string.changelog_updated_count, release.updatedCount) else null,
                ).joinToString(" · ")
                dateView.text = metaLine
                dateView.isVisible = metaLine.isNotEmpty()
                dateView.setTextColor(onSurfaceVariant)

                expandChevron.isVisible = !isLatest
                if (!isLatest) {
                    expandChevron.imageTintList = BlueprintMaterialTheme.csl(onSurfaceVariant)
                    expandChevron.rotation = if (isExpanded) 90f else 0f
                    headerRow.isClickable = true
                    headerRow.isFocusable = true
                    headerRow.setOnClickListener { onToggleExpand() }
                } else {
                    headerRow.isClickable = false
                    headerRow.isFocusable = false
                    headerRow.setOnClickListener(null)
                }

                val summaryText = release.displaySummary
                val showCollapsedSummary = !isExpanded && summaryText.isNotBlank()
                collapsedSummary.isVisible = showCollapsedSummary
                if (showCollapsedSummary) {
                    collapsedSummary.text = summaryText
                    collapsedSummary.setTextColor(onSurfaceVariant)
                    collapsedSummary.setOnClickListener { onToggleExpand() }
                } else {
                    collapsedSummary.setOnClickListener(null)
                }

                // Skip body inflation, image decoding, and icon resolution while collapsed
                if (!isExpanded) {
                    detailContainer.isVisible = false
                    bulletsContainer.removeAllViews()
                    galleryCard.isVisible = false
                    iconsStrip.adapter = null
                    donateFooter.isVisible = false
                    return
                }

                detailContainer.isVisible = true

                // Editorial lead paragraph
                leadView.isVisible = release.lead.isNotBlank()
                if (release.lead.isNotBlank()) {
                    leadView.text = release.lead
                    leadView.setTextColor(onSurface)
                }

                // Ordered content blocks: section headers, text items, and WebP illustrations
                bulletsContainer.removeAllViews()
                bulletsContainer.isVisible = release.blocks.isNotEmpty()
                val dotColor = ColorUtils.setAlphaComponent(onSurfaceVariant, 122)
                val mutedDotColor = ColorUtils.setAlphaComponent(onSurfaceVariant, 92)
                val mutedTextColor = ColorUtils.setAlphaComponent(onSurfaceVariant, 214)
                val maxDecodeWidth = ctx.resources.displayMetrics.widthPixels.coerceIn(720, 1440)

                var idx = 0
                while (idx < release.blocks.size) {
                    val prevBlock = if (idx > 0) release.blocks[idx - 1] else null
                    val block = release.blocks[idx]
                    if (block is ChangelogContentBlock.SectionHeader && block.muted) {
                        val mutedStartIdx = idx
                        val mutedChildren = mutableListOf<ChangelogContentBlock>()
                        idx += 1
                        while (
                            idx < release.blocks.size &&
                            release.blocks[idx] !is ChangelogContentBlock.SectionHeader
                        ) {
                            mutedChildren.add(release.blocks[idx])
                            idx += 1
                        }
                        val mutedItemCount = mutedChildren.count { it is ChangelogContentBlock.TextItem }
                        val mutedTitle = if (mutedItemCount > 0) {
                            ctx.getString(R.string.changelog_muted_count, block.title, mutedItemCount)
                        } else {
                            block.title
                        }
                        val mutedCard = MaterialCardView(ctx).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            ).apply {
                                if (mutedStartIdx > 0) topMargin = 18.dpToPx
                            }
                            radius = 14.dpToPx.toFloat()
                            cardElevation = 0f
                            strokeWidth = 0
                            setCardBackgroundColor(cardBg)
                        }
                        val mutedInner = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(14.dpToPx, 11.dpToPx, 14.dpToPx, 11.dpToPx)
                        }
                        val mutedHeaderRow = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            isClickable = true
                            isFocusable = true
                        }
                        val mutedTitleView = MaterialTextView(ctx).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                1f,
                            )
                            text = mutedTitle
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                            setTextColor(onSurfaceVariant)
                        }
                        val mutedChevron = MaterialTextView(ctx).apply {
                            text = "›"
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                            setTextColor(onSurfaceVariant)
                            setPadding(8.dpToPx, 0, 2.dpToPx, 0)
                        }
                        mutedHeaderRow.addView(mutedTitleView)
                        mutedHeaderRow.addView(mutedChevron)
                        mutedInner.addView(mutedHeaderRow)

                        val mutedList = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            isVisible = false
                            setPadding(0, 8.dpToPx, 0, 0)
                        }
                        mutedChildren.forEachIndexed { cIdx, child ->
                            if (child is ChangelogContentBlock.TextItem) {
                                val row = LinearLayout(ctx).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    gravity = Gravity.TOP
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                    ).apply {
                                        if (cIdx > 0) topMargin = 7.dpToPx
                                    }
                                }
                                val dot = View(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(3.dpToPx, 3.dpToPx).apply {
                                        topMargin = 8.dpToPx
                                        marginEnd = 10.dpToPx
                                    }
                                    background = GradientDrawable().apply {
                                        shape = GradientDrawable.OVAL
                                        setColor(mutedDotColor)
                                    }
                                }
                                val body = MaterialTextView(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(
                                        0,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                        1f,
                                    )
                                    text = formatTextItem(child, onSurface, true)
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                                    setTextColor(mutedTextColor)
                                    setLineSpacing(2.dpToPx.toFloat(), 1.10f)
                                }
                                row.addView(dot)
                                row.addView(body)
                                mutedList.addView(row)
                            }
                        }
                        mutedHeaderRow.setOnClickListener {
                            val nowOpen = !mutedList.isVisible
                            mutedList.isVisible = nowOpen
                            mutedChevron.rotation = if (nowOpen) 90f else 0f
                        }
                        mutedInner.addView(mutedList)
                        mutedCard.addView(mutedInner)
                        bulletsContainer.addView(mutedCard)
                        continue
                    }

                    val nextBlock = if (idx + 1 < release.blocks.size) release.blocks[idx + 1] else null
                    when (block) {
                        is ChangelogContentBlock.SectionHeader -> {
                            val headerView = MaterialTextView(ctx).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    topMargin = when {
                                        idx == 0 -> 4.dpToPx
                                        prevBlock is ChangelogContentBlock.Illustration -> 24.dpToPx
                                        else -> 20.dpToPx
                                    }
                                }
                                text = block.title
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(onSurface)
                            }
                            bulletsContainer.addView(headerView)
                        }

                        is ChangelogContentBlock.TextItem -> {
                            val isEditorialIntro = block.leadTitle.isBlank() &&
                                nextBlock is ChangelogContentBlock.Illustration &&
                                prevBlock !is ChangelogContentBlock.TextItem
                            val topGap = when {
                                prevBlock == null -> 0
                                prevBlock is ChangelogContentBlock.SectionHeader -> 10.dpToPx
                                prevBlock is ChangelogContentBlock.Illustration -> 14.dpToPx
                                else -> 11.dpToPx
                            }
                            if (isEditorialIntro) {
                                val introView = MaterialTextView(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                    ).apply {
                                        if (topGap > 0) topMargin = topGap
                                    }
                                    text = block.text
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                                    setTextColor(onSurfaceVariant)
                                    setLineSpacing(3.dpToPx.toFloat(), 1.12f)
                                }
                                bulletsContainer.addView(introView)
                            } else {
                                val row = LinearLayout(ctx).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    gravity = Gravity.TOP
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                    ).apply {
                                        if (topGap > 0) topMargin = topGap
                                    }
                                }
                                val dot = View(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(4.dpToPx, 4.dpToPx).apply {
                                        topMargin = 9.dpToPx
                                        marginEnd = 10.dpToPx
                                    }
                                    background = GradientDrawable().apply {
                                        shape = GradientDrawable.OVAL
                                        setColor(dotColor)
                                    }
                                }
                                val body = MaterialTextView(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(
                                        0,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                        1f,
                                    )
                                    text = formatTextItem(block, onSurface, false)
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                                    setTextColor(onSurfaceVariant)
                                    setLineSpacing(
                                        3.5f * ctx.resources.displayMetrics.density,
                                        1.10f,
                                    )
                                }
                                row.addView(dot)
                                row.addView(body)
                                bulletsContainer.addView(row)
                            }
                        }

                        is ChangelogContentBlock.Illustration -> {
                            val entry = block.image
                            val topGap = when {
                                prevBlock == null -> 0
                                prevBlock is ChangelogContentBlock.SectionHeader -> 10.dpToPx
                                prevBlock is ChangelogContentBlock.TextItem -> 10.dpToPx
                                else -> 14.dpToPx
                            }
                            val figure = LinearLayout(ctx).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    if (topGap > 0) topMargin = topGap
                                    bottomMargin = 2.dpToPx
                                }
                            }
                            val figureCard = MaterialCardView(ctx).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                )
                                radius = 16.dpToPx.toFloat()
                                cardElevation = 0f
                                strokeWidth = 0
                                setCardBackgroundColor(surfaceHigh)
                            }
                            val maxImgHeightPx = if ((entry.aspectRatio ?: 1.5f) >= 1.0f) 460.dpToPx else 360.dpToPx
                            val imageView = AppCompatImageView(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.WRAP_CONTENT,
                                )
                                adjustViewBounds = true
                                maxHeight = maxImgHeightPx
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                contentDescription = entry.caption.ifBlank { entry.src }
                            }
                            figureCard.addView(imageView)
                            figure.addView(figureCard)

                            var captionView: MaterialTextView? = null
                            if (entry.caption.isNotBlank()) {
                                captionView = MaterialTextView(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                    ).apply {
                                        topMargin = 6.dpToPx
                                        marginStart = 4.dpToPx
                                        marginEnd = 4.dpToPx
                                    }
                                    text = entry.caption
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                                    setTextColor(onSurfaceVariant)
                                    isVisible = false
                                }
                                figure.addView(captionView)
                            }

                            val loadToken = "${release.title}|${entry.src}|${entry.darkSrc}|$isDark"
                            figure.tag = loadToken
                            val figureRef = WeakReference(figure)
                            val cardRef = WeakReference(figureCard)
                            val imageRef = WeakReference(imageView)
                            val captionRef = WeakReference(captionView)

                            val applyBitmap: (Bitmap?) -> Unit = { bmp ->
                                val f = figureRef.get()
                                val iv = imageRef.get()
                                val fc = cardRef.get()
                                val cv = captionRef.get()
                                if (f != null && iv != null && fc != null && f.tag == loadToken) {
                                    if (bmp != null && !bmp.isRecycled) {
                                        iv.minimumHeight = 0
                                        f.isVisible = true
                                        cv?.isVisible = entry.caption.isNotBlank()
                                        val naturalAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                                        iv.scaleType = if (naturalAspect < 0.65f) {
                                            ImageView.ScaleType.CENTER_CROP
                                        } else {
                                            ImageView.ScaleType.FIT_CENTER
                                        }
                                        iv.setImageBitmap(bmp)
                                        fc.setOnClickListener { onImageClick(entry, bmp) }
                                    } else {
                                        iv.minimumHeight = 0
                                        cv?.isVisible = false
                                        f.isVisible = false
                                    }
                                }
                            }

                            val cached = ChangelogImageLoader.getCached(entry, isDark, maxDecodeWidth)
                            if (cached != null && !cached.isRecycled) {
                                applyBitmap(cached)
                            } else {
                                val hintAspect = entry.aspectRatio
                                if (hintAspect != null) {
                                    val estWidth = (ctx.resources.displayMetrics.widthPixels - 40.dpToPx)
                                        .coerceAtLeast(1)
                                    imageView.minimumHeight = (estWidth / hintAspect.coerceIn(0.65f, 3.2f))
                                        .toInt()
                                        .coerceIn(1, maxImgHeightPx)
                                    figure.isVisible = true
                                } else {
                                    figure.isVisible = false
                                }
                                ChangelogImageLoader.loadAsync(
                                    context = ctx,
                                    entry = entry,
                                    darkTheme = isDark,
                                    maxWidthPx = maxDecodeWidth,
                                    onResult = applyBitmap,
                                )
                            }

                            bulletsContainer.addView(figure)
                        }
                    }
                    idx += 1
                }

                // Unified compact "Icons in this release" gallery card
                val resolvedIcons = release.resolveIcons(ctx, catalogByResId)
                val previewIcons = resolvedIcons.take(MAX_PREVIEW_ICONS)
                val hasIcons = previewIcons.isNotEmpty()
                galleryCard.isVisible = hasIcons
                if (hasIcons) {
                    galleryCard.setCardBackgroundColor(if (isLatest) cardBg else surfaceHigh)
                    galleryTitle.setTextColor(onSurface)
                    viewAllLabel.text = ctx.getString(R.string.changelog_view_all_short, resolvedIcons.size)
                    viewAllLabel.setTextColor(accent)
                    viewAllChevron.imageTintList = BlueprintMaterialTheme.csl(accent)
                    viewAllRow.setOnClickListener { onViewAllClick(release) }
                    iconsStrip.adapter = PreviewIconStripAdapter(previewIcons, onIconClick)
                } else {
                    iconsStrip.adapter = null
                    viewAllRow.setOnClickListener(null)
                }

                // Quiet 1-line native donate footer link (after gallery card on latest release)
                donateFooter.isVisible = hasDonateEntry
                if (hasDonateEntry) {
                    donatePrompt.setTextColor(onSurfaceVariant)
                    donateAction.setTextColor(accent)
                    donateChevron.imageTintList = BlueprintMaterialTheme.csl(accent)
                    donateFooter.setOnClickListener { onDonateClick() }
                } else {
                    donateFooter.setOnClickListener(null)
                }
            }

            private fun formatTextItem(
                block: ChangelogContentBlock.TextItem,
                leadColor: Int,
                muted: Boolean,
            ): CharSequence {
                if (muted) return block.text
                if (block.leadTitle.isNotBlank()) {
                    val separator = if (block.leadTitle.any { it.code > 127 }) "：" else ": "
                    val prefix = "${block.leadTitle}$separator"
                    return SpannableStringBuilder(prefix + block.text).apply {
                        setSpan(ForegroundColorSpan(leadColor), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                val text = block.text
                val zh = text.indexOf('：')
                val en = text.indexOf(": ")
                val sepIndex = when {
                    zh in 1..20 -> zh
                    en in 1..26 -> en
                    else -> -1
                }
                val leadEnd = if (sepIndex > 0) sepIndex + if (text[sepIndex] == '：') 1 else 2 else -1
                if (leadEnd <= 0 || leadEnd >= text.length) return text
                return SpannableStringBuilder(text).apply {
                    setSpan(ForegroundColorSpan(leadColor), 0, leadEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(StyleSpan(Typeface.BOLD), 0, leadEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    private class PreviewIconStripAdapter(
        private val icons: List<Icon>,
        private val onClick: (Icon) -> Unit,
    ) : RecyclerView.Adapter<PreviewIconStripAdapter.IconHolder>() {

        override fun getItemCount(): Int = icons.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): IconHolder {
            val ctx = parent.context
            val box = FrameLayout(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(48.dpToPx, 48.dpToPx).apply {
                    marginEnd = 10.dpToPx
                }
                isClickable = true
                isFocusable = true
            }
            val iv = AppCompatImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            box.addView(iv)
            return IconHolder(box, iv)
        }

        override fun onBindViewHolder(holder: IconHolder, position: Int) {
            val icon = icons[position]
            val ctx = holder.itemView.context
            val drawable = runCatching { ctx.drawable(icon.resId)?.asAdaptive(ctx)?.first }.getOrNull()
            holder.imageView.setImageDrawable(drawable)
            holder.itemView.setOnClickListener { onClick(icon) }
        }

        class IconHolder(
            view: View,
            val imageView: AppCompatImageView,
        ) : RecyclerView.ViewHolder(view)
    }

    companion object {
        internal const val TAG = "changelog_bottom_sheet_fragment"
        private const val KEY_EXPANDED_POSITIONS = "changelog_expanded_positions"
        private const val MAX_PREVIEW_ICONS = 14

        fun create(): ChangelogBottomSheetDialogFragment = ChangelogBottomSheetDialogFragment()
    }
}
