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
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val secondaryGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Current ambient color smoothly interpolated toward targetAmbientColor.
    private var currentGlowColor: Int = 0xFF2DD4BF.toInt()
    private var targetGlowColor: Int = 0xFF2DD4BF.toInt()
    private var baseTintColor: Int = 0xFF04070D.toInt()
    private var ambientGlowEnabled: Boolean = true
    private var skyIntensity: Float = 0.6f

    // Animator interpolating the glow smoothly over ~480ms when switching focus.
    private var glowAnimator: ValueAnimator? = null

    private var lastShaderW: Int = 0
    private var lastShaderH: Int = 0

    // Updates theme base tint, ambient glow toggle, and dynamic sky intensity without redundant rebuilds.
    fun configure(baseColor: Int, glowEnabled: Boolean, intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        if (baseTintColor == baseColor && ambientGlowEnabled == glowEnabled && skyIntensity == clamped && lastShaderW == width && lastShaderH == height) {
            return
        }
        baseTintColor = baseColor
        ambientGlowEnabled = glowEnabled
        skyIntensity = clamped
        rebuildShaders(width, height)
        invalidate()
    }

    // Smoothly transitions the dual-layer ambient radial glow to match the newly focused TV app.
    fun animateGlowTo(color: Int) {
        if (!ambientGlowEnabled || color == targetGlowColor) return
        val start = currentGlowColor
        targetGlowColor = color
        glowAnimator?.cancel()
        glowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = LauncherMetrics.SKY_GLOW_TRANSITION_MS
            interpolator = LauncherMetrics.GLIDE_EASE
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val nextColor = UiHelpers.lerpColor(start, color, f)
                if (nextColor != currentGlowColor) {
                    currentGlowColor = nextColor
                    rebuildGlowShader(width, height)
                    invalidate()
                }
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

        // Choose subtle time-of-day atmospheric color tint based on local clock hour.
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val timeColor = when (hour) {
            in 5..8 -> 0xFFFB923C.toInt()   // Dawn amber
            in 9..16 -> 0xFF38BDF8.toInt()  // Crisp daylight sky
            in 17..20 -> 0xFFF43F5E.toInt() // Sunset rose-violet
            else -> 0xFF1E3A8A.toInt()      // Deep midnight indigo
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

        rebuildGlowShader(w, h)
    }

    // Rebuilds primary hero-anchored radial glow plus softer upper-right harmonic bloom.
    private fun rebuildGlowShader(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val strength = skyIntensity.coerceAtLeast(0.48f)
        // Primary glow positioned directly behind the hero focus slot (Slot 1).
        glowPaint.shader = RadialGradient(
            w * 0.34f,
            h * 0.66f,
            maxOf(w, h) * 0.66f,
            intArrayOf(
                UiHelpers.withAlpha(currentGlowColor, 0.40f * strength),
                UiHelpers.withAlpha(currentGlowColor, 0.16f * strength),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP
        )
        // Secondary wide ambient wash in upper sky for cinematic spatial balance.
        secondaryGlowPaint.shader = RadialGradient(
            w * 0.78f,
            h * 0.22f,
            maxOf(w, h) * 0.56f,
            intArrayOf(
                UiHelpers.withAlpha(currentGlowColor, 0.18f * strength),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
    }

    // Draws sky wash, dual-layer focused app glow, and text-contrast vignette.
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (skyIntensity > 0.01f) {
            canvas.drawRect(0f, 0f, w, h, skyPaint)
        }
        if (ambientGlowEnabled) {
            canvas.drawRect(0f, 0f, w, h, glowPaint)
            canvas.drawRect(0f, 0f, w, h, secondaryGlowPaint)
        }
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    // Cancels running color animation when detached to avoid leaks.
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glowAnimator?.cancel()
    }
}
