/*
 * ============================================================================
 * File: KiteWifiView.kt
 * Why it exists: Renders the crystal-glass WI-FI pill on the top bar with the
 *                connected network name hanging directly beneath it like a
 *                gentle swaying pendulum tied by a delicate curved thread.
 * What it does: Pure Android View + GPU-accelerated ValueAnimator that pauses
 *               automatically when hidden, paused, or detached (zero overhead).
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.SoundEffectConstants
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.model.NetworkStatus
import kotlin.math.sin

class KiteWifiView(
    context: Context,
    private val pillHeightPx: Int,
    private val iconSizePx: Int,
    private val textSizeSp: Float,
    onClick: () -> Unit
) : FrameLayout(context) {

    private val pillRow: LinearLayout
    private val iconView: ImageView
    private val pillTextView: TextView
    private val pendulumWrap: LinearLayout
    private val stringCanvas: PendulumThreadView
    private val ssidTagView: TextView

    private var swingAnimator: ValueAnimator? = null
    private var isConnectedState: Boolean = false
    private var isPaused: Boolean = false

    // Subtle vertical curved string connecting the bottom center of the WI-FI pill to the swaying SSID tag.
    private inner class PendulumThreadView(ctx: Context) : LinearLayout(ctx) {
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = UiHelpers.dpF(ctx, 1.3f)
            strokeCap = Paint.Cap.ROUND
            color = UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.80f)
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = UiHelpers.COLOR_OK_GREEN
        }
        private val path = Path()
        var bendPhase: Float = 0f
            set(value) {
                field = value
                invalidate()
            }

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width * 0.5f
            val h = height.toFloat()
            if (h <= 0f) return
            val swayX = sin(bendPhase.toDouble()).toFloat() * UiHelpers.dpF(context, 3.0f)
            path.reset()
            path.moveTo(cx, 0f)
            path.quadTo(cx + swayX * 0.6f, h * 0.5f, cx, h)
            canvas.drawPath(path, linePaint)
            canvas.drawCircle(cx, UiHelpers.dpF(context, 1.6f), UiHelpers.dpF(context, 1.8f), dotPaint)
        }

        fun setTint(color: Int) {
            linePaint.color = UiHelpers.withAlpha(color, 0.78f)
            dotPaint.color = color
            invalidate()
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = true
        isClickable = true
        val minTouch = maxOf(pillHeightPx, UiHelpers.dp(context, 48))
        minimumHeight = minTouch
        minimumWidth = minTouch

        // Primary crystal-glass WI-FI pill (matches Search pill styling cleanly).
        val padH = (pillHeightPx * 0.36f).toInt().coerceAtLeast(UiHelpers.dp(context, 12))
        val padV = (pillHeightPx * 0.16f).toInt().coerceAtLeast(UiHelpers.dp(context, 6))
        pillRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = pillHeightPx
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(
                context,
                normalFill = UiHelpers.COLOR_SURFACE_GLASS,
                focusedFill = 0x4EFFFFFF.toInt(),
                normalStroke = UiHelpers.COLOR_STROKE_SUBTLE,
                focusedStroke = UiHelpers.COLOR_STROKE_FOCUS,
                radiusDp = 999f
            )
            isDuplicateParentStateEnabled = true
        }
        iconView = ImageView(context).apply {
            setImageResource(R.drawable.ic_wifi_off)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                marginEnd = UiHelpers.dp(context, 7)
            }
        }
        pillTextView = TextView(context).apply {
            text = context.getString(R.string.label_offline)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
            typeface = UiHelpers.bodyFont(context, bold = true)
            includeFontPadding = false
            maxLines = 1
            setShadowLayer(UiHelpers.dpF(context, 4f), 0f, UiHelpers.dpF(context, 1.5f), 0xA6000000.toInt())
        }
        pillRow.addView(iconView)
        pillRow.addView(pillTextView)
        addView(pillRow, LayoutParams(LayoutParams.WRAP_CONTENT, pillHeightPx, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        // Hanging pendulum container anchored directly under the pill's bottom center.
        pendulumWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            visibility = GONE
        }
        stringCanvas = PendulumThreadView(context).apply {
            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 20), UiHelpers.dp(context, 14))
        }
        ssidTagView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (textSizeSp * 0.78f).coerceIn(10f, 12.5f))
            typeface = UiHelpers.bodyFont(context, bold = true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = UiHelpers.dp(context, 132)
            setTextColor(0xFFD1FAE5.toInt())
            setShadowLayer(UiHelpers.dpF(context, 5f), 0f, UiHelpers.dpF(context, 1.5f), 0xD8000000.toInt())
            gravity = Gravity.CENTER
            setPadding(UiHelpers.dp(context, 6), 0, UiHelpers.dp(context, 6), 0)
        }
        pendulumWrap.addView(stringCanvas)
        pendulumWrap.addView(ssidTagView)
        addView(
            pendulumWrap,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = pillHeightPx - UiHelpers.dp(context, 2)
            }
        )

        UiHelpers.attachFocusScale(this, focusedScale = 1.06f)
        setOnClickListener {
            playSoundEffect(SoundEffectConstants.CLICK)
            onClick()
        }
    }

    // Updates pill icon/tint/text and hangs the connected network name underneath like a swaying pendulum.
    fun updateStatus(status: NetworkStatus, colorize: Boolean) {
        val connected = status.isConnected
        isConnectedState = connected

        val iconRes = when {
            status.isEthernet -> R.drawable.ic_ethernet
            status.isWifi -> R.drawable.ic_wifi
            else -> R.drawable.ic_wifi_off
        }
        val activeTint = if (connected) {
            if (colorize) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_TEXT_PRIMARY
        } else {
            if (colorize) UiHelpers.COLOR_ERR_ROSE else UiHelpers.COLOR_TEXT_MUTED
        }
        val pillStroke = if (connected && colorize) {
            UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.85f)
        } else if (!connected && colorize) {
            UiHelpers.withAlpha(UiHelpers.COLOR_ERR_ROSE, 0.72f)
        } else {
            UiHelpers.COLOR_STROKE_SUBTLE
        }
        val pillFill = if (connected && colorize) {
            UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.14f)
        } else {
            UiHelpers.COLOR_SURFACE_GLASS
        }

        pillRow.background = UiHelpers.focusableBackground(
            context,
            normalFill = pillFill,
            focusedFill = if (connected && colorize) UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.30f) else 0x4EFFFFFF.toInt(),
            normalStroke = pillStroke,
            focusedStroke = UiHelpers.COLOR_STROKE_FOCUS,
            radiusDp = 999f
        )

        iconView.setImageResource(iconRes)
        iconView.imageTintList = ColorStateList.valueOf(activeTint)
        stringCanvas.setTint(activeTint)

        val pillLabel = when {
            status.isEthernet -> "LAN"
            status.isWifi -> "WI-FI"
            else -> context.getString(R.string.label_offline)
        }
        pillTextView.text = pillLabel
        pillTextView.setTextColor(if (connected) UiHelpers.COLOR_TEXT_PRIMARY else activeTint)

        val hangingName = when {
            status.isEthernet -> context.getString(R.string.label_ethernet_connected)
            status.isWifi -> status.ssid?.takeIf { it.isNotBlank() } ?: context.getString(R.string.label_status_connected)
            else -> ""
        }
        val displayHanging = if (connected && status.isVpnActive) "$hangingName • VPN" else hangingName

        contentDescription = if (connected && displayHanging.isNotBlank()) "$pillLabel, $displayHanging" else pillLabel

        if (connected && displayHanging.isNotBlank()) {
            ssidTagView.text = displayHanging
            ssidTagView.setTextColor(if (colorize) 0xFFCCFBEF.toInt() else UiHelpers.COLOR_TEXT_SECONDARY)
            pendulumWrap.visibility = VISIBLE
            startSwingIfActive()
        } else {
            pendulumWrap.visibility = GONE
            stopSwing()
            pendulumWrap.rotation = 0f
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        if (paused) stopSwing() else startSwingIfActive()
    }

    private fun startSwingIfActive() {
        if (!isConnectedState || isPaused || !isAttachedToWindow || windowVisibility != VISIBLE) return
        if (swingAnimator != null) return
        swingAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 3400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val phase = anim.animatedValue as Float
                val s = sin(phase.toDouble()).toFloat()
                pendulumWrap.pivotX = (pendulumWrap.width * 0.5f).coerceAtLeast(1f)
                pendulumWrap.pivotY = 0f
                pendulumWrap.rotation = s * 5.0f
                stringCanvas.bendPhase = phase
            }
            start()
        }
    }

    private fun stopSwing() {
        swingAnimator?.cancel()
        swingAnimator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startSwingIfActive()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) stopSwing() else startSwingIfActive()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopSwing()
    }
}
