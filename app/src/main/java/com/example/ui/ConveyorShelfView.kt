/*
 * ============================================================================
 * File: ConveyorShelfView.kt
 * Why it exists: Renders the signature 3-band Android TV Cinema Conveyor Shelf
 *                with a fixed Center-Left focus anchor instead of a flat
 *                scrolling mobile grid.
 * What it does: Positions child FocusGlowTileViews across Top (previous row),
 *               Center (active full-scale row), and Bottom (next row) bands
 *               using continuous GPU x/y/scale/alpha transforms. Supports both
 *               TV D-pad gliding (Right/Left = 1 slot, Down/Up = 1 row) and
 *               smooth mobile touch drag + OverScroller kinetic fling.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

class ConveyorShelfView(context: Context) : ViewGroup(context) {

    // Active layout metrics driven dynamically by LauncherMetrics.
    var columns: Int = LauncherMetrics.MIN_COLUMNS
        private set
    var tileWidth: Int = 0
        private set
    var tileHeight: Int = 0
        private set
    var gapPx: Int = 0
        private set

    // Current continuous scroll coordinate (0f .. childCount-1) and snapped index.
    private var virtualPosition: Float = 0f
    var activeIndex: Int = 0
        private set

    // Precomputed Y anchors and neighbor scale derived proportionally in onLayout().
    private var topBandY: Float = 0f
    private var centerBandY: Float = 0f
    private var bottomBandY: Float = 0f
    private var neighborScale: Float = LauncherMetrics.CONVEYOR_NEIGHBOR_SCALE_MIN

    // Touch drag / fling physics helpers.
    private val scroller = OverScroller(context, LauncherMetrics.CONVEYOR_EASE)
    private var glideAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    // Callback notified whenever the active center-left tile changes.
    var onActiveIndexChanged: ((Int) -> Unit)? = null

    // Callback triggered when user presses UP while already on the top conveyor row.
    var onEscapeUp: (() -> Unit)? = null

    // Callback invoked on container size changes so Activity can compute responsive tile ratios.
    var onStageSizeChanged: ((widthPx: Int, heightPx: Int) -> Unit)? = null

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    // Updates proportional conveyor metrics and smoothly repositions visible shelf slots.
    fun updateMetrics(layout: LauncherMetrics.StageLayout) {
        columns = layout.columns.coerceAtLeast(1)
        tileWidth = layout.tileWidthPx.coerceAtLeast(1)
        tileHeight = layout.tileHeightPx.coerceAtLeast(1)
        gapPx = layout.gapPx.coerceAtLeast(0)

        if (childCount > 0) {
            activeIndex = activeIndex.coerceIn(0, childCount - 1)
            virtualPosition = activeIndex.toFloat()
        } else {
            activeIndex = 0
            virtualPosition = 0f
        }
        requestLayout()
        post {
            applyConveyorTransforms()
            syncTileGlowStates()
        }
    }

    // Returns the currently anchored center-left child view.
    fun getActiveChild(): View? {
        return if (activeIndex in 0 until childCount) getChildAt(activeIndex) else null
    }

    // Glides the conveyor smoothly to targetIndex and optionally transfers D-pad focus.
    fun moveToIndex(index: Int, animate: Boolean = true, transferFocus: Boolean = true) {
        if (childCount == 0) return
        val clamped = index.coerceIn(0, childCount - 1)
        val changed = activeIndex != clamped
        activeIndex = clamped
        scroller.abortAnimation()
        glideAnimator?.cancel()

        if (animate && abs(virtualPosition - clamped.toFloat()) > 0.005f) {
            val start = virtualPosition
            val target = clamped.toFloat()
            glideAnimator = ValueAnimator.ofFloat(start, target).apply {
                duration = LauncherMetrics.GLIDE_DURATION_MS
                interpolator = LauncherMetrics.CONVEYOR_EASE
                addUpdateListener { anim ->
                    virtualPosition = anim.animatedValue as Float
                    applyConveyorTransforms()
                }
                start()
            }
        } else {
            virtualPosition = clamped.toFloat()
            applyConveyorTransforms()
        }

        if (changed) {
            onActiveIndexChanged?.invoke(activeIndex)
        }
        syncTileGlowStates()

        if (transferFocus) {
            val targetView = getChildAt(activeIndex)
            if (targetView != null && !targetView.hasFocus()) {
                targetView.requestFocus()
            }
        }
    }

    // Updates breathing glow activation so only the anchored center-left tile pulses richly.
    private fun syncTileGlowStates() {
        val shelfHasFocus = hasFocus()
        for (i in 0 until childCount) {
            val tile = getChildAt(i) as? FocusGlowTileView ?: continue
            val isActiveSlot = (i == activeIndex)
            tile.setGlowActive(isActiveSlot && (shelfHasFocus || !isInTouchMode))
            tile.z = if (isActiveSlot) 10f else 0f
        }
    }

    // Reports available stage dimensions so parent Activity derives proportional tile geometry.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
            onStageSizeChanged?.invoke(w, h)
        }
    }

    // Measures all tiles at full center-focus dimensions; neighbor bands scale down on GPU.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cwSpec = MeasureSpec.makeMeasureSpec(tileWidth.coerceAtLeast(1), MeasureSpec.EXACTLY)
        val chSpec = MeasureSpec.makeMeasureSpec(tileHeight.coerceAtLeast(1), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            getChildAt(i).measure(cwSpec, chSpec)
        }
        setMeasuredDimension(w, h)
    }

    // Computes proportional Y positions for Top, Center Focus, and Bottom bands inside the stage.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val stageH = (b - t).toFloat()
        if (stageH <= 0f || tileHeight <= 0) return

        centerBandY = (stageH - tileHeight) * 0.5f
        val verticalGap = LauncherMetrics.proportionalGapPx(
            context = context,
            availablePx = stageH.toInt(),
            ratio = 0.025f,
            minDp = 8,
            maxDp = 22
        ).toFloat()

        val availableSideH = ((stageH - tileHeight) * 0.5f - verticalGap)
            .coerceAtLeast(tileHeight * LauncherMetrics.CONVEYOR_SIDE_MIN_HEIGHT_RATIO)
        neighborScale = (availableSideH / tileHeight.toFloat())
            .coerceIn(LauncherMetrics.CONVEYOR_NEIGHBOR_SCALE_MIN, LauncherMetrics.CONVEYOR_NEIGHBOR_SCALE_MAX)

        val scaledNeighborH = tileHeight * neighborScale
        val visualOffset = (tileHeight - scaledNeighborH) * 0.5f
        topBandY = (centerBandY - verticalGap - scaledNeighborH) - visualOffset
        bottomBandY = (centerBandY + tileHeight + verticalGap) - visualOffset

        for (i in 0 until childCount) {
            getChildAt(i).layout(0, 0, tileWidth, tileHeight)
        }
        applyConveyorTransforms()
    }

    // Intercepts touch drags cleanly while keeping crisp single taps launching apps.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (childCount <= 1) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.abortAnimation()
                glideAnimator?.cancel()
                lastTouchX = ev.x
                lastTouchY = ev.y
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.x - lastTouchX) > touchSlop || abs(ev.y - lastTouchY) > touchSlop) {
                    isDragging = true
                    return true
                }
            }
        }
        return false
    }

    // Supports silky horizontal/vertical touch dragging and kinetic fling inertia on mobile devices.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (childCount <= 1) return false
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)

        val pitchX = (tileWidth + gapPx).coerceAtLeast(1).toFloat()
        val pitchY = (tileHeight * LauncherMetrics.CONVEYOR_TOUCH_PITCH_Y_RATIO).coerceAtLeast(1f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.abortAnimation()
                glideAnimator?.cancel()
                lastTouchX = event.x
                lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y

                val deltaItems = (-dx / pitchX) + ((-dy / pitchY) * columns)
                virtualPosition = (virtualPosition + deltaItems).coerceIn(0f, (childCount - 1).toFloat())
                val nearest = virtualPosition.roundToInt().coerceIn(0, childCount - 1)
                if (nearest != activeIndex) {
                    activeIndex = nearest
                    onActiveIndexChanged?.invoke(activeIndex)
                    syncTileGlowStates()
                }
                applyConveyorTransforms()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                val vx = velocityTracker?.xVelocity ?: 0f
                val vy = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (abs(vx) > minFlingVelocity || abs(vy) > minFlingVelocity) {
                    val startPx = (virtualPosition * 100f).roundToInt()
                    val velItemsPerSec = (-vx / pitchX) + ((-vy / pitchY) * columns)
                    scroller.fling(startPx, 0, (velItemsPerSec * 100f).roundToInt(), 0, 0, (childCount - 1) * 100, 0, 0)
                    postInvalidateOnAnimation()
                } else {
                    moveToIndex(virtualPosition.roundToInt(), animate = true, transferFocus = false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // Advances kinetic fling frames and magnetically snaps to the nearest slot when settled.
    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            virtualPosition = (scroller.currX / 100f).coerceIn(0f, (childCount - 1).toFloat())
            val nearest = virtualPosition.roundToInt().coerceIn(0, childCount - 1)
            if (nearest != activeIndex) {
                activeIndex = nearest
                onActiveIndexChanged?.invoke(activeIndex)
                syncTileGlowStates()
            }
            applyConveyorTransforms()
            postInvalidateOnAnimation()
        } else if (!isDragging && abs(virtualPosition - virtualPosition.roundToInt()) > 0.005f && glideAnimator?.isRunning != true) {
            moveToIndex(virtualPosition.roundToInt(), animate = true, transferFocus = false)
        }
    }

    // Handles TV D-pad navigation: Right/Left = 1 slot (conveyor wrap), Down/Up = 1 full row.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && childCount > 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (activeIndex + 1 < childCount) {
                        moveToIndex(activeIndex + 1, animate = true, transferFocus = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (activeIndex - 1 >= 0) {
                        moveToIndex(activeIndex - 1, animate = true, transferFocus = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val nextRow = (activeIndex + columns).coerceAtMost(childCount - 1)
                    if (nextRow != activeIndex) {
                        moveToIndex(nextRow, animate = true, transferFocus = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (activeIndex - columns >= 0) {
                        moveToIndex(activeIndex - columns, animate = true, transferFocus = true)
                        return true
                    }
                    onEscapeUp?.invoke()
                    return super.dispatchKeyEvent(event)
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // Interpolates smooth GPU position, scale, and alpha across all 3 conveyor perspective bands.
    private fun applyConveyorTransforms() {
        if (childCount == 0 || columns <= 0) return
        val totalGridW = (columns * tileWidth) + ((columns - 1) * gapPx)
        val startX = maxOf(0f, (width - totalGridW) * 0.5f)
        val pitchX = (tileWidth + gapPx).toFloat()

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val pose = computeSlotPose(i - virtualPosition, startX, pitchX)
            if (pose.alpha > 0.02f) {
                if (child.visibility != View.VISIBLE) child.visibility = View.VISIBLE
                child.x = pose.x
                child.y = pose.y
                child.scaleX = pose.scale
                child.scaleY = pose.scale
                child.alpha = pose.alpha
            } else if (child.visibility != View.INVISIBLE) {
                child.visibility = View.INVISIBLE
            }
        }
    }

    private data class SlotPose(val x: Float, val y: Float, val scale: Float, val alpha: Float)

    // Linearly blends two discrete band poses for silky mid-glide motion.
    private fun computeSlotPose(delta: Float, startX: Float, pitchX: Float): SlotPose {
        val base = floor(delta.toDouble()).toInt()
        val frac = delta - base
        val a = discretePose(base, startX, pitchX)
        val b = discretePose(base + 1, startX, pitchX)
        return SlotPose(
            x = a.x + (b.x - a.x) * frac,
            y = a.y + (b.y - a.y) * frac,
            scale = a.scale + (b.scale - a.scale) * frac,
            alpha = a.alpha + (b.alpha - a.alpha) * frac
        )
    }

    // Maps integer delta relative to anchor into Top (-1), Center (0), Bottom (+1), or offscreen bands.
    private fun discretePose(delta: Int, startX: Float, pitchX: Float): SlotPose {
        val band: Int
        val colSlot: Int
        when {
            delta in 0 until columns -> {
                band = 0
                colSlot = delta
            }
            delta in -columns until 0 -> {
                band = -1
                colSlot = columns + delta
            }
            delta in columns until (columns * 2) -> {
                band = 1
                colSlot = delta - columns
            }
            else -> {
                band = if (delta < 0) -2 else 2
                colSlot = ((delta % columns) + columns) % columns
            }
        }

        val x = startX + (colSlot * pitchX)
        val scale = when (band) {
            0 -> LauncherMetrics.FOCUS_SCALE_ACTIVE
            -1, 1 -> neighborScale
            else -> neighborScale * LauncherMetrics.CONVEYOR_OFFSCREEN_SCALE_FACTOR
        }
        val alpha = when (band) {
            0 -> 1f
            -1, 1 -> LauncherMetrics.CONVEYOR_NEIGHBOR_ALPHA
            else -> 0f
        }
        val y = when (band) {
            0 -> centerBandY
            -1 -> topBandY
            1 -> bottomBandY
            -2 -> topBandY - (tileHeight * LauncherMetrics.CONVEYOR_OFFSCREEN_SHIFT_RATIO)
            else -> bottomBandY + (tileHeight * LauncherMetrics.CONVEYOR_OFFSCREEN_SHIFT_RATIO)
        }
        return SlotPose(x, y, scale, alpha)
    }

    // Stops any running scroller or glide animation when detached from window.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        scroller.abortAnimation()
        glideAnimator?.cancel()
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
