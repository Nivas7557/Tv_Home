/*
 * ============================================================================
 * File: ShelfDotIndicatorView.kt
 * Why it exists: Displays a sleek, fluid dot-to-pill progress indicator beside
 *                the hero app title (e.g., "—  •  •  •  •" shifting smoothly to
 *                "•  —  •  •  •" as focus moves across apps).
 * What it does: Pure Kotlin Canvas view with dynamic screen-proportional dot
 *               dimensions, smooth interpolated width morphing, ambient color
 *               blending, and a graceful sliding window for large app lists.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.abs

class ShelfDotIndicatorView(context: Context) : View(context) {

    // Dynamic metrics computed from current screen metrics (zero hardcoded raw pixels).
    private var dotDiameterPx = 0f
    private var activePillWidthPx = 0f
    private var dotGapPx = 0f
    private var maxVisibleDots = 9

    // Continuous position animated smoothly from previous index to target index.
    private var itemCount: Int = 0
    private var targetIndex: Int = 0
    private var animatedPos: Float = 0f
    private var activeColor: Int = UiHelpers.COLOR_WHITE
    private var inactiveColor: Int = 0x55FFFFFF

    private var posAnimator: ValueAnimator? = null
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        updateMetricsFromScreen()
    }

    // Recomputes dot, dash, and spacing dimensions dynamically from LauncherMetrics.
    fun updateMetricsFromScreen() {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val unit = (sm.heroTitleSizeSp * 0.145f).coerceIn(5.5f, 10.5f) * sm.density
        dotDiameterPx = unit
        activePillWidthPx = unit * 3.4f
        dotGapPx = unit * 1.15f
        maxVisibleDots = if (sm.isWide) 9 else 7
        requestLayout()
        invalidate()
    }

    // Sets total item count and animates (or snaps) the active dash smoothly to index.
    fun updateState(count: Int, activeIndex: Int, accentColor: Int, animate: Boolean = true) {
        val safeCount = count.coerceAtLeast(0)
        val safeIndex = if (safeCount > 0) activeIndex.coerceIn(0, safeCount - 1) else 0
        val countChanged = safeCount != itemCount
        itemCount = safeCount
        activeColor = UiHelpers.lerpColor(UiHelpers.COLOR_WHITE, accentColor, 0.35f)
        contentDescription = if (safeCount > 0) "${safeIndex + 1} / $safeCount" else ""

        if (countChanged) {
            requestLayout()
        }

        val indexChanged = safeIndex != targetIndex
        targetIndex = safeIndex

        if (!animate || safeCount <= 1 || (!indexChanged && abs(animatedPos - safeIndex) < 0.01f)) {
            posAnimator?.cancel()
            animatedPos = safeIndex.toFloat()
            invalidate()
            return
        }

        posAnimator?.cancel()
        val start = animatedPos.coerceIn(0f, (safeCount - 1).toFloat())
        val end = safeIndex.toFloat()
        posAnimator = ValueAnimator.ofFloat(start, end).apply {
            duration = LauncherMetrics.GLIDE_DURATION_MS + 40L
            interpolator = LauncherMetrics.GLIDE_EASE
            addUpdateListener { anim ->
                animatedPos = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val visible = itemCount.coerceAtMost(maxVisibleDots)
        val desiredW = if (visible <= 0) {
            0
        } else {
            val baseW = activePillWidthPx + ((visible - 1) * dotDiameterPx) + ((visible - 1) * dotGapPx)
            (baseW + dotDiameterPx * 1.4f).toInt()
        }
        val desiredH = (dotDiameterPx * 2.8f).toInt().coerceAtLeast(1)
        setMeasuredDimension(
            resolveSize(desiredW + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(desiredH + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (itemCount <= 0) return

        val visible = itemCount.coerceAtMost(maxVisibleDots)
        // Smooth sliding window so huge app lists never overflow past the title row.
        val windowStartF = if (itemCount <= maxVisibleDots) {
            0f
        } else {
            val half = (maxVisibleDots - 1) * 0.5f
            (animatedPos - half).coerceIn(0f, (itemCount - maxVisibleDots).toFloat())
        }
        val firstIndex = (windowStartF - 0.5f).toInt().coerceAtLeast(0)
        val lastIndex = (windowStartF + maxVisibleDots + 0.5f).toInt().coerceAtMost(itemCount - 1)

        // Pre-compute rendered widths using the exact same visibility and edgeFade rules.
        val drawStart = firstIndex.coerceAtLeast(0)
        val drawEnd = lastIndex.coerceAtMost(itemCount - 1)
        var totalW = 0f
        var drawnCount = 0
        for (idx in drawStart..drawEnd) {
            val posInWindow = idx - windowStartF
            if (posInWindow < -0.9f || posInWindow > maxVisibleDots - 0.1f) continue
            val edgeFade = when {
                itemCount <= maxVisibleDots -> 1f
                posInWindow < 0.6f && idx > 0 -> ((posInWindow + 0.9f) / 1.5f).coerceIn(0.25f, 1f)
                posInWindow > maxVisibleDots - 1.6f && idx < itemCount - 1 ->
                    (((maxVisibleDots - 0.1f) - posInWindow) / 1.5f).coerceIn(0.25f, 1f)
                else -> 1f
            }
            val focus = (1f - abs(animatedPos - idx)).coerceIn(0f, 1f)
            val w = (dotDiameterPx + (activePillWidthPx - dotDiameterPx) * focus) * edgeFade
            if (drawnCount > 0) totalW += dotGapPx * edgeFade
            totalW += w
            drawnCount++
        }

        val cy = height * 0.5f
        val radius = dotDiameterPx * 0.5f
        var x = (width - paddingRight - totalW).coerceAtLeast(paddingLeft.toFloat())

        // Draw each dot or smoothly morphed elongated dash.
        for (idx in drawStart..drawEnd) {
            val posInWindow = idx - windowStartF
            if (posInWindow < -0.9f || posInWindow > maxVisibleDots - 0.1f) continue

            // Fade & shrink edge dots slightly when the list overflows the visible window.
            val edgeFade = when {
                itemCount <= maxVisibleDots -> 1f
                posInWindow < 0.6f && idx > 0 -> ((posInWindow + 0.9f) / 1.5f).coerceIn(0.25f, 1f)
                posInWindow > maxVisibleDots - 1.6f && idx < itemCount - 1 ->
                    (((maxVisibleDots - 0.1f) - posInWindow) / 1.5f).coerceIn(0.25f, 1f)
                else -> 1f
            }

            val focus = (1f - abs(animatedPos - idx)).coerceIn(0f, 1f)
            val w = (dotDiameterPx + (activePillWidthPx - dotDiameterPx) * focus) * edgeFade
            val h = dotDiameterPx * (0.72f + 0.28f * edgeFade)

            rect.set(x, cy - h * 0.5f, x + w, cy + h * 0.5f)

            // Soft ambient halo beneath the active elongated pill.
            if (focus > 0.05f) {
                val pad = dotDiameterPx * 0.42f * focus
                glowPaint.color = UiHelpers.withAlpha(activeColor, 0.36f * focus * edgeFade)
                canvas.drawRoundRect(
                    rect.left - pad,
                    rect.top - pad,
                    rect.right + pad,
                    rect.bottom + pad,
                    radius + pad,
                    radius + pad,
                    glowPaint
                )
            }

            val baseColor = UiHelpers.lerpColor(inactiveColor, activeColor, focus)
            val alpha = (0.38f + 0.62f * focus) * edgeFade
            drawPaint.color = UiHelpers.withAlpha(baseColor, alpha)
            canvas.drawRoundRect(rect, h * 0.5f, h * 0.5f, drawPaint)

            x += w + dotGapPx * edgeFade
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        posAnimator?.cancel()
        posAnimator = null
    }
}
