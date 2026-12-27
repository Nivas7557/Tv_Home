/*
 * ============================================================================
 * File: NotificationPanelBuilder.kt
 * Why it exists: Builds the lightweight crystal-clear roll-down Notifications
 *                panel anchored below the top-right bell icon.
 * What it does: Smooth GPU roll-down reveal (scaleY + alpha + translationY),
 *               in-place list refresh with zero view-tree thrashing, safe
 *               D-pad focus routing, dismiss / clear all, and graceful
 *               one-tap Notification Access guidance when not yet enabled.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.data.NotificationFeedService
import kotlin.math.max

object NotificationPanelBuilder {

    class Handle(
        val root: FrameLayout,
        val panel: LinearLayout,
        private val onUpdateItems: (List<NotificationFeedService.NotifItem>, Boolean) -> Unit
    ) {
        fun updateItems(items: List<NotificationFeedService.NotifItem>, accessGranted: Boolean) {
            onUpdateItems(items, accessGranted)
        }
    }

    fun build(
        context: Context,
        items: List<NotificationFeedService.NotifItem>,
        accessGranted: Boolean,
        accentColor: Int,
        topAnchorOffsetPx: Int,
        onDismiss: () -> Unit,
        onOpenItem: (String) -> Unit,
        onDismissItem: (String) -> Unit,
        onClearAll: () -> Unit,
        onOpenAccessSettings: () -> Unit,
        glassTransparency: Float = 0.78f
    ): Handle {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val panelW = if (sm.isWide) {
            minOf((sm.widthPx * 0.38f).toInt(), UiHelpers.dp(context, 420)).coerceAtLeast(UiHelpers.dp(context, 300))
        } else {
            (sm.widthPx - sm.safeHorizontalPaddingPx * 2).coerceAtLeast(UiHelpers.dp(context, 260))
        }
        val maxListH = (sm.heightPx * 0.56f).toInt().coerceAtLeast(UiHelpers.dp(context, 180))
        val edgePad = sm.safeHorizontalPaddingPx

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { onDismiss() }
            alpha = 0f
            animate()
                .alpha(1f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
        }

        val pad = UiHelpers.dp(context, 14)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = UiHelpers.liquidGlassPanelBackground(
                context,
                radiusDp = 22f,
                tintColor = UiHelpers.panelGlassTintColor(glassTransparency),
                strokeColor = 0xE6FFFFFF.toInt()
            )
            elevation = UiHelpers.dpF(context, 18f)
            isClickable = true
            pivotY = 0f
            scaleY = 0.86f
            alpha = 0f
            translationY = -UiHelpers.dpF(context, 12f)
            animate()
                .scaleY(1f)
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(LauncherMetrics.SPRING_EASE)
                .withLayer()
                .start()
        }

        // Fixed header row: Bell icon + Notifications title + Clear All pill + Close button.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), 0, UiHelpers.dp(context, 2), UiHelpers.dp(context, 10))
        }
        header.addView(
            UiHelpers.icon(context, R.drawable.ic_notifications, 20, accentColor),
            LinearLayout.LayoutParams(UiHelpers.dp(context, 20), UiHelpers.dp(context, 20)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            }
        )
        val titleTv = UiHelpers.label(
            context,
            context.getString(R.string.label_notifications),
            16f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = true,
            bold = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleTv)

        val clearAllBtn = UiHelpers.dynamicPillButton(
            context,
            R.drawable.ic_close,
            context.getString(R.string.label_notifications_clear_all),
            pillHeightPx = UiHelpers.dp(context, 36),
            pillIconSizePx = UiHelpers.dp(context, 14),
            pillTextSizeSp = 12f,
            bgColor = 0x16FFFFFF,
            focusedBg = 0x3CFFFFFF,
            contentDescription = context.getString(R.string.label_notifications_clear_all)
        ) {
            onClearAll()
        }.apply {
            minimumHeight = UiHelpers.dp(context, 48)
            visibility = if (accessGranted && items.isNotEmpty()) View.VISIBLE else View.GONE
        }
        header.addView(
            clearAllBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48)).apply {
                marginEnd = UiHelpers.dp(context, 6)
            }
        )

        val closeBtn = UiHelpers.dynamicCircleIconButton(
            context,
            R.drawable.ic_close,
            context.getString(R.string.cd_close),
            UiHelpers.dp(context, 38)
        ) {
            onDismiss()
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48)))
        panel.addView(header)

        // Subtle separator line keeping scrolled items strictly below header.
        panel.addView(
            View(context).apply { setBackgroundColor(0x28FFFFFF) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 1)).apply {
                bottomMargin = UiHelpers.dp(context, 8)
            }
        )

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(UiHelpers.dp(context, 2), UiHelpers.dp(context, 2), UiHelpers.dp(context, 2), UiHelpers.dp(context, 4))
        }
        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipChildren = true
            clipToPadding = true
            addView(listContainer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scrollView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        fun renderList(nextItems: List<NotificationFeedService.NotifItem>, hasAccess: Boolean) {
            clearAllBtn.visibility = if (hasAccess && nextItems.isNotEmpty()) View.VISIBLE else View.GONE
            listContainer.removeAllViews()

            if (!hasAccess) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 14), UiHelpers.dp(context, 14), UiHelpers.dp(context, 14))
                    background = UiHelpers.liquidGlassLayer(context, 0x16FFFFFF, 16f, 0x55FFFFFF, 1.1f)
                }
                card.addView(
                    UiHelpers.label(
                        context,
                        context.getString(R.string.label_notifications_access_title),
                        14.5f,
                        UiHelpers.COLOR_TEXT_PRIMARY,
                        bold = true
                    )
                )
                card.addView(
                    UiHelpers.label(
                        context,
                        context.getString(R.string.label_notifications_access_hint),
                        12.5f,
                        UiHelpers.COLOR_TEXT_MUTED
                    ).apply {
                        setPadding(0, UiHelpers.dp(context, 6), 0, UiHelpers.dp(context, 12))
                    }
                )
                val enableBtn = UiHelpers.dynamicPillButton(
                    context,
                    R.drawable.ic_settings,
                    context.getString(R.string.label_notifications_enable),
                    pillHeightPx = UiHelpers.dp(context, 42),
                    pillIconSizePx = UiHelpers.dp(context, 16),
                    pillTextSizeSp = 13f,
                    bgColor = UiHelpers.withAlpha(accentColor, 0.22f),
                    focusedBg = UiHelpers.withAlpha(accentColor, 0.44f),
                    contentDescription = context.getString(R.string.label_notifications_enable)
                ) {
                    onOpenAccessSettings()
                }.apply {
                    minimumHeight = UiHelpers.dp(context, 48)
                }
                card.addView(enableBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48)))
                listContainer.addView(card)
                return
            }

            if (nextItems.isEmpty()) {
                val emptyTv = UiHelpers.label(
                    context,
                    context.getString(R.string.label_notifications_empty),
                    13.5f,
                    UiHelpers.COLOR_TEXT_MUTED
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 24), UiHelpers.dp(context, 12), UiHelpers.dp(context, 24))
                }
                listContainer.addView(emptyTv)
                return
            }

            val now = System.currentTimeMillis()
            for ((index, item) in nextItems.withIndex()) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    minimumHeight = UiHelpers.dp(context, 56)
                    setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 10), UiHelpers.dp(context, 6), UiHelpers.dp(context, 10))
                    background = UiHelpers.focusableBackground(
                        context,
                        normalFill = 0x14FFFFFF,
                        focusedFill = 0x36FFFFFF,
                        normalStroke = 0x40FFFFFF,
                        focusedStroke = accentColor,
                        radiusDp = 14f,
                        strokeNormalDp = 1f,
                        strokeFocusedDp = 2f
                    )
                    setOnClickListener { onOpenItem(item.key) }
                }
                UiHelpers.attachFocusScale(row, focusedScale = 1.02f)

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = UiHelpers.dp(context, 6)
                    }
                }
                val metaRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                metaRow.addView(
                    UiHelpers.label(context, item.appName, 11.5f, accentColor, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                metaRow.addView(
                    UiHelpers.label(context, formatRelativeTime(context, now - item.postedAtMs), 11f, UiHelpers.COLOR_TEXT_MUTED).apply {
                        maxLines = 1
                    }
                )
                textCol.addView(metaRow)

                textCol.addView(
                    UiHelpers.label(context, item.title, 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                    }
                )
                if (item.text.isNotBlank()) {
                    textCol.addView(
                        UiHelpers.label(context, item.text, 12f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                        }
                    )
                }
                row.addView(textCol)

                if (item.isClearable) {
                    val dismissIcon = ImageView(context).apply {
                        setImageResource(R.drawable.ic_close)
                        imageTintList = ColorStateList.valueOf(UiHelpers.COLOR_TEXT_MUTED)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        val sz = UiHelpers.dp(context, 16)
                        layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
                    }
                    val dismissBtn = FrameLayout(context).apply {
                        isFocusable = true
                        isClickable = true
                        minimumWidth = UiHelpers.dp(context, 48)
                        minimumHeight = UiHelpers.dp(context, 48)
                        contentDescription = context.getString(R.string.cd_close)
                        background = UiHelpers.focusableBackground(
                            context,
                            normalFill = 0x00FFFFFF,
                            focusedFill = 0x33FFFFFF,
                            normalStroke = 0x00FFFFFF,
                            focusedStroke = UiHelpers.COLOR_STROKE_FOCUS,
                            radiusDp = 999f,
                            strokeNormalDp = 0f,
                            strokeFocusedDp = 1.6f
                        )
                        addView(dismissIcon)
                        setOnClickListener { onDismissItem(item.key) }
                    }
                    row.addView(dismissBtn, LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48)))
                }

                listContainer.addView(
                    row,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (index > 0) topMargin = UiHelpers.dp(context, 8)
                    }
                )
            }
        }

        // Constrain ScrollView height lazily after measurement so panel grows smoothly up to maxListH.
        scrollView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val lp = v.layoutParams ?: return@addOnLayoutChangeListener
            val desired = minOf(listContainer.measuredHeight, maxListH)
            if (listContainer.measuredHeight > maxListH && lp.height != maxListH) {
                lp.height = maxListH
                v.layoutParams = lp
            } else if (listContainer.measuredHeight <= maxListH && lp.height != LinearLayout.LayoutParams.WRAP_CONTENT && desired > 0) {
                lp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                v.layoutParams = lp
            }
        }

        renderList(items, accessGranted)

        val panelLp = FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = max(topAnchorOffsetPx, sm.safeTopPaddingPx + UiHelpers.dp(context, 52))
            marginEnd = edgePad
            marginStart = edgePad
        }
        backdrop.addView(panel, panelLp)

        return Handle(backdrop, panel) { nextItems, hasAccess ->
            renderList(nextItems, hasAccess)
        }
    }

    private fun formatRelativeTime(context: Context, ageMs: Long): String {
        val mins = (ageMs / 60_000L).toInt()
        return when {
            mins < 1 -> context.getString(R.string.label_notifications_just_now)
            mins < 60 -> "${mins}m"
            mins < 1440 -> "${mins / 60}h"
            else -> "${mins / 1440}d"
        }
    }
}
