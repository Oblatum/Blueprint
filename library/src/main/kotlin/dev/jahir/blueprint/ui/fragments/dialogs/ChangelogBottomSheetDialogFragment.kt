package dev.jahir.blueprint.ui.fragments.dialogs

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.provider.Settings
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
    internal var hasBeenDismissed: Boolean = false
        private set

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

        val releases = ctx.loadDefaultChangelogReleases()
        val blueprintActivity = activity as? BlueprintActivity
        val catalogByResId = blueprintActivity?.currentIconCatalogByResId().orEmpty()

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
        private val onIconClick: (Icon) -> Unit,
        private val onImageClick: (ChangelogImageEntry, Bitmap) -> Unit,
        private val onViewAllClick: (ChangelogRelease) -> Unit,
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
            holder.bind(releases[position], catalogByResId, onIconClick, onImageClick, onViewAllClick)
        }

        class Holder(
            view: View,
            sharedIconPool: RecyclerView.RecycledViewPool,
        ) : RecyclerView.ViewHolder(view) {
            private val card: MaterialCardView = view.findViewById(R.id.changelog_version_card)
            private val titleView: MaterialTextView = view.findViewById(R.id.changelog_version_title)
            private val dateView: MaterialTextView = view.findViewById(R.id.changelog_version_date)
            private val addedPill: MaterialTextView = view.findViewById(R.id.changelog_added_pill)
            private val updatedPill: MaterialTextView = view.findViewById(R.id.changelog_updated_pill)
            private val bulletsContainer: LinearLayout = view.findViewById(R.id.changelog_bullets_container)
            private val iconsStrip: RecyclerView = view.findViewById(R.id.changelog_icons_strip)
            private val viewAllRow: View = view.findViewById(R.id.changelog_view_all_row)
            private val viewAllLabel: MaterialTextView = view.findViewById(R.id.changelog_view_all_label)
            private val viewAllChevron: AppCompatImageView = view.findViewById(R.id.changelog_view_all_chevron)

            init {
                iconsStrip.layoutManager =
                    LinearLayoutManager(view.context, LinearLayoutManager.HORIZONTAL, false)
                iconsStrip.setRecycledViewPool(sharedIconPool)
                iconsStrip.isNestedScrollingEnabled = false
            }

            fun bind(
                release: ChangelogRelease,
                catalogByResId: Map<Int, Icon>,
                onIconClick: (Icon) -> Unit,
                onImageClick: (ChangelogImageEntry, Bitmap) -> Unit,
                onViewAllClick: (ChangelogRelease) -> Unit,
            ) {
                val ctx = itemView.context
                val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val accent = BlueprintMaterialTheme.accent(ctx)
                val onSurface = BlueprintMaterialTheme.onSurface(ctx)
                val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
                val cardBg = BlueprintMaterialTheme.surfaceContainerLow(ctx)
                val surfaceHigh = BlueprintMaterialTheme.surfaceContainerHigh(ctx)
                val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
                val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)

                card.setCardBackgroundColor(cardBg)
                titleView.text = release.title
                titleView.setTextColor(onSurface)

                dateView.text = release.date
                dateView.isVisible = release.date.isNotBlank()
                dateView.setTextColor(onSurfaceVariant)

                val pillRadius = 12.dpToPx.toFloat()
                addedPill.isVisible = release.addedCount > 0
                if (release.addedCount > 0) {
                    addedPill.text = ctx.getString(R.string.changelog_added_count, release.addedCount)
                    addedPill.setTextColor(onSecContainer)
                    addedPill.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = pillRadius
                        setColor(secContainer)
                    }
                }

                updatedPill.isVisible = release.updatedCount > 0
                if (release.updatedCount > 0) {
                    updatedPill.text = ctx.getString(R.string.changelog_updated_count, release.updatedCount)
                    updatedPill.setTextColor(onSurfaceVariant)
                    updatedPill.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = pillRadius
                        setColor(surfaceHigh)
                    }
                }

                // Ordered content blocks: interleaved text bullet points and WebP illustrations
                bulletsContainer.removeAllViews()
                bulletsContainer.isVisible = release.blocks.isNotEmpty()
                val dotColor = ColorUtils.setAlphaComponent(onSurfaceVariant, 175)
                val maxDecodeWidth = ctx.resources.displayMetrics.widthPixels.coerceIn(720, 1440)

                release.blocks.forEachIndexed { idx, block ->
                    val prevBlock = if (idx > 0) release.blocks[idx - 1] else null
                    when (block) {
                        is ChangelogContentBlock.TextItem -> {
                            val topGap = when {
                                prevBlock == null -> 0
                                prevBlock is ChangelogContentBlock.Illustration -> 18.dpToPx
                                else -> 8.dpToPx
                            }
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
                                layoutParams = LinearLayout.LayoutParams(5.dpToPx, 5.dpToPx).apply {
                                    topMargin = 7.dpToPx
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
                                text = block.text
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                                setTextColor(onSurfaceVariant)
                                setLineSpacing(2.dpToPx.toFloat(), 1.05f)
                            }
                            row.addView(dot)
                            row.addView(body)
                            bulletsContainer.addView(row)
                        }

                        is ChangelogContentBlock.Illustration -> {
                            val entry = block.image
                            val topGap = when {
                                prevBlock == null -> 0
                                prevBlock is ChangelogContentBlock.TextItem -> 8.dpToPx
                                else -> 12.dpToPx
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
                            val imageView = AppCompatImageView(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.WRAP_CONTENT,
                                )
                                adjustViewBounds = true
                                maxHeight = 320.dpToPx
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                contentDescription = entry.caption.ifBlank { entry.src }
                            }
                            figureCard.addView(imageView)
                            figure.addView(figureCard)

                            if (entry.caption.isNotBlank()) {
                                val captionView = MaterialTextView(ctx).apply {
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                    ).apply {
                                        topMargin = 6.dpToPx
                                        marginStart = 4.dpToPx
                                        marginEnd = 4.dpToPx
                                    }
                                    text = entry.caption
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                                    setTextColor(onSurfaceVariant)
                                }
                                figure.addView(captionView)
                            }

                            val loadToken = "${release.title}|${entry.src}|${entry.darkSrc}|$isDark"
                            figure.tag = loadToken
                            val figureRef = WeakReference(figure)
                            val cardRef = WeakReference(figureCard)
                            val imageRef = WeakReference(imageView)

                            val applyBitmap: (Bitmap?) -> Unit = { bmp ->
                                val f = figureRef.get()
                                val iv = imageRef.get()
                                val fc = cardRef.get()
                                if (f != null && iv != null && fc != null && f.tag == loadToken) {
                                    if (bmp != null && !bmp.isRecycled) {
                                        f.isVisible = true
                                        val naturalAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                                        iv.scaleType = if (naturalAspect < 0.65f) {
                                            ImageView.ScaleType.CENTER_CROP
                                        } else {
                                            ImageView.ScaleType.FIT_CENTER
                                        }
                                        iv.setImageBitmap(bmp)
                                        fc.setOnClickListener { onImageClick(entry, bmp) }
                                    } else {
                                        f.isVisible = false
                                    }
                                }
                            }

                            val cached = ChangelogImageLoader.getCached(entry, isDark, maxDecodeWidth)
                            if (cached != null && !cached.isRecycled) {
                                applyBitmap(cached)
                            } else {
                                // Hide gently until WebP resolves; avoids showing an empty box if missing
                                figure.isVisible = entry.aspectRatio != null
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
                }

                // Horizontal icon preview strip + "View all N icons" bar
                val resolvedIcons = release.resolveIcons(ctx, catalogByResId)
                val previewIcons = resolvedIcons.take(MAX_PREVIEW_ICONS)
                val hasIcons = previewIcons.isNotEmpty()
                iconsStrip.isVisible = hasIcons
                viewAllRow.isVisible = hasIcons
                if (hasIcons) {
                    iconsStrip.adapter = PreviewIconStripAdapter(previewIcons, onIconClick)

                    val actionShape = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 14.dpToPx.toFloat()
                        setColor(surfaceHigh)
                    }
                    viewAllRow.background = RippleDrawable(
                        BlueprintMaterialTheme.csl(ColorUtils.setAlphaComponent(accent, 34)),
                        actionShape,
                        actionShape,
                    )
                    viewAllLabel.text = ctx.getString(R.string.changelog_view_icons, resolvedIcons.size)
                    viewAllLabel.setTextColor(accent)
                    viewAllChevron.imageTintList = BlueprintMaterialTheme.csl(accent)
                    viewAllRow.setOnClickListener { onViewAllClick(release) }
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
        private const val MAX_PREVIEW_ICONS = 14

        fun create(): ChangelogBottomSheetDialogFragment = ChangelogBottomSheetDialogFragment()
    }
}
