/*
 * ============================================================================
 * File: WifiPanelBuilder.kt
 * Why it exists: Dedicated crystal-glass roll-down Wi-Fi & Network panel
 *                anchored directly beneath the top-bar WI-FI pill.
 * What it does: Displays live connection status, SSID, IP, VPN state, Refresh,
 *               one-tap Android inline Internet Toggle / Available Networks
 *               panel (API 29+), and full Wi-Fi Settings fallback.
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
import android.widget.TextView
import com.example.R
import com.example.TvRemoteBridge
import com.example.model.NetworkStatus
import kotlin.math.max

object WifiPanelBuilder {

    class Handle(
        val root: FrameLayout,
        val panel: LinearLayout,
        private val onUpdateState: (NetworkStatus, TvRemoteBridge.PairingInfo?) -> Unit
    ) {
        fun updateState(networkStatus: NetworkStatus, pairingInfo: TvRemoteBridge.PairingInfo?) {
            onUpdateState(networkStatus, pairingInfo)
        }
    }

    fun build(
        context: Context,
        networkStatus: NetworkStatus,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        accentColor: Int,
        topAnchorOffsetPx: Int,
        onDismiss: () -> Unit,
        onRefresh: () -> Unit,
        onOpenInternetPanel: () -> Unit,
        onOpenWifiSettings: () -> Unit,
        glassTransparency: Float = 0.78f
    ): Handle {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val panelW = if (sm.isWide) {
            minOf((sm.widthPx * 0.36f).toInt(), UiHelpers.dp(context, 390)).coerceAtLeast(UiHelpers.dp(context, 290))
        } else {
            (sm.widthPx - sm.safeHorizontalPaddingPx * 2).coerceAtLeast(UiHelpers.dp(context, 260))
        }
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

        val pad = UiHelpers.dp(context, 16)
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

        // Header row: Wi-Fi icon + title + Close button.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), 0, 0, UiHelpers.dp(context, 10))
        }
        val headerIcon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 20), UiHelpers.dp(context, 20)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            }
        }
        header.addView(headerIcon)
        header.addView(
            UiHelpers.label(context, "Wi-Fi & Network", 16f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        header.addView(
            UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_close, context.getString(R.string.cd_close), UiHelpers.dp(context, 38)) {
                onDismiss()
            },
            LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48))
        )
        panel.addView(header)

        // Subtle divider hairline.
        panel.addView(
            View(context).apply { setBackgroundColor(0x28FFFFFF) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 1)).apply {
                bottomMargin = UiHelpers.dp(context, 12)
            }
        )

        // Live connection status card.
        val statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.liquidGlassLayer(context, 0x16FFFFFF, 16f, 0x60FFFFFF, 1.1f)
        }
        val statusTitleTv = UiHelpers.label(context, "", 15f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val statusSubTv = UiHelpers.label(context, "", 12.5f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            maxLines = 2
            setPadding(0, UiHelpers.dp(context, 4), 0, 0)
        }
        statusCard.addView(statusTitleTv)
        statusCard.addView(statusSubTv)
        panel.addView(statusCard)

        // Primary action: Inline Android Internet Toggle / Available Networks panel (API 29+).
        val toggleBtn = UiHelpers.dynamicPillButton(
            context,
            R.drawable.ic_wifi,
            context.getString(R.string.label_wifi_panel),
            pillHeightPx = UiHelpers.dp(context, 44),
            pillIconSizePx = UiHelpers.dp(context, 18),
            pillTextSizeSp = 13.5f,
            bgColor = UiHelpers.withAlpha(accentColor, 0.24f),
            focusedBg = UiHelpers.withAlpha(accentColor, 0.48f),
            contentDescription = context.getString(R.string.label_wifi_panel)
        ) {
            onOpenInternetPanel()
        }.apply {
            tag = "wifi_panel_toggle"
            minimumHeight = UiHelpers.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48)).apply {
                topMargin = UiHelpers.dp(context, 12)
            }
        }
        panel.addView(toggleBtn)

        // Secondary action row: Refresh + Full Wi-Fi Settings.
        val secRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        val refreshBtn = UiHelpers.dynamicPillButton(
            context,
            R.drawable.ic_reset,
            context.getString(R.string.label_refresh),
            pillHeightPx = UiHelpers.dp(context, 42),
            pillIconSizePx = UiHelpers.dp(context, 16),
            pillTextSizeSp = 13f,
            bgColor = 0x16FFFFFF,
            focusedBg = 0x3CFFFFFF
        ) {
            onRefresh()
        }.apply {
            tag = "wifi_panel_refresh"
            minimumHeight = UiHelpers.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1f).apply {
                marginEnd = UiHelpers.dp(context, 8)
            }
        }
        val fullSettingsBtn = UiHelpers.dynamicPillButton(
            context,
            R.drawable.ic_settings,
            context.getString(R.string.label_wifi_settings),
            pillHeightPx = UiHelpers.dp(context, 42),
            pillIconSizePx = UiHelpers.dp(context, 16),
            pillTextSizeSp = 13f,
            bgColor = 0x16FFFFFF,
            focusedBg = 0x3CFFFFFF
        ) {
            onOpenWifiSettings()
        }.apply {
            tag = "wifi_panel_settings"
            minimumHeight = UiHelpers.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1.3f)
        }
        secRow.addView(refreshBtn)
        secRow.addView(fullSettingsBtn)
        panel.addView(secRow)

        fun applyState(net: NetworkStatus, pair: TvRemoteBridge.PairingInfo?) {
            val tint = if (net.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE
            headerIcon.setImageResource(
                when {
                    net.isEthernet -> R.drawable.ic_ethernet
                    net.isWifi -> R.drawable.ic_wifi
                    else -> R.drawable.ic_wifi_off
                }
            )
            headerIcon.imageTintList = ColorStateList.valueOf(tint)

            val name = when {
                net.isEthernet -> context.getString(R.string.label_ethernet_connected)
                net.isWifi -> net.ssid?.takeIf { it.isNotBlank() } ?: context.getString(R.string.label_wifi_connected)
                else -> context.getString(R.string.label_offline)
            }
            statusTitleTv.text = name
            statusTitleTv.setTextColor(if (net.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE)

            val ipTxt = pair?.ip?.takeIf { it != "0.0.0.0" } ?: "—"
            val stateWord = if (net.isConnected) context.getString(R.string.label_status_connected) else context.getString(R.string.label_status_disconnected)
            val vpnPart = if (net.isConnected && net.isVpnActive) " • VPN" else ""
            statusSubTv.text = "$stateWord$vpnPart  •  IP: $ipTxt"
        }

        applyState(networkStatus, pairingInfo)

        val panelLp = FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = max(topAnchorOffsetPx, sm.safeTopPaddingPx + UiHelpers.dp(context, 52))
            marginEnd = edgePad
            marginStart = edgePad
        }
        backdrop.addView(panel, panelLp)

        return Handle(backdrop, panel, ::applyState)
    }
}
