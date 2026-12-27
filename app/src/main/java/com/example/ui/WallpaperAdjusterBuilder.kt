/*
 * ============================================================================
 * File: WallpaperAdjusterBuilder.kt
 * Why it exists: Provides a smooth mobile-style live wallpaper crop/zoom/pan
 *                adjuster supporting BOTH touch drag + pinch-to-zoom AND
 *                TV remote D-pad panning with zero bitmap recreation.
 * What it does: Transforms the active wallpaper bitmap purely via GPU Matrix
 *               while updating a lightweight black dim overlay in real time.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.example.R

object WallpaperAdjusterBuilder {

    class Handle(
        val root: FrameLayout,
        private val onPanDelta: (Float, Float) -> Unit
    ) {
        fun handleDpadPan(keyCode: Int): Boolean {
            val step = 0.12f
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { onPanDelta(step, 0f); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { onPanDelta(-step, 0f); true }
                KeyEvent.KEYCODE_DPAD_UP -> { onPanDelta(0f, step); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { onPanDelta(0f, -step); true }
                else -> false
            }
        }
    }

    fun build(
        context: Context,
        initialZoom: Float,
        initialOffsetX: Float,
        initialOffsetY: Float,
        initialDim: Float,
        accentColor: Int,
        onLiveChange: (zoom: Float, offsetX: Float, offsetY: Float, dim: Float) -> Unit,
        onSave: (zoom: Float, offsetX: Float, offsetY: Float, dim: Float) -> Unit,
        onCancel: () -> Unit
    ): Handle {
        var zoom = initialZoom.coerceIn(1.0f, 2.5f)
        var offsetX = initialOffsetX.coerceIn(-1f, 1f)
        var offsetY = initialOffsetY.coerceIn(-1f, 1f)
        var dim = initialDim.coerceIn(0f, 0.75f)

        lateinit var zoomLabel: TextView
        lateinit var dimSeek: SeekBar

        fun emit() {
            zoomLabel.text = "${context.getString(R.string.label_wp_zoom)} ${String.format("%.1fx", zoom)}"
            onLiveChange(zoom, offsetX, offsetY, dim)
        }

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFocusable = false
            clipChildren = false
        }

        // Interactive gesture surface covering the full wallpaper area (drag to pan, pinch to zoom).
        var lastX = 0f
        var lastY = 0f
        val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1.0f, 2.5f)
                emit()
                return true
            }
        })
        val gestureCanvas = View(context).apply {
            isFocusable = true
            isClickable = true
            contentDescription = context.getString(R.string.label_wp_adjust_hint)
            setOnTouchListener { v, ev ->
                scaleDetector.onTouchEvent(ev)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastX = ev.x
                        lastY = ev.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!scaleDetector.isInProgress) {
                            val dx = ev.x - lastX
                            val dy = ev.y - lastY
                            lastX = ev.x
                            lastY = ev.y
                            val w = v.width.coerceAtLeast(1).toFloat()
                            val h = v.height.coerceAtLeast(1).toFloat()
                            offsetX = (offsetX + (dx / (w * 0.35f))).coerceIn(-1f, 1f)
                            offsetY = (offsetY + (dy / (h * 0.35f))).coerceIn(-1f, 1f)
                            emit()
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        root.addView(gestureCanvas, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val sm = LauncherMetrics.computeScreenMetrics(context)

        // Subtle floating top hint chip.
        val hintPill = UiHelpers.label(
            context,
            context.getString(R.string.label_wp_adjust_hint),
            13f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            bold = true
        ).apply {
            setPadding(UiHelpers.dp(context, 16), UiHelpers.dp(context, 8), UiHelpers.dp(context, 16), UiHelpers.dp(context, 8))
            background = UiHelpers.liquidGlassPanelBackground(context, 999f, tintColor = 0xAA08101E.toInt(), strokeColor = 0x99FFFFFF.toInt())
        }
        root.addView(
            hintPill,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = sm.safeTopPaddingPx + UiHelpers.dp(context, 12)
            }
        )

        // Floating crystal-glass bottom control bar for both TV D-pad and Mobile touch.
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 16), UiHelpers.dp(context, 12), UiHelpers.dp(context, 16), UiHelpers.dp(context, 12))
            background = UiHelpers.liquidGlassPanelBackground(context, 22f, tintColor = 0xC808101E.toInt(), strokeColor = 0xCCFFFFFF.toInt())
            elevation = UiHelpers.dpF(context, 14f)
            isClickable = true
        }

        // Row 1: Zoom controls + Dim SeekBar.
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            setPadding(0, 0, 0, UiHelpers.dp(context, 10))
        }
        topRow.addView(
            UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_remove, "Zoom out", UiHelpers.dp(context, 42)) {
                zoom = (zoom - 0.15f).coerceIn(1.0f, 2.5f)
                emit()
            },
            LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48))
        )
        zoomLabel = UiHelpers.label(
            context,
            "${context.getString(R.string.label_wp_zoom)} ${String.format("%.1fx", zoom)}",
            13.5f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            bold = true
        ).apply {
            gravity = Gravity.CENTER
            minWidth = UiHelpers.dp(context, 92)
        }
        topRow.addView(zoomLabel)
        topRow.addView(
            UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_add, "Zoom in", UiHelpers.dp(context, 42)) {
                zoom = (zoom + 0.15f).coerceIn(1.0f, 2.5f)
                emit()
            },
            LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48)).apply {
                marginEnd = UiHelpers.dp(context, 16)
            }
        )
        topRow.addView(
            UiHelpers.label(context, context.getString(R.string.label_wp_dim), 12.5f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
                setPadding(0, 0, UiHelpers.dp(context, 8), 0)
            }
        )
        dimSeek = SeekBar(context).apply {
            max = 75
            progress = (dim * 100f).toInt().coerceIn(0, 75)
            minimumHeight = UiHelpers.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        dim = value / 100f
                        emit()
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        topRow.addView(dimSeek)
        bar.addView(topRow)

        // Row 2: Reset | Cancel | Done buttons.
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
        }
        btnRow.addView(
            UiHelpers.dynamicPillButton(
                context,
                R.drawable.ic_reset,
                context.getString(R.string.label_wp_reset),
                pillHeightPx = UiHelpers.dp(context, 42),
                pillIconSizePx = UiHelpers.dp(context, 16),
                pillTextSizeSp = 13f,
                bgColor = 0x16FFFFFF,
                focusedBg = 0x3CFFFFFF
            ) {
                zoom = 1.0f
                offsetX = 0f
                offsetY = 0f
                dim = 0.16f
                dimSeek.progress = 16
                emit()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            }
        )
        btnRow.addView(
            UiHelpers.dynamicPillButton(
                context,
                R.drawable.ic_close,
                context.getString(R.string.label_cancel),
                pillHeightPx = UiHelpers.dp(context, 42),
                pillIconSizePx = UiHelpers.dp(context, 16),
                pillTextSizeSp = 13f,
                bgColor = 0x16FFFFFF,
                focusedBg = 0x3CFFFFFF
            ) {
                onCancel()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            }
        )
        btnRow.addView(
            UiHelpers.dynamicPillButton(
                context,
                R.drawable.ic_check,
                context.getString(R.string.label_done),
                pillHeightPx = UiHelpers.dp(context, 42),
                pillIconSizePx = UiHelpers.dp(context, 16),
                pillTextSizeSp = 13f,
                bgColor = UiHelpers.withAlpha(accentColor, 0.30f),
                focusedBg = UiHelpers.withAlpha(accentColor, 0.56f)
            ) {
                onSave(zoom, offsetX, offsetY, dim)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48))
        )
        bar.addView(btnRow)

        val maxBarW = if (sm.isWide) minOf((sm.widthPx * 0.72f).toInt(), UiHelpers.dp(context, 620)) else sm.widthPx - sm.safeHorizontalPaddingPx * 2
        root.addView(
            bar,
            FrameLayout.LayoutParams(maxBarW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = sm.safeBottomPaddingPx + UiHelpers.dp(context, 14)
            }
        )

        return Handle(root) { dx, dy ->
            offsetX = (offsetX + dx).coerceIn(-1f, 1f)
            offsetY = (offsetY + dy).coerceIn(-1f, 1f)
            emit()
        }
    }
}
