/*
 * ============================================================================
 * File: LauncherMetrics.kt
 * Why it exists: Centralizes responsive geometry ratios, carousel scale steps,
 *                easing curves, animation timings, and color blending so no
 *                view scatters hardcoded layout numbers.
 * What it does: Computes exact single-row 5-slot carousel tile sizes, edge
 *               preview scales, gaps, and smooth cubic-bezier easing.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.view.animation.PathInterpolator

object LauncherMetrics {

    // Smooth deceleration and gentle spring-overshoot curves for D-pad focus and mobile snaps.
    val GLIDE_EASE = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)
    val SPRING_EASE = PathInterpolator(0.18f, 1.18f, 0.30f, 1.0f)

    // Consistent animation timings (ms) for silk-smooth 60/120fps TV screens.
    const val GLIDE_DURATION_MS = 260L
    const val FOCUS_TRANSITION_MS = 210L
    const val FOCUS_IN_MS = 185L
    const val FOCUS_OUT_MS = 140L
    const val PRESS_DOWN_MS = 85L
    const val PRESS_UP_MS = 175L
    const val OVERLAY_ENTER_MS = 230L
    const val OVERLAY_EXIT_MS = 175L
    const val HERO_TEXT_OUT_MS = 75L
    const val HERO_TEXT_IN_MS = 155L
    const val SKY_GLOW_TRANSITION_MS = 460L
    const val BREATH_CYCLE_MS = 2600L
    const val SHIMMER_PHASE_LIMIT = 0.65f

    // Single-row carousel relative slot positions & perspective depth scaling:
    //   delta == -1  -> Slot 0 (far-left small dimmed preview)
    //   delta ==  0  -> Slot 1 (fixed MAIN FOCUS hero anchor)
    //   delta == +1  -> Slot 2 (normal)
    //   delta == +2  -> Slot 3 (normal)
    //   delta == +3  -> Slot 4 (far-right small dimmed preview)
    const val FOCUS_ANCHOR_SLOT = 1
    const val SCALE_HERO_FOCUS = 1.12f
    const val SCALE_NEIGHBOR_NORMAL = 0.89f
    const val SCALE_EDGE_SMALL = 0.66f
    const val ALPHA_HERO_FOCUS = 1.0f
    const val ALPHA_NEIGHBOR_NORMAL = 0.84f
    const val ALPHA_EDGE_SMALL = 0.48f
    const val DEPTH_LIFT_HERO_DP = -7f
    const val DEPTH_ELEVATION_HERO_DP = 20f
    const val DEPTH_ELEVATION_NEIGHBOR_DP = 3f
    const val DEPTH_EDGE_TILT_DEG = 3.2f
    const val INNER_PARALLAX_SCALE = 1.055f

    // Tile visual geometry ratios — true 16:9 rounded cards on TV displays.
    const val TILE_CORNER_RATIO = 0.18f
    const val TILE_ASPECT_WIDE = 9f / 16f
    const val TILE_ASPECT_PORTRAIT = 9f / 16f
    const val MIN_SLOTS = 3
    const val MAX_SLOTS = 7

    // Container returned by computeRowLayout().
    data class RowLayout(
        val visibleSlots: Int,
        val tileWidthPx: Int,
        val tileHeightPx: Int,
        val gapPx: Int
    )

    // Complete responsive metrics computed dynamically from screen width, height, and DPI.
    data class ScreenMetrics(
        val widthPx: Int,
        val heightPx: Int,
        val density: Float,
        val densityDpi: Int,
        val isWide: Boolean,
        val scale: Float,
        val fontScale: Float,
        val greetingTextSizeSp: Float,
        val clockTextSizeSp: Float,
        val dateTextSizeSp: Float,
        val heroTitleSizeSp: Float,
        val heroCounterSizeSp: Float,
        val pillHeightPx: Int,
        val pillIconSizePx: Int,
        val pillTextSizeSp: Float,
        val shelfHeightPx: Int,
        val safeHorizontalPaddingPx: Int,
        val safeTopPaddingPx: Int,
        val safeBottomPaddingPx: Int,
        val quickSettingsPanelWidthPx: Int,
        val cardPaddingPx: Int,
        val sectionGapPx: Int,
        val itemGapPx: Int,
        val cardRadiusDp: Float,
        val panelRadiusDp: Float,
        val headingTextSizeSp: Float,
        val bodyTextSizeSp: Float,
        val captionTextSizeSp: Float,
        val iconSmPx: Int,
        val iconMdPx: Int,
        val iconLgPx: Int
    )

    // Computes dynamic, resolution-and-DPI-proportional layout metrics with zero hardcoded numbers.
    fun computeScreenMetrics(context: Context): ScreenMetrics {
        val dm = context.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val density = dm.density
        val dpi = dm.densityDpi
        val isWide = w >= h || w >= (600 * density).toInt()

        // Adaptive scaling based on screen height and width relative to baseline 1080p TV
        val baseDim = if (isWide) h.toFloat() else minOf(w, h).toFloat()
        val refDim = if (isWide) 1080f else 720f
        val rawScale = baseDim / refDim
        val scale = rawScale.coerceIn(0.75f, 2.2f)
        val fontScale = (scale * 0.95f).coerceIn(0.80f, 1.85f)

        // Dynamic typography: monumental top-left Clock + prominent Wishes & Date proportions
        val clockSp = if (isWide) {
            (h * 0.094f / density * fontScale).coerceIn(72f, 124f)
        } else {
            (h * 0.072f / density).coerceIn(54f, 84f)
        }
        val greetingSp = if (isWide) {
            (clockSp * 0.31f).coerceIn(22f, 36f)
        } else {
            (clockSp * 0.33f).coerceIn(19f, 28f)
        }
        val dateSp = if (isWide) {
            (clockSp * 0.26f).coerceIn(17.5f, 28f)
        } else {
            (clockSp * 0.28f).coerceIn(16f, 24f)
        }
        val heroSp = if (isWide) {
            (h * 0.058f / density * fontScale).coerceIn(42f, 78f)
        } else {
            (h * 0.046f / density).coerceIn(32f, 52f)
        }
        val counterSp = (heroSp * 0.32f).coerceIn(12f, 17f)

        // Dynamic pill height (never below accessible 48dp, scales gracefully on 4K/large TVs)
        val minPillPx = (48 * density).toInt()
        val dynamicPillPx = (h * (if (isWide) 0.056f else 0.060f)).toInt()
        val pillH = maxOf(minPillPx, dynamicPillPx)
        val pillIconPx = (pillH * 0.46f).toInt().coerceAtLeast((20 * density).toInt())
        val pillTextSp = (pillH * 0.28f / density).coerceIn(12.5f, 17.5f)

        // Dynamic shelf height (takes ~25-27% of total screen height)
        val shelfH = (h * (if (isWide) 0.27f else 0.23f)).toInt().coerceAtLeast((140 * density).toInt())

        // Dynamic edge paddings (tucked cleanly toward top-left while preserving overscan/cutout safety)
        val safeHPx = (w * (if (isWide) 0.028f else 0.036f)).toInt()
        val safeTopPx = (h * (if (isWide) 0.020f else 0.014f)).toInt()
        val safeBottomPx = (h * (if (isWide) 0.030f else 0.020f)).toInt()

        // Dynamic quick settings side-panel width (always an overlay drawer, never full-screen)
        val qsWidthPx = if (isWide) {
            (w * 0.34f).toInt().coerceIn(
                (280 * density).toInt(),
                minOf((440 * density).toInt(), (w * 0.44f).toInt())
            )
        } else {
            (w * 0.80f).toInt().coerceIn(
                (240 * density).toInt(),
                (380 * density).toInt()
            )
        }

        // Dynamic shared spacings, radii, typography, and icon sizes across all overlays/cards.
        val minUnitPx = minOf(w, h).toFloat()
        val cardPadPx = (minUnitPx * (if (isWide) 0.019f else 0.030f)).toInt()
            .coerceIn((12 * density).toInt(), (24 * density).toInt())
        val sectionGapPx = (minUnitPx * (if (isWide) 0.020f else 0.028f)).toInt()
            .coerceIn((12 * density).toInt(), (26 * density).toInt())
        val itemGapPx = (minUnitPx * (if (isWide) 0.010f else 0.016f)).toInt()
            .coerceIn((6 * density).toInt(), (14 * density).toInt())
        val cardRadiusDp = (minUnitPx * (if (isWide) 0.016f else 0.024f) / density).coerceIn(13f, 22f)
        val panelRadiusDp = (cardRadiusDp * 1.45f).coerceIn(20f, 32f)

        val headingSp = (pillTextSp * 1.18f).coerceIn(14f, 22f)
        val bodySp = (pillTextSp * 0.98f).coerceIn(12f, 17f)
        val captionSp = (pillTextSp * 0.84f).coerceIn(10.5f, 14f)

        val iconSmPx = (pillH * 0.34f).toInt().coerceIn((15 * density).toInt(), (24 * density).toInt())
        val iconMdPx = (pillH * 0.42f).toInt().coerceIn((18 * density).toInt(), (28 * density).toInt())
        val iconLgPx = (pillH * 0.50f).toInt().coerceIn((22 * density).toInt(), (34 * density).toInt())

        return ScreenMetrics(
            widthPx = w,
            heightPx = h,
            density = density,
            densityDpi = dpi,
            isWide = isWide,
            scale = scale,
            fontScale = fontScale,
            greetingTextSizeSp = greetingSp,
            clockTextSizeSp = clockSp,
            dateTextSizeSp = dateSp,
            heroTitleSizeSp = heroSp,
            heroCounterSizeSp = counterSp,
            pillHeightPx = pillH,
            pillIconSizePx = pillIconPx,
            pillTextSizeSp = pillTextSp,
            shelfHeightPx = shelfH,
            safeHorizontalPaddingPx = safeHPx,
            safeTopPaddingPx = safeTopPx,
            safeBottomPaddingPx = safeBottomPx,
            quickSettingsPanelWidthPx = qsWidthPx,
            cardPaddingPx = cardPadPx,
            sectionGapPx = sectionGapPx,
            itemGapPx = itemGapPx,
            cardRadiusDp = cardRadiusDp,
            panelRadiusDp = panelRadiusDp,
            headingTextSizeSp = headingSp,
            bodyTextSizeSp = bodySp,
            captionTextSizeSp = captionSp,
            iconSmPx = iconSmPx,
            iconMdPx = iconMdPx,
            iconLgPx = iconLgPx
        )
    }

    // Computes a gap proportional to the current container width or height.
    fun proportionalGapPx(context: Context, availablePx: Int, ratio: Float, minDp: Int, maxDp: Int): Int {
        return (availablePx * ratio).toInt().coerceIn(UiHelpers.dp(context, minDp), UiHelpers.dp(context, maxDp))
    }

    // Computes responsive single-row tile dimensions so all visibleSlots fit edge-to-edge cleanly.
    fun computeRowLayout(
        context: Context,
        rowWidthPx: Int,
        preferredSlots: Int,
        isWideScreen: Boolean,
        availableHeightPx: Int = 0
    ): RowLayout {
        val slots = if (isWideScreen) {
            preferredSlots.coerceIn(MIN_SLOTS, MAX_SLOTS)
        } else {
            preferredSlots.coerceIn(MIN_SLOTS, 4)
        }
        val gapPx = proportionalGapPx(
            context = context,
            availablePx = rowWidthPx,
            ratio = if (isWideScreen) 0.018f else 0.028f,
            minDp = 10,
            maxDp = 26
        )
        val totalGaps = gapPx * (slots - 1)
        val tileW = ((rowWidthPx - totalGaps) / slots.toFloat()).toInt()
            .coerceAtLeast(UiHelpers.dp(context, 78))
        val aspect = if (isWideScreen) TILE_ASPECT_WIDE else TILE_ASPECT_PORTRAIT
        val maxHByShelf = if (availableHeightPx > 0) (availableHeightPx * 0.74f).toInt() else 0
        val tileH = (tileW * aspect).toInt().coerceIn(
            UiHelpers.dp(context, 78),
            if (maxHByShelf > 80) maxHByShelf else UiHelpers.dp(context, if (isWideScreen) 164 else 136)
        )
        return RowLayout(visibleSlots = slots, tileWidthPx = tileW, tileHeightPx = tileH, gapPx = gapPx)
    }

    // Blends a glass surface base color with an app's dominant icon color.
    fun tintWithDominant(baseColor: Int, dominantColor: Int, factor: Float, alpha: Int): Int {
        val t = factor.coerceIn(0f, 1f)
        val r = (Color.red(baseColor) * (1f - t) + Color.red(dominantColor) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * (1f - t) + Color.green(dominantColor) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * (1f - t) + Color.blue(dominantColor) * t).toInt().coerceIn(0, 255)
        return Color.argb(alpha.coerceIn(0, 255), r, g, b)
    }
}
