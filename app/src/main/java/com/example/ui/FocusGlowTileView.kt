/*
 * ============================================================================
 * File: FocusGlowTileView.kt
 * Why it exists: Renders a sleek, classic rounded glass surface for each app
 *                tile with per-app dominant color backlight aura, breathing
 *                focus halo, top glass sheen, and diagonal air-fog shimmer.
 * What it does: Pure Kotlin FrameLayout with zero extra shape bloat and cached
 *               shaders so D-pad carousel gliding stays razor sharp at 60fps.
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

    // Reused paints and path avoid per-frame allocations during breathing shimmer.
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val clipPath = Path()
    private val boundsRect = RectF()
    private val sheenRect = RectF()
    private val shimmerMatrix = Matrix()

    private var cachedWidth = 0f
    private var cachedHeight = 0f
    private var cachedKey = ""

    private var breathPhase = 0f
    private var shimmerFraction = -1f
    private var isGlowActive = false
    private var isReordering = false
    private var animator: ValueAnimator? = null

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

    // Starts or stops the sinusoidal breathing focus halo and diagonal air-fog shimmer sweep.
    fun setGlowActive(active: Boolean) {
        if (isGlowActive == active) return
        isGlowActive = active
        animator?.cancel()
        cachedKey = ""

        if (active) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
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

    // Stops running animators immediately when detached to keep CPU idle.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    // Rebuilds cached gradient shaders only when bounds, theme, or active state change.
    private fun ensureShaders(w: Float, h: Float, active: Boolean, glowColor: Int) {
        val key = "${prefs.theme.id}:${prefs.focusStyle.id}:$active:$glowColor"
        if (w == cachedWidth && h == cachedHeight && key == cachedKey) return
        cachedWidth = w
        cachedHeight = h
        cachedKey = key

        val topFill = LauncherMetrics.tintWithDominant(
            baseColor = prefs.theme.surfaceColor,
            dominantColor = glowColor,
            factor = if (active) 0.34f else 0.14f,
            alpha = if (active) 232 else 172
        )
        val bottomFill = LauncherMetrics.tintWithDominant(
            baseColor = prefs.theme.baseColor,
            dominantColor = glowColor,
            factor = if (active) 0.16f else 0.05f,
            alpha = if (active) 242 else 198
        )
        bgPaint.shader = LinearGradient(0f, 0f, w * 0.65f, h, intArrayOf(topFill, bottomFill), null, Shader.TileMode.CLAMP)

        sheenRect.set(0f, 0f, w, h * 0.42f)
        sheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.42f,
            intArrayOf(Color.argb(if (active) 84 else 34, 255, 255, 255), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
    }

    // Draws frosted glass surface, dominant radial backlight, clipped icon, diagonal shimmer, and breathing border.
    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val active = isGlowActive || hasFocus()
        val glowColor = if (dominantColor != 0) dominantColor else prefs.theme.accentColor
        val accent = when {
            isReordering -> UiHelpers.COLOR_WARN_AMBER
            prefs.focusStyle == FocusStyle.GLASS -> prefs.theme.accentColor
            prefs.focusStyle == FocusStyle.CRISP -> UiHelpers.COLOR_WHITE
            else -> glowColor
        }

        val inset = UiHelpers.dpF(context, 1.5f)
        boundsRect.set(inset, inset, w - inset, h - inset)
        val radius = minOf(boundsRect.width(), boundsRect.height()) * LauncherMetrics.TILE_CORNER_RATIO
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)

        ensureShaders(w, h, active, glowColor)
        canvas.drawPath(clipPath, bgPaint)

        // Per-app dominant backlight aura behind the focused tile's icon.
        if (active && prefs.ambientGlowEnabled) {
            val auraAlpha = (90f + breathPhase * 80f) / 255f
            auraPaint.shader = RadialGradient(
                w * 0.5f, h * 0.42f, maxOf(w, h) * 0.72f,
                intArrayOf(UiHelpers.withAlpha(accent, auraAlpha), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(clipPath, auraPaint)
        }

        // Clip icon/banner neatly inside the rounded glass silhouette and render diagonal shimmer sweep.
        val save = canvas.save()
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.drawRect(sheenRect, sheenPaint)

        if (active && shimmerFraction in 0f..1f) {
            val sweepX = (-0.55f + shimmerFraction * 2.1f) * w
            shimmerPaint.shader = LinearGradient(
                0f, 0f, w * 0.52f, h * 0.28f,
                intArrayOf(Color.TRANSPARENT, Color.argb(66, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            shimmerMatrix.setTranslate(sweepX, 0f)
            shimmerPaint.shader.setLocalMatrix(shimmerMatrix)
            canvas.drawRect(0f, 0f, w, h, shimmerPaint)
        }
        canvas.restoreToCount(save)

        // Outer breathing glow halo + crisp inner white rim while focused; subtle rim otherwise.
        if (active || isReordering) {
            if ((prefs.focusStyle == FocusStyle.GLOW && prefs.ambientGlowEnabled) || isReordering) {
                outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 4.0f + breathPhase * 2.6f)
                outerHaloPaint.color = UiHelpers.withAlpha(accent, 0.44f + breathPhase * 0.42f)
                canvas.drawPath(clipPath, outerHaloPaint)
            }
            rimPaint.strokeWidth = UiHelpers.dpF(context, if (prefs.focusStyle == FocusStyle.CRISP) 2.5f else 2.2f)
            rimPaint.color = if (isReordering) UiHelpers.COLOR_WARN_AMBER else Color.WHITE
            canvas.drawPath(clipPath, rimPaint)
        } else {
            rimPaint.strokeWidth = UiHelpers.dpF(context, 1.0f)
            rimPaint.color = Color.argb(56, 255, 255, 255)
            canvas.drawPath(clipPath, rimPaint)
        }
    }
}
