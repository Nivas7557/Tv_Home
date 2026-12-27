/*
 * ============================================================================
 * File: NotificationBellView.kt
 * Why it exists: Circular crystal-glass Notifications bell button for the top
 *                bar with a subtle glowing dot indicator whenever unread
 *                notifications exist.
 * What it does: Zero allocations inside onDraw; GPU-friendly pulse animation
 *               runs strictly when count > 0 and view is visible & unpaused.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.SoundEffectConstants
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.example.R

class NotificationBellView(
    context: Context,
    pillHeightPx: Int,
    onClick: () -> Unit
) : FrameLayout(context) {

    private val bellIcon: ImageView
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = UiHelpers.COLOR_CYAN
    }
    private val dotCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = UiHelpers.COLOR_OK_GREEN
    }
    private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = UiHelpers.dpF(context, 1.4f)
        color = 0xE608101E.toInt()
    }

    private var dotCount: Int = 0
    private var pulsePhase: Float = 0.6f
    private var isPaused: Boolean = false
    private var pulseAnimator: ValueAnimator? = null

    init {
        val touchSize = maxOf(pillHeightPx, UiHelpers.dp(context, 48))
        layoutParams = LayoutParams(touchSize, touchSize)
        minimumWidth = touchSize
        minimumHeight = touchSize
        isFocusable = true
        isClickable = true
        clipChildren = false
        clipToPadding = false
        contentDescription = context.getString(R.string.cd_notifications)
        background = UiHelpers.focusableBackground(
            context,
            normalFill = UiHelpers.COLOR_SURFACE_GLASS,
            focusedFill = 0x38FFFFFF.toInt(),
            normalStroke = UiHelpers.COLOR_STROKE_SUBTLE,
            focusedStroke = UiHelpers.COLOR_STROKE_FOCUS,
            radiusDp = 999f,
            strokeNormalDp = 1.4f,
            strokeFocusedDp = 2.4f
        )

        val iconPx = (pillHeightPx * 0.44f).toInt().coerceIn(UiHelpers.dp(context, 18), UiHelpers.dp(context, 26))
        bellIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_notifications)
            imageTintList = ColorStateList.valueOf(UiHelpers.COLOR_TEXT_PRIMARY)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LayoutParams(iconPx, iconPx, Gravity.CENTER)
        }
        addView(bellIcon)

        UiHelpers.attachFocusScale(this, focusedScale = 1.08f)
        setOnClickListener {
            playSoundEffect(SoundEffectConstants.CLICK)
            onClick()
        }
    }

    // Updates notification count and starts/stops the glowing dot pulse smoothly in-place.
    fun setNotificationCount(count: Int, accentColor: Int = UiHelpers.COLOR_OK_GREEN) {
        val safeCount = count.coerceAtLeast(0)
        dotCorePaint.color = accentColor
        dotHaloPaint.color = accentColor
        if (dotCount != safeCount) {
            dotCount = safeCount
            contentDescription = if (safeCount > 0) {
                "${context.getString(R.string.cd_notifications)} ($safeCount)"
            } else {
                context.getString(R.string.cd_notifications)
            }
            if (safeCount > 0) {
                startPulseIfActive()
            } else {
                stopPulse()
            }
            invalidate()
        } else if (safeCount > 0) {
            startPulseIfActive()
            invalidate()
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        if (paused) stopPulse() else startPulseIfActive()
    }

    private fun startPulseIfActive() {
        if (dotCount <= 0 || isPaused || !isAttachedToWindow || windowVisibility != VISIBLE) return
        if (pulseAnimator != null) return
        pulseAnimator = ValueAnimator.ofFloat(0.28f, 1.0f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                pulsePhase = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (dotCount <= 0) return
        val cx = width * 0.68f
        val cy = height * 0.30f
        val coreR = UiHelpers.dpF(context, 4.2f)
        val haloR = coreR + UiHelpers.dpF(context, 3.2f) * pulsePhase + UiHelpers.dpF(context, 1.8f)

        dotHaloPaint.alpha = (95f * pulsePhase + 35f).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, haloR, dotHaloPaint)
        canvas.drawCircle(cx, cy, coreR, dotCorePaint)
        canvas.drawCircle(cx, cy, coreR + UiHelpers.dpF(context, 0.4f), dotRingPaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startPulseIfActive()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) stopPulse() else startPulseIfActive()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopPulse()
    }
}
