package dev.jahir.blueprint.ui.fragments.dialogs

import android.app.Dialog
import android.content.DialogInterface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.Icon
import dev.jahir.blueprint.data.models.localizedIconCategoryTitle
import dev.jahir.blueprint.extensions.OnlineAppIconFetcher
import dev.jahir.blueprint.extensions.PaperShadowBuilder
import dev.jahir.blueprint.extensions.PaperTiltSensorController
import dev.jahir.blueprint.extensions.asAdaptive
import dev.jahir.blueprint.extensions.getIconDisplayName
import dev.jahir.blueprint.extensions.openAppInStore
import dev.jahir.blueprint.extensions.openInstalledApp
import dev.jahir.blueprint.extensions.resolveDesktopPreviewWallpaper
import dev.jahir.blueprint.extensions.resolveIconPackages
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.blueprint.ui.viewholders.IconViewHolder.Companion.ICON_ANIMATION_DELAY
import dev.jahir.blueprint.ui.viewholders.IconViewHolder.Companion.ICON_ANIMATION_DURATION
import dev.jahir.frames.extensions.context.drawable
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.resources.asBitmap
import dev.jahir.frames.extensions.resources.dpToPx
import dev.jahir.frames.ui.activities.base.BaseThemedActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class IconDialog : BottomSheetDialogFragment() {

    private var icon: Icon? = null
    private var categoryTitle: String? = null
    private var installedPackage: String? = null
    private var installedComponent: String? = null
    private var primaryPackage: String? = null
    private var resolvedInstalled: Boolean = false
    private var resolvedHasPackage: Boolean = false
    private var ui: IconDialogUi? = null
    private var tiltController: PaperTiltSensorController? = null
    private var animationsEnabled: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (icon == null) {
            icon = arguments?.let { args ->
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    args.getParcelable(ARG_ICON, Icon::class.java)
                } else {
                    args.getParcelable(ARG_ICON)
                }
            }
        }
        if (categoryTitle == null) {
            categoryTitle = arguments?.getString(ARG_CATEGORY_TITLE)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val ctx = context ?: return@setOnShowListener
            val surfaceColor = BlueprintMaterialTheme.surface(ctx)
            val cornerPx = 28.dpToPx.toFloat()
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                sheet.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(surfaceColor)
                    cornerRadii = floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
                }
                sheet.clipChildren = false
                sheet.clipToPadding = false
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = true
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
    ): View = inflater.inflate(R.layout.item_dialog_icon, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = context ?: return

        val sheetRoot = view.findViewById<View>(R.id.icon_sheet_root)
        val baseBottom = 20.dpToPx
        ViewCompat.setOnApplyWindowInsetsListener(sheetRoot) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baseBottom + navBottom)
            insets
        }

        val titleText = icon?.let { ctx.getIconDisplayName(it) } ?: ctx.getAppName()
        view.findViewById<MaterialTextView>(R.id.icon_preview_title)?.apply {
            text = titleText
            setTextColor(BlueprintMaterialTheme.onSurface(ctx))
        }
        view.findViewById<View>(R.id.icon_preview_close)?.setOnClickListener {
            dismissAllowingStateLoss()
        }

        animationsEnabled =
            (activity as? BaseThemedActivity<*>)?.preferences?.animationsEnabled ?: true
        val initialSubtitle = formatSubtitle(installed = false)
        ui = IconDialogUi(
            rootView = view,
            animationsEnabled = animationsEnabled,
            iconAnimationDelay = ICON_ANIMATION_DELAY,
            iconAnimationDuration = ICON_ANIMATION_DURATION,
        ).also { it.reset(initialSubtitle, wallpaper = null) }

        applyActionButtons(view, installed = resolvedInstalled, hasPackage = resolvedHasPackage)

        val appCtx = ctx.applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val wall = withContext(Dispatchers.IO) {
                runCatching { appCtx.resolveDesktopPreviewWallpaper() }.getOrNull()
            }
            if (wall != null && isAdded) {
                ui?.setWallpaper(wall)
            }
        }

        icon?.let { currentIcon ->
            val themedDrawable = try {
                ctx.drawable(currentIcon.resId)?.asAdaptive(ctx)?.first
            } catch (_: Exception) {
                null
            }
            val bitmap = try {
                themedDrawable?.asBitmap()
            } catch (_: Exception) {
                null
            }
            bitmap?.let { bmp ->
                ui?.showPackIcon(bmp)
                buildThemedShadowAsync(themedDrawable)
                resolveAndBindAppInfoAsync(currentIcon)
                if (isResumed) startTiltSensor()
            } ?: dismissAllowingStateLoss()
        } ?: dismissAllowingStateLoss()
    }

    private fun applyActionButtons(root: View?, installed: Boolean, hasPackage: Boolean) {
        val ctx = context ?: return
        root ?: return
        val divider = root.findViewById<View>(R.id.icon_action_divider)
        val row = root.findViewById<View>(R.id.icon_action_row)
        val secondaryBtn = root.findViewById<MaterialButton>(R.id.btn_action_secondary)
        val primaryBtn = root.findViewById<MaterialButton>(R.id.btn_action_primary)

        val accent = BlueprintMaterialTheme.accent(ctx)
        val onAccent = BlueprintMaterialTheme.onAccent(ctx)
        val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
        val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)

        secondaryBtn?.apply {
            backgroundTintList = BlueprintMaterialTheme.csl(secContainer)
            setTextColor(onSecContainer)
            stateListAnimator = null
        }
        primaryBtn?.apply {
            backgroundTintList = BlueprintMaterialTheme.csl(accent)
            setTextColor(onAccent)
            stateListAnimator = null
        }

        val showActions = installed || hasPackage
        divider?.isVisible = showActions
        row?.isVisible = showActions
        if (!showActions) return

        when {
            installed && hasPackage -> {
                secondaryBtn?.apply {
                    isVisible = true
                    text = getString(R.string.icon_action_view_store)
                    setOnClickListener {
                        primaryPackage?.let { pkg ->
                            context?.openAppInStore(pkg)
                            dismissAllowingStateLoss()
                        }
                    }
                }
                primaryBtn?.apply {
                    isVisible = true
                    text = getString(R.string.icon_action_open_app)
                    setOnClickListener {
                        installedPackage?.let { pkg ->
                            context?.openInstalledApp(pkg, installedComponent)
                            dismissAllowingStateLoss()
                        }
                    }
                }
            }
            installed -> {
                secondaryBtn?.isVisible = false
                primaryBtn?.apply {
                    isVisible = true
                    text = getString(R.string.icon_action_open_app)
                    setOnClickListener {
                        installedPackage?.let { pkg ->
                            context?.openInstalledApp(pkg, installedComponent)
                            dismissAllowingStateLoss()
                        }
                    }
                }
            }
            else -> {
                secondaryBtn?.isVisible = false
                primaryBtn?.apply {
                    isVisible = true
                    text = getString(R.string.icon_action_go_to_store)
                    setOnClickListener {
                        primaryPackage?.let { pkg ->
                            context?.openAppInStore(pkg)
                            dismissAllowingStateLoss()
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ui != null) {
            startTiltSensor()
        }
    }

    override fun onPause() {
        stopTiltSensor()
        super.onPause()
    }

    override fun onDismiss(dialog: DialogInterface) {
        stopTiltSensor()
        ui?.release()
        ui = null
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        stopTiltSensor()
        ui?.release()
        ui = null
        super.onDestroyView()
    }

    private fun startTiltSensor() {
        val ctx = context ?: return
        if (!animationsEnabled) {
            stopTiltSensor()
            return
        }
        val controller = tiltController ?: PaperTiltSensorController(ctx) { tx, ty ->
            ui?.applyTilt(tx, ty)
        }.also { tiltController = it }
        controller.start(enabled = true)
    }

    private fun stopTiltSensor() {
        tiltController?.stop()
        ui?.applyTilt(0f, 0f)
    }

    private fun buildThemedShadowAsync(drawable: Drawable?) {
        drawable ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val shadow = withContext(Dispatchers.Default) {
                runCatching {
                    PaperShadowBuilder.buildSoftShadow(drawable, canvasSizePx = 160, blurRadiusPx = 9)
                }.getOrNull()
            }
            if (shadow != null && isAdded) {
                ui?.setThemedShadow(shadow)
            }
        }
    }

    private fun formatSubtitle(installed: Boolean): String? {
        val ctx = context ?: return null
        val catLabel = categoryTitle
            ?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            ?.let { ctx.localizedIconCategoryTitle(it) }
        val installedLabel = if (installed) ctx.getString(R.string.icon_status_installed) else null
        return listOfNotNull(catLabel, installedLabel).joinToString(" · ").ifBlank { null }
    }

    private fun resolveAndBindAppInfoAsync(icon: Icon) {
        val ctx = context?.applicationContext ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val resolution = withContext(Dispatchers.IO) {
                runCatching { ctx.resolveIconPackages(icon) }.getOrNull()
            }
            val isInstalled = !resolution?.installedPackage.isNullOrBlank()
            val primaryPkg = resolution?.primaryPackage ?: resolution?.storePackage

            installedPackage = resolution?.installedPackage
            installedComponent = resolution?.installedComponent
            primaryPackage = primaryPkg
            resolvedInstalled = isInstalled
            resolvedHasPackage = !primaryPkg.isNullOrBlank()
            if (isAdded) {
                ui?.updateSubtitle(formatSubtitle(isInstalled))
                applyActionButtons(view, installed = isInstalled, hasPackage = resolvedHasPackage)
            }

            if (resolution != null) {
                val origPair = withContext(Dispatchers.IO) {
                    val resolvedOrig = runCatching {
                        OnlineAppIconFetcher.resolveOriginalIcon(ctx, resolution)
                    }.getOrNull() ?: return@withContext null
                    val origShadow = runCatching {
                        PaperShadowBuilder.buildSoftShadow(
                            resolvedOrig.drawable,
                            canvasSizePx = 144,
                            blurRadiusPx = 6,
                        )
                    }.getOrNull()
                    resolvedOrig.drawable to origShadow
                }
                if (origPair != null && isAdded) {
                    ui?.setAppIcon(origPair.first, origPair.second)
                }
            }
        }
    }

    fun show(fragmentActivity: FragmentActivity) {
        if (fragmentActivity.isFinishing || fragmentActivity.isDestroyed) return
        val fm = fragmentActivity.supportFragmentManager
        if (fm.isStateSaved) return
        (fm.findFragmentByTag(TAG) as? IconDialog)?.dismissAllowingStateLoss()
        show(fm, TAG)
    }

    override fun show(manager: FragmentManager, tag: String?) {
        super.show(manager, tag)
    }

    override fun show(transaction: FragmentTransaction, tag: String?): Int =
        super.show(transaction, tag)

    companion object {
        internal const val TAG = "icon_dialog_fragment"
        private const val ARG_ICON = "arg_icon"
        private const val ARG_CATEGORY_TITLE = "arg_category_title"

        fun create(icon: Icon?): IconDialog = create(icon, null)

        fun create(icon: Icon?, categoryTitle: String?): IconDialog = IconDialog().apply {
            this.icon = icon
            this.categoryTitle = categoryTitle
            arguments = Bundle().apply {
                icon?.let { putParcelable(ARG_ICON, it) }
                categoryTitle?.let { putString(ARG_CATEGORY_TITLE, it) }
            }
        }
    }
}
