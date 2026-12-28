/*
 * ============================================================================
 * File: RollingClockView.kt
 * Why it exists: Renders the top-left TV clock with upward flip-roll digit
 *                transitions on minute changes and a superscript AM/PM badge
 *                sized at ~1/2 of the main clock font size.
 * What it does: Animates ONLY changed digits cleanly via hardware-layered
 *               FrameLayout digit slots while keeping unchanged digits static.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class RollingClockView(context: Context) : LinearLayout(context) {

    private var clockSizeSp: Float = 72f
    private var lastTimeStr: String = ""
    private var lastAmPmStr: String = ""
    private var lastShowAmPm: Boolean = false

    private val digitsRow: LinearLayout
    private val digitSlots = mutableListOf<FlipSlotView>()
    private val amPmSlot: FlipSlotView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP or Gravity.START
        clipChildren = false
        clipToPadding = false

        digitsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = true
            clipToPadding = false
        }
        addView(digitsRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        amPmSlot = FlipSlotView(context, isSuperscript = true).apply {
            visibility = View.GONE
        }
        addView(amPmSlot, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        applyTypography(clockSizeSp)
    }

    // Updates main clock text size and scales the superscript AM/PM indicator to ~1/2 time size.
    fun setTextSizeSp(sizeSp: Float) {
        if (kotlin.math.abs(clockSizeSp - sizeSp) < 0.25f && digitSlots.isNotEmpty()) return
        clockSizeSp = sizeSp
        applyTypography(sizeSp)
    }

    // Updates displayed time and superscript AM/PM, triggering upward flip-roll ONLY on changed characters.
    fun setTime(timeStr: String, amPmStr: String, showAmPm: Boolean, animate: Boolean = true) {
        val lengthChanged = timeStr.length != lastTimeStr.length
        if (lengthChanged) {
            rebuildDigitSlots(timeStr)
        }
        for (i in timeStr.indices) {
            val ch = timeStr[i].toString()
            val slot = digitSlots[i]
            val shouldAnimate = animate && !lengthChanged && i < lastTimeStr.length && lastTimeStr[i] != timeStr[i]
            slot.setValue(ch, animate = shouldAnimate)
        }
        lastTimeStr = timeStr

        val normalizedAmPm = amPmStr.trim().uppercase()
        amPmSlot.visibility = if (showAmPm && normalizedAmPm.isNotEmpty()) View.VISIBLE else View.GONE
        if (showAmPm && normalizedAmPm.isNotEmpty()) {
            val flipAmPm = animate && lastShowAmPm && lastAmPmStr.isNotEmpty() && lastAmPmStr != normalizedAmPm
            amPmSlot.setValue(normalizedAmPm, animate = flipAmPm)
            lastAmPmStr = normalizedAmPm
        }
        lastShowAmPm = showAmPm
    }

    private fun rebuildDigitSlots(timeStr: String) {
        digitsRow.removeAllViews()
        digitSlots.clear()
        timeStr.forEach { _ ->
            val slot = FlipSlotView(context, isSuperscript = false)
            slot.applyStyle(clockSizeSp)
            digitSlots.add(slot)
            digitsRow.addView(slot, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        applyTypography(clockSizeSp)
    }

    private fun applyTypography(sizeSp: Float) {
        digitSlots.forEach { it.applyStyle(sizeSp) }
        val supSizeSp = (sizeSp * 0.44f).coerceAtLeast(16f)
        amPmSlot.applyStyle(supSizeSp)
        val density = context.resources.displayMetrics.density
        (amPmSlot.layoutParams as? LayoutParams)?.let { lp ->
            lp.marginStart = (sizeSp * 0.11f * density).toInt().coerceAtLeast(UiHelpers.dp(context, 4))
            lp.topMargin = (sizeSp * 0.08f * density).toInt().coerceAtLeast(UiHelpers.dp(context, 2))
            amPmSlot.layoutParams = lp
        }
    }

    // Single clipped slot holding two layered TextViews for zero-jitter upward flip-roll transitions.
    private class FlipSlotView(
        context: Context,
        private val isSuperscript: Boolean
    ) : FrameLayout(context) {

        private var frontView: TextView
        private var backView: TextView
        private var currentValue: String = ""

        init {
            clipChildren = true
            clipToPadding = false
            frontView = buildTextView()
            backView = buildTextView().apply {
                visibility = View.GONE
            }
            addView(backView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            addView(frontView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }

        private fun buildTextView(): TextView {
            return TextView(context).apply {
                typeface = UiHelpers.displayFont(context, bold = true)
                setTextColor(if (isSuperscript) 0xEBFFFFFF.toInt() else UiHelpers.COLOR_TEXT_PRIMARY)
                maxLines = 1
                includeFontPadding = false
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                letterSpacing = if (isSuperscript) 0.04f else -0.025f
                setShadowLayer(
                    if (isSuperscript) 4f else 6f,
                    0f,
                    if (isSuperscript) 1.5f else 2f,
                    0x90000000.toInt()
                )
            }
        }

        fun applyStyle(sizeSp: Float) {
            frontView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            backView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        }

        fun setValue(next: String, animate: Boolean) {
            if (next == currentValue && frontView.text.toString() == next) return
            val prev = currentValue
            currentValue = next
            frontView.animate().cancel()
            backView.animate().cancel()

            if (!animate || prev.isEmpty() || height <= 0) {
                backView.visibility = View.GONE
                frontView.alpha = 1f
                frontView.translationY = 0f
                frontView.scaleY = 1f
                frontView.text = next
                return
            }

            val h = height.toFloat().coerceAtLeast(UiHelpers.dpF(context, 32f))
            // Outgoing text becomes backView rolling upward and flipping thin.
            backView.text = prev
            backView.visibility = View.VISIBLE
            backView.alpha = 1f
            backView.translationY = 0f
            backView.scaleY = 1f
            backView.animate()
                .translationY(-h * 0.86f)
                .scaleY(0.38f)
                .alpha(0f)
                .setDuration(330L)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .withEndAction {
                    backView.visibility = View.GONE
                    backView.translationY = 0f
                    backView.scaleY = 1f
                    backView.alpha = 1f
                }
                .start()

            // Incoming text starts below and rolls smoothly upward into lock position.
            frontView.text = next
            frontView.visibility = View.VISIBLE
            frontView.translationY = h * 0.86f
            frontView.scaleY = 0.38f
            frontView.alpha = 0f
            frontView.animate()
                .translationY(0f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(340L)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
    }
}
