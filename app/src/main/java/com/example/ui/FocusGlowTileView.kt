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
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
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
    private val focusedBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val floorGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusedSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val focusedRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val bloomRect = RectF()
    private val boundsRect = RectF()
    private val outerRect = RectF()
    private val sheenRect = RectF()
    private val bottomBounceRect = RectF()
    private val shimmerMatrix = Matrix()

    private var cachedWidth = 0f
    private var cachedHeight = 0f
    private var cachedKey = ""
    private var cachedRadius = 0f

    private var focusProgress = 0f
    private var breathPhase = 0f
    private var shimmerFraction = -1f
    private var isGlowActive = false
    private var isReordering = false
    private var isPaused = false
    private var pressScale = 1f

    private var breathAnimator: ValueAnimator? = null
    private var focusAnimator: ValueAnimator? = null

    // Hardware-clipped inner surface for banner/icon + tight specular edge gleams + diagonal shimmer.
    private val contentFrame: FrameLayout = object : FrameLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val p = focusProgress.coerceIn(0f, 1f)
            sheenPaint.alpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
            if (sheenPaint.alpha > 0) {
                canvas.drawRect(sheenRect, sheenPaint)
            }
            if (p > 0.01f) {
                focusedSheenPaint.alpha = (p * 255f).toInt().coerceIn(0, 255)
                canvas.drawRect(sheenRect, focusedSheenPaint)
            }
            bottomBouncePaint.alpha = (115 + 140 * p).toInt().coerceIn(0, 255)
            canvas.drawRect(bottomBounceRect, bottomBouncePaint)

            if (p > 0.4f && shimmerFraction in 0f..1f) {
                val sweepX = (-0.58f + shimmerFraction * 2.18f) * w
                shimmerPaint.alpha = (84f * p).toInt().coerceIn(0, 255)
                shimmerMatrix.setTranslate(sweepX, 0f)
                shimmerPaint.shader?.setLocalMatrix(shimmerMatrix)
                canvas.drawRect(0f, 0f, w, h, shimmerPaint)
            }
        }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        outlineProvider = null
        isFocusable = true
        isClickable = true
        isLongClickable = true

        contentFrame.apply {
            clipChildren = true
            clipToPadding = true
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val w = view.width
                    val h = view.height
                    if (w <= 0 || h <= 0) return
                    val inset = UiHelpers.dpF(context, 1.5f).toInt()
                    val radius = minOf(w - inset * 2, h - inset * 2) * LauncherMetrics.TILE_CORNER_RATIO
                    outline.setRoundRect(inset, inset, w - inset, h - inset, radius)
                }
            }
        }
        super.addView(
            contentFrame,
            -1,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
    }

    override fun addView(child: View?, index: Int, params: ViewGroup.LayoutParams?) {
        if (child === contentFrame) {
            super.addView(child, index, params)
        } else {
            contentFrame.addView(child, index, params)
        }
    }

    // Updates theme, focus style, dominant color, or reorder highlight dynamically.
    fun configure(newPrefs: LauncherPreferences, newColor: Int, reordering: Boolean) {
        if (prefs.theme == newPrefs.theme &&
            prefs.focusStyle == newPrefs.focusStyle &&
            prefs.ambientGlowEnabled == newPrefs.ambientGlowEnabled &&
            dominantColor == newColor &&
            isReordering == reordering
        ) {
            return
        }
        prefs = newPrefs
        dominantColor = newColor
        isReordering = reordering
        cachedKey = ""
        invalidate()
        contentFrame.invalidate()
    }

    // Pauses or resumes idle breathing animation when overlays cover the shelf or Activity pauses.
    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        isPaused = paused
        if (paused) {
            breathAnimator?.cancel()
            breathAnimator = null
            breathPhase = 0f
            shimmerFraction = -1f
            invalidate()
            contentFrame.invalidate()
        } else if (isGlowActive && isAttachedToWindow && windowVisibility == VISIBLE) {
            startBreathingLoop()
        }
    }

    // Applies subtle tactile press-in bounce on OK/tap interaction.
    override fun setPressed(pressed: Boolean) {
        val changed = isPressed != pressed
        super.setPressed(pressed)
        if (!changed) return
        val target = if (pressed) 0.94f else 1f
        pressScale = target
        val base = if (isGlowActive || hasFocus()) LauncherMetrics.INNER_PARALLAX_SCALE else 1f
        for (i in 0 until contentFrame.childCount) {
            val child = contentFrame.getChildAt(i)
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
                for (i in 0 until contentFrame.childCount) {
                    val c = contentFrame.getChildAt(i)
                    c.scaleX = innerScale
                    c.scaleY = innerScale
                }
                invalidate()
                contentFrame.invalidate()
            }
            start()
        }

        // Sinusoidal breathing halo & diagonal shimmer sweep while active and visible.
        breathAnimator?.cancel()
        breathAnimator = null
        if (active && !isPaused && isAttachedToWindow && windowVisibility == VISIBLE) {
            startBreathingLoop()
        } else {
            breathPhase = 0f
            shimmerFraction = -1f
            invalidate()
            contentFrame.invalidate()
        }
    }

    private fun startBreathingLoop() {
        breathAnimator?.cancel()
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
                if (shimmerFraction >= 0f || focusProgress > 0.4f) {
                    contentFrame.invalidate()
                }
            }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        contentFrame.invalidateOutline()
        // Keep proportional inner icon and radial halo aligned if visibleSlots changed dynamically.
        for (i in 0 until contentFrame.childCount) {
            val child = contentFrame.getChildAt(i)
            when (child.tag) {
                "tile_halo" -> {
                    val lp = child.layoutParams as? LayoutParams ?: continue
                    if (lp.width != h || lp.height != h) {
                        lp.width = h
                        lp.height = h
                        child.layoutParams = lp
                    }
                }
                "tile_icon" -> {
                    val iconPx = (h * 0.56f).toInt().coerceAtLeast(1)
                    val lp = child.layoutParams as? LayoutParams ?: continue
                    if (lp.width != iconPx || lp.height != iconPx) {
                        lp.width = iconPx
                        lp.height = iconPx
                        child.layoutParams = lp
                    }
                }
            }
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            breathAnimator?.cancel()
            breathAnimator = null
        } else if (isGlowActive && !isPaused && breathAnimator == null) {
            startBreathingLoop()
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

    // Rebuilds cached gradient shaders ONLY when dimensions, theme, style, or color change (never per-frame).
    private fun ensureShaders(w: Float, h: Float, glowColor: Int, accent: Int) {
        val key = "${prefs.theme.id}:${prefs.focusStyle.id}:$glowColor:$accent"
        if (w == cachedWidth && h == cachedHeight && key == cachedKey) return
        cachedWidth = w
        cachedHeight = h
        cachedKey = key

        val inset = UiHelpers.dpF(context, 1.5f)
        boundsRect.set(inset, inset, w - inset, h - inset)
        outerRect.set(inset - 0.8f, inset - 0.8f, w - inset + 0.8f, h - inset + 0.8f)
        cachedRadius = minOf(boundsRect.width(), boundsRect.height()) * LauncherMetrics.TILE_CORNER_RATIO

        // Crystal-clear optical glass center (very low opacity so background gleams cleanly, zero milky frost).
        val normalEdge = LauncherMetrics.tintWithDominant(0x18FFFFFF, glowColor, 0.28f, 44)
        val normalMid = LauncherMetrics.tintWithDominant(0x08FFFFFF, glowColor, 0.16f, 12)
        bgPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(normalEdge, normalMid, normalEdge), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)

        val focusEdge = LauncherMetrics.tintWithDominant(0x28FFFFFF, glowColor, 0.45f, 92)
        val focusMid = LauncherMetrics.tintWithDominant(0x14FFFFFF, glowColor, 0.30f, 34)
        focusedBgPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(focusEdge, focusMid, focusEdge), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)

        // Sharp upper specular crescent ONLY in top 26% + thin lower bounce gleam in bottom 16%.
        sheenRect.set(0f, 0f, w, h * 0.28f)
        sheenPaint.shader = LinearGradient(
            0f, 0f, w * 0.16f, h * 0.28f,
            intArrayOf(Color.argb(96, 255, 255, 255), Color.argb(24, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        focusedSheenPaint.shader = LinearGradient(
            0f, 0f, w * 0.16f, h * 0.28f,
            intArrayOf(Color.argb(148, 255, 255, 255), Color.argb(42, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        bottomBounceRect.set(0f, h * 0.82f, w, h)
        bottomBouncePaint.shader = LinearGradient(
            0f, h * 0.82f, 0f, h,
            intArrayOf(Color.TRANSPARENT, Color.argb(64, 255, 255, 255)),
            null,
            Shader.TileMode.CLAMP
        )

        outerShadowPaint.strokeWidth = UiHelpers.dpF(context, 1.0f)
        outerShadowPaint.color = 0x58000000

        // Multi-stop diagonal crystal bevel rim shaders (intense TL & BR specular arcs, clear side edges).
        rimPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                Color.argb(245, 255, 255, 255),
                Color.argb(58, 255, 255, 255),
                Color.argb(38, 255, 255, 255),
                Color.argb(215, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.34f, 0.66f, 1f),
            Shader.TileMode.CLAMP
        )
        val focusRimAccent = if (isReordering) UiHelpers.COLOR_WARN_AMBER else Color.WHITE
        focusedRimPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                Color.WHITE,
                UiHelpers.withAlpha(focusRimAccent, 0.78f),
                Color.WHITE
            ),
            floatArrayOf(0f, 0.5f, 1f),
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

    // Draws outer ambient floor aura, 3-layer soft bloom, crystal clear glass surface, hardware-clipped children, and bevel rim.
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
        val radius = cachedRadius

        // 1. Soft grounded ambient reflection / glow bloom beneath & behind the tile (unclipped).
        if (showFocused && prefs.ambientGlowEnabled && prefs.focusStyle != FocusStyle.CRISP) {
            val floorAlpha = ((0.30f + breathPhase * 0.16f) * p).coerceIn(0f, 0.52f)
            floorGlowPaint.alpha = (floorAlpha * 255f).toInt()
            val expandX = w * 0.18f * p
            val expandY = h * 0.24f * p
            bloomRect.set(-expandX, -expandY * 0.45f, w + expandX, h + expandY)
            canvas.drawOval(bloomRect, floorGlowPaint)
        }

        // 2. Multi-layer soft outer backlight bloom using hardware-friendly drawRoundRect.
        if (showFocused && ((prefs.focusStyle == FocusStyle.GLOW && prefs.ambientGlowEnabled) || isReordering)) {
            val intensity = if (isReordering) 1f else p
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 14f + breathPhase * 6f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.11f + breathPhase * 0.08f) * intensity)
            canvas.drawRoundRect(boundsRect, radius, radius, outerHaloPaint)
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 7.5f + breathPhase * 3.5f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.24f + breathPhase * 0.16f) * intensity)
            canvas.drawRoundRect(boundsRect, radius, radius, outerHaloPaint)
            outerHaloPaint.strokeWidth = UiHelpers.dpF(context, 3.6f + breathPhase * 1.8f)
            outerHaloPaint.color = UiHelpers.withAlpha(accent, (0.48f + breathPhase * 0.34f) * intensity)
            canvas.drawRoundRect(boundsRect, radius, radius, outerHaloPaint)
        }

        // 3. Base optical crystal-clear glass surface cross-faded cleanly by paint alpha (zero shader rebuilds).
        bgPaint.alpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
        if (bgPaint.alpha > 0) {
            canvas.drawRoundRect(boundsRect, radius, radius, bgPaint)
        }
        if (p > 0.01f) {
            focusedBgPaint.alpha = (p * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(boundsRect, radius, radius, focusedBgPaint)
        }

        // 4. Per-app dominant backlight aura behind the focused tile's icon/banner.
        if (p > 0.05f && prefs.ambientGlowEnabled) {
            val auraAlpha = ((0.22f + breathPhase * 0.22f) * p).coerceIn(0f, 0.50f)
            auraPaint.alpha = (auraAlpha * 255f).toInt()
            canvas.drawRoundRect(boundsRect, radius, radius, auraPaint)
        }

        // 5. Hardware Outline-clipped children (banner/icon) + tight specular gleams + shimmer.
        super.dispatchDraw(canvas)

        // 6. Outer refractive shadow hairline + diagonal crystal specular bevel rim.
        canvas.drawRoundRect(outerRect, radius, radius, outerShadowPaint)
        val focusWeight = if (isReordering) 1f else p
        rimPaint.strokeWidth = UiHelpers.dpF(context, 1.45f)
        rimPaint.alpha = ((1f - focusWeight) * 245f).toInt().coerceIn(0, 255)
        if (rimPaint.alpha > 0) {
            canvas.drawRoundRect(boundsRect, radius, radius, rimPaint)
        }
        if (focusWeight > 0.01f) {
            focusedRimPaint.strokeWidth = UiHelpers.dpF(context, if (prefs.focusStyle == FocusStyle.CRISP) 2.8f else 2.4f)
            focusedRimPaint.alpha = (focusWeight * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(boundsRect, radius, radius, focusedRimPaint)
        }
    }
}
