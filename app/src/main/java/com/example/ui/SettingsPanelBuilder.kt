/*
 * ============================================================================
 * File: SettingsPanelBuilder.kt
 * Why it exists: Constructs the Android TV Quick Settings right-edge overlay
 *                side-panel with dynamic screen/DPI-proportional sizing,
 *                instant action tiles, and categorized All Settings controls.
 * What it does: Pure Kotlin + Android Views with zero hardcoded brands, zero
 *               clipped focus rings, accessible >=48dp touch targets, live
 *               network status, and smooth in-place refresh (scroll & focus safe).
 * ============================================================================
 */
package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.example.BuildConfig
import com.example.R
import com.example.TvRemoteBridge
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme
import com.example.model.NetworkStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SettingsPanelBuilder {

    // Decoupled callbacks for every system action and launcher tweak.
    data class Callbacks(
        val onClose: () -> Unit,
        val onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit,
        val onPreviewSkyIntensity: (Float) -> Unit,
        val onPreviewScreensaver: () -> Unit,
        val onOpenDefaultHome: () -> Unit,
        val onOpenSystemSettings: () -> Unit,
        val onResetDefaults: () -> Unit,
        val onRefreshRemote: () -> Unit,
        val onOpenTvInputs: () -> Unit,
        val onOpenWifiSettings: () -> Unit,
        val onOpenDisplaySettings: () -> Unit,
        val onOpenSoundSettings: () -> Unit,
        val onOpenBluetoothSettings: () -> Unit,
        val onOpenManageApps: () -> Unit,
        val onOpenAppLibrary: () -> Unit,
        val onOpenDateSettings: () -> Unit
    )

    // Handle exposing live scroll offset and in-place state updates so refreshes never recreate views or steal focus.
    class Handle(
        val root: FrameLayout,
        val scrollView: ScrollView,
        private val onUpdateState: (LauncherPreferences, NetworkStatus, TvRemoteBridge.PairingInfo?) -> Unit
    ) {
        fun updateState(
            prefs: LauncherPreferences,
            networkStatus: NetworkStatus,
            pairingInfo: TvRemoteBridge.PairingInfo?
        ) {
            onUpdateState(prefs, networkStatus, pairingInfo)
        }
    }

    private class QuickTileRef(
        val root: LinearLayout,
        val icon: ImageView,
        val title: TextView,
        val sub: TextView
    )

    private class SwitchRef(
        val root: LinearLayout,
        val icon: ImageView,
        val badge: TextView
    )

    // Builds the frosted glass right-edge Quick Settings overlay panel.
    fun build(
        context: Context,
        prefs: LauncherPreferences,
        networkStatus: NetworkStatus,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        isWideScreen: Boolean,
        animateEnter: Boolean = true,
        restoreScrollY: Int = 0,
        callbacks: Callbacks
    ): Handle {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val panelWidth = sm.quickSettingsPanelWidthPx
        var currentPrefs = prefs
        val accent = prefs.theme.accentColor
        val edgeMargin = (minOf(sm.widthPx, sm.heightPx) * (if (isWideScreen) 0.016f else 0.020f)).toInt()
            .coerceIn(UiHelpers.dp(context, 10), UiHelpers.dp(context, 22))
        val padH = sm.cardPaddingPx
        val padV = sm.cardPaddingPx
        val focusRoom = UiHelpers.dp(context, 6)
        var isClosing = false

        lateinit var smoothClose: () -> Unit

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x8802050A.toInt())
            isClickable = true
            setOnClickListener { smoothClose() }
            if (animateEnter) {
                alpha = 0f
                animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
            }
        }
        UiHelpers.applySystemBarInsets(backdrop, edgeMargin, edgeMargin, edgeMargin, edgeMargin)

        val panelLp = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.MATCH_PARENT).apply {
            gravity = Gravity.END
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiHelpers.liquidGlassPanelBackground(context, sm.panelRadiusDp)
            setPadding(padH - focusRoom, padV, padH - focusRoom, padV - focusRoom)
            clipChildren = false
            clipToPadding = false
            isClickable = true

            if (animateEnter) {
                translationX = (panelWidth + edgeMargin).toFloat()
                animate()
                    .translationX(0f)
                    .setDuration(LauncherMetrics.GLIDE_DURATION_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withLayer()
                    .start()
            }
        }

        smoothClose = {
            if (!isClosing) {
                isClosing = true
                backdrop.animate().cancel()
                panel.animate().cancel()
                backdrop.animate().alpha(0f).setDuration(LauncherMetrics.OVERLAY_EXIT_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
                panel.animate()
                    .translationX((panelWidth + edgeMargin).toFloat())
                    .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withLayer()
                    .withEndAction { callbacks.onClose() }
                    .start()
            }
        }

        // Header: Title + Clock + Version + Close button.
        val headerTitleTv: TextView
        val header = buildHeader(context, sm, prefs.use24HourClock, accent, smoothClose).also { hdr ->
            hdr.setPadding(focusRoom, 0, focusRoom, 0)
            headerTitleTv = hdr.findViewWithTag("qs_header_title")
        }
        panel.addView(header)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = sm.itemGapPx
            }
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }

        // 1. Quick Action 2-column grid
        content.addView(sectionHeader(context, sm, R.drawable.ic_tune, context.getString(R.string.label_quick_settings), first = true))
        val (qaGrid, qaRefs) = buildQuickActionTiles(context, sm, prefs, networkStatus, callbacks)
        content.addView(qaGrid)

        // 2. All Settings categories
        content.addView(sectionHeader(context, sm, R.drawable.ic_settings, context.getString(R.string.label_all_settings)))

        // Category A: Network & Internet (live connection state + VPN badge)
        val netCard = buildCategoryCard(
            context = context,
            sm = sm,
            iconRes = R.drawable.ic_wifi,
            iconTint = if (networkStatus.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE,
            title = context.getString(R.string.label_network_internet),
            subtitle = "",
            actionLabel = context.getString(R.string.label_open_network_settings),
            actionTag = "qs_btn_network",
            onAction = { callbacks.onOpenWifiSettings() }
        )
        val netCardIcon = netCard.findViewWithTag<ImageView>("cat_icon")
        val netCardSub = netCard.findViewWithTag<TextView>("cat_sub")
        val netCardBtn = netCard.findViewWithTag<LinearLayout>("qs_btn_network")
        val netCardBtnIcon = netCardBtn.getChildAt(0) as? ImageView
        content.addView(netCard)

        // Category B: Display & Sound
        content.addView(buildDisplayAndSoundCard(context, sm, prefs, callbacks))

        // Category C: Remotes & Accessories
        val remoteRefs = buildRemotePairingCard(context, sm, pairingInfo, accent, callbacks)
        content.addView(remoteRefs.card)

        // Category D: Apps
        content.addView(buildAppsCategoryCard(context, sm, callbacks))

        // Category E: TV Home Customizer (every preference exposed & persisted)
        val customizerRefs = buildLauncherCustomizerCard(context, sm, prefs, { currentPrefs }, callbacks.onUpdatePrefs)
        content.addView(customizerRefs.card)

        // Category F: System Preferences
        content.addView(buildSystemCategoryCard(context, sm, callbacks))

        scroll.addView(content)
        panel.addView(scroll)
        backdrop.addView(panel, panelLp)

        fun applyState(
            nextPrefs: LauncherPreferences,
            nextNet: NetworkStatus,
            nextPair: TvRemoteBridge.PairingInfo?
        ) {
            currentPrefs = nextPrefs
            val nextAccent = nextPrefs.theme.accentColor

            val timeStr = SimpleDateFormat(if (nextPrefs.use24HourClock) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date())
            headerTitleTv.text = "${context.getString(R.string.app_name)}  •  $timeStr"

            // Update Quick Action tiles in-place
            val netIcon = when {
                nextNet.isEthernet -> R.drawable.ic_ethernet
                nextNet.isWifi -> R.drawable.ic_wifi
                else -> R.drawable.ic_wifi_off
            }
            val netLabel = when {
                nextNet.isEthernet -> context.getString(R.string.label_ethernet_connected)
                nextNet.isWifi -> context.getString(R.string.label_wifi_connected)
                else -> context.getString(R.string.label_offline)
            }
            val netTint = if (nextNet.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE
            val netSub = buildString {
                append(context.getString(if (nextNet.isConnected) R.string.label_on else R.string.label_off))
                if (nextNet.isVpnActive) append(" • ").append(context.getString(R.string.label_vpn_on))
            }
            styleQuickTile(context, sm, qaRefs.wifi, netIcon, netLabel, nextNet.isConnected, netTint, netSub)
            styleQuickTile(context, sm, qaRefs.clock24h, R.drawable.ic_clock, context.getString(R.string.label_qs_24h), nextPrefs.use24HourClock, nextAccent, if (nextPrefs.use24HourClock) "24h" else "12h")
            styleQuickTile(context, sm, qaRefs.glow, R.drawable.ic_glow, context.getString(R.string.label_qs_glow), nextPrefs.ambientGlowEnabled, nextAccent, null)

            // Update Network card in-place
            netCardIcon.setImageResource(netIcon)
            netCardIcon.imageTintList = ColorStateList.valueOf(netTint)
            netCardBtnIcon?.setImageResource(netIcon)
            netCardBtnIcon?.imageTintList = ColorStateList.valueOf(netTint)
            val netIpSuffix = nextPair?.ip?.takeIf { it != "0.0.0.0" && nextNet.isConnected }?.let { " • $it" }.orEmpty()
            val vpnSuffix = if (nextNet.isVpnActive) " • ${context.getString(R.string.label_vpn_on)}" else ""
            netCardSub.text = if (nextNet.isConnected) "$netLabel$netIpSuffix$vpnSuffix" else context.getString(R.string.label_waiting_network)

            // Update Remote Pairing card in-place
            val dotColor = if (nextPair?.isListening == true && nextPair.ip != "0.0.0.0") UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_WARN_AMBER
            remoteRefs.dot.background = UiHelpers.roundRect(context, dotColor, 999f)
            val ipText = nextPair?.ip?.takeIf { it != "0.0.0.0" } ?: "—"
            remoteRefs.ipVal.text = ipText
            remoteRefs.portVal.text = nextPair?.wifiPort?.toString() ?: "—"
            remoteRefs.pinVal.text = nextPair?.pairCode ?: "------"
            remoteRefs.hint.text = if (ipText == "—") context.getString(R.string.label_waiting_network) else context.getString(R.string.label_remote_hint)

            // Update Customizer controls in-place
            customizerRefs.themeSwatches.forEach { (theme, swatch) ->
                val selected = nextPrefs.theme == theme
                swatch.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = theme.baseColor,
                    focusedFill = theme.baseColor,
                    normalStroke = if (selected) theme.accentColor else 0x33FFFFFF,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = sm.cardRadiusDp * 0.85f,
                    strokeNormalDp = if (selected) 2f else 1f,
                    strokeFocusedDp = 2.5f
                )
            }
            customizerRefs.focusChips.forEach { (style, chip) ->
                val selected = nextPrefs.focusStyle == style
                chip.setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                chip.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = if (selected) nextAccent else 0x22FFFFFF,
                    focusedFill = if (selected) nextAccent else 0x40FFFFFF,
                    normalStroke = if (selected) nextAccent else 0x2EFFFFFF,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = 999f
                )
            }
            customizerRefs.slotsValueTv.text = nextPrefs.visibleSlots.toString()
            updateSwitchRef(context, sm, customizerRefs.wifiColorSwitch, nextPrefs.colorizeWifiStatus, nextAccent)
            updateSwitchRef(context, sm, customizerRefs.librarySwitch, nextPrefs.showLibraryTile, nextAccent)
            updateSwitchRef(context, sm, customizerRefs.compactMenuSwitch, nextPrefs.compactTopMenu, nextAccent)
        }

        applyState(prefs, networkStatus, pairingInfo)

        if (restoreScrollY > 0) {
            scroll.post { scroll.scrollTo(0, restoreScrollY) }
        }
        return Handle(root = backdrop, scrollView = scroll, onUpdateState = ::applyState)
    }

    // Header bar displaying app name, live time, version tag, and dynamic close button.
    private fun buildHeader(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        use24H: Boolean,
        accent: Int,
        onClose: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_tune, sm.iconLgPx, accent),
                LinearLayout.LayoutParams(sm.iconLgPx, sm.iconLgPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = sm.itemGapPx
                }
                val timeStr = SimpleDateFormat(if (use24H) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date())
                val appTitle = "${context.getString(R.string.app_name)}  •  $timeStr"
                addView(UiHelpers.label(context, appTitle, sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                    tag = "qs_header_title"
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                val subText = "${context.getString(R.string.label_quick_settings)}  |  v${BuildConfig.VERSION_NAME}"
                addView(UiHelpers.label(context, subText, sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(titleCol)
            addView(
                UiHelpers.dynamicCircleIconButton(
                    context,
                    R.drawable.ic_close,
                    context.getString(R.string.cd_close),
                    sm.pillHeightPx,
                    onClick = onClose
                ).apply { tag = "qs_btn_close" }
            )
        }
    }

    private class QuickActionRefs(
        val wifi: QuickTileRef,
        val clock24h: QuickTileRef,
        val glow: QuickTileRef
    )

    // 2-column quick action tiles with dynamic height, gaps, icons, and live states.
    private fun buildQuickActionTiles(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        networkStatus: NetworkStatus,
        callbacks: Callbacks
    ): Pair<LinearLayout, QuickActionRefs> {
        val accent = prefs.theme.accentColor
        val halfGap = sm.itemGapPx / 2
        val tileHeight = (sm.pillHeightPx * 1.28f).toInt().coerceAtLeast(UiHelpers.dp(context, 62))
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        fun makeRow(topMarginPx: Int): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = topMarginPx }
        }

        fun tileLp(startPx: Int = 0, endPx: Int = 0) =
            LinearLayout.LayoutParams(0, tileHeight, 1f).apply {
                marginStart = startPx
                marginEnd = endPx
            }

        val netIcon = when {
            networkStatus.isEthernet -> R.drawable.ic_ethernet
            networkStatus.isWifi -> R.drawable.ic_wifi
            else -> R.drawable.ic_wifi_off
        }
        val netLabel = when {
            networkStatus.isEthernet -> context.getString(R.string.label_ethernet_connected)
            networkStatus.isWifi -> context.getString(R.string.label_wifi_connected)
            else -> context.getString(R.string.label_offline)
        }
        val netSub = context.getString(if (networkStatus.isConnected) R.string.label_on else R.string.label_off)

        // Row 1: Inputs & Display
        val r1 = makeRow(0)
        r1.addView(quickActionTile(context, sm, R.drawable.ic_inputs, context.getString(R.string.label_inputs), true, accent, context.getString(R.string.label_open_app), "qs_tile_inputs") {
            callbacks.onOpenTvInputs()
        }.root, tileLp(endPx = halfGap))
        r1.addView(quickActionTile(context, sm, R.drawable.ic_sky, context.getString(R.string.label_display), false, accent, context.getString(R.string.label_open_app), "qs_tile_display") {
            callbacks.onOpenDisplaySettings()
        }.root, tileLp(startPx = halfGap))
        grid.addView(r1)

        // Row 2: Sound & Live Network
        val r2 = makeRow(sm.itemGapPx)
        r2.addView(quickActionTile(context, sm, R.drawable.ic_sound, context.getString(R.string.label_sound), false, accent, context.getString(R.string.label_open_app), "qs_tile_sound") {
            callbacks.onOpenSoundSettings()
        }.root, tileLp(endPx = halfGap))
        val wifiRef = quickActionTile(context, sm, netIcon, netLabel, networkStatus.isConnected, if (networkStatus.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE, netSub, "qs_tile_wifi") {
            callbacks.onOpenWifiSettings()
        }
        r2.addView(wifiRef.root, tileLp(startPx = halfGap))
        grid.addView(r2)

        // Row 3: Remotes & Screensaver
        val r3 = makeRow(sm.itemGapPx)
        r3.addView(quickActionTile(context, sm, R.drawable.ic_bluetooth, context.getString(R.string.label_bluetooth_remotes), false, accent, context.getString(R.string.label_open_app), "qs_tile_bt") {
            callbacks.onOpenBluetoothSettings()
        }.root, tileLp(endPx = halfGap))
        r3.addView(quickActionTile(context, sm, R.drawable.ic_moon, context.getString(R.string.label_screensaver), false, accent, context.getString(R.string.label_qs_preview), "qs_tile_screensaver") {
            callbacks.onPreviewScreensaver()
        }.root, tileLp(startPx = halfGap))
        grid.addView(r3)

        // Row 4: 24h Clock & App Glow toggles
        val r4 = makeRow(sm.itemGapPx)
        val clockRef = quickActionTile(context, sm, R.drawable.ic_clock, context.getString(R.string.label_qs_24h), prefs.use24HourClock, accent, if (prefs.use24HourClock) "24h" else "12h", "qs_tile_24h") {
            callbacks.onUpdatePrefs { it.copy(use24HourClock = !it.use24HourClock) }
        }
        r4.addView(clockRef.root, tileLp(endPx = halfGap))
        val glowRef = quickActionTile(context, sm, R.drawable.ic_glow, context.getString(R.string.label_qs_glow), prefs.ambientGlowEnabled, accent, null, "qs_tile_glow") {
            callbacks.onUpdatePrefs { it.copy(ambientGlowEnabled = !it.ambientGlowEnabled) }
        }
        r4.addView(glowRef.root, tileLp(startPx = halfGap))
        grid.addView(r4)

        return grid to QuickActionRefs(wifiRef, clockRef, glowRef)
    }

    private fun styleQuickTile(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        ref: QuickTileRef,
        iconRes: Int,
        title: String,
        active: Boolean,
        accent: Int,
        subtitle: String?
    ) {
        val bg = if (active) UiHelpers.withAlpha(accent, 0.34f) else 0x26FFFFFF
        val focusedBg = if (active) UiHelpers.withAlpha(accent, 0.52f) else 0x42FFFFFF
        val stroke = if (active) UiHelpers.withAlpha(accent, 0.85f) else UiHelpers.COLOR_STROKE_SUBTLE
        ref.root.background = UiHelpers.focusableBackground(context, bg, focusedBg, stroke, UiHelpers.COLOR_WHITE, sm.cardRadiusDp)
        ref.icon.setImageResource(iconRes)
        ref.icon.imageTintList = ColorStateList.valueOf(if (active) accent else UiHelpers.COLOR_TEXT_PRIMARY)
        ref.title.text = title
        ref.sub.text = subtitle ?: context.getString(if (active) R.string.label_on else R.string.label_off)
        ref.sub.setTextColor(if (active) accent else UiHelpers.COLOR_TEXT_SECONDARY)
    }

    // High-contrast interactive quick action tile with dynamic spacing & ellipsized labels.
    private fun quickActionTile(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        active: Boolean,
        accent: Int,
        subtitle: String?,
        viewTag: String,
        onClick: () -> Unit
    ): QuickTileRef {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.65f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconMdPx, if (active) accent else UiHelpers.COLOR_TEXT_PRIMARY)
        val titleTv = UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = UiHelpers.label(
            context,
            subtitle ?: context.getString(if (active) R.string.label_on else R.string.label_off),
            sm.captionTextSizeSp,
            if (active) accent else UiHelpers.COLOR_TEXT_SECONDARY,
            bold = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            setPadding(padH, padV, padH, padV)
            addView(
                iconView,
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(titleTv)
                addView(subTv)
            }
            addView(col)
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
        val ref = QuickTileRef(root, iconView, titleTv, subTv)
        styleQuickTile(context, sm, ref, iconRes, title, active, accent, subtitle)
        return ref
    }

    // Shared crystal liquid-glass card container with unclipped children for clean focus scale animations.
    private fun makeCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        fillColor: Int = 0x22FFFFFF,
        strokeColor: Int = 0x4EFFFFFF
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx)
            background = UiHelpers.liquidGlassLayer(context, fillColor, sm.cardRadiusDp, strokeColor, 1.15f, specularStrength = 0.82f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = sm.itemGapPx }
        }
    }

    // Generic category card container for single-action All Settings sections.
    private fun buildCategoryCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        iconTint: Int,
        title: String,
        subtitle: String,
        actionLabel: String,
        actionTag: String,
        onAction: () -> Unit
    ): LinearLayout {
        val card = makeCard(context, sm)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconMdPx, iconTint).apply { tag = "cat_icon" },
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiHelpers.label(context, title, sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(UiHelpers.label(context, subtitle, sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                    tag = "cat_sub"
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
        }
        card.addView(header)
        card.addView(
            UiHelpers.dynamicPillButton(
                context,
                iconRes,
                actionLabel,
                sm.pillHeightPx,
                sm.iconSmPx,
                sm.bodyTextSizeSp,
                accentTint = iconTint,
                onClick = onAction
            ).apply {
                tag = actionTag
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx).apply {
                    topMargin = sm.itemGapPx
                }
            }
        )
        return card
    }

    // Display & Sound card with live sky intensity SeekBar (zero panel rebuild during drag).
    private fun buildDisplayAndSoundCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        callbacks: Callbacks
    ): LinearLayout {
        val accent = prefs.theme.accentColor
        val card = makeCard(context, sm)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_sky, sm.iconMdPx, accent),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_display_sound), sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        val percent = (prefs.skyIntensity * 100).toInt()
        val sliderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = sm.itemGapPx
            }
            addView(UiHelpers.label(context, context.getString(R.string.label_sky_intensity), sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        val pctLabel = UiHelpers.label(context, "$percent%", sm.captionTextSizeSp * 1.05f, accent, bold = true)
        sliderRow.addView(pctLabel)
        card.addView(sliderRow)

        val seekBar = SeekBar(context).apply {
            tag = "qs_seek_sky"
            max = 100
            progress = percent
            isFocusable = true
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            minimumHeight = sm.pillHeightPx
            setPadding(sm.itemGapPx, sm.itemGapPx / 2, sm.itemGapPx, sm.itemGapPx / 2)
            background = UiHelpers.focusableBackground(
                context,
                normalFill = Color.TRANSPARENT,
                focusedFill = 0x22FFFFFF,
                normalStroke = Color.TRANSPARENT,
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = sm.cardRadiusDp
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    pctLabel.text = "$p%"
                    if (fromUser) {
                        callbacks.onPreviewSkyIntensity(p / 100f)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val finalVal = (seekBar?.progress ?: percent) / 100f
                    callbacks.onUpdatePrefs { it.copy(skyIntensity = finalVal) }
                }
            })
        }
        card.addView(seekBar)

        val halfGap = sm.itemGapPx / 2
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = sm.itemGapPx
            }
        }
        actionsRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_sky, context.getString(R.string.label_display), sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                callbacks.onOpenDisplaySettings()
            }.apply { tag = "qs_btn_display" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginEnd = halfGap }
        )
        actionsRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_sound, context.getString(R.string.label_sound), sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                callbacks.onOpenSoundSettings()
            }.apply { tag = "qs_btn_sound" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginStart = halfGap }
        )
        card.addView(actionsRow)
        return card
    }

    private class RemoteCardRefs(
        val card: LinearLayout,
        val dot: View,
        val ipVal: TextView,
        val portVal: TextView,
        val pinVal: TextView,
        val hint: TextView
    )

    // Remotes & Accessories card with live IP/Port/PIN badges, Copy Code, and Bluetooth shortcut.
    private fun buildRemotePairingCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        info: TvRemoteBridge.PairingInfo?,
        accent: Int,
        callbacks: Callbacks
    ): RemoteCardRefs {
        val card = makeCard(context, sm, UiHelpers.withAlpha(accent, 0.14f), UiHelpers.withAlpha(accent, 0.42f))
        val dotSize = (sm.iconSmPx * 0.55f).toInt().coerceAtLeast(UiHelpers.dp(context, 8))
        val dotColor = if (info?.isListening == true && info.ip != "0.0.0.0") UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_WARN_AMBER
        val dotView = View(context).apply {
            background = UiHelpers.roundRect(context, dotColor, 999f)
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_remote, sm.iconMdPx, accent),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_remote_pairing), sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(dotView)
        }
        card.addView(header)

        val metricsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = sm.itemGapPx
            }
        }
        val ipText = info?.ip?.takeIf { it != "0.0.0.0" } ?: "—"
        val portText = info?.wifiPort?.toString() ?: "—"
        val pinText = info?.pairCode ?: "------"
        val gap = (sm.itemGapPx * 0.7f).toInt()
        val (ipPill, ipValTv) = metricPill(context, sm, context.getString(R.string.label_ip), ipText, 1.45f, false, accent)
        val (portPill, portValTv) = metricPill(context, sm, context.getString(R.string.label_port), portText, 0.8f, false, accent)
        val (pinPill, pinValTv) = metricPill(context, sm, context.getString(R.string.label_pin), pinText, 1.0f, true, accent)
        metricsRow.addView(ipPill)
        metricsRow.addView(portPill.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = gap })
        metricsRow.addView(pinPill.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = gap })
        card.addView(metricsRow)

        val hintText = if (ipText == "—") context.getString(R.string.label_waiting_network) else context.getString(R.string.label_remote_hint)
        val hintTv = UiHelpers.label(context, hintText, sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            setPadding(0, sm.itemGapPx, 0, 0)
        }
        card.addView(hintTv)

        val halfGap = sm.itemGapPx / 2
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = sm.itemGapPx
            }
        }
        btnRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_remote, context.getString(R.string.label_copy_remote_code), sm.pillHeightPx, sm.iconSmPx, sm.captionTextSizeSp * 1.06f, accentTint = accent) {
                val bridgeSnippet = "IP: ${ipValTv.text} | Port: ${portValTv.text} | PIN: ${pinValTv.text}"
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("TVHomeRemote", bridgeSnippet))
                Toast.makeText(context, R.string.label_code_copied, Toast.LENGTH_SHORT).show()
            }.apply { tag = "qs_btn_copy_pin" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginEnd = halfGap }
        )
        btnRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_bluetooth, context.getString(R.string.label_open_bluetooth_settings), sm.pillHeightPx, sm.iconSmPx, sm.captionTextSizeSp * 1.06f) {
                callbacks.onOpenBluetoothSettings()
            }.apply { tag = "qs_btn_bt" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginStart = halfGap }
        )
        card.addView(btnRow)
        return RemoteCardRefs(card, dotView, ipValTv, portValTv, pinValTv, hintTv)
    }

    // Small dynamic metric badge for IP, Port, and PIN.
    private fun metricPill(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        title: String,
        value: String,
        weight: Float,
        highlight: Boolean,
        accent: Int
    ): Pair<LinearLayout, TextView> {
        val padH = (sm.cardPaddingPx * 0.55f).toInt()
        val padV = (sm.cardPaddingPx * 0.50f).toInt()
        val valueTv = UiHelpers.label(
            context,
            value,
            if (highlight) sm.bodyTextSizeSp * 1.08f else sm.captionTextSizeSp * 1.05f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = highlight,
            bold = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.roundRect(
                context,
                if (highlight) UiHelpers.withAlpha(accent, 0.28f) else 0x33050912,
                sm.cardRadiusDp * 0.72f,
                if (highlight) UiHelpers.withAlpha(accent, 0.70f) else 0x22FFFFFF
            )
            addView(UiHelpers.label(context, title.uppercase(), sm.captionTextSizeSp * 0.88f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
                maxLines = 1
            })
            addView(valueTv)
        }
        return pill to valueTv
    }

    // Apps category card linking to in-app App Library and Android apps manager.
    private fun buildAppsCategoryCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        callbacks: Callbacks
    ): LinearLayout {
        val card = makeCard(context, sm)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_apps, sm.iconMdPx, UiHelpers.COLOR_CYAN),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply { marginEnd = sm.itemGapPx }
            )
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiHelpers.label(context, context.getString(R.string.label_apps_settings), sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true))
                addView(UiHelpers.label(context, context.getString(R.string.label_all_apps), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
        }
        card.addView(header)

        val halfGap = sm.itemGapPx / 2
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = sm.itemGapPx
            }
        }
        btnRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_apps, context.getString(R.string.label_app_library), sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                callbacks.onOpenAppLibrary()
            }.apply { tag = "qs_btn_library" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginEnd = halfGap }
        )
        btnRow.addView(
            UiHelpers.dynamicPillButton(context, R.drawable.ic_settings, context.getString(R.string.label_open_apps_settings), sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                callbacks.onOpenManageApps()
            }.apply { tag = "qs_btn_manage_apps" },
            LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply { marginStart = halfGap }
        )
        card.addView(btnRow)
        return card
    }

    private class CustomizerRefs(
        val card: LinearLayout,
        val themeSwatches: List<Pair<LauncherTheme, FrameLayout>>,
        val focusChips: List<Pair<FocusStyle, TextView>>,
        val slotsValueTv: TextView,
        val wifiColorSwitch: SwitchRef,
        val librarySwitch: SwitchRef,
        val compactMenuSwitch: SwitchRef
    )

    // TV Home customizer card covering every single LauncherPreferences option.
    private fun buildLauncherCustomizerCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        getPrefs: () -> LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): CustomizerRefs {
        val accent = prefs.theme.accentColor
        val card = makeCard(context, sm)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_palette, sm.iconMdPx, accent),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_launcher_customization), sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        // Theme presets
        card.addView(UiHelpers.label(context, context.getString(R.string.label_theme_section).uppercase(), sm.captionTextSizeSp * 0.90f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
            setPadding(0, sm.itemGapPx, 0, sm.itemGapPx / 2)
        })
        val (themeRow, themeSwatches) = buildThemeRow(context, sm, prefs, onUpdatePrefs)
        card.addView(themeRow)

        // Focus highlight style
        card.addView(UiHelpers.label(context, context.getString(R.string.label_focus_style).uppercase(), sm.captionTextSizeSp * 0.90f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
            setPadding(0, sm.itemGapPx, 0, sm.itemGapPx / 2)
        })
        val (focusRow, focusChips) = buildFocusStyleRow(context, sm, prefs, onUpdatePrefs)
        card.addView(focusRow)

        // Carousel visible slots stepper (3..7)
        val (stepperRow, slotsValueTv) = buildStepperRow(
            context, sm, R.drawable.ic_slots, context.getString(R.string.label_columns),
            LauncherMetrics.MIN_SLOTS, LauncherMetrics.MAX_SLOTS, accent,
            getValue = { getPrefs().visibleSlots }
        ) { v ->
            onUpdatePrefs { it.copy(visibleSlots = v) }
        }
        (stepperRow.layoutParams as? LinearLayout.LayoutParams)?.topMargin = sm.itemGapPx
        card.addView(stepperRow)

        // Colorize Wi-Fi status toggle
        val wifiColorSwitch = buildSwitchRow(context, sm, R.drawable.ic_wifi, context.getString(R.string.label_wifi_color), prefs.colorizeWifiStatus, accent, "qs_switch_wifi_color") {
            onUpdatePrefs { p -> p.copy(colorizeWifiStatus = !p.colorizeWifiStatus) }
        }
        card.addView(wifiColorSwitch.root)

        // Show App Library tile toggle
        val librarySwitch = buildSwitchRow(context, sm, R.drawable.ic_apps, context.getString(R.string.label_show_library_pill), prefs.showLibraryTile, accent, "qs_switch_library") {
            onUpdatePrefs { p -> p.copy(showLibraryTile = !p.showLibraryTile) }
        }
        card.addView(librarySwitch.root)

        // Compact gear menu toggle
        val compactMenuSwitch = buildSwitchRow(context, sm, R.drawable.ic_tune, context.getString(R.string.label_top_menu_mode), prefs.compactTopMenu, accent, "qs_switch_compact_menu") {
            onUpdatePrefs { p -> p.copy(compactTopMenu = !p.compactTopMenu) }
        }
        card.addView(compactMenuSwitch.root)

        return CustomizerRefs(card, themeSwatches, focusChips, slotsValueTv, wifiColorSwitch, librarySwitch, compactMenuSwitch)
    }

    // System preferences card: Default Home, Date/Time, System Settings, Reset Layout.
    private fun buildSystemCategoryCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        callbacks: Callbacks
    ): LinearLayout {
        val card = makeCard(context, sm)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_settings, sm.iconMdPx, UiHelpers.COLOR_TEXT_PRIMARY),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_system_preferences), sm.bodyTextSizeSp * 1.06f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        val entries = listOf(
            Triple(R.drawable.ic_home, R.string.label_set_default_home, "qs_btn_home" to callbacks.onOpenDefaultHome),
            Triple(R.drawable.ic_clock, R.string.label_open_date_settings, "qs_btn_date" to callbacks.onOpenDateSettings),
            Triple(R.drawable.ic_settings, R.string.label_tv_settings, "qs_btn_sys" to callbacks.onOpenSystemSettings)
        )
        entries.forEachIndexed { idx, (iconRes, labelRes, tagAndAction) ->
            card.addView(
                UiHelpers.dynamicPillButton(context, iconRes, context.getString(labelRes), sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                    tagAndAction.second()
                }.apply {
                    tag = tagAndAction.first
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx).apply {
                        topMargin = if (idx == 0) sm.itemGapPx else (sm.itemGapPx * 0.7f).toInt()
                    }
                }
            )
        }
        card.addView(
            UiHelpers.dynamicPillButton(
                context,
                R.drawable.ic_reset,
                context.getString(R.string.label_reset_layout),
                sm.pillHeightPx,
                sm.iconSmPx,
                sm.bodyTextSizeSp,
                accentTint = UiHelpers.COLOR_ERR_ROSE,
                bgColor = 0x26FB7185
            ) {
                callbacks.onResetDefaults()
            }.apply {
                tag = "qs_btn_reset"
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx).apply {
                    topMargin = (sm.itemGapPx * 0.7f).toInt()
                }
            }
        )
        return card
    }

    // Horizontal row of dynamic theme swatches.
    private fun buildThemeRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): Pair<LinearLayout, List<Pair<LauncherTheme, FrameLayout>>> {
        val swatchH = (sm.pillHeightPx * 1.25f).toInt().coerceAtLeast(UiHelpers.dp(context, 60))
        val swatches = mutableListOf<Pair<LauncherTheme, FrameLayout>>()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            LauncherTheme.entries.forEachIndexed { idx, theme ->
                val selected = prefs.theme == theme
                val swatch = FrameLayout(context).apply {
                    isFocusable = true
                    isClickable = true
                    tag = "qs_theme_${theme.id}"
                    layoutParams = LinearLayout.LayoutParams(0, swatchH, 1f).apply {
                        if (idx > 0) marginStart = (sm.itemGapPx * 0.7f).toInt()
                    }
                    background = UiHelpers.focusableBackground(
                        context,
                        normalFill = theme.baseColor,
                        focusedFill = theme.baseColor,
                        normalStroke = if (selected) theme.accentColor else 0x33FFFFFF,
                        focusedStroke = UiHelpers.COLOR_WHITE,
                        radiusDp = sm.cardRadiusDp * 0.85f,
                        strokeNormalDp = if (selected) 2f else 1f,
                        strokeFocusedDp = 2.5f
                    )
                    clipToOutline = true
                    if (theme.wallpaperRes != null) {
                        addView(ImageView(context).apply {
                            setImageResource(theme.wallpaperRes)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            alpha = 0.85f
                        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                    }
                    addView(TextView(context).apply {
                        text = theme.label
                        textSize = sm.captionTextSizeSp * 0.88f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
                        typeface = UiHelpers.bodyFont(context)
                        gravity = Gravity.CENTER
                        setBackgroundColor(0x66000000)
                        setPadding(UiHelpers.dp(context, 3), UiHelpers.dp(context, 3), UiHelpers.dp(context, 3), UiHelpers.dp(context, 3))
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
                    UiHelpers.attachFocusScale(this, 1.04f)
                    setOnClickListener {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK)
                        onUpdatePrefs { it.copy(theme = theme) }
                    }
                }
                swatches.add(theme to swatch)
                addView(swatch)
            }
        }
        return row to swatches
    }

    // Segmented Focus Highlight style selector chips (>= 48dp accessible height).
    private fun buildFocusStyleRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): Pair<LinearLayout, List<Pair<FocusStyle, TextView>>> {
        val accent = prefs.theme.accentColor
        val chips = mutableListOf<Pair<FocusStyle, TextView>>()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            FocusStyle.entries.forEachIndexed { idx, style ->
                val selected = prefs.focusStyle == style
                val chip = TextView(context).apply {
                    text = style.label
                    textSize = sm.captionTextSizeSp * 1.06f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isClickable = true
                    tag = "qs_focus_${style.id}"
                    minimumHeight = sm.pillHeightPx
                    setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                    typeface = UiHelpers.bodyFont(context)
                    layoutParams = LinearLayout.LayoutParams(0, sm.pillHeightPx, 1f).apply {
                        if (idx > 0) marginStart = (sm.itemGapPx * 0.7f).toInt()
                    }
                    background = UiHelpers.focusableBackground(
                        context,
                        normalFill = if (selected) accent else 0x22FFFFFF,
                        focusedFill = if (selected) accent else 0x40FFFFFF,
                        normalStroke = if (selected) accent else 0x2EFFFFFF,
                        focusedStroke = UiHelpers.COLOR_WHITE,
                        radiusDp = 999f
                    )
                    UiHelpers.attachFocusScale(this, 1.04f)
                    setOnClickListener {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK)
                        onUpdatePrefs { it.copy(focusStyle = style) }
                    }
                }
                chips.add(style to chip)
                addView(chip)
            }
        }
        return row to chips
    }

    // Accessible - / value / + stepper row sized dynamically.
    private fun buildStepperRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        min: Int,
        max: Int,
        accent: Int,
        getValue: () -> Int,
        onChanged: (Int) -> Unit
    ): Pair<LinearLayout, TextView> {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.45f).toInt()
        val valueTv = UiHelpers.label(context, getValue().toString(), sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams((sm.pillHeightPx * 0.78f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(padH, padV, padV, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.75f).toInt()
            }
            background = UiHelpers.liquidGlassLayer(context, 0x20FFFFFF, sm.cardRadiusDp * 0.85f, 0x48FFFFFF, 1.1f, specularStrength = 0.78f)
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconSmPx, accent),
                LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(
                UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_remove, "Decrease $title", sm.pillHeightPx) {
                    val cur = getValue()
                    if (cur > min) onChanged(cur - 1)
                }.apply { tag = "qs_step_dec" }
            )
            addView(valueTv)
            addView(
                UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_add, "Increase $title", sm.pillHeightPx) {
                    val cur = getValue()
                    if (cur < max) onChanged(cur + 1)
                }.apply { tag = "qs_step_inc" }
            )
        }
        return row to valueTv
    }

    private fun updateSwitchRef(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        ref: SwitchRef,
        checked: Boolean,
        accent: Int
    ) {
        ref.icon.imageTintList = ColorStateList.valueOf(if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY)
        ref.badge.text = context.getString(if (checked) R.string.label_on else R.string.label_off)
        ref.badge.setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
        ref.badge.background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
    }

    // Full-width switch row with dynamic padding, icon, label, and On/Off badge.
    private fun buildSwitchRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        checked: Boolean,
        accent: Int,
        viewTag: String,
        onToggle: () -> Unit
    ): SwitchRef {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.60f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconSmPx, if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY)
        val badgeView = TextView(context).apply {
            text = context.getString(if (checked) R.string.label_on else R.string.label_off)
            textSize = sm.captionTextSizeSp
            setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
            setPadding(sm.itemGapPx, UiHelpers.dp(context, 4), sm.itemGapPx, UiHelpers.dp(context, 4))
            background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = sm.pillHeightPx
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.75f).toInt()
            }
            background = UiHelpers.focusableBackground(context, 0x18FFFFFF, 0x32FFFFFF, 0x1EFFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
            addView(iconView, LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx })
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = sm.itemGapPx
                }
            })
            addView(badgeView)
            UiHelpers.attachFocusScale(this, 1.02f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onToggle()
            }
        }
        return SwitchRef(root, iconView, badgeView)
    }

    // Section heading with dynamic XML icon and uppercase label.
    private fun sectionHeader(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        text: String,
        first: Boolean = false
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                UiHelpers.dp(context, 4),
                if (first) sm.itemGapPx else sm.sectionGapPx,
                0,
                sm.itemGapPx
            )
            val iconSize = (sm.iconSmPx * 0.85f).toInt()
            addView(
                UiHelpers.iconPx(context, iconRes, iconSize, UiHelpers.COLOR_TEXT_MUTED),
                LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (sm.itemGapPx * 0.7f).toInt() }
            )
            addView(UiHelpers.label(context, text.uppercase(), sm.captionTextSizeSp * 0.96f, UiHelpers.COLOR_TEXT_MUTED, bold = true))
        }
    }
}
