/*
 * ============================================================================
 * File: FocusGlowTileView.kt
 * Why it exists: Renders a deeply interactive rounded glass surface for each
 *                app tile with smooth focus progress interpolation, layered
 *                ambient outer bloom, floor reflection aura, inner parallax
 *                zoom, breathing halo, top sheen, and diagonal air-fog shimmer.
 * What it does: Pure Kotlin FrameLayout with zero external dependencies and
 *               cached shaders so D-pad carousel depth motion runs at 60fps.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import kotlin.math.sin

class FocusGlowTileView(
    context: Context,
    private var prefs: LauncherPreferences,
    private var dominantColor: Int
) : FrameLayout(context) {

    // Reused paints and geometry avoid per-frame allocations during breathing shimmer & glow transitions.
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val floorGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val clipPath = Path()
    private val bloomRect = RectF()
    private val boundsRect = RectF()
    private val sheenRect = RectF()
    private val shimmerMatrix = Matrix()

    private var cachedWidth = 0f
    private var cachedHeight = 0f
    private var cachedKey = ""

    private var focusProgress = 0f
    private var breathPhase = 0f
    private var shimmerFraction = -1f
    private var isGlowActive = false
    private var isReordering = false
    private var pressScale = 1f

    private var breathAnimator: ValueAnimator? = null
    private var focusAnimator: ValueAnimator? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        outlineProvider = null
        isFocusable = true
        isClickable = true
        isLongClickable = true
    }

    // Updates theme, focus style, dominant color, or reorder highlight dynamically.
    fun configure(newPrefs: LauncherPreferences, newColor: Int, reordering: Boolean) {
        prefs = newPrefs
        dominantColor = newColor
        isReordering = reordering
        cachedKey = ""
        invalidate()
    }

    // Applies subtle tactile press-in bounce on OK/tap interaction.
    override fun setPressed(pressed: Boolean) {
        val changed = isPressed != pressed
        super.setPressed(pressed)
        if (!changed) return
        val target = if (pressed) 0.94f else 1f
        pressScale = target
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val base = if (isGlowActive || hasFocus()) LauncherMetrics.INNER_PARALLAX_SCALE else 1f
            child.animate()
                .scaleX(base * target)
                .scaleY(base * target)
                .setDuration(if (pressed) LauncherMetrics.PRESS_DOWN_MS else LauncherMetrics.PRESS_UP_MS)
                .setInterpolator(if (pressed) LauncherMetrics.GLIDE_EASE else LauncherMetrics.SPRING_EASE)
                .start()
        }
        invalidate()
    }

    // Smoothly interpolates focus glow, outer bloom, inner parallax zoom, and breathing shimmer.
    fun setGlowActive(active: Boolean) {
        if (isGlowActive == active) return
        isGlowActive = active
        cachedKey = ""

        // Smooth 0f <-> 1f focus depth transition so D-pad stops never snap harshly.
        focusAnimator?.cancel()
        val startP = focusProgress
        val endP = if (active) 1f else 0f
        focusAnimator = ValueAnimator.ofFloat(startP, endP).apply {
            duration = LauncherMetrics.FOCUS_TRANSITION_MS
            interpolator = if (active) LauncherMetrics.SPRING_EASE else LauncherMetrics.GLIDE_EASE
            addUpdateListener { anim ->
                focusProgress = (anim.animatedValue as Float).coerceIn(0f, 1.25f)
                val innerScale = (1f + (LauncherMetrics.INNER_PARALLAX_SCALE - 1f) * focusProgress.coerceIn(0f, 1f)) * pressScale
                for (i in 0 until childCount) {
                    val c = getChildAt(i)
                    c.scaleX = innerScale
                    c.scaleY = innerScale
                }
                invalidate()
            }
            start()
        }

        // Sinusoidal breathing halo & diagonal shimmer sweep while active.
        breathAnimator?.cancel()
        if (active) {
            breathAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = LauncherMetrics.BREATH_CYCLE_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    breathPhase = sin(t * Math.PI).toFloat()
                    shimmerFraction = if (t < LauncherMetrics.SHIMMER_PHASE_LIMIT) {
                        t / LauncherMetrics.SHIMMER_PHASE_LIMIT
                    } else {
                        -1f
                    }
                    invalidate()
                }
                start()
            }
        } else {
            breathPhase = 0f
            shimmerFraction = -1f
            invalidate()
        }
    }

    // Stops running animators immediately when detached to keep TV CPU idle.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        breathAnimator?.cancel()
        breathAnimator = null
        focusAnimator?.cancel()
        focusAnimator = null
    }

    // Rebuilds cached gradient shaders only when bounds, theme, or focus tint key change.
    private fun ensureShaders(w: Float, h: Float, glowColor: Int, accent: Int) {
        val activeBucket = (focusProgress * 10f).toInt()
        val key = "${prefs.theme.id}:${prefs.focusStyle.id}:$activeBucket:$glowColor:$accent"
        if (w == cachedWidth && h == cachedHeight && key == cachedKey) return
        cachedWidth = w
        cachedHeight = h
        cachedKey = key

        val p = focusProgress.coerceIn(0f, 1f)
        val topFill = LauncherMetrics.tintWithDominant(
            baseColor = prefs.theme.surfaceColor,
            dominantColor = glowColor,
            factor = 0.14f + 0.24f * p,
            alpha = (172 + 64 * p).toInt()
        )
        val bottomFill = LauncherMetrics.tintWithDominant(
            baseColor = prefs.theme.baseColor,
            dominantColor = glowColor,
            factor = 0.05f + 0.14f * p,
            alpha = (198 + 48 * p).toInt()
        )
        bgPaint.shader = LinearGradient(0f, 0f, w * 0.65f, h, intArrayOf(topFill, bottomFill), null, Shader.TileMode.CLAMP)

        sheenRect.set(0f, 0f, w, h * 0.44f)
        sheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.44f,
            intArrayOf(Color.argb((30 + 62 * p).toInt(), 255, 255, 255), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )

        // Cached glow/aura/shimmer shaders avoid per-frame GC allocations during 60/120fps breathing.
        floorGlowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.92f, maxOf(w, h) * 0.72f,
            intArrayOf(accent, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        auraPaint.shader = RadialGradient(
            w * 0.5f, h * 0.38f, maxOf(w, h) * 0.78f,
            intArrayOf(accent, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        shimmerPaint.shader = LinearGradient(
            0f, 0f, w * 0.48f, h * 0.32f,
            intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
    }

    // Draws outer ambient floor aura, 3-layer soft bloom, glass surface, clipped content + parallax, shimmer, and crisp rim.
    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val p = (if (hasFocus() && focusProgress < 0.05f) 1f else focusProgress).coerceIn(0f, 1f)
        val showFocused = p > 0.02f || isReordering
        val glowColor = if (dominantColor != 0) dominantColor else prefs.theme.accentColor
        val accent = when {
            isReordering -> UiHelpers.COLOR_WARN_AMBER
            prefs.focusStyle == FocusStyle.GLASS -> prefs.theme.accentColor
            prefs.focusStyle == FocusStyle.CRISP -> UiHelpers.COLOR_WHITE
            else -> glowColor
        }

        ensureShaders(w, h, glowColor, accent)

        val inset = UiHelpers.dpF(context, 1.5f)
        boundsRect.set(inset, inset, w - inset, h - inset)
        val radius = minOf(boundsRect.width(), boundsRect.height()) * LauncherMetrics.TILE_CORNER_RATIO
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)

        // 1. Soft grounded ambient reflection / glow bloom beneath & behind the tile (unclipped).
        if (showFocused && prefs.ambientGlowEnabled && prefs.focusStyle != FocusStyle.CRISP) {
            val floorAlpha = ((0.30f + breathPhase * 0.16f) * p).coerceIn(0f, 0.52f)
            floorGlowPaint.alpha = (floorAlpha * 255f).toInt()
            val expandX = w * 0.18f * p
            val expandY = h * 0.24f * p
            bloomRect.set(-expandX, -expandY * 0.45f, w + expandX, h + expandY)
            canvas.drawOval(bloomRect, floorGlowPaint)
        }

        // 2. Multi-layer soft outer backlight bloom strokes simulating real TV halo diffusion.
        if (showFocused && ((prefs.focusStyle == FocusStyle.GLOW && prefs.ambientGlowEnabled) || isReordering)) {
            val intensity = if (isReordering) 1f else p
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 14f + breathPhase * 6f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.11f + breathPhase * 0.08f) * intensity)
            canvas.drawPath(clipPath, outerHaloPaint)
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 7.5f + breathPhase * 3.5f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.24f + breathPhase * 0.16f) * intensity)
            canvas.drawPath(clipPath, outerHaloPaint)
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 3.6f + breathPhase * 1.8f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.48f + breathPhase * 0.34f) * intensity)
            canvas.drawPath(clipPath, outerHaloPaint)
        }

        // 3. Base glass surface gradient.
        canvas.drawPath(clipPath, bgPaint)

        // 4. Per-app dominant backlight aura behind the focused tile's icon/banner.
        if (p > 0.05f && prefs.ambientGlowEnabled) {
            val auraAlpha = ((0.28f + breathPhase * 0.26f) * p).coerceIn(0f, 0.62f)
            auraPaint.alpha = (auraAlpha * 255f).toInt()
            canvas.drawPath(clipPath, auraPaint)
        }

        // 5. Clipped child content (16:9 banner or icon), top glass sheen, and diagonal air-fog shimmer sweep.
        val save = canvas.save()
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.drawRect(sheenRect, sheenPaint)

        if (p > 0.4f && shimmerFraction in 0f..1f) {
            val sweepX = (-0.58f + shimmerFraction * 2.18f) * w
            shimmerPaint.alpha = (74f * p).toInt().coerceIn(0, 255)
            shimmerMatrix.setTranslate(sweepX, 0f)
            shimmerPaint.shader?.setLocalMatrix(shimmerMatrix)
            canvas.drawRect(0f, 0f, w, h, shimmerPaint)
        }
        canvas.restoreToCount(save)

        // 6. Crisp top specular rim border transitioning smoothly from subtle glass to focused white/amber.
        if (showFocused) {
            rimPaint.strokeWidth = UiHelpers.dpF(context, if (prefs.focusStyle == FocusStyle.CRISP) 2.8f else 2.2f)
            val rimColor = if (isReordering) UiHelpers.COLOR_WARN_AMBER else Color.WHITE
            rimPaint.color = UiHelpers.lerpColor(Color.argb(56, 255, 255, 255), rimColor, if (isReordering) 1f else p)
            canvas.drawPath(clipPath, rimPaint)
        } else {
            rimPaint.strokeWidth = UiHelpers.dpF(context, 1.0f)
            rimPaint.color = Color.argb(56, 255, 255, 255)
            canvas.drawPath(clipPath, rimPaint)
        }
    }
}
