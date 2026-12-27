package dev.jahir.blueprint.ui.fragments.dialogs

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.extensions.IconPreviewBackdropMode
import dev.jahir.blueprint.extensions.IconPreviewBackdropPrefs
import dev.jahir.blueprint.extensions.PaperStageTransform
import dev.jahir.blueprint.extensions.detachedCopy
import dev.jahir.blueprint.ui.BlueprintMaterialTheme
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.resources.dpToPx
import java.util.Locale
import kotlin.math.hypot

internal class IconDialogUi(
    private val rootView: View,
    private val animationsEnabled: Boolean,
    private val iconAnimationDelay: Long,
    private val iconAnimationDuration: Long,
) {
    private val ctx = rootView.context

    private var themedDrawable: Drawable? = null
    private var themedSheenDrawable: PaperSheenDrawable? = null
    private var themedShadow: Bitmap? = null
    private var originalDrawable: Drawable? = null
    private var originalSheenDrawable: PaperSheenDrawable? = null
    private var originalShadow: Bitmap? = null
    private var wallpaperDrawable: Drawable? = null
    private var showingOriginal: Boolean = false
    private var stageBackdrop: IconPreviewBackdropMode = IconPreviewBackdropMode.LIGHT

    // Thin 3D pedestal tilt state [-1..1]
    private var tiltX: Float = 0f
    private var tiltY: Float = 0f

    // Logo zoom & pan state (P1 gesture arbitration)
    private var zoom: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var downTouchX: Float = 0f
    private var downTouchY: Float = 0f
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var isPanning: Boolean = false
    private var didScale: Boolean = false
    private var doubleTapHandled: Boolean = false
    private var settleAnimator: ValueAnimator? = null

    fun reset(subtitleText: String?, wallpaper: Drawable?) {
        showingOriginal = false
        themedDrawable = null
        themedSheenDrawable = null
        originalDrawable = null
        originalSheenDrawable = null
        originalShadow = null
        themedShadow = null
        wallpaperDrawable = wallpaper
        tiltX = 0f
        tiltY = 0f
        zoom = 1f
        offsetX = 0f
        offsetY = 0f
        settleAnimator?.cancel()
        val dark = BlueprintMaterialTheme.isDarkSurface(ctx)
        stageBackdrop = IconPreviewBackdropPrefs.load(
            context = ctx,
            hasWallpaper = wallpaper != null,
            isDarkSurface = dark,
        )

        val onSurface = BlueprintMaterialTheme.onSurface(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)
        val outline = BlueprintMaterialTheme.outlineVariant(ctx)
        val surfaceContainerHigh = BlueprintMaterialTheme.surfaceContainerHigh(ctx)

        // M3 Drag handle
        rootView.findViewById<View>(R.id.icon_sheet_drag_handle)?.background =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 2.dpToPx.toFloat()
                setColor(ColorUtils.setAlphaComponent(onSurfaceVariant, 96))
            }

        // Circular tonal close button
        rootView.findViewById<View>(R.id.icon_preview_close)?.apply {
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(surfaceContainerHigh)
            }
            val rippleColor = ColorUtils.setAlphaComponent(onSurface, 32)
            background = RippleDrawable(BlueprintMaterialTheme.csl(rippleColor), circle, circle)
        }
        rootView.findViewById<AppCompatImageView>(R.id.icon_preview_close_icon)?.imageTintList =
            BlueprintMaterialTheme.csl(onSurfaceVariant)

        rootView.findViewById<MaterialTextView>(R.id.icon_preview_subtitle)?.apply {
            text = subtitleText.orEmpty()
            isVisible = !subtitleText.isNullOrBlank()
            setTextColor(onSurfaceVariant)
        }

        // Soft drop shadow behind 3D stage card
        rootView.findViewById<View>(R.id.icon_stage_shadow)?.background =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24.dpToPx.toFloat()
                setColor(ColorUtils.setAlphaComponent("#0E1A2B".toColorInt(), if (dark) 92 else 42))
            }

        // Action divider hairline
        rootView.findViewById<View>(R.id.icon_action_divider)?.setBackgroundColor(
            ColorUtils.setAlphaComponent(outline, if (dark) 160 else 180),
        )

        // Centered Material 3 Pill Segmented Switch ("<AppName> | Original")
        val toggleTrack = rootView.findViewById<View>(R.id.icon_preview_toggle_group)
        toggleTrack?.apply {
            isVisible = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20.dpToPx.toFloat()
                setColor(surfaceContainerHigh)
            }
        }
        val packLabel = ctx.getAppName().ifBlank { ctx.getString(R.string.icon_preview_themed_label) }
        rootView.findViewById<MaterialTextView>(R.id.txt_preview_themed)?.text = packLabel
        rootView.findViewById<MaterialTextView>(R.id.txt_preview_original)?.text =
            ctx.getString(R.string.icon_preview_original_label)

        rootView.findViewById<View>(R.id.btn_preview_themed)?.setOnClickListener {
            if (showingOriginal) {
                showingOriginal = false
                updateSegmentedToggleStyle()
                renderStageIcon(crossfade = true)
                applyTiltAndTransform()
            }
        }
        rootView.findViewById<View>(R.id.btn_preview_original)?.setOnClickListener {
            if (!showingOriginal && originalDrawable != null) {
                showingOriginal = true
                updateSegmentedToggleStyle()
                renderStageIcon(crossfade = true)
                applyTiltAndTransform()
            }
        }
        updateSegmentedToggleStyle()

        // Translucent dark-glass Zoom Reset Pill (ONLY visible when zoomed; tap resets)
        rootView.findViewById<MaterialTextView>(R.id.icon_zoom_badge)?.apply {
            isVisible = false
            background = createGlassPillBackground(alphaByte = 0x84, strokeAlpha = 0x38)
            setOnClickListener { animateTransformTo(1f, 0f, 0f) }
        }

        // Translucent dark-glass Backdrop Cycle Pill (Wallpaper / Light / Dark)
        rootView.findViewById<View>(R.id.icon_stage_bg_cycle)?.apply {
            background = createGlassPillBackground(alphaByte = 0x74, strokeAlpha = 0x3D)
            setOnClickListener {
                stageBackdrop = IconPreviewBackdropPrefs.cycleNext(
                    current = stageBackdrop,
                    hasWallpaper = wallpaperDrawable != null,
                )
                IconPreviewBackdropPrefs.save(ctx, stageBackdrop)
                applyBackdrop()
            }
        }

        // Calm pedestal camera distance + crisper 3D perspective camera distance on floating icon
        val density = rootView.resources.displayMetrics.density
        rootView.findViewById<View>(R.id.icon_stage_shadow)?.apply {
            cameraDistance = 14f * density * 100f
        }
        rootView.findViewById<MaterialCardView>(R.id.icon_preview_stage)?.apply {
            cameraDistance = 14f * density * 100f
        }
        rootView.findViewById<View>(R.id.icon)?.apply {
            cameraDistance = 9.5f * density * 100f
        }

        bindStageGestures()
        applyBackdrop()
        applyTiltAndTransform()
    }

    private fun createGlassPillBackground(alphaByte: Int, strokeAlpha: Int): Drawable {
        val fill = Color.argb(alphaByte, 0x0F, 0x14, 0x1E)
        val stroke = Color.argb(strokeAlpha, 0xFF, 0xFF, 0xFF)
        val shape = GradientDrawable().apply {
            this.shape = GradientDrawable.RECTANGLE
            cornerRadius = 16.dpToPx.toFloat()
            setColor(fill)
            setStroke(1.dpToPx, stroke)
        }
        return RippleDrawable(BlueprintMaterialTheme.csl(Color.argb(48, 255, 255, 255)), shape, shape)
    }

    private fun updateSegmentedToggleStyle() {
        val secContainer = BlueprintMaterialTheme.secondaryContainer(ctx)
        val onSecContainer = BlueprintMaterialTheme.onSecondaryContainer(ctx)
        val onSurfaceVariant = BlueprintMaterialTheme.onSurfaceVariant(ctx)

        val btnThemed = rootView.findViewById<View>(R.id.btn_preview_themed)
        val txtThemed = rootView.findViewById<MaterialTextView>(R.id.txt_preview_themed)
        val btnOriginal = rootView.findViewById<View>(R.id.btn_preview_original)
        val txtOriginal = rootView.findViewById<MaterialTextView>(R.id.txt_preview_original)

        fun pillBg(selected: Boolean): Drawable? = if (selected) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16.dpToPx.toFloat()
                setColor(secContainer)
            }
        } else {
            null
        }

        val themedSelected = !showingOriginal
        btnThemed?.background = pillBg(themedSelected)
        txtThemed?.apply {
            setTextColor(if (themedSelected) onSecContainer else onSurfaceVariant)
            typeface = if (themedSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        btnOriginal?.background = pillBg(!themedSelected)
        txtOriginal?.apply {
            setTextColor(if (!themedSelected) onSecContainer else onSurfaceVariant)
            typeface = if (!themedSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    fun release() {
        settleAnimator?.cancel()
        settleAnimator = null
        rootView.findViewById<View>(R.id.icon)?.animate()?.cancel()
        rootView.findViewById<View>(R.id.icon_preview_toggle_group)?.animate()?.cancel()
        rootView.findViewById<View>(R.id.icon_stage_surface)?.setOnTouchListener(null)
    }

    fun applyTilt(nx: Float, ny: Float) {
        tiltX = nx
        tiltY = ny
        applyTiltAndTransform()
    }

    fun updateSubtitle(subtitleText: String?) {
        rootView.findViewById<MaterialTextView>(R.id.icon_preview_subtitle)?.apply {
            text = subtitleText.orEmpty()
            isVisible = !subtitleText.isNullOrBlank()
        }
    }

    fun setWallpaper(wallpaper: Drawable?) {
        wallpaperDrawable = wallpaper
        val saved = IconPreviewBackdropPrefs.saved(ctx)
        val wantsWallpaper = saved == null || saved == IconPreviewBackdropMode.WALLPAPER
        if (wallpaper != null && wantsWallpaper && stageBackdrop != IconPreviewBackdropMode.WALLPAPER) {
            stageBackdrop = IconPreviewBackdropMode.WALLPAPER
        }
        applyBackdrop()
    }

    fun showPackIcon(bitmap: Bitmap?) {
        bitmap ?: return
        val drawable = bitmap.toDrawable(ctx.resources)
        themedDrawable = drawable
        val sheen = PaperSheenDrawable(drawable)
        themedSheenDrawable = sheen

        rootView.findViewById<AppCompatImageView>(R.id.img_preview_themed)?.apply {
            setImageDrawable(drawable.detachedCopy(ctx.resources))
            isVisible = true
        }

        val iconView: AppCompatImageView = rootView.findViewById(R.id.icon) ?: return
        iconView.setImageDrawable(sheen)
        applyTiltAndTransform()
        if (!animationsEnabled) {
            iconView.scaleX = 1f
            iconView.scaleY = 1f
            iconView.alpha = 1f
            return
        }
        iconView.scaleX = 0.88f
        iconView.scaleY = 0.88f
        iconView.alpha = 0f
        iconView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setStartDelay(iconAnimationDelay)
            .setDuration(iconAnimationDuration)
            .start()
    }

    fun setThemedShadow(shadow: Bitmap?) {
        themedShadow = shadow
        bindActiveShadow()
    }

    fun setAppIcon(drawable: Drawable?, shadow: Bitmap? = null) {
        originalDrawable = drawable
        originalSheenDrawable = drawable?.let { PaperSheenDrawable(it) }
        originalShadow = shadow
        val toggleGroup = rootView.findViewById<View>(R.id.icon_preview_toggle_group)
        val origMini = rootView.findViewById<AppCompatImageView>(R.id.img_preview_original)
        if (drawable == null) {
            toggleGroup?.isVisible = false
            origMini?.isVisible = false
            return
        }
        origMini?.apply {
            setImageDrawable(drawable.detachedCopy(ctx.resources))
            isVisible = true
        }
        if (toggleGroup?.isVisible == false) {
            toggleGroup.alpha = 0f
            toggleGroup.isVisible = true
            toggleGroup.animate().alpha(1f).setDuration(180L).start()
        }
        updateSegmentedToggleStyle()
        bindActiveShadow()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindStageGestures() {
        val surface = rootView.findViewById<View>(R.id.icon_stage_surface) ?: return
        val iconView = rootView.findViewById<View>(R.id.icon)
        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

        val scaleDetector = ScaleGestureDetector(
            ctx,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    settleAnimator?.cancel()
                    doubleTapHandled = false
                    didScale = true
                    surface.parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val prevZoom = zoom
                    val nextZoom = PaperStageTransform.clampLiveZoom(prevZoom * detector.scaleFactor)
                    val ratio = if (prevZoom > 0f) nextZoom / prevZoom else 1f
                    val relX = detector.focusX - surface.width * 0.5f
                    val relY = detector.focusY - surface.height * 0.5f
                    val iconBase = (iconView?.width ?: 108.dpToPx).toFloat()
                    val maxX = PaperStageTransform.maxPanForAxis(surface.width.toFloat(), iconBase, nextZoom) * 1.25f
                    val maxY = PaperStageTransform.maxPanForAxis(surface.height.toFloat(), iconBase, nextZoom) * 1.25f
                    zoom = nextZoom
                    offsetX = ((offsetX - relX) * ratio + relX).coerceIn(-maxX, maxX)
                    offsetY = ((offsetY - relY) * ratio + relY).coerceIn(-maxY, maxY)
                    applyTiltAndTransform()
                    return true
                }
            },
        ).apply {
            isQuickScaleEnabled = false
        }

        val tapDetector = GestureDetector(
            ctx,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    doubleTapHandled = true
                    isPanning = false
                    if (PaperStageTransform.isZoomedOrOffset(zoom, offsetX, offsetY)) {
                        animateTransformTo(1f, 0f, 0f)
                    } else {
                        animateTransformTo(PaperStageTransform.DOUBLE_TAP_ZOOM, 0f, 0f)
                    }
                    return true
                }
            },
        )

        surface.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                doubleTapHandled = false
            }
            scaleDetector.onTouchEvent(event)
            tapDetector.onTouchEvent(event)

            val multiTouch = event.pointerCount >= 2 || scaleDetector.isInProgress
            val zoomedState = PaperStageTransform.isZoomedOrOffset(zoom, offsetX, offsetY)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activePointerId = event.getPointerId(0)
                    downTouchX = event.x
                    downTouchY = event.y
                    lastTouchX = event.x
                    lastTouchY = event.y
                    isPanning = false
                    didScale = false
                    if (!doubleTapHandled && zoomedState) {
                        settleAnimator?.cancel()
                    }
                    // P1: at 1x, do NOT disallow intercept so BottomSheetBehavior swipes down effortlessly
                    if (zoomedState) {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        val dx = x - lastTouchX
                        val dy = y - lastTouchY
                        lastTouchX = x
                        lastTouchY = y
                        if (!scaleDetector.isInProgress && !doubleTapHandled && (zoomedState || multiTouch)) {
                            if (!isPanning) {
                                val dist = hypot((x - downTouchX).toDouble(), (y - downTouchY).toDouble()).toFloat()
                                if (dist >= touchSlop) {
                                    settleAnimator?.cancel()
                                    isPanning = true
                                }
                            }
                            if (isPanning) {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                                val iconBase = (iconView?.width ?: 108.dpToPx).toFloat()
                                val maxX = PaperStageTransform.maxPanForAxis(v.width.toFloat(), iconBase, zoom) * 1.25f
                                val maxY = PaperStageTransform.maxPanForAxis(v.height.toFloat(), iconBase, zoom) * 1.25f
                                offsetX = (offsetX + dx).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + dy).coerceIn(-maxY, maxY)
                                applyTiltAndTransform()
                            }
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val pointerIndex = event.actionIndex
                    val pointerId = event.getPointerId(pointerIndex)
                    if (pointerId == activePointerId) {
                        val newIdx = if (pointerIndex == 0) 1 else 0
                        if (newIdx < event.pointerCount) {
                            activePointerId = event.getPointerId(newIdx)
                            lastTouchX = event.getX(newIdx)
                            lastTouchY = event.getY(newIdx)
                            downTouchX = lastTouchX
                            downTouchY = lastTouchY
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val wasPanning = isPanning
                    val wasScaling = didScale
                    isPanning = false
                    didScale = false
                    if (!doubleTapHandled && (wasPanning || wasScaling || zoom != PaperStageTransform.clampSettledZoom(zoom) || zoom < 1.04f)) {
                        val settled = PaperStageTransform.clampSettledZoom(zoom)
                        val targetZoom = if (settled < 1.04f) 1f else settled
                        val iconBase = (iconView?.width ?: 108.dpToPx).toFloat()
                        val (tx, ty) = if (targetZoom <= 1.005f) {
                            0f to 0f
                        } else {
                            PaperStageTransform.clampPan(
                                offsetX,
                                offsetY,
                                v.width.toFloat(),
                                v.height.toFloat(),
                                iconBase,
                                targetZoom,
                            )
                        }
                        if (targetZoom != zoom || tx != offsetX || ty != offsetY) {
                            animateTransformTo(targetZoom, tx, ty)
                        }
                    }
                    doubleTapHandled = false
                }
            }
            true
        }
    }

    private fun animateTransformTo(targetZoom: Float, targetX: Float, targetY: Float) {
        settleAnimator?.cancel()
        if (!animationsEnabled) {
            zoom = targetZoom
            offsetX = targetX
            offsetY = targetY
            applyTiltAndTransform()
            return
        }
        val startZoom = zoom
        val startX = offsetX
        val startY = offsetY
        settleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                zoom = startZoom + (targetZoom - startZoom) * f
                offsetX = startX + (targetX - startX) * f
                offsetY = startY + (targetY - startY) * f
                applyTiltAndTransform()
            }
            start()
        }
    }

    private fun applyTiltAndTransform() {
        val stageShadow = rootView.findViewById<View>(R.id.icon_stage_shadow)
        val stage = rootView.findViewById<MaterialCardView>(R.id.icon_preview_stage)
        val wallpaperView = rootView.findViewById<AppCompatImageView>(R.id.icon_stage_wallpaper)
        val transformLayer = rootView.findViewById<View>(R.id.icon_transform_layer)
        val iconView = rootView.findViewById<View>(R.id.icon)
        val shadowView = rootView.findViewById<AppCompatImageView>(R.id.icon_cast_shadow)
        val zoomBadge = rootView.findViewById<MaterialTextView>(R.id.icon_zoom_badge)
        val cycleBtn = rootView.findViewById<View>(R.id.icon_stage_bg_cycle)

        val factor = PaperStageTransform.tiltConvergenceFactor(zoom)
        val pedestalMaxDeg = PaperStageTransform.pedestalTiltDegrees(zoom)
        val iconMaxDeg = PaperStageTransform.iconTiltDegrees(zoom, showingOriginal)
        val mag = hypot(tiltX.toDouble(), tiltY.toDouble()).toFloat().coerceIn(0f, 1f)
        val density = ctx.resources.displayMetrics.density

        stageShadow?.apply {
            val shift = 2.5f * density * factor
            translationX = -tiltX * shift
            translationY = 4f * density - tiltY * shift
            rotationY = tiltX * pedestalMaxDeg * 0.85f
            rotationX = -tiltY * pedestalMaxDeg * 0.85f
            scaleX = 0.985f
            scaleY = 0.985f
        }
        stage?.apply {
            rotationY = tiltX * pedestalMaxDeg
            rotationX = -tiltY * pedestalMaxDeg
        }
        wallpaperView?.apply {
            val wallShift = 2.5f * density * factor
            scaleX = 1.04f
            scaleY = 1.04f
            translationX = -tiltX * wallShift
            translationY = -tiltY * wallShift
        }
        transformLayer?.apply {
            scaleX = zoom
            scaleY = zoom
            translationX = offsetX
            translationY = offsetY
        }
        val floatShift = (if (showingOriginal) 4.5f else 15f) * density * factor
        iconView?.apply {
            translationX = tiltX * floatShift
            translationY = tiltY * floatShift
            rotationY = tiltX * iconMaxDeg
            rotationX = -tiltY * iconMaxDeg
        }
        val activeSheen = if (showingOriginal) originalSheenDrawable else themedSheenDrawable
        activeSheen?.updateTilt(tiltX, tiltY, factor, showingOriginal)
        shadowView?.apply {
            val shadowShift = (if (showingOriginal) 6f else 18f) * density * factor
            val baseY = (if (showingOriginal) 4f else 8f) * density
            val spread = 1f + (if (showingOriginal) 0.02f else 0.045f) * mag * factor
            translationX = -tiltX * shadowShift
            translationY = baseY - tiltY * shadowShift
            scaleX = spread
            scaleY = spread
        }

        val inspecting = PaperStageTransform.isZoomedOrOffset(zoom, offsetX, offsetY)
        zoomBadge?.apply {
            isVisible = inspecting
            if (inspecting) {
                text = String.format(Locale.US, "%.1f×", zoom.coerceAtLeast(1f))
            }
        }
        cycleBtn?.alpha = if (inspecting) 0.65f else 1f
    }

    private fun bindActiveShadow() {
        val shadowView = rootView.findViewById<AppCompatImageView>(R.id.icon_cast_shadow) ?: return
        val active = if (showingOriginal) originalShadow else themedShadow
        if (active != null) {
            shadowView.setImageBitmap(active)
            shadowView.isVisible = true
            shadowView.alpha = when (stageBackdrop) {
                IconPreviewBackdropMode.LIGHT -> if (showingOriginal) 0.16f else 0.25f
                IconPreviewBackdropMode.DARK -> if (showingOriginal) 0.28f else 0.40f
                IconPreviewBackdropMode.WALLPAPER -> if (showingOriginal) 0.22f else 0.34f
            }
        } else {
            shadowView.isVisible = false
        }
    }

    private fun renderStageIcon(crossfade: Boolean) {
        val iconView: AppCompatImageView = rootView.findViewById(R.id.icon) ?: return
        val target = if (showingOriginal) {
            originalSheenDrawable ?: originalDrawable ?: themedSheenDrawable ?: themedDrawable
        } else {
            themedSheenDrawable ?: themedDrawable
        }
        bindActiveShadow()
        if (!crossfade || !animationsEnabled) {
            iconView.setImageDrawable(target)
            return
        }
        iconView.animate()
            .setStartDelay(0L)
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(110L)
            .withEndAction {
                iconView.setImageDrawable(target)
                iconView.animate()
                    .setStartDelay(0L)
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(150L)
                    .start()
            }
            .start()
    }

    private fun applyBackdrop() {
        val stage = rootView.findViewById<MaterialCardView>(R.id.icon_preview_stage)
        val wallpaperView = rootView.findViewById<AppCompatImageView>(R.id.icon_stage_wallpaper)
        val cycleLabel = rootView.findViewById<MaterialTextView>(R.id.icon_stage_bg_label)
        val swatch = rootView.findViewById<View>(R.id.icon_stage_bg_swatch)
        val onSurface = BlueprintMaterialTheme.onSurface(ctx)

        val swatchFill: Int
        when (stageBackdrop) {
            IconPreviewBackdropMode.LIGHT -> {
                wallpaperView?.isVisible = false
                stage?.setCardBackgroundColor("#F3F5F9".toColorInt())
                stage?.strokeColor = ColorUtils.setAlphaComponent(onSurface, 22)
                cycleLabel?.setText(R.string.icon_stage_light)
                swatchFill = "#F3F5F9".toColorInt()
            }
            IconPreviewBackdropMode.DARK -> {
                wallpaperView?.isVisible = false
                stage?.setCardBackgroundColor("#14171D".toColorInt())
                stage?.strokeColor = Color.argb(38, 255, 255, 255)
                cycleLabel?.setText(R.string.icon_stage_dark)
                swatchFill = "#161920".toColorInt()
            }
            IconPreviewBackdropMode.WALLPAPER -> {
                val wall = wallpaperDrawable
                if (wall != null) {
                    wallpaperView?.setImageDrawable(wall)
                    wallpaperView?.isVisible = true
                    stage?.setCardBackgroundColor("#2B415C".toColorInt())
                } else {
                    wallpaperView?.isVisible = false
                    stage?.setCardBackgroundColor("#33587A".toColorInt())
                }
                stage?.strokeColor = Color.argb(66, 255, 255, 255)
                cycleLabel?.setText(R.string.icon_stage_wallpaper)
                swatchFill = "#568BB8".toColorInt()
            }
        }
        swatch?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(swatchFill)
            setStroke((1.2f * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.WHITE)
        }
        bindActiveShadow()
    }
}

/**
 * Wraps an icon [Drawable] and composites a silhouette-clipped (`SRC_ATOP`) softbox paper sheen
 * and subtle opposing rim shade driven by gyroscope tilt. Quiet at rest to preserve pure paper colors.
 */
private class PaperSheenDrawable(
    private val wrapped: Drawable,
) : Drawable() {
    private val boundsF = RectF()
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }

    private var tiltX: Float = 0f
    private var tiltY: Float = 0f
    private var factor: Float = 1f
    private var isOriginal: Boolean = false

    fun updateTilt(tx: Float, ty: Float, convergenceFactor: Float, original: Boolean) {
        if (tiltX == tx && tiltY == ty && factor == convergenceFactor && isOriginal == original) return
        tiltX = tx
        tiltY = ty
        factor = convergenceFactor
        isOriginal = original
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        wrapped.bounds = b
        val mag = hypot(tiltX.toDouble(), tiltY.toDouble()).toFloat().coerceIn(0f, 1f)
        val peakAlpha = (if (isOriginal) 0.09f else 0.24f) * (0.12f + 0.88f * mag) * factor
        if (peakAlpha <= 0.005f) {
            wrapped.draw(canvas)
            return
        }
        boundsF.set(b)
        val saveCount = canvas.saveLayer(boundsF, null)
        try {
            wrapped.draw(canvas)
            val w = boundsF.width()
            val h = boundsF.height()
            val radius = maxOf(w, h) * 0.92f
            if (radius > 0f) {
                val cx = boundsF.left + w * (0.5f - tiltX * 0.58f)
                val cy = boundsF.top + h * (0.42f - tiltY * 0.58f)
                val alphaByte = (peakAlpha * 255f).toInt().coerceIn(0, 255)
                val midAlphaByte = (peakAlpha * 0.28f * 255f).toInt().coerceIn(0, 255)
                sheenPaint.shader = RadialGradient(
                    cx,
                    cy,
                    radius,
                    intArrayOf(
                        Color.argb(alphaByte, 255, 255, 255),
                        Color.argb(midAlphaByte, 255, 255, 255),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(boundsF, sheenPaint)

                val shadeAlpha = (if (isOriginal) 0.04f else 0.11f) * mag * factor
                val shadeByte = (shadeAlpha * 255f).toInt().coerceIn(0, 255)
                if (shadeByte > 1) {
                    val sx = boundsF.left + w * (0.5f + tiltX * 0.62f)
                    val sy = boundsF.top + h * (0.5f + tiltY * 0.62f)
                    shadePaint.shader = RadialGradient(
                        sx,
                        sy,
                        maxOf(w, h) * 0.78f,
                        intArrayOf(Color.argb(shadeByte, 0, 0, 0), Color.TRANSPARENT),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(boundsF, shadePaint)
                }
            }
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    override fun setAlpha(alpha: Int) {
        wrapped.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        wrapped.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
