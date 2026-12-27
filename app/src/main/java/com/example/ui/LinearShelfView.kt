/*
 * ============================================================================
 * File: LinearShelfView.kt
 * Why it exists: Renders the ultra-clean single-row Linear App Carousel
 *                inspired by CleanTV & Projectivy Launcher:
 *                  Start: [ — , A (FOCUS) , B , C , D (small) ]
 *                  Right: [ A (small) , B (FOCUS) , C , D , E (small) ]
 * What it does: Anchors the active app permanently inside Slot 1 (2nd cell),
 *               scales the leftmost and rightmost peeking edge icons smaller,
 *               glides smoothly on TV D-pad Left/Right, escapes Up to top bar,
 *               and supports silky mobile touch drag + kinetic fling snapping.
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
import kotlin.math.roundToInt

class LinearShelfView(context: Context) : ViewGroup(context) {

    // Dynamic single-row geometry supplied by LauncherMetrics.
    var visibleSlots: Int = 5
        private set
    var tileWidth: Int = 0
        private set
    var tileHeight: Int = 0
        private set
    var gapPx: Int = 0
        private set

    // Continuous scroll position in item indices (0f .. childCount - 1) and active snapped slot.
    private var virtualPos: Float = 0f
    var activeIndex: Int = 0
        private set

    // Touch drag and kinetic fling helpers for mobile testing.
    private val scroller = OverScroller(context, LauncherMetrics.GLIDE_EASE)
    private var glideAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVel = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVel = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var lastTouchX = 0f
    private var isDragging = false

    // External lifecycle callbacks wired cleanly by MainActivity.
    var onActiveIndexChanged: ((Int) -> Unit)? = null
    var onEscapeUp: (() -> Unit)? = null
    var onRowWidthChanged: ((widthPx: Int) -> Unit)? = null

    private var isShelfPaused: Boolean = false
    private var cachedCamDist: Float = 1200f * context.resources.displayMetrics.density

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    // Pauses/resumes tile breathing animations when overlays cover the home shelf or Activity pauses.
    fun setPaused(paused: Boolean) {
        if (isShelfPaused == paused) return
        isShelfPaused = paused
        for (i in 0 until childCount) {
            (getChildAt(i) as? FocusGlowTileView)?.setPaused(paused)
        }
        syncGlowStates()
    }

    // Applies updated proportional row metrics only when dimensions actually changed.
    fun updateLayout(layout: LauncherMetrics.RowLayout) {
        val nextSlots = layout.visibleSlots.coerceAtLeast(3)
        val nextW = layout.tileWidthPx.coerceAtLeast(1)
        val nextH = layout.tileHeightPx.coerceAtLeast(1)
        val nextGap = layout.gapPx.coerceAtLeast(0)
        if (visibleSlots == nextSlots && tileWidth == nextW && tileHeight == nextH && gapPx == nextGap) {
            return
        }
        visibleSlots = nextSlots
        tileWidth = nextW
        tileHeight = nextH
        gapPx = nextGap

        if (childCount > 0) {
            activeIndex = activeIndex.coerceIn(0, childCount - 1)
            virtualPos = activeIndex.toFloat()
        } else {
            activeIndex = 0
            virtualPos = 0f
        }
        requestLayout()
    }

    // Updates active index when reordering a tile in-place without recreating all child views.
    fun moveChildView(fromIndex: Int, toIndex: Int, transferFocus: Boolean = true) {
        if (fromIndex !in 0 until childCount || toIndex !in 0 until childCount || fromIndex == toIndex) return
        val child = getChildAt(fromIndex)
        removeViewAt(fromIndex)
        addView(child, toIndex)
        activeIndex = toIndex
        virtualPos = toIndex.toFloat()
        applyCarouselTransforms()
        syncGlowStates()
        if (transferFocus && !child.hasFocus()) {
            child.requestFocus()
        }
    }

    // Returns the active child view sitting in the fixed 2nd focus anchor slot (Slot 1).
    fun getActiveChild(): View? {
        return if (activeIndex in 0 until childCount) getChildAt(activeIndex) else null
    }

    // Smoothly glides the single row so targetIndex lands inside Slot 1 (fixed focus cell).
    fun moveToIndex(index: Int, animate: Boolean = true, transferFocus: Boolean = true) {
        if (childCount == 0) return
        val clamped = index.coerceIn(0, childCount - 1)
        val prevIndex = activeIndex
        val changed = prevIndex != clamped
        activeIndex = clamped
        scroller.abortAnimation()
        glideAnimator?.cancel()

        if (animate && abs(virtualPos - clamped.toFloat()) > 0.005f) {
            val start = virtualPos
            val end = clamped.toFloat()
            glideAnimator = ValueAnimator.ofFloat(start, end).apply {
                duration = LauncherMetrics.GLIDE_DURATION_MS
                interpolator = LauncherMetrics.GLIDE_EASE
                addUpdateListener { anim ->
                    virtualPos = anim.animatedValue as Float
                    applyCarouselTransforms()
                }
                start()
            }
        } else {
            virtualPos = clamped.toFloat()
            applyCarouselTransforms()
        }

        if (changed) {
            playSoundEffect(
                if (clamped > prevIndex) {
                    android.view.SoundEffectConstants.NAVIGATION_RIGHT
                } else {
                    android.view.SoundEffectConstants.NAVIGATION_LEFT
                }
            )
            onActiveIndexChanged?.invoke(activeIndex)
        }
        syncGlowStates()

        if (transferFocus) {
            val target = getChildAt(activeIndex)
            if (target != null && !target.hasFocus()) {
                target.requestFocus()
            }
        }
    }

    // Subtle elastic resistance bump when user hits the left or right boundary of the shelf.
    private fun bumpEdge(direction: Int) {
        val offsetPx = UiHelpers.dpF(context, 12f) * direction
        animate()
            .translationX(offsetPx)
            .setDuration(90L)
            .setInterpolator(LauncherMetrics.GLIDE_EASE)
            .withEndAction {
                animate()
                    .translationX(0f)
                    .setDuration(190L)
                    .setInterpolator(LauncherMetrics.SPRING_EASE)
                    .start()
            }
            .start()
    }

    // Activates breathing glow + shimmer strictly on the active hero tile across both D-pad and touch.
    fun syncGlowStates() {
        val heroZ = UiHelpers.dpF(context, LauncherMetrics.DEPTH_ELEVATION_HERO_DP)
        val neighborZ = UiHelpers.dpF(context, LauncherMetrics.DEPTH_ELEVATION_NEIGHBOR_DP)
        for (i in 0 until childCount) {
            val tile = getChildAt(i) as? FocusGlowTileView ?: continue
            val isHero = (i == activeIndex)
            tile.setPaused(isShelfPaused)
            tile.setGlowActive(isHero && !isShelfPaused)
            val targetZ = if (isHero) heroZ else neighborZ
            if (tile.z != targetZ) tile.z = targetZ
        }
    }

    // Reports available container width so MainActivity computes proportional tile dimensions.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedCamDist = 1200f * resources.displayMetrics.density
        if (w > 0 && w != oldw) onRowWidthChanged?.invoke(w)
    }

    // Measures every tile at full hero dimensions; neighbor edge cells scale smoothly on GPU.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val minH = (tileHeight * LauncherMetrics.SCALE_HERO_FOCUS).toInt() + UiHelpers.dp(context, 40)
        val h = maxOf(MeasureSpec.getSize(heightMeasureSpec), minH)
        val cwSpec = MeasureSpec.makeMeasureSpec(tileWidth.coerceAtLeast(1), MeasureSpec.EXACTLY)
        val chSpec = MeasureSpec.makeMeasureSpec(tileHeight.coerceAtLeast(1), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            getChildAt(i).measure(cwSpec, chSpec)
        }
        setMeasuredDimension(w, h)
    }

    // Vertically centers the single horizontal row inside the stage.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            getChildAt(i).layout(0, 0, tileWidth, tileHeight)
        }
        applyCarouselTransforms()
        syncGlowStates()
    }

    // Intercepts horizontal swipes on touch devices while preserving clean single-tap launches.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (childCount <= 1) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.abortAnimation()
                glideAnimator?.cancel()
                lastTouchX = ev.x
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.x - lastTouchX) > touchSlop) {
                    isDragging = true
                    return true
                }
            }
        }
        return false
    }

    // Handles smooth horizontal touch dragging and kinetic fling inertia.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (childCount <= 1) return false
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)
        val pitchX = (tileWidth + gapPx).coerceAtLeast(1).toFloat()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.abortAnimation()
                glideAnimator?.cancel()
                lastTouchX = event.x
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                lastTouchX = event.x
                virtualPos = (virtualPos - dx / pitchX).coerceIn(0f, (childCount - 1).toFloat())
                val nearest = virtualPos.roundToInt().coerceIn(0, childCount - 1)
                if (nearest != activeIndex) {
                    activeIndex = nearest
                    onActiveIndexChanged?.invoke(activeIndex)
                    syncGlowStates()
                }
                applyCarouselTransforms()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                velocityTracker?.computeCurrentVelocity(1000, maxFlingVel.toFloat())
                val vx = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (abs(vx) > minFlingVel) {
                    val startPx = (virtualPos * 100f).roundToInt()
                    val velItems = (-vx / pitchX) * 100f
                    scroller.fling(startPx, 0, velItems.roundToInt(), 0, 0, (childCount - 1) * 100, 0, 0)
                    postInvalidateOnAnimation()
                } else {
                    moveToIndex(virtualPos.roundToInt(), animate = true, transferFocus = false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // Advances fling deceleration frames and snaps cleanly to Slot 1 when settled.
    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            virtualPos = (scroller.currX / 100f).coerceIn(0f, (childCount - 1).toFloat())
            val nearest = virtualPos.roundToInt().coerceIn(0, childCount - 1)
            if (nearest != activeIndex) {
                activeIndex = nearest
                onActiveIndexChanged?.invoke(activeIndex)
                syncGlowStates()
            }
            applyCarouselTransforms()
            postInvalidateOnAnimation()
        } else if (!isDragging && abs(virtualPos - virtualPos.roundToInt()) > 0.005f && glideAnimator?.isRunning != true) {
            moveToIndex(virtualPos.roundToInt(), animate = true, transferFocus = false)
        }
    }

    // Handles TV D-pad Left/Right single-step gliding with elastic edge bump and Up escape to Top Bar.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && childCount > 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (activeIndex + 1 < childCount) {
                        moveToIndex(activeIndex + 1, animate = true, transferFocus = true)
                    } else {
                        bumpEdge(-1)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (activeIndex - 1 >= 0) {
                        moveToIndex(activeIndex - 1, animate = true, transferFocus = true)
                    } else {
                        bumpEdge(1)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    onEscapeUp?.invoke()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // Positions every item relative to the fixed 2nd focus cell (Slot 1):
    //   Slot 0 (left edge)   -> small & dimmed
    //   Slot 1 (focus cell)  -> large hero scale & crisp full alpha
    //   Middle slots         -> clean normal scale
    //   Last slot (right)    -> small & dimmed preview of next app
    private fun applyCarouselTransforms() {
        if (childCount == 0 || visibleSlots <= 0) return
        val pitchX = (tileWidth + gapPx).toFloat()
        val totalW = (visibleSlots * tileWidth) + ((visibleSlots - 1) * gapPx)
        val startX = maxOf(0f, (width - totalW) * 0.5f)
        val centerY = (height - tileHeight) * 0.5f
        val anchorSlot = LauncherMetrics.FOCUS_ANCHOR_SLOT.coerceAtMost(visibleSlots - 1)
        val lastSlot = (visibleSlots - 1).toFloat()
        val liftPx = UiHelpers.dpF(context, LauncherMetrics.DEPTH_LIFT_HERO_DP)

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val slotCoord = anchorSlot + (i - virtualPos) // 0f = left edge, 1f = FOCUS, lastSlot = right edge
            if (slotCoord < -0.95f || slotCoord > lastSlot + 0.95f) {
                if (child.visibility != View.INVISIBLE) child.visibility = View.INVISIBLE
                continue
            }
            if (child.visibility != View.VISIBLE) child.visibility = View.VISIBLE

            val (scale, alpha) = interpolatePose(slotCoord, anchorSlot.toFloat(), lastSlot)
            val distFromHero = (slotCoord - anchorSlot).coerceIn(-1.5f, 3.0f)
            val heroProximity = (1f - abs(distFromHero)).coerceIn(0f, 1f)
            val tiltDeg = when {
                distFromHero < -0.05f -> LauncherMetrics.DEPTH_EDGE_TILT_DEG * (-distFromHero).coerceAtMost(1f)
                distFromHero > 0.05f -> -LauncherMetrics.DEPTH_EDGE_TILT_DEG * (distFromHero / 2.2f).coerceAtMost(1f)
                else -> 0f
            }

            if (child.cameraDistance != cachedCamDist) {
                child.cameraDistance = cachedCamDist
            }
            child.x = startX + (slotCoord * pitchX)
            child.y = centerY + (liftPx * heroProximity)
            child.scaleX = scale
            child.scaleY = scale
            child.rotationY = tiltDeg
            child.alpha = alpha
        }
    }

    // Smoothly computes scale and alpha from a continuous slot coordinate across the 5-cell window.
    private fun interpolatePose(slot: Float, anchor: Float, lastSlot: Float): Pair<Float, Float> {
        // Beyond far edges -> fade out gracefully.
        if (slot < 0f) {
            val t = (slot + 1f).coerceIn(0f, 1f)
            return (LauncherMetrics.SCALE_EDGE_SMALL * (0.85f + 0.15f * t)) to (LauncherMetrics.ALPHA_EDGE_SMALL * t)
        }
        if (slot > lastSlot) {
            val t = (1f - (slot - lastSlot)).coerceIn(0f, 1f)
            return (LauncherMetrics.SCALE_EDGE_SMALL * (0.85f + 0.15f * t)) to (LauncherMetrics.ALPHA_EDGE_SMALL * t)
        }
        // Left edge (0) -> Hero focus (anchor = 1).
        if (slot <= anchor) {
            val t = if (anchor > 0f) (slot / anchor).coerceIn(0f, 1f) else 1f
            val scale = lerp(LauncherMetrics.SCALE_EDGE_SMALL, LauncherMetrics.SCALE_HERO_FOCUS, t)
            val alpha = lerp(LauncherMetrics.ALPHA_EDGE_SMALL, LauncherMetrics.ALPHA_HERO_FOCUS, t)
            return scale to alpha
        }
        // Hero focus (1) -> first normal neighbor (2).
        val firstNormal = (anchor + 1f).coerceAtMost(lastSlot)
        if (slot <= firstNormal) {
            val t = if (firstNormal > anchor) ((slot - anchor) / (firstNormal - anchor)).coerceIn(0f, 1f) else 0f
            val scale = lerp(LauncherMetrics.SCALE_HERO_FOCUS, LauncherMetrics.SCALE_NEIGHBOR_NORMAL, t)
            val alpha = lerp(LauncherMetrics.ALPHA_HERO_FOCUS, LauncherMetrics.ALPHA_NEIGHBOR_NORMAL, t)
            return scale to alpha
        }
        // Normal middle slots -> right small peeking edge (lastSlot).
        val edgeStart = (lastSlot - 1f).coerceAtLeast(firstNormal)
        if (slot <= edgeStart) {
            return LauncherMetrics.SCALE_NEIGHBOR_NORMAL to LauncherMetrics.ALPHA_NEIGHBOR_NORMAL
        }
        val t = if (lastSlot > edgeStart) ((slot - edgeStart) / (lastSlot - edgeStart)).coerceIn(0f, 1f) else 1f
        val scale = lerp(LauncherMetrics.SCALE_NEIGHBOR_NORMAL, LauncherMetrics.SCALE_EDGE_SMALL, t)
        val alpha = lerp(LauncherMetrics.ALPHA_NEIGHBOR_NORMAL, LauncherMetrics.ALPHA_EDGE_SMALL, t)
        return scale to alpha
    }

    // Simple scalar linear interpolation helper.
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    // Cancels active scroll physics when detached from window.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        scroller.abortAnimation()
        glideAnimator?.cancel()
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
