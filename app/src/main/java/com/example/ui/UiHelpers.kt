/*
 * ============================================================================
 * File: UiHelpers.kt
 * Why it exists: Centralizes pure Android View styling, typography, drawable
 *                builders, color utilities, and smooth TV focus animations.
 * What it does: Replaces Jetpack Compose MaterialTheme and Modifier helpers
 *               with ultra-lightweight framework utilities (zero libraries).
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R

object UiHelpers {

    // Shared crisp crystal-clear palette constants matching TV Home's optical glossy glass aesthetic.
    const val COLOR_WHITE = 0xFFFFFFFF.toInt()
    const val COLOR_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    const val COLOR_TEXT_SECONDARY = 0xF2F4F8FF.toInt()
    const val COLOR_TEXT_MUTED = 0xC8DCE6F5.toInt()
    const val COLOR_SURFACE_GLASS = 0x10FFFFFF.toInt()
    const val COLOR_SURFACE_DARK = 0x8009101C.toInt()
    const val COLOR_STROKE_SUBTLE = 0xAAFFFFFF.toInt()
    const val COLOR_STROKE_FOCUS = 0xFFFFFFFF.toInt()
    const val COLOR_OK_GREEN = 0xFF34D399.toInt()
    const val COLOR_WARN_AMBER = 0xFFFBBF24.toInt()
    const val COLOR_ERR_ROSE = 0xFFFB7185.toInt()
    const val COLOR_CYAN = 0xFF38BDF8.toInt()

    // Cached local fonts (regular + bold) loaded once per process so scrolling stays allocation-free.
    private var outfitFont: Typeface? = null
    private var outfitBoldFont: Typeface? = null
    private var jakartaFont: Typeface? = null
    private var jakartaBoldFont: Typeface? = null

    // Converts density-independent pixels (dp) to exact screen pixels.
    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    // Converts float dp values for crisp stroke widths and corner radii.
    fun dpF(context: Context, value: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        )
    }

    // Loads the bundled Outfit display font (API 26+) with clean sans-serif-light fallback on API 24-25.
    fun displayFont(context: Context, bold: Boolean = false): Typeface {
        if (bold) {
            outfitBoldFont?.let { return it }
            val derived = Typeface.create(displayFont(context, false), Typeface.BOLD)
            outfitBoldFont = derived
            return derived
        }
        outfitFont?.let { return it }
        val loaded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.resources.getFont(R.font.outfit)
            } catch (_: Throwable) {
                Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
        } else {
            Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        outfitFont = loaded
        return loaded
    }

    // Loads the bundled Plus Jakarta Sans body font (API 26+) with clean fallback on API 24-25.
    fun bodyFont(context: Context, bold: Boolean = false): Typeface {
        if (bold) {
            jakartaBoldFont?.let { return it }
            val derived = Typeface.create(bodyFont(context, false), Typeface.BOLD)
            jakartaBoldFont = derived
            return derived
        }
        jakartaFont?.let { return it }
        val loaded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.resources.getFont(R.font.plus_jakarta_sans)
            } catch (_: Throwable) {
                Typeface.create("sans-serif", Typeface.NORMAL)
            }
        } else {
            Typeface.create("sans-serif", Typeface.NORMAL)
        }
        jakartaFont = loaded
        return loaded
    }

    // Returns a copy of an ARGB color with replaced alpha channel (0f..1f).
    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val alpha = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    // Linearly blends two ARGB colors for smooth ambient transitions.
    fun lerpColor(start: Int, end: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val a = (Color.alpha(start) + (Color.alpha(end) - Color.alpha(start)) * t).toInt()
        val r = (Color.red(start) + (Color.red(end) - Color.red(start)) * t).toInt()
        val g = (Color.green(start) + (Color.green(end) - Color.green(start)) * t).toInt()
        val b = (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * t).toInt()
        return Color.argb(a, r, g, b)
    }

    // Builds a solid rounded rectangle GradientDrawable with optional border stroke.
    fun roundRect(
        context: Context,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Float = 1f
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = dpF(context, radiusDp)
            if (strokeColor != Color.TRANSPARENT && strokeDp > 0f) {
                setStroke(dpF(context, strokeDp).toInt().coerceAtLeast(1), strokeColor)
            }
        }
    }

    // Maps user-facing transparency (0.50f..0.99f) directly to a crisp optical dark-glass tint color.
    fun panelGlassTintColor(transparency: Float): Int {
        val t = transparency.coerceIn(0.50f, 0.99f)
        val tintAlpha = (1f - t).coerceIn(0.01f, 0.50f)
        return withAlpha(0xFF070F1E.toInt(), tintAlpha)
    }

    // Hardware-accelerated optical liquid-glass Drawable: razor-crisp crystal rim + inner hairline gleam + true transparency.
    private class CrystalGlassDrawable(
        private val radiusPx: Float,
        private val fillColor: Int,
        private val strokeColor: Int,
        private val strokePx: Float,
        private val specularStrength: Float,
        private val isDarkLens: Boolean
    ) : Drawable() {

        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val topGlintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        private val rect = RectF()
        private val innerRect = RectF()
        private val outerRect = RectF()
        private var lastW = 0f
        private var lastH = 0f

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            rebuildShaders(bounds.width().toFloat(), bounds.height().toFloat())
        }

        private fun rebuildShaders(w: Float, h: Float) {
            if (w <= 0f || h <= 0f || (w == lastW && h == lastH)) return
            lastW = w
            lastH = h

            val halfStroke = strokePx * 0.5f
            rect.set(halfStroke + 0.5f, halfStroke + 0.5f, w - halfStroke - 0.5f, h - halfStroke - 0.5f)
            val inset = strokePx + 1.1f
            innerRect.set(rect.left + inset, rect.top + inset, (rect.right - inset).coerceAtLeast(rect.left), (rect.bottom - inset).coerceAtLeast(rect.top))
            outerRect.set(rect.left - 0.7f, rect.top - 0.7f, rect.right + 0.7f, rect.bottom + 0.7f)

            val alpha = (Color.alpha(fillColor) / 255f).coerceIn(0f, 1f)
            if (alpha < 0.008f) {
                bodyPaint.shader = null
                bodyPaint.color = Color.TRANSPARENT
            } else if (isDarkLens) {
                // Optical crystal lens honoring user transparency (50%-99% clear) with subtle diagonal refraction.
                val edgeTint = withAlpha(fillColor, (alpha * 1.08f).coerceIn(0.01f, 0.56f))
                val centerTint = withAlpha(fillColor, (alpha * 0.86f).coerceIn(0.005f, 0.46f))
                bodyPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(edgeTint, centerTint, edgeTint),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                // Pure transparent glass tile: crystal-clear center so background wallpaper and glow shine right through.
                val isWhiteGlass = Color.red(fillColor) > 220 && Color.green(fillColor) > 220 && Color.blue(fillColor) > 220
                val edgeA = if (isWhiteGlass) (alpha * 0.48f).coerceIn(0.02f, 0.19f) else (alpha * 0.82f).coerceIn(0.05f, 0.40f)
                val midA = if (isWhiteGlass) (alpha * 0.10f).coerceIn(0.01f, 0.05f) else (alpha * 0.40f).coerceIn(0.03f, 0.24f)
                bodyPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(withAlpha(fillColor, edgeA), withAlpha(fillColor, midA), withAlpha(fillColor, edgeA * 1.08f)),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            // Razor-tight glossy specular arc strictly along top 22% edge (zero cloudy haze in middle).
            val topAlpha = (0.36f * specularStrength).coerceIn(0f, 0.62f)
            topGlintPaint.shader = LinearGradient(
                0f, 0f, w * 0.10f, h * 0.22f,
                intArrayOf(withAlpha(Color.WHITE, topAlpha), withAlpha(Color.WHITE, topAlpha * 0.16f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )

            // Crisp lower caustic glass bounce along bottom 16% rim.
            val botAlpha = (0.20f * specularStrength).coerceIn(0f, 0.36f)
            bottomBouncePaint.shader = LinearGradient(
                0f, h * 0.84f, 0f, h,
                intArrayOf(Color.TRANSPARENT, withAlpha(Color.WHITE, botAlpha)),
                null,
                Shader.TileMode.CLAMP
            )

            // High-precision multi-stop diagonal crystal bevel border (luminous TL & BR arcs, ultra-clean transparent sides).
            val rAlpha = (Color.alpha(strokeColor) / 255f).coerceIn(0f, 1f)
            val rimHi = withAlpha(strokeColor, (rAlpha * 1.32f).coerceIn(0.66f, 1f))
            val rimMid = withAlpha(strokeColor, (rAlpha * 0.24f).coerceIn(0.10f, 0.38f))
            val rimLow = withAlpha(strokeColor, (rAlpha * 1.12f).coerceIn(0.54f, 0.98f))
            rimPaint.strokeWidth = strokePx
            rimPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(rimHi, rimMid, rimMid, rimLow),
                floatArrayOf(0f, 0.34f, 0.66f, 1f),
                Shader.TileMode.CLAMP
            )

            // Delicate inner hairline refraction rim giving panels unmistakable cut-glass depth.
            innerRimPaint.strokeWidth = 1f
            innerRimPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0x46FFFFFF, 0x0AFFFFFF, 0x0AFFFFFF, 0x2EFFFFFF),
                floatArrayOf(0f, 0.32f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )

            outerShadowPaint.strokeWidth = (strokePx * 0.7f).coerceAtLeast(1f)
            outerShadowPaint.color = 0x3A000000
        }

        override fun draw(canvas: Canvas) {
            if (lastW <= 0f || lastH <= 0f) {
                rebuildShaders(bounds.width().toFloat(), bounds.height().toFloat())
            }
            if (lastW <= 0f || lastH <= 0f) return
            val effRadius = minOf(radiusPx, minOf(rect.width(), rect.height()) * 0.5f)
            canvas.drawRoundRect(outerRect, effRadius, effRadius, outerShadowPaint)
            if (bodyPaint.shader != null || Color.alpha(bodyPaint.color) > 0) {
                canvas.drawRoundRect(rect, effRadius, effRadius, bodyPaint)
            }
            canvas.drawRoundRect(rect, effRadius, effRadius, topGlintPaint)
            canvas.drawRoundRect(rect, effRadius, effRadius, bottomBouncePaint)
            if (isDarkLens && innerRect.width() > 6f && innerRect.height() > 6f) {
                val innerR = (effRadius - strokePx - 1f).coerceAtLeast(0f)
                canvas.drawRoundRect(innerRect, innerR, innerR, innerRimPaint)
            }
            if (strokePx > 0f && Color.alpha(strokeColor) > 0) {
                canvas.drawRoundRect(rect, effRadius, effRadius, rimPaint)
            }
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
            topGlintPaint.alpha = alpha
            bottomBouncePaint.alpha = alpha
            rimPaint.alpha = alpha
            innerRimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bodyPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    // Builds an optical crystal-clear liquid glass drawable with diagonal specular bevel rim & tight top gleam.
    fun liquidGlassLayer(
        context: Context,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = COLOR_STROKE_SUBTLE,
        strokeDp: Float = 1.4f,
        specularStrength: Float = 1.0f
    ): Drawable {
        return CrystalGlassDrawable(
            radiusPx = dpF(context, radiusDp),
            fillColor = fillColor,
            strokeColor = strokeColor,
            strokePx = dpF(context, strokeDp).coerceAtLeast(1f),
            specularStrength = specularStrength,
            isDarkLens = false
        )
    }

    // Builds a glossy optical crystal glass panel background honoring user transparency (default 78% clear).
    fun liquidGlassPanelBackground(
        context: Context,
        radiusDp: Float,
        tintColor: Int = panelGlassTintColor(0.78f),
        strokeColor: Int = 0xE6FFFFFF.toInt()
    ): Drawable {
        return CrystalGlassDrawable(
            radiusPx = dpF(context, radiusDp),
            fillColor = tintColor,
            strokeColor = strokeColor,
            strokePx = dpF(context, 1.55f).coerceAtLeast(1.4f),
            specularStrength = 0.86f,
            isDarkLens = true
        )
    }

    // Builds a focus-aware crystal liquid-glass StateListDrawable + subtle ripple for TV D-pad & touch buttons.
    fun focusableBackground(
        context: Context,
        normalFill: Int,
        focusedFill: Int,
        normalStroke: Int = COLOR_STROKE_SUBTLE,
        focusedStroke: Int = COLOR_STROKE_FOCUS,
        radiusDp: Float = 999f,
        strokeNormalDp: Float = 1.4f,
        strokeFocusedDp: Float = 2.4f
    ): RippleDrawable {
        val states = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                liquidGlassLayer(context, focusedFill, radiusDp, focusedStroke, strokeFocusedDp, specularStrength = 1.30f)
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                liquidGlassLayer(context, focusedFill, radiusDp, focusedStroke, strokeFocusedDp, specularStrength = 1.45f)
            )
            addState(
                intArrayOf(),
                liquidGlassLayer(context, normalFill, radiusDp, normalStroke, strokeNormalDp, specularStrength = 0.95f)
            )
        }
        val mask = roundRect(context, Color.WHITE, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), states, mask)
    }

    // Applies a smooth GPU-accelerated spring-overshoot zoom and depth lift animation on focus change.
    fun attachFocusScale(
        view: View,
        focusedScale: Float = 1.07f,
        onFocusChanged: ((Boolean) -> Unit)? = null
    ) {
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) focusedScale else 1f)
                .scaleY(if (hasFocus) focusedScale else 1f)
                .translationZ(if (hasFocus) dpF(v.context, 10f) else 0f)
                .setDuration(if (hasFocus) LauncherMetrics.FOCUS_IN_MS else LauncherMetrics.FOCUS_OUT_MS)
                .setInterpolator(if (hasFocus) LauncherMetrics.SPRING_EASE else LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
            v.elevation = if (hasFocus) dpF(v.context, 12f) else 0f
            if (hasFocus) {
                val rect = android.graphics.Rect()
                v.getDrawingRect(rect)
                v.requestRectangleOnScreen(rect, false)
            }
            onFocusChanged?.invoke(hasFocus)
        }
    }

    // Creates a styled TextView using the bundled local fonts with optional high-contrast shadow.
    fun label(
        context: Context,
        text: String,
        sizeSp: Float,
        color: Int = COLOR_TEXT_PRIMARY,
        isDisplay: Boolean = false,
        bold: Boolean = false,
        crispShadow: Boolean = false
    ): TextView {
        return TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            typeface = if (isDisplay) displayFont(context, bold) else bodyFont(context, bold)
            includeFontPadding = false
            if (crispShadow) {
                setShadowLayer(dpF(context, 4f), 0f, dpF(context, 1.5f), 0xA6000000.toInt())
            }
        }
    }

    // Creates a tinted XML vector ImageView sized cleanly in dp.
    fun icon(
        context: Context,
        resId: Int,
        sizeDp: Int,
        tint: Int = COLOR_TEXT_PRIMARY,
        contentDescription: String? = null
    ): ImageView {
        return ImageView(context).apply {
            setImageResource(resId)
            imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = ViewGroup.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
            this.contentDescription = contentDescription
        }
    }

    // Creates a tinted XML vector ImageView sized dynamically in exact pixels.
    fun iconPx(
        context: Context,
        resId: Int,
        sizePx: Int,
        tint: Int = COLOR_TEXT_PRIMARY,
        contentDescription: String? = null
    ): ImageView {
        val safePx = sizePx.coerceAtLeast(1)
        return ImageView(context).apply {
            setImageResource(resId)
            imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = ViewGroup.LayoutParams(safePx, safePx)
            this.contentDescription = contentDescription
        }
    }

    // Applies system-bar and display-cutout insets on top of base paddings for edge-to-edge overlays.
    fun applySystemBarInsets(
        target: View,
        baseLeft: Int,
        baseTop: Int,
        baseRight: Int,
        baseBottom: Int
    ) {
        target.setPadding(baseLeft, baseTop, baseRight, baseBottom)
        target.setOnApplyWindowInsetsListener { v, insets ->
            val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetTop
            }
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            val left = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).left
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetLeft
            }
            val right = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).right
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetRight
            }
            v.setPadding(baseLeft + left, baseTop + top, baseRight + right, baseBottom + bottom)
            insets
        }
        target.requestApplyInsets()
    }

    // Creates an accessible 48dp-tall pill button with icon and text for the TV top bar or dialogs.
    fun pillButton(
        context: Context,
        iconRes: Int?,
        text: String,
        accentTint: Int = COLOR_TEXT_PRIMARY,
        bgColor: Int = COLOR_SURFACE_GLASS,
        focusedBg: Int = 0x45FFFFFF.toInt(),
        focusedStroke: Int = COLOR_STROKE_FOCUS,
        contentDescription: String? = text,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            minimumHeight = dp(context, 48)
            minimumWidth = dp(context, 48)
            setPadding(dp(context, 14), dp(context, 8), dp(context, 16), dp(context, 8))
            background = focusableBackground(
                context,
                normalFill = bgColor,
                focusedFill = focusedBg,
                normalStroke = COLOR_STROKE_SUBTLE,
                focusedStroke = focusedStroke,
                radiusDp = 999f
            )
            this.contentDescription = contentDescription

            if (iconRes != null) {
                val iv = icon(context, iconRes, 20, accentTint)
                val lp = LinearLayout.LayoutParams(dp(context, 20), dp(context, 20)).apply {
                    marginEnd = if (text.isNotEmpty()) dp(context, 8) else 0
                }
                addView(iv, lp)
            }
            if (text.isNotEmpty()) {
                val tv = label(context, text, 13.5f, COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                addView(tv)
            }
            attachFocusScale(this, 1.05f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    // Creates a fully dynamic resolution-proportional pill button matching screen height/DPI.
    fun dynamicPillButton(
        context: Context,
        iconRes: Int?,
        text: String,
        pillHeightPx: Int,
        pillIconSizePx: Int,
        pillTextSizeSp: Float,
        accentTint: Int = COLOR_TEXT_PRIMARY,
        bgColor: Int = COLOR_SURFACE_GLASS,
        focusedBg: Int = 0x4EFFFFFF.toInt(),
        focusedStroke: Int = COLOR_STROKE_FOCUS,
        contentDescription: String? = text,
        onClick: () -> Unit
    ): LinearLayout {
        val density = context.resources.displayMetrics.density
        val radiusDp = (pillHeightPx / 2f) / density
        val padH = (pillHeightPx * 0.36f).toInt()
        val padV = (pillHeightPx * 0.16f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            minimumHeight = pillHeightPx
            minimumWidth = pillHeightPx
            setPadding(padH, padV, padH, padV)
            background = focusableBackground(
                context,
                normalFill = bgColor,
                focusedFill = focusedBg,
                normalStroke = COLOR_STROKE_SUBTLE,
                focusedStroke = focusedStroke,
                radiusDp = radiusDp
            )
            this.contentDescription = contentDescription

            if (iconRes != null) {
                val iv = ImageView(context).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(accentTint)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = ViewGroup.LayoutParams(pillIconSizePx, pillIconSizePx)
                }
                val lp = LinearLayout.LayoutParams(pillIconSizePx, pillIconSizePx).apply {
                    marginEnd = if (text.isNotEmpty()) (pillIconSizePx * 0.44f).toInt() else 0
                }
                addView(iv, lp)
            }
            if (text.isNotEmpty()) {
                val tv = label(context, text, pillTextSizeSp, COLOR_TEXT_PRIMARY, isDisplay = false, bold = true, crispShadow = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                addView(tv)
            }
            attachFocusScale(this, 1.05f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    // Creates a 48dp minimum touch-target circular icon-only button for compact toolbars.
    fun circleIconButton(
        context: Context,
        iconRes: Int,
        contentDescription: String,
        sizeDp: Int = 48,
        tint: Int = COLOR_TEXT_PRIMARY,
        bgColor: Int = COLOR_SURFACE_GLASS,
        focusedBg: Int = 0x52FFFFFF.toInt(),
        onClick: () -> Unit
    ): LinearLayout {
        val target = sizeDp.coerceAtLeast(48)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            minimumWidth = dp(context, 48)
            minimumHeight = dp(context, 48)
            layoutParams = ViewGroup.LayoutParams(dp(context, target), dp(context, target))
            background = focusableBackground(context, bgColor, focusedBg, radiusDp = 999f)
            this.contentDescription = contentDescription
            addView(icon(context, iconRes, 22, tint))
            attachFocusScale(this, 1.08f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    // Creates a dynamic resolution-proportional circular icon button.
    fun dynamicCircleIconButton(
        context: Context,
        iconRes: Int,
        contentDescription: String,
        sizePx: Int,
        iconSizePx: Int = (sizePx * 0.48f).toInt(),
        tint: Int = COLOR_TEXT_PRIMARY,
        bgColor: Int = COLOR_SURFACE_GLASS,
        focusedBg: Int = 0x52FFFFFF.toInt(),
        onClick: () -> Unit
    ): LinearLayout {
        val minTargetPx = dp(context, 48)
        val finalSize = maxOf(sizePx, minTargetPx)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            minimumWidth = minTargetPx
            minimumHeight = minTargetPx
            layoutParams = ViewGroup.LayoutParams(finalSize, finalSize)
            background = focusableBackground(context, bgColor, focusedBg, radiusDp = 999f)
            this.contentDescription = contentDescription
            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(tint)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = ViewGroup.LayoutParams(iconSizePx, iconSizePx)
            }
            addView(iv)
            attachFocusScale(this, 1.08f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    private val patternRng = java.util.Random()

    // Generates a fresh seed so each theme render/tap produces a new random 5-6 color pattern.
    fun nextPatternSeed(): Long = patternRng.nextLong()

    // Creates a randomized 5-6 color multi-gradient shader Drawable (random mixup, angles, swirl & mesh blooms).
    fun multiGradientBackground(
        context: Context,
        colors: IntArray,
        cornerRadiusDp: Float = 0f,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Float = 0f,
        randomSeed: Long = nextPatternSeed()
    ): Drawable {
        val radiusPx = if (cornerRadiusDp > 0f) dpF(context, cornerRadiusDp) else 0f
        val strokePx = if (strokeDp > 0f) dpF(context, strokeDp) else 0f
        return MultiGradientDrawable(colors, radiusPx, strokeColor, strokePx, randomSeed)
    }

    private class MultiGradientDrawable(
        private val palette: IntArray,
        private val radiusPx: Float,
        private val strokeColor: Int,
        private val strokePx: Float,
        private val randomSeed: Long
    ) : Drawable() {

        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val swirlPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bloomPaints = mutableListOf<Paint>()
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val rect = RectF()
        private val clipPath = Path()
        private var lastW = 0f
        private var lastH = 0f

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            rebuild(bounds.width().toFloat(), bounds.height().toFloat())
        }

        private fun rebuild(w: Float, h: Float) {
            if (w <= 0f || h <= 0f || (w == lastW && h == lastH)) return
            lastW = w
            lastH = h
            val safeColors = when {
                palette.isEmpty() -> intArrayOf(0xFF0A1424.toInt(), 0xFF1D4ED8.toInt(), 0xFF0D9488.toInt(), 0xFF7E22CE.toInt(), 0xFFF59E0B.toInt())
                palette.size == 1 -> intArrayOf(palette[0], palette[0])
                else -> palette
            }
            val inset = strokePx * 0.5f
            rect.set(inset, inset, w - inset, h - inset)
            clipPath.reset()
            if (radiusPx > 0f) {
                clipPath.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
            } else {
                clipPath.addRect(rect, Path.Direction.CW)
            }

            val rng = java.util.Random(randomSeed)

            // Build 5-6 randomly shuffled & cross-blended colors from the theme palette.
            val shuffled = safeColors.toMutableList()
            for (i in shuffled.lastIndex downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = shuffled[i]
                shuffled[i] = shuffled[j]
                shuffled[j] = tmp
            }
            val mixCount = (5 + rng.nextInt(2)).coerceAtMost(maxOf(shuffled.size, 5))
            val mixedStops = IntArray(mixCount) { idx ->
                val primary = shuffled[idx % shuffled.size]
                val partner = shuffled[(idx + 1 + rng.nextInt(shuffled.size)) % shuffled.size]
                // Random harmonic blend so colors mix organically across runs.
                lerpColor(primary, partner, rng.nextFloat() * 0.34f)
            }
            val stopPositions = FloatArray(mixCount)
            if (mixCount == 1) {
                stopPositions[0] = 0f
            } else {
                stopPositions[0] = 0f
                stopPositions[mixCount - 1] = 1f
                for (i in 1 until mixCount - 1) {
                    val basePos = i.toFloat() / (mixCount - 1).toFloat()
                    val jitter = (rng.nextFloat() - 0.5f) * (0.45f / mixCount)
                    stopPositions[i] = (basePos + jitter).coerceIn(stopPositions[i - 1] + 0.04f, 0.96f)
                }
            }

            // 1. Random-angle multi-stop linear base gradient spanning the canvas.
            val angle = rng.nextFloat() * (2.0 * Math.PI)
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            val cxMid = w * 0.5f
            val cyMid = h * 0.5f
            val halfSpanX = kotlin.math.abs(cos) * w * 0.55f + kotlin.math.abs(sin) * w * 0.25f
            val halfSpanY = kotlin.math.abs(sin) * h * 0.55f + kotlin.math.abs(cos) * h * 0.25f
            basePaint.shader = LinearGradient(
                cxMid - cos * halfSpanX,
                cyMid - sin * halfSpanY,
                cxMid + cos * halfSpanX,
                cyMid + sin * halfSpanY,
                mixedStops,
                stopPositions,
                Shader.TileMode.CLAMP
            )

            // 2. Random focal SweepGradient wave layer adding organic diagonal/curved multi-color flow.
            val sweepCx = w * (0.14f + 0.72f * rng.nextFloat())
            val sweepCy = h * (0.14f + 0.72f * rng.nextFloat())
            val sweepAlpha = 0.20f + rng.nextFloat() * 0.22f
            val sweepColors = IntArray(mixCount + 1) { idx ->
                val c = mixedStops[idx % mixCount]
                withAlpha(c, sweepAlpha * (0.55f + 0.45f * ((idx % 2))))
            }
            sweepColors[mixCount] = sweepColors[0]
            val sweepShader = SweepGradient(sweepCx, sweepCy, sweepColors, null)
            val sweepMatrix = Matrix().apply {
                postRotate(rng.nextFloat() * 360f, sweepCx, sweepCy)
            }
            sweepShader.setLocalMatrix(sweepMatrix)
            swirlPaint.shader = sweepShader

            // 3. 5 to 6 randomized elliptical/radial color blooms scattered & tilted by Random.
            bloomPaints.clear()
            val maxDim = maxOf(w, h)
            val bloomCount = 5 + rng.nextInt(2)
            repeat(bloomCount) { bIdx ->
                val cA = shuffled[(bIdx + rng.nextInt(shuffled.size)) % shuffled.size]
                val cB = shuffled[(bIdx + 2 + rng.nextInt(shuffled.size)) % shuffled.size]
                val bloomColor = lerpColor(cA, cB, rng.nextFloat() * 0.35f)
                val bx = w * (0.04f + rng.nextFloat() * 0.92f)
                val by = h * (0.04f + rng.nextFloat() * 0.92f)
                val br = maxDim * (0.34f + rng.nextFloat() * 0.48f)
                val peakA = 0.32f + rng.nextFloat() * 0.28f
                val radial = RadialGradient(
                    bx, by, br,
                    intArrayOf(withAlpha(bloomColor, peakA), withAlpha(bloomColor, peakA * 0.28f), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.48f + rng.nextFloat() * 0.14f, 1f),
                    Shader.TileMode.CLAMP
                )
                val mat = Matrix().apply {
                    val sx = 0.65f + rng.nextFloat() * 0.85f
                    val sy = 0.65f + rng.nextFloat() * 0.85f
                    postScale(sx, sy, bx, by)
                    postRotate(rng.nextFloat() * 360f, bx, by)
                }
                radial.setLocalMatrix(mat)
                bloomPaints.add(Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = radial
                })
            }

            if (strokeColor != Color.TRANSPARENT && strokePx > 0f) {
                borderPaint.color = strokeColor
                borderPaint.strokeWidth = strokePx
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return
            if (w != lastW || h != lastH) rebuild(w, h)
            val save = canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            if (radiusPx > 0f) {
                canvas.clipPath(clipPath)
            }
            canvas.drawRect(0f, 0f, w, h, basePaint)
            canvas.drawRect(0f, 0f, w, h, swirlPaint)
            for (i in 0 until bloomPaints.size) {
                canvas.drawRect(0f, 0f, w, h, bloomPaints[i])
            }
            if (strokeColor != Color.TRANSPARENT && strokePx > 0f) {
                if (radiusPx > 0f) {
                    canvas.drawRoundRect(rect, radiusPx, radiusPx, borderPaint)
                } else {
                    canvas.drawRect(rect, borderPaint)
                }
            }
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) {
            basePaint.alpha = alpha
            swirlPaint.alpha = alpha
            bloomPaints.forEach { it.alpha = alpha }
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            basePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
