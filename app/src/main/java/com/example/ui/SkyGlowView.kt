/*
 * ============================================================================
 * File: SkyGlowView.kt
 * Why it exists: Renders the live clock-synced sky tint, focused app ambient
 *                radial glow, floor caustic dispersion, and soft readability
 *                vignette over the vector wallpaper without allocating heavy bitmaps.
 * What it does: Custom hardware-accelerated Canvas View with multi-harmonic
 *               ambient caustics and subtle breathing radiance.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import java.util.Calendar

class SkyGlowView(context: Context) : View(context) {

    // Paint objects reused across frames to guarantee zero GC allocations during draw.
    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val prevGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val prevSecondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val prevFloorCausticPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val secondaryGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val floorCausticPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Current and target ambient colors cross-faded via Paint alpha (zero per-frame Shader allocations).
    private var targetGlowColor: Int = 0xFF2DD4BF.toInt()
    private var baseTintColor: Int = 0xFF04070D.toInt()
    private var ambientGlowEnabled: Boolean = true
    private var skyIntensity: Float = 0.6f
    private var transitionFraction: Float = 1f
    private var breathPhase: Float = 0f
    private var lastHourBucket: Int = -1

    // Animators: cross-fades colors on focus change and maintains subtle breathing ambient radiance.
    private var glowAnimator: ValueAnimator? = null
    private var breathAnimator: ValueAnimator? = null

    private var lastShaderW: Int = 0
    private var lastShaderH: Int = 0

    // Updates theme base tint, ambient glow toggle, and dynamic sky intensity without redundant rebuilds.
    fun configure(baseColor: Int, glowEnabled: Boolean, intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        val bucket = currentHourBucket()
        if (baseTintColor == baseColor &&
            ambientGlowEnabled == glowEnabled &&
            skyIntensity == clamped &&
            lastHourBucket == bucket &&
            lastShaderW == width &&
            lastShaderH == height
        ) {
            return
        }
        baseTintColor = baseColor
        ambientGlowEnabled = glowEnabled
        skyIntensity = clamped
        lastHourBucket = bucket
        rebuildShaders(width, height)
        updateBreathingState()
        invalidate()
    }

    // Rebuilds only the atmospheric sky tint if the local hour crossed into a new time-of-day window.
    fun refreshTimeOfDayIfNeeded() {
        val bucket = currentHourBucket()
        if (bucket != lastHourBucket && width > 0 && height > 0) {
            lastHourBucket = bucket
            rebuildSkyShader(width, height)
            invalidate()
        }
    }

    private fun currentHourBucket(): Int {
        return when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..8 -> 0
            in 9..16 -> 1
            in 17..20 -> 2
            else -> 3
        }
    }

    // Smoothly cross-fades the ambient radial glow and floor caustic to match the newly focused TV app.
    fun animateGlowTo(color: Int) {
        if (!ambientGlowEnabled || color == targetGlowColor) return
        targetGlowColor = color
        if (width <= 0 || height <= 0) return

        // Shift current active shaders to fading slots and build target shaders ONCE.
        prevGlowPaint.shader = glowPaint.shader
        prevSecondaryPaint.shader = secondaryGlowPaint.shader
        prevFloorCausticPaint.shader = floorCausticPaint.shader
        rebuildGlowShaders(width, height, color)

        glowAnimator?.cancel()
        transitionFraction = 0f
        glowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = LauncherMetrics.SKY_GLOW_TRANSITION_MS
            interpolator = LauncherMetrics.GLIDE_EASE
            addUpdateListener { anim ->
                transitionFraction = (anim.animatedValue as Float).coerceIn(0f, 1f)
                invalidate()
            }
            start()
        }
        updateBreathingState()
    }

    // Starts or stops organic background ambient breathing loop based on visibility and glow state.
    private fun updateBreathingState() {
        if (ambientGlowEnabled && isAttachedToWindow && windowVisibility == VISIBLE) {
            if (breathAnimator == null) {
                breathAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 3600L
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    interpolator = LauncherMetrics.GLIDE_EASE
                    addUpdateListener { anim ->
                        breathPhase = anim.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            breathAnimator?.cancel()
            breathAnimator = null
            breathPhase = 0f
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateBreathingState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateBreathingState()
    }

    // Rebuilds gradients whenever the viewport size changes (e.g. TV vs phone or rotation).
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
        updateBreathingState()
    }

    // Recomputes sky tint, ambient glow bloom, floor caustic, and bottom/top readability vignette.
    private fun rebuildShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        lastShaderW = w
        lastShaderH = h
        lastHourBucket = currentHourBucket()

        rebuildSkyShader(w, h)

        vignettePaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                0x30000000,
                Color.TRANSPARENT,
                0x20000000,
                0x68000000
            ),
            floatArrayOf(0f, 0.22f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )

        prevGlowPaint.shader = null
        prevSecondaryPaint.shader = null
        prevFloorCausticPaint.shader = null
        transitionFraction = 1f
        rebuildGlowShaders(w, h, targetGlowColor)
    }

    private fun rebuildSkyShader(w: Int, h: Int) {
        val timeColor = when (lastHourBucket) {
            0 -> 0xFFFB923C.toInt()    // Dawn amber
            1 -> 0xFF38BDF8.toInt()    // Crisp daylight sky
            2 -> 0xFFF43F5E.toInt()    // Sunset rose-violet
            else -> 0xFF1E3A8A.toInt() // Deep midnight indigo
        }
        val topAlpha = (0.36f * skyIntensity).coerceIn(0f, 0.44f)
        skyPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                UiHelpers.withAlpha(timeColor, topAlpha),
                UiHelpers.withAlpha(baseTintColor, 0.14f),
                UiHelpers.withAlpha(baseTintColor, 0.38f)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    // Rebuilds multi-harmonic radial glow + wide floor caustic dispersion ONCE per target color.
    private fun rebuildGlowShaders(w: Int, h: Int, color: Int) {
        if (w <= 0 || h <= 0) return
        val strength = skyIntensity.coerceAtLeast(0.48f)

        // Primary stage backlight centered directly behind the active hero carousel slot.
        glowPaint.shader = RadialGradient(
            w * 0.36f,
            h * 0.65f,
            maxOf(w, h) * 0.72f,
            intArrayOf(
                UiHelpers.withAlpha(color, 0.54f * strength),
                UiHelpers.withAlpha(color, 0.26f * strength),
                UiHelpers.withAlpha(color, 0.08f * strength),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.32f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )

        // Upper harmonic atmospheric dispersion balancing top-right corner.
        secondaryGlowPaint.shader = RadialGradient(
            w * 0.78f,
            h * 0.22f,
            maxOf(w, h) * 0.60f,
            intArrayOf(
                UiHelpers.withAlpha(color, 0.22f * strength),
                UiHelpers.withAlpha(color, 0.06f * strength),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP
        )

        // Horizontal floor caustic dispersion giving crystal-clear glass tiles an illuminated stage.
        val floorStart = h * 0.50f
        floorCausticPaint.shader = LinearGradient(
            0f, floorStart, 0f, h.toFloat(),
            intArrayOf(
                Color.TRANSPARENT,
                UiHelpers.withAlpha(color, 0.24f * strength),
                UiHelpers.withAlpha(color, 0.38f * strength),
                UiHelpers.withAlpha(color, 0.12f * strength)
            ),
            floatArrayOf(0f, 0.40f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    // Draws sky wash, cross-faded focused app glow, floor caustics, and text-contrast vignette.
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (skyIntensity > 0.01f) {
            canvas.drawRect(0f, 0f, w, h, skyPaint)
        }
        if (ambientGlowEnabled) {
            val breathMod = 0.88f + breathPhase * 0.20f
            val f = transitionFraction.coerceIn(0f, 1f)
            if (f < 1f && prevGlowPaint.shader != null) {
                val outAlpha = ((1f - f) * 255f * breathMod).toInt().coerceIn(0, 255)
                if (outAlpha > 0) {
                    prevGlowPaint.alpha = outAlpha
                    prevSecondaryPaint.alpha = (outAlpha * 0.85f).toInt()
                    prevFloorCausticPaint.alpha = outAlpha
                    canvas.drawRect(0f, 0f, w, h, prevGlowPaint)
                    canvas.drawRect(0f, 0f, w, h, prevSecondaryPaint)
                    canvas.drawRect(0f, 0f, w, h, prevFloorCausticPaint)
                }
            }
            val inAlpha = (f * 255f * breathMod).toInt().coerceIn(0, 255)
            if (inAlpha > 0) {
                glowPaint.alpha = inAlpha
                secondaryGlowPaint.alpha = (inAlpha * 0.85f).toInt()
                floorCausticPaint.alpha = inAlpha
                canvas.drawRect(0f, 0f, w, h, glowPaint)
                canvas.drawRect(0f, 0f, w, h, secondaryGlowPaint)
                canvas.drawRect(0f, 0f, w, h, floorCausticPaint)
            }
        }
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    // Cancels running animators when detached to avoid leaks.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glowAnimator?.cancel()
        glowAnimator = null
        breathAnimator?.cancel()
        breathAnimator = null
    }
}
