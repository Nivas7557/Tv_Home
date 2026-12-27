/*
 * ============================================================================
 * File: SkyGlowView.kt
 * Why it exists: Renders the live clock-synced sky tint, focused app ambient
 *                radial glow, and soft readability vignette over the vector
 *                wallpaper without allocating heavy bitmaps.
 * What it does: Custom hardware-accelerated Canvas View that smoothly animates
 *               color changes whenever the user moves focus across TV app tiles.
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
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val secondaryGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Current and target ambient colors cross-faded via Paint alpha (zero per-frame Shader allocations).
    private var targetGlowColor: Int = 0xFF2DD4BF.toInt()
    private var baseTintColor: Int = 0xFF04070D.toInt()
    private var ambientGlowEnabled: Boolean = true
    private var skyIntensity: Float = 0.6f
    private var transitionFraction: Float = 1f
    private var lastHourBucket: Int = -1

    // Animator cross-fading between cached RadialGradients smoothly when switching focus.
    private var glowAnimator: ValueAnimator? = null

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

    // Smoothly cross-fades the dual-layer ambient radial glow to match the newly focused TV app.
    fun animateGlowTo(color: Int) {
        if (!ambientGlowEnabled || color == targetGlowColor) return
        targetGlowColor = color
        if (width <= 0 || height <= 0) return

        // Shift current active shader to fading slot and build target shader ONCE.
        prevGlowPaint.shader = glowPaint.shader
        prevSecondaryPaint.shader = secondaryGlowPaint.shader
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
    }

    // Rebuilds gradients whenever the viewport size changes (e.g. TV vs phone or rotation).
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
    }

    // Recomputes sky tint, ambient glow bloom, and bottom/top readability vignette.
    private fun rebuildShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        lastShaderW = w
        lastShaderH = h
        lastHourBucket = currentHourBucket()

        rebuildSkyShader(w, h)

        vignettePaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                0x66000000,
                Color.TRANSPARENT,
                0x52000000,
                0xB4000000.toInt()
            ),
            floatArrayOf(0f, 0.22f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )

        prevGlowPaint.shader = null
        prevSecondaryPaint.shader = null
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
        val topAlpha = (0.34f * skyIntensity).coerceIn(0f, 0.42f)
        skyPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                UiHelpers.withAlpha(timeColor, topAlpha),
                UiHelpers.withAlpha(baseTintColor, 0.25f),
                UiHelpers.withAlpha(baseTintColor, 0.68f)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    // Rebuilds primary hero-anchored radial glow plus softer upper-right harmonic bloom ONCE per target color.
    private fun rebuildGlowShaders(w: Int, h: Int, color: Int) {
        if (w <= 0 || h <= 0) return
        val strength = skyIntensity.coerceAtLeast(0.48f)
        glowPaint.shader = RadialGradient(
            w * 0.34f,
            h * 0.66f,
            maxOf(w, h) * 0.66f,
            intArrayOf(
                UiHelpers.withAlpha(color, 0.40f * strength),
                UiHelpers.withAlpha(color, 0.16f * strength),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP
        )
        secondaryGlowPaint.shader = RadialGradient(
            w * 0.78f,
            h * 0.22f,
            maxOf(w, h) * 0.56f,
            intArrayOf(
                UiHelpers.withAlpha(color, 0.18f * strength),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
    }

    // Draws sky wash, cross-faded focused app glow, and text-contrast vignette.
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (skyIntensity > 0.01f) {
            canvas.drawRect(0f, 0f, w, h, skyPaint)
        }
        if (ambientGlowEnabled) {
            val f = transitionFraction.coerceIn(0f, 1f)
            if (f < 1f && prevGlowPaint.shader != null) {
                val outAlpha = ((1f - f) * 255f).toInt().coerceIn(0, 255)
                if (outAlpha > 0) {
                    prevGlowPaint.alpha = outAlpha
                    prevSecondaryPaint.alpha = outAlpha
                    canvas.drawRect(0f, 0f, w, h, prevGlowPaint)
                    canvas.drawRect(0f, 0f, w, h, prevSecondaryPaint)
                }
            }
            val inAlpha = (f * 255f).toInt().coerceIn(0, 255)
            if (inAlpha > 0) {
                glowPaint.alpha = inAlpha
                secondaryGlowPaint.alpha = inAlpha
                canvas.drawRect(0f, 0f, w, h, glowPaint)
                canvas.drawRect(0f, 0f, w, h, secondaryGlowPaint)
            }
        }
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    // Cancels running color animation when detached to avoid leaks.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glowAnimator?.cancel()
        glowAnimator = null
    }
}
