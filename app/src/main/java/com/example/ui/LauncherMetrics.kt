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

    // Smooth deceleration curve shared by D-pad glides and mobile touch snaps.
    val GLIDE_EASE = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    // Consistent animation timings (ms) for 60/120fps TV screens.
    const val GLIDE_DURATION_MS = 240L
    const val BREATH_CYCLE_MS = 2600L
    const val SHIMMER_PHASE_LIMIT = 0.65f

    // Single-row carousel relative slot positions & perspective scaling:
    //   delta == -1  -> Slot 0 (far-left small dimmed preview)
    //   delta ==  0  -> Slot 1 (fixed MAIN FOCUS hero anchor)
    //   delta == +1  -> Slot 2 (normal)
    //   delta == +2  -> Slot 3 (normal)
    //   delta == +3  -> Slot 4 (far-right small dimmed preview)
    const val FOCUS_ANCHOR_SLOT = 1
    const val SCALE_HERO_FOCUS = 1.06f
    const val SCALE_NEIGHBOR_NORMAL = 0.90f
    const val SCALE_EDGE_SMALL = 0.68f
    const val ALPHA_HERO_FOCUS = 1.0f
    const val ALPHA_NEIGHBOR_NORMAL = 0.86f
    const val ALPHA_EDGE_SMALL = 0.52f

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

    // Computes a gap proportional to the current container width or height.
    fun proportionalGapPx(context: Context, availablePx: Int, ratio: Float, minDp: Int, maxDp: Int): Int {
        return (availablePx * ratio).toInt().coerceIn(UiHelpers.dp(context, minDp), UiHelpers.dp(context, maxDp))
    }

    // Computes responsive single-row tile dimensions so all visibleSlots fit edge-to-edge cleanly.
    fun computeRowLayout(
        context: Context,
        rowWidthPx: Int,
        preferredSlots: Int,
        isWideScreen: Boolean
    ): RowLayout {
        val slots = if (isWideScreen) {
            preferredSlots.coerceIn(MIN_SLOTS, MAX_SLOTS)
        } else {
            // Keep phones readable with 3–4 visible cells (left small, focus, right small).
            preferredSlots.coerceIn(MIN_SLOTS, 4)
        }
        val gapPx = proportionalGapPx(
            context = context,
            availablePx = rowWidthPx,
            ratio = if (isWideScreen) 0.018f else 0.028f,
            minDp = 10,
            maxDp = 24
        )
        val totalGaps = gapPx * (slots - 1)
        val tileW = ((rowWidthPx - totalGaps) / slots.toFloat()).toInt()
            .coerceAtLeast(UiHelpers.dp(context, 78))
        val aspect = if (isWideScreen) TILE_ASPECT_WIDE else TILE_ASPECT_PORTRAIT
        val tileH = (tileW * aspect).toInt()
            .coerceIn(UiHelpers.dp(context, 78), UiHelpers.dp(context, if (isWideScreen) 156 else 132))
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
