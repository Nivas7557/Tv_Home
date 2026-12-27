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
import android.graphics.Color
import android.graphics.Typeface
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

    // Shared crisp crystal-clear palette constants matching TV Home's liquid-glass aesthetic.
    const val COLOR_WHITE = 0xFFFFFFFF.toInt()
    const val COLOR_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    const val COLOR_TEXT_SECONDARY = 0xEBF1F6FD.toInt()
    const val COLOR_TEXT_MUTED = 0xB8D1DDF0.toInt()
    const val COLOR_SURFACE_GLASS = 0x2EFFFFFF.toInt()
    const val COLOR_SURFACE_DARK = 0xCC0D131F.toInt()
    const val COLOR_STROKE_SUBTLE = 0x62FFFFFF.toInt()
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

    // Builds a multi-layer crystal-clear liquid glass drawable with diagonal sheen & crisp bevel rim.
    fun liquidGlassLayer(
        context: Context,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = COLOR_STROKE_SUBTLE,
        strokeDp: Float = 1.2f,
        specularStrength: Float = 1.0f
    ): android.graphics.drawable.LayerDrawable {
        val radiusPx = dpF(context, radiusDp)
        val strokePx = dpF(context, strokeDp).toInt().coerceAtLeast(1)

        val baseAlpha = (Color.alpha(fillColor) / 255f).coerceIn(0f, 1f)
        val topHighlight = if (baseAlpha < 0.02f) {
            Color.TRANSPARENT
        } else {
            lerpColor(fillColor, Color.WHITE, (0.26f * specularStrength).coerceIn(0f, 0.5f))
        }
        val midClear = if (baseAlpha < 0.02f) {
            Color.TRANSPARENT
        } else {
            withAlpha(fillColor, (baseAlpha * 0.72f).coerceIn(0f, 1f))
        }
        val bottomDepth = if (baseAlpha < 0.02f) {
            Color.TRANSPARENT
        } else {
            lerpColor(fillColor, 0xFF0A1422.toInt(), 0.22f)
        }

        val body = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(topHighlight, midClear, bottomDepth)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            if (strokeColor != Color.TRANSPARENT && strokeDp > 0f) {
                setStroke(strokePx, strokeColor)
            }
        }

        val topSheenAlpha = (0.34f * specularStrength).coerceIn(0f, 0.58f)
        val sheenOverlay = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                withAlpha(Color.WHITE, topSheenAlpha),
                withAlpha(Color.WHITE, topSheenAlpha * 0.20f),
                Color.TRANSPARENT
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
        }

        return android.graphics.drawable.LayerDrawable(arrayOf(body, sheenOverlay)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }

    // Builds a luminous frosted crystal-glass panel background for drawers, cards, and popups.
    fun liquidGlassPanelBackground(
        context: Context,
        radiusDp: Float,
        tintColor: Int = 0xD60C1422.toInt(),
        strokeColor: Int = 0x80FFFFFF.toInt()
    ): android.graphics.drawable.LayerDrawable {
        val radiusPx = dpF(context, radiusDp)
        val strokePx = dpF(context, 1.25f).toInt().coerceAtLeast(1)
        val body = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                lerpColor(tintColor, 0xFF1D2E46.toInt(), 0.35f),
                tintColor,
                lerpColor(tintColor, 0xFF070C16.toInt(), 0.45f)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setStroke(strokePx, strokeColor)
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                0x2BFFFFFF,
                0x0AFFFFFF,
                Color.TRANSPARENT,
                0x14FFFFFF
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(body, sheen)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }

    // Builds a focus-aware crystal liquid-glass StateListDrawable + subtle ripple for TV D-pad & touch buttons.
    fun focusableBackground(
        context: Context,
        normalFill: Int,
        focusedFill: Int,
        normalStroke: Int = COLOR_STROKE_SUBTLE,
        focusedStroke: Int = COLOR_STROKE_FOCUS,
        radiusDp: Float = 999f,
        strokeNormalDp: Float = 1.25f,
        strokeFocusedDp: Float = 2.2f
    ): RippleDrawable {
        val states = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                liquidGlassLayer(context, focusedFill, radiusDp, focusedStroke, strokeFocusedDp, specularStrength = 1.35f)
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
}
