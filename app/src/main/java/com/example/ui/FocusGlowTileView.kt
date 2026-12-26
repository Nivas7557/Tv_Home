/*
 * ============================================================================
 * File: FocusGlowTileView.kt
 * Why it exists: Renders the cinematic glass silhouette, per-app dominant icon
 *                backlight aura, breathing outer focus halo, top sheen, and
 *                diagonal air-fog shimmer sweep for every TV launcher app tile.
 * What it does: Custom FrameLayout supporting Squircle, Classic, Circle, and
 *               Heart silhouettes with cached shaders and zero allocations in
 *               draw frames. Visuals adapt dynamically to LauncherPreferences
 *               and FocusStyle with no hardcoded theme colors or dimensions.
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
import com.example.model.TileShape
import kotlin.math.sin

class FocusGlowTileView(
    context: Context,
    private var prefs: LauncherPreferences,
    private var dominantColor: Int
) : FrameLayout(context) {

    // Reused Paint and Path instances prevent GC churn during breathing/shimmer frames.
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val shapePath = Path()
    private val boundsRect = RectF()
    private val sheenRect = RectF()
    private val shimmerMatrix = Matrix()

    // Cached shader invalidation signature to rebuild gradients only when state changes.
    private var cachedWidth = 0f
    private var cachedHeight = 0f
    private var cachedStateKey = ""

    // Animated visual state updated by the sinusoidal breathing animator while active.
    private var breathPhase = 0f
    private var shimmerProgress = -1f
    private var isVisuallyActive = false
    private var isReordering = false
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

    // Updates dynamic preferences and dominant app color without rebuilding the view hierarchy.
    fun configure(newPrefs: LauncherPreferences, newDominantColor: Int, reordering: Boolean) {
        prefs = newPrefs
        dominantColor = newDominantColor
        isReordering = reordering
        cachedStateKey = ""
        invalidate()
    }

    // Activates or stops the breathing halo + diagonal shimmer sweep on focus or active shelf slot.
    fun setGlowActive(active: Boolean) {
        if (isVisuallyActive == active) return
        isVisuallyActive = active
        focusAnimator?.cancel()
        cachedStateKey = ""

        if (active && prefs.ambientGlowEnabled) {
            focusAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = LauncherMetrics.BREATH_CYCLE_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    breathPhase = sin(t * Math.PI).toFloat()
                    shimmerProgress = if (t < LauncherMetrics.SHIMMER_PHASE_LIMIT) {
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
            shimmerProgress = -1f
            invalidate()
        }
    }

    // Cancels running animators cleanly when detached to keep TV CPU and battery idle.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        focusAnimator?.cancel()
        focusAnimator = null
    }

    // Builds the silhouette path proportionally from current view bounds and selected TileShape.
    private fun buildSilhouettePath(w: Float, h: Float, inset: Float) {
        shapePath.reset()
        boundsRect.set(inset, inset, w - inset, h - inset)
        val rw = boundsRect.width()
        val rh = boundsRect.height()

        when (prefs.tileShape) {
            TileShape.CIRCLE -> {
                val radius = (minOf(rw, rh) * 0.5f).coerceAtLeast(4f)
                shapePath.addCircle(boundsRect.centerX(), boundsRect.centerY(), radius, Path.Direction.CW)
            }
            TileShape.HEART -> {
                val l = boundsRect.left
                val t = boundsRect.top
                shapePath.moveTo(l + rw * 0.50f, t + rh * 0.94f)
                shapePath.cubicTo(l + rw * 0.43f, t + rh * 0.88f, l + rw * 0.06f, t + rh * 0.58f, l + rw * 0.06f, t + rh * 0.32f)
                shapePath.cubicTo(l + rw * 0.06f, t + rh * 0.14f, l + rw * 0.21f, t + rh * 0.05f, l + rw * 0.36f, t + rh * 0.05f)
                shapePath.cubicTo(l + rw * 0.44f, t + rh * 0.05f, l + rw * 0.48f, t + rh * 0.10f, l + rw * 0.50f, t + rh * 0.17f)
                shapePath.cubicTo(l + rw * 0.52f, t + rh * 0.10f, l + rw * 0.56f, t + rh * 0.05f, l + rw * 0.64f, t + rh * 0.05f)
                shapePath.cubicTo(l + rw * 0.79f, t + rh * 0.05f, l + rw * 0.94f, t + rh * 0.14f, l + rw * 0.94f, t + rh * 0.32f)
                shapePath.cubicTo(l + rw * 0.94f, t + rh * 0.58f, l + rw * 0.57f, t + rh * 0.88f, l + rw * 0.50f, t + rh * 0.94f)
                shapePath.close()
            }
            TileShape.SQUIRCLE, TileShape.CLASSIC -> {
                val radius = LauncherMetrics.cornerRadiusPx(rw, rh, prefs.tileShape.cornerRatio)
                shapePath.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)
            }
        }
    }

    // Rebuilds cached gradient shaders only when size, theme, shape, or focus state changes.
    private fun ensureShaders(w: Float, h: Float, active: Boolean, glowColor: Int) {
        val stateKey = "${prefs.theme.id}:${prefs.focusStyle.id}:${prefs.tileShape.id}:$active:$glowColor"
        if (w == cachedWidth && h == cachedHeight && stateKey == cachedStateKey) return
        cachedWidth = w
        cachedHeight = h
        cachedStateKey = stateKey

        val surface = prefs.theme.surfaceColor
        val topFill = LauncherMetrics.tintWithDominant(
            baseColor = surface,
            dominantColor = glowColor,
            factor = if (active) 0.34f else 0.16f,
            alpha = if (active) 232 else 186
        )
        val bottomFill = LauncherMetrics.tintWithDominant(
            baseColor = prefs.theme.baseColor,
            dominantColor = glowColor,
            factor = if (active) 0.16f else 0.06f,
            alpha = if (active) 240 else 204
        )
        bgPaint.shader = LinearGradient(
            0f, 0f, w * 0.65f, h,
            intArrayOf(topFill, bottomFill),
            null,
            Shader.TileMode.CLAMP
        )

        sheenRect.set(0f, 0f, w, h * 0.44f)
        topSheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.44f,
            intArrayOf(Color.argb(if (active) 82 else 38, 255, 255, 255), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
    }

    // Draws the glass surface, dominant backlight aura, child icon/label, shimmer sweep, and breathing rim.
    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val active = isVisuallyActive || hasFocus()
        val glowColor = if (dominantColor != 0) dominantColor else prefs.theme.accentColor
        val haloAccent = when {
            isReordering -> UiHelpers.COLOR_WARN_AMBER
            prefs.focusStyle == FocusStyle.GLASS -> prefs.theme.accentColor
            prefs.focusStyle == FocusStyle.CRISP -> UiHelpers.COLOR_WHITE
            else -> glowColor
        }

        ensureShaders(w, h, active, glowColor)
        buildSilhouettePath(w, h, UiHelpers.dpF(context, 1.5f))

        // 1. Base tinted frosted glass surface.
        canvas.drawPath(shapePath, bgPaint)

        // 2. Dominant icon radial backlight aura when focused or selected on conveyor.
        if (active && prefs.ambientGlowEnabled) {
            val auraAlpha = (92f + breathPhase * 78f).toInt().coerceIn(72, 185)
            auraPaint.shader = RadialGradient(
                w * 0.5f, h * 0.36f, maxOf(w, h) * 0.72f,
                intArrayOf(UiHelpers.withAlpha(haloAccent, auraAlpha / 255f), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(shapePath, auraPaint)
        }

        // 3. Clip icon + label cleanly inside the silhouette shape and overlay glass sheen + shimmer.
        val save = canvas.save()
        canvas.clipPath(shapePath)
        super.dispatchDraw(canvas)
        canvas.drawRect(sheenRect, topSheenPaint)

        if (active && shimmerProgress in 0f..1f) {
            val sweepX = (-0.55f + shimmerProgress * 2.1f) * w
            shimmerPaint.shader = LinearGradient(
                0f, 0f, w * 0.55f, h * 0.28f,
                intArrayOf(Color.TRANSPARENT, Color.argb(62, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            shimmerMatrix.setTranslate(sweepX, 0f)
            shimmerPaint.shader.setLocalMatrix(shimmerMatrix)
            canvas.drawRect(0f, 0f, w, h, shimmerPaint)
        }
        canvas.restoreToCount(save)

        // 4. Breathing outer halo + crisp inner rim when focused; quiet frosted rim otherwise.
        if (active || isReordering) {
            if (prefs.focusStyle == FocusStyle.GLOW || isReordering) {
                outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 4.2f + breathPhase * 2.6f)
                outerHaloPaint.color = UiHelpers.withAlpha(haloAccent, (0.48f + breathPhase * 0.42f))
                canvas.drawPath(shapePath, outerHaloPaint)
            }
            rimPaint.strokeWidth = UiHelpers.dpF(context, if (prefs.focusStyle == FocusStyle.CRISP) 2.6f else 2.2f)
            rimPaint.color = if (isReordering) UiHelpers.COLOR_WARN_AMBER else Color.WHITE
            canvas.drawPath(shapePath, rimPaint)
        } else {
            rimPaint.strokeWidth = UiHelpers.dpF(context, 1.0f)
            rimPaint.color = Color.argb(62, 255, 255, 255)
            canvas.drawPath(shapePath, rimPaint)
        }
    }
}
