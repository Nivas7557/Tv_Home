/*
 * ============================================================================
 * File: LauncherMetrics.kt
 * Why it exists: Centralizes every responsive sizing ratio, conveyor band
 *                proportion, animation duration, easing curve, and color blend
 *                math so no UI view scatters hardcoded magic numbers.
 * What it does: Computes TV/tablet/mobile-proportional tile dimensions, gaps,
 *               conveyor neighbor scales, and smooth cubic-bezier easing.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.view.animation.PathInterpolator

object LauncherMetrics {

    // Smooth deceleration easing shared by conveyor glides and touch snaps.
    val CONVEYOR_EASE = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    // Animation timings derived once for consistent 60/120fps TV motion.
    const val GLIDE_DURATION_MS = 260L
    const val BREATH_CYCLE_MS = 2500L
    const val SHIMMER_PHASE_LIMIT = 0.68f
    const val FOCUS_SCALE_ACTIVE = 1.04f

    // Conveyor 3-band perspective geometry ratios (relative to stage height / tile height).
    const val CONVEYOR_SIDE_MIN_HEIGHT_RATIO = 0.54f
    const val CONVEYOR_NEIGHBOR_SCALE_MIN = 0.66f
    const val CONVEYOR_NEIGHBOR_SCALE_MAX = 0.86f
    const val CONVEYOR_NEIGHBOR_ALPHA = 0.56f
    const val CONVEYOR_OFFSCREEN_SCALE_FACTOR = 0.82f
    const val CONVEYOR_OFFSCREEN_SHIFT_RATIO = 0.42f
    const val CONVEYOR_TOUCH_PITCH_Y_RATIO = 0.84f

    // Tile aspect ratio and responsive grid bounds.
    const val TILE_ASPECT_WIDE = 0.66f
    const val TILE_ASPECT_PORTRAIT = 0.96f
    const val MIN_COLUMNS = 3
    const val MAX_COLUMNS = 7

    // Container defining computed pixel dimensions for one conveyor stage refresh.
    data class StageLayout(
        val columns: Int,
        val tileWidthPx: Int,
        val tileHeightPx: Int,
        val gapPx: Int
    )

    // Calculates dynamic gap pixels proportional to current viewport width or height.
    fun proportionalGapPx(
        context: Context,
        availablePx: Int,
        ratio: Float,
        minDp: Int,
        maxDp: Int
    ): Int {
        val minPx = UiHelpers.dp(context, minDp)
        val maxPx = UiHelpers.dp(context, maxDp)
        return (availablePx * ratio).toInt().coerceIn(minPx, maxPx)
    }

    // Computes ideal tile width, height, and gap from real available container bounds.
    fun computeStageLayout(
        context: Context,
        stageWidthPx: Int,
        stageHeightPx: Int,
        preferredCols: Int,
        isWideScreen: Boolean
    ): StageLayout {
        val cols = if (isWideScreen) {
            preferredCols.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        } else {
            preferredCols.coerceIn(MIN_COLUMNS, 4)
        }

        val gapPx = proportionalGapPx(
            context = context,
            availablePx = stageWidthPx,
            ratio = if (isWideScreen) 0.016f else 0.032f,
            minDp = 8,
            maxDp = 24
        )
        val totalGaps = gapPx * (cols - 1)
        val maxTileW = ((stageWidthPx - totalGaps) / cols.toFloat()).toInt().coerceAtLeast(UiHelpers.dp(context, 72))

        // Keep center band + partial top & bottom bands visible simultaneously in viewport height.
        val aspect = if (isWideScreen) TILE_ASPECT_WIDE else TILE_ASPECT_PORTRAIT
        val maxTileHFromStage = (stageHeightPx * if (isWideScreen) 0.39f else 0.34f).toInt()
            .coerceAtLeast(UiHelpers.dp(context, 76))
        val targetH = (maxTileW * aspect).toInt().coerceAtMost(maxTileHFromStage)
        val targetW = if (isWideScreen) {
            maxTileW.coerceAtMost((targetH / aspect).toInt().coerceAtLeast(UiHelpers.dp(context, 96)))
        } else {
            maxTileW
        }

        return StageLayout(
            columns = cols,
            tileWidthPx = targetW,
            tileHeightPx = targetH,
            gapPx = gapPx
        )
    }

    // Blends a base tile surface color subtly with the app's extracted dominant color.
    fun tintWithDominant(baseColor: Int, dominantColor: Int, factor: Float, alpha: Int): Int {
        val t = factor.coerceIn(0f, 1f)
        val r = (Color.red(baseColor) * (1f - t) + Color.red(dominantColor) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * (1f - t) + Color.green(dominantColor) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * (1f - t) + Color.blue(dominantColor) * t).toInt().coerceIn(0, 255)
        return Color.argb(alpha.coerceIn(0, 255), r, g, b)
    }

    // Computes corner radius proportionally from shortest tile side and selected TileShape ratio.
    fun cornerRadiusPx(width: Float, height: Float, cornerRatio: Float): Float {
        return minOf(width, height) * cornerRatio
    }
}
