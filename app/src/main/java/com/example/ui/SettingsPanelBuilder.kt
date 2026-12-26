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

    // Handle exposing live scroll offset and focus tag so in-place refreshes never jump.
    class Handle(
        val root: FrameLayout,
        val scrollView: ScrollView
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
        val accent = prefs.theme.accentColor
        val edgeMargin = (minOf(sm.widthPx, sm.heightPx) * (if (isWideScreen) 0.016f else 0.020f)).toInt()
            .coerceIn(UiHelpers.dp(context, 10), UiHelpers.dp(context, 22))
        val padH = sm.cardPaddingPx
        val padV = sm.cardPaddingPx
        val focusRoom = UiHelpers.dp(context, 6)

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
            background = UiHelpers.roundRect(
                context,
                0xEB0F141F.toInt(),
                sm.panelRadiusDp,
                0x33FFFFFF,
                1f
            )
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
            backdrop.animate().alpha(0f).setDuration(LauncherMetrics.OVERLAY_EXIT_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
            panel.animate()
                .translationX((panelWidth + edgeMargin).toFloat())
                .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .withEndAction { callbacks.onClose() }
                .start()
        }

        // Header: Title + Clock + Version + Close button (extra side margin keeps alignment crisp).
        panel.addView(
            buildHeader(context, sm, prefs.use24HourClock, accent, smoothClose).apply {
                setPadding(focusRoom, 0, focusRoom, 0)
            }
        )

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
            // Small horizontal padding gives scaled focus strokes full unclipped breathing room.
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }

        // 1. Quick Action 2-column grid
        content.addView(sectionHeader(context, sm, R.drawable.ic_tune, context.getString(R.string.label_quick_settings), first = true))
        content.addView(buildQuickActionTiles(context, sm, prefs, networkStatus, callbacks))

        // 2. All Settings categories
        content.addView(sectionHeader(context, sm, R.drawable.ic_settings, context.getString(R.string.label_all_settings)))

        // Category A: Network & Internet (live connection state)
        val netIcon = when {
            networkStatus.isEthernet -> R.drawable.ic_ethernet
            networkStatus.isWifi -> R.drawable.ic_wifi
            else -> R.drawable.ic_wifi_off
        }
        val netStateText = when {
            networkStatus.isEthernet -> context.getString(R.string.label_ethernet_connected)
            networkStatus.isWifi -> context.getString(R.string.label_wifi_connected)
            else -> context.getString(R.string.label_offline)
        }
        val netIpSuffix = pairingInfo?.ip?.takeIf { it != "0.0.0.0" && networkStatus.isConnected }?.let { " • $it" }.orEmpty()
        content.addView(
            buildCategoryCard(
                context = context,
                sm = sm,
                iconRes = netIcon,
                iconTint = if (networkStatus.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE,
                title = context.getString(R.string.label_network_internet),
                subtitle = if (networkStatus.isConnected) "$netStateText$netIpSuffix" else context.getString(R.string.label_waiting_network),
                actionLabel = context.getString(R.string.label_open_network_settings),
                actionTag = "qs_btn_network",
                onAction = { callbacks.onOpenWifiSettings() }
            )
        )

        // Category B: Display & Sound
        content.addView(buildDisplayAndSoundCard(context, sm, prefs, callbacks))

        // Category C: Remotes & Accessories
        content.addView(buildRemotePairingCard(context, sm, pairingInfo, accent, callbacks))

        // Category D: Apps
        content.addView(buildAppsCategoryCard(context, sm, callbacks))

        // Category E: TV Home Customizer (every preference exposed & persisted)
        content.addView(buildLauncherCustomizerCard(context, sm, prefs, callbacks.onUpdatePrefs))

        // Category F: System Preferences
        content.addView(buildSystemCategoryCard(context, sm, callbacks))

        scroll.addView(content)
        panel.addView(scroll)
        backdrop.addView(panel, panelLp)

        if (restoreScrollY > 0) {
            scroll.post { scroll.scrollTo(0, restoreScrollY) }
        }
        return Handle(root = backdrop, scrollView = scroll)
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

    // 2-column quick action tiles with dynamic height, gaps, icons, and live states.
    private fun buildQuickActionTiles(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        networkStatus: NetworkStatus,
        callbacks: Callbacks
    ): LinearLayout {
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
        }, tileLp(endPx = halfGap))
        r1.addView(quickActionTile(context, sm, R.drawable.ic_sky, context.getString(R.string.label_display), false, accent, context.getString(R.string.label_open_app), "qs_tile_display") {
            callbacks.onOpenDisplaySettings()
        }, tileLp(startPx = halfGap))
        grid.addView(r1)

        // Row 2: Sound & Live Network
        val r2 = makeRow(sm.itemGapPx)
        r2.addView(quickActionTile(context, sm, R.drawable.ic_sound, context.getString(R.string.label_sound), false, accent, context.getString(R.string.label_open_app), "qs_tile_sound") {
            callbacks.onOpenSoundSettings()
        }, tileLp(endPx = halfGap))
        r2.addView(quickActionTile(context, sm, netIcon, netLabel, networkStatus.isConnected, if (networkStatus.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE, netSub, "qs_tile_wifi") {
            callbacks.onOpenWifiSettings()
        }, tileLp(startPx = halfGap))
        grid.addView(r2)

        // Row 3: Remotes & Screensaver
        val r3 = makeRow(sm.itemGapPx)
        r3.addView(quickActionTile(context, sm, R.drawable.ic_bluetooth, context.getString(R.string.label_bluetooth_remotes), false, accent, context.getString(R.string.label_open_app), "qs_tile_bt") {
            callbacks.onOpenBluetoothSettings()
        }, tileLp(endPx = halfGap))
        r3.addView(quickActionTile(context, sm, R.drawable.ic_moon, context.getString(R.string.label_screensaver), false, accent, context.getString(R.string.label_qs_preview), "qs_tile_screensaver") {
            callbacks.onPreviewScreensaver()
        }, tileLp(startPx = halfGap))
        grid.addView(r3)

        // Row 4: 24h Clock & App Glow toggles
        val r4 = makeRow(sm.itemGapPx)
        r4.addView(quickActionTile(context, sm, R.drawable.ic_clock, context.getString(R.string.label_qs_24h), prefs.use24HourClock, accent, if (prefs.use24HourClock) "24h" else "12h", "qs_tile_24h") {
            callbacks.onUpdatePrefs { it.copy(use24HourClock = !it.use24HourClock) }
        }, tileLp(endPx = halfGap))
        r4.addView(quickActionTile(context, sm, R.drawable.ic_glow, context.getString(R.string.label_qs_glow), prefs.ambientGlowEnabled, accent, null, "qs_tile_glow") {
            callbacks.onUpdatePrefs { it.copy(ambientGlowEnabled = !it.ambientGlowEnabled) }
        }, tileLp(startPx = halfGap))
        grid.addView(r4)

        return grid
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
    ): LinearLayout {
        val bg = if (active) UiHelpers.withAlpha(accent, 0.28f) else 0x1EFFFFFF
        val focusedBg = if (active) UiHelpers.withAlpha(accent, 0.44f) else 0x36FFFFFF
        val stroke = if (active) UiHelpers.withAlpha(accent, 0.72f) else 0x26FFFFFF
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.65f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(context, bg, focusedBg, stroke, UiHelpers.COLOR_WHITE, sm.cardRadiusDp)
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconMdPx, if (active) accent else UiHelpers.COLOR_TEXT_SECONDARY),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                val sub = subtitle ?: context.getString(if (active) R.string.label_on else R.string.label_off)
                addView(UiHelpers.label(context, sub, sm.captionTextSizeSp, if (active) accent else UiHelpers.COLOR_TEXT_MUTED).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    // Shared glass card container with unclipped children for clean focus scale animations.
    private fun makeCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        fillColor: Int = 0x18FFFFFF,
        strokeColor: Int = 0x1EFFFFFF
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx)
            background = UiHelpers.roundRect(context, fillColor, sm.cardRadiusDp, strokeColor)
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
                UiHelpers.iconPx(context, iconRes, sm.iconMdPx, iconTint),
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

    // Remotes & Accessories card with live IP/Port/PIN badges, Copy Code, and Bluetooth shortcut.
    private fun buildRemotePairingCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        info: TvRemoteBridge.PairingInfo?,
        accent: Int,
        callbacks: Callbacks
    ): LinearLayout {
        val card = makeCard(context, sm, UiHelpers.withAlpha(accent, 0.14f), UiHelpers.withAlpha(accent, 0.42f))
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
            val dotSize = (sm.iconSmPx * 0.55f).toInt().coerceAtLeast(UiHelpers.dp(context, 8))
            val dotColor = if (info?.isListening == true && info.ip != "0.0.0.0") UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_WARN_AMBER
            addView(View(context).apply {
                background = UiHelpers.roundRect(context, dotColor, 999f)
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
            })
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
        metricsRow.addView(metricPill(context, sm, context.getString(R.string.label_ip), ipText, 1.45f, false, accent))
        metricsRow.addView(metricPill(context, sm, context.getString(R.string.label_port), portText, 0.8f, false, accent).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = gap
        })
        metricsRow.addView(metricPill(context, sm, context.getString(R.string.label_pin), pinText, 1.0f, true, accent).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = gap
        })
        card.addView(metricsRow)

        val hintText = if (ipText == "—") context.getString(R.string.label_waiting_network) else context.getString(R.string.label_remote_hint)
        card.addView(UiHelpers.label(context, hintText, sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            setPadding(0, sm.itemGapPx, 0, 0)
        })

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
                val bridgeSnippet = "IP: $ipText | Port: $portText | PIN: $pinText"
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
        return card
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
    ): LinearLayout {
        val padH = (sm.cardPaddingPx * 0.55f).toInt()
        val padV = (sm.cardPaddingPx * 0.50f).toInt()
        return LinearLayout(context).apply {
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
            addView(UiHelpers.label(context, value, if (highlight) sm.bodyTextSizeSp * 1.08f else sm.captionTextSizeSp * 1.05f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = highlight, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, UiHelpers.dp(context, 2), 0, 0)
            })
        }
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

    // TV Home customizer card covering every single LauncherPreferences option.
    private fun buildLauncherCustomizerCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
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
        card.addView(buildThemeRow(context, sm, prefs, onUpdatePrefs))

        // Focus highlight style
        card.addView(UiHelpers.label(context, context.getString(R.string.label_focus_style).uppercase(), sm.captionTextSizeSp * 0.90f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
            setPadding(0, sm.itemGapPx, 0, sm.itemGapPx / 2)
        })
        card.addView(buildFocusStyleRow(context, sm, prefs, onUpdatePrefs))

        // Carousel visible slots stepper (3..7)
        card.addView(
            buildStepperRow(context, sm, R.drawable.ic_slots, context.getString(R.string.label_columns), prefs.visibleSlots, LauncherMetrics.MIN_SLOTS, LauncherMetrics.MAX_SLOTS, accent) { v ->
                onUpdatePrefs { it.copy(visibleSlots = v) }
            }.apply {
                (layoutParams as? LinearLayout.LayoutParams)?.topMargin = sm.itemGapPx
            }
        )

        // Colorize Wi-Fi status toggle
        card.addView(buildSwitchRow(context, sm, R.drawable.ic_wifi, context.getString(R.string.label_wifi_color), prefs.colorizeWifiStatus, accent, "qs_switch_wifi_color") {
            onUpdatePrefs { p -> p.copy(colorizeWifiStatus = !p.colorizeWifiStatus) }
        })

        // Show App Library tile toggle
        card.addView(buildSwitchRow(context, sm, R.drawable.ic_apps, context.getString(R.string.label_show_library_pill), prefs.showLibraryTile, accent, "qs_switch_library") {
            onUpdatePrefs { p -> p.copy(showLibraryTile = !p.showLibraryTile) }
        })
        return card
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
    ): LinearLayout {
        val swatchH = (sm.pillHeightPx * 1.25f).toInt().coerceAtLeast(UiHelpers.dp(context, 60))
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            LauncherTheme.entries.forEachIndexed { idx, theme ->
                val selected = prefs.theme == theme
                addView(FrameLayout(context).apply {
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
                })
            }
        }
    }

    // Segmented Focus Highlight style selector chips (>= 48dp accessible height).
    private fun buildFocusStyleRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        val accent = prefs.theme.accentColor
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            FocusStyle.entries.forEachIndexed { idx, style ->
                val selected = prefs.focusStyle == style
                addView(TextView(context).apply {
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
                })
            }
        }
    }

    // Accessible - / value / + stepper row sized dynamically.
    private fun buildStepperRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        value: Int,
        min: Int,
        max: Int,
        accent: Int,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.45f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(padH, padV, padV, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.75f).toInt()
            }
            background = UiHelpers.roundRect(context, 0x18FFFFFF, sm.cardRadiusDp * 0.85f, 0x1EFFFFFF)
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
                    if (value > min) onChanged(value - 1)
                }.apply { tag = "qs_step_dec" }
            )
            addView(UiHelpers.label(context, value.toString(), sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams((sm.pillHeightPx * 0.78f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(
                UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_add, "Increase $title", sm.pillHeightPx) {
                    if (value < max) onChanged(value + 1)
                }.apply { tag = "qs_step_inc" }
            )
        }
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
    ): LinearLayout {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.60f).toInt()
        return LinearLayout(context).apply {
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
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconSmPx, if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY),
                LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = sm.itemGapPx
                }
            })
            addView(TextView(context).apply {
                text = context.getString(if (checked) R.string.label_on else R.string.label_off)
                textSize = sm.captionTextSizeSp
                setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
                setPadding(sm.itemGapPx, UiHelpers.dp(context, 4), sm.itemGapPx, UiHelpers.dp(context, 4))
                background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
            })
            UiHelpers.attachFocusScale(this, 1.02f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onToggle()
            }
        }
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
