/*
 * ============================================================================
 * File: SettingsPanelBuilder.kt
 * Why it exists: Builds the full, rich Android TV Quick Settings Panel with
 *                every label, subtitle, vector icon, toggle, stepper, slider,
 *                and Mobile Remote Pairing card intact (no trimmed controls).
 * What it does: Renders a frosted glass panel in 100% pure Kotlin + Android
 *               Views and crisp XML vector icons with accessible 48dp targets.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.example.BuildConfig
import com.example.R
import com.example.TvRemoteBridge
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme

object SettingsPanelBuilder {

    // Bundles user interaction callbacks cleanly decoupled from Activity state.
    data class Callbacks(
        val onClose: () -> Unit,
        val onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit,
        val onPreviewScreensaver: () -> Unit,
        val onOpenDefaultHome: () -> Unit,
        val onOpenSystemSettings: () -> Unit,
        val onResetDefaults: () -> Unit,
        val onRefreshRemote: () -> Unit
    )

    // Builds the dimmed backdrop and complete Quick Settings Panel ready to attach to root.
    fun build(
        context: Context,
        prefs: LauncherPreferences,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        isWideScreen: Boolean,
        callbacks: Callbacks
    ): FrameLayout {
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x9902050A.toInt())
            isClickable = true
            setOnClickListener { callbacks.onClose() }
        }

        val panelWidth = if (isWideScreen) UiHelpers.dp(context, 440) else FrameLayout.LayoutParams.MATCH_PARENT
        val panelLp = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.MATCH_PARENT).apply {
            gravity = if (isWideScreen) Gravity.END else Gravity.CENTER
            val margin = UiHelpers.dp(context, if (isWideScreen) 20 else 12)
            setMargins(margin, margin, margin, margin)
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(UiHelpers.dp(context, 20), UiHelpers.dp(context, 18), UiHelpers.dp(context, 20), UiHelpers.dp(context, 18))
            isClickable = true
        }

        panel.addView(buildHeader(context, callbacks.onClose))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = UiHelpers.dp(context, 12)
            }
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, UiHelpers.dp(context, 14))
        }

        // 1. Live Mobile Remote Pairing Card (IP | Port | PIN + hint text + status indicator).
        content.addView(buildRemotePairingCard(context, pairingInfo, prefs.theme.accentColor, callbacks.onRefreshRemote))

        // 2. Quick Tweaks 2-column instant toggle grid (full set with live status text).
        content.addView(sectionHeader(context, R.drawable.ic_tune, context.getString(R.string.label_quick_toggles)))
        content.addView(buildQuickTogglesGrid(context, prefs, callbacks))

        // 3. Theme Preset Swatches with XML vector artwork previews.
        content.addView(sectionHeader(context, R.drawable.ic_palette, context.getString(R.string.label_theme_section)))
        content.addView(buildThemeRow(context, prefs, callbacks.onUpdatePrefs))

        // 4. Focus Highlight Style segmented chips.
        content.addView(sectionHeader(context, R.drawable.ic_focus, context.getString(R.string.label_focus_style)))
        content.addView(buildFocusStyleRow(context, prefs, callbacks.onUpdatePrefs))

        // 5. Linear Carousel Layout & Display controls (full text labels + switch states).
        content.addView(sectionHeader(context, R.drawable.ic_slots, context.getString(R.string.label_layout_section)))
        content.addView(buildStepperRow(context, R.drawable.ic_slots, context.getString(R.string.label_columns), prefs.visibleSlots, 3, 7, prefs.theme.accentColor) { v ->
            callbacks.onUpdatePrefs { it.copy(visibleSlots = v) }
        })
        content.addView(buildSwitchRow(context, R.drawable.ic_apps, context.getString(R.string.label_show_library_pill), prefs.showLibraryTile, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(showLibraryTile = !p.showLibraryTile) }
        })
        content.addView(buildSwitchRow(context, R.drawable.ic_glow, context.getString(R.string.label_ambient_glow), prefs.ambientGlowEnabled, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(ambientGlowEnabled = !p.ambientGlowEnabled) }
        })

        // 6. Top Bar Controls section (full labels + live switches).
        content.addView(sectionHeader(context, R.drawable.ic_wifi, context.getString(R.string.label_topbar_section)))
        content.addView(buildSwitchRow(context, R.drawable.ic_settings, context.getString(R.string.label_top_menu_mode), prefs.compactTopMenu, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(compactTopMenu = !p.compactTopMenu) }
        })
        content.addView(buildSwitchRow(context, R.drawable.ic_lock, context.getString(R.string.label_vpn_pill), prefs.showVpnPill, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(showVpnPill = !p.showVpnPill) }
        })
        content.addView(buildSwitchRow(context, R.drawable.ic_wifi, context.getString(R.string.label_wifi_color), prefs.colorizeWifiStatus, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(colorizeWifiStatus = !p.colorizeWifiStatus) }
        })

        // 7. Clock & Atmosphere section with 24-hour toggle and live Sky Intensity SeekBar + percentage.
        content.addView(sectionHeader(context, R.drawable.ic_sky, context.getString(R.string.label_clock_section)))
        content.addView(buildSwitchRow(context, R.drawable.ic_clock, context.getString(R.string.label_24h_clock), prefs.use24HourClock, prefs.theme.accentColor) {
            callbacks.onUpdatePrefs { p -> p.copy(use24HourClock = !p.use24HourClock) }
        })
        content.addView(buildSkyIntensityCard(context, prefs, callbacks.onUpdatePrefs))

        // 8. System action buttons (Screensaver preview, Default Home, System Settings, Reset).
        content.addView(buildFooterActions(context, callbacks))

        scroll.addView(content)
        panel.addView(scroll)
        backdrop.addView(panel, panelLp)
        return backdrop
    }

    // Header displaying icon, Quick Settings title, build version tag, and close button.
    private fun buildHeader(context: Context, onClose: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_tune, 22, UiHelpers.COLOR_CYAN), LinearLayout.LayoutParams(UiHelpers.dp(context, 22), UiHelpers.dp(context, 22)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiHelpers.label(context, context.getString(R.string.label_quick_settings), 19f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true))
                val versionText = "${context.getString(R.string.label_version_prefix)} v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})"
                addView(UiHelpers.label(context, versionText, 11f, UiHelpers.COLOR_TEXT_MUTED).apply {
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(titleCol)
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_close, context.getString(R.string.cd_close), onClick = onClose))
        }
    }

    // Full Mobile Remote Pairing card showing live IP, Port, 6-digit PIN, status dot, and guidance text.
    private fun buildRemotePairingCard(
        context: Context,
        info: TvRemoteBridge.PairingInfo?,
        accent: Int,
        onRefresh: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 14), UiHelpers.dp(context, 14), UiHelpers.dp(context, 14))
            background = UiHelpers.focusableBackground(
                context,
                normalFill = UiHelpers.withAlpha(accent, 0.16f),
                focusedFill = UiHelpers.withAlpha(accent, 0.28f),
                normalStroke = UiHelpers.withAlpha(accent, 0.45f),
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = 18f
            )
            setOnClickListener { onRefresh() }
            UiHelpers.attachFocusScale(this, 1.02f)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_remote, 19, accent), LinearLayout.LayoutParams(UiHelpers.dp(context, 19), UiHelpers.dp(context, 19)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_remote_pairing), 14f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val dotColor = if (info?.isListening == true && info.ip != "0.0.0.0") UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_WARN_AMBER
            addView(View(context).apply {
                background = UiHelpers.roundRect(context, dotColor, 999f)
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 8), UiHelpers.dp(context, 8))
            })
        }
        card.addView(header)

        val metrics = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
        }
        val ipText = info?.ip?.takeIf { it != "0.0.0.0" } ?: "—"
        val portText = info?.wifiPort?.toString() ?: "—"
        val pinText = info?.pairCode ?: "------"
        metrics.addView(metricPill(context, context.getString(R.string.label_ip), ipText, 1.4f))
        metrics.addView(metricPill(context, context.getString(R.string.label_port), portText, 0.8f).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = UiHelpers.dp(context, 6)
        })
        metrics.addView(metricPill(context, context.getString(R.string.label_pin), pinText, 1.0f, highlight = true, accent = accent).apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = UiHelpers.dp(context, 6)
        })
        card.addView(metrics)

        val hintText = if (ipText == "—") {
            context.getString(R.string.label_waiting_network)
        } else {
            context.getString(R.string.label_remote_hint)
        }
        card.addView(UiHelpers.label(context, hintText, 11f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            setPadding(0, UiHelpers.dp(context, 8), 0, 0)
        })
        return card
    }

    // Small metric box inside the Mobile Remote Pairing card.
    private fun metricPill(
        context: Context,
        title: String,
        value: String,
        weight: Float,
        highlight: Boolean = false,
        accent: Int = UiHelpers.COLOR_CYAN
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
            setPadding(UiHelpers.dp(context, 8), UiHelpers.dp(context, 7), UiHelpers.dp(context, 8), UiHelpers.dp(context, 7))
            background = UiHelpers.roundRect(
                context,
                if (highlight) UiHelpers.withAlpha(accent, 0.28f) else 0x33050912,
                12f,
                if (highlight) UiHelpers.withAlpha(accent, 0.7f) else 0x22FFFFFF
            )
            addView(UiHelpers.label(context, title.uppercase(), 9.5f, UiHelpers.COLOR_TEXT_MUTED, bold = true))
            addView(UiHelpers.label(context, value, if (highlight) 14f else 12.5f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = highlight, bold = true).apply {
                maxLines = 1
                setPadding(0, UiHelpers.dp(context, 2), 0, 0)
            })
        }
    }

    // Full 2-column instant Quick Tweaks grid with icons, titles, and live subtitles.
    private fun buildQuickTogglesGrid(
        context: Context,
        prefs: LauncherPreferences,
        callbacks: Callbacks
    ): LinearLayout {
        val accent = prefs.theme.accentColor
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val r1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(quickTile(context, R.drawable.ic_glow, context.getString(R.string.label_qs_glow), prefs.ambientGlowEnabled, accent) {
            callbacks.onUpdatePrefs { it.copy(ambientGlowEnabled = !it.ambientGlowEnabled) }
        }, tileParams(context, endMargin = 4))
        r1.addView(quickTile(context, R.drawable.ic_tune, context.getString(R.string.label_qs_menu), prefs.compactTopMenu, accent) {
            callbacks.onUpdatePrefs { it.copy(compactTopMenu = !it.compactTopMenu) }
        }, tileParams(context, startMargin = 4))
        grid.addView(r1)

        val r2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        r2.addView(quickTile(context, R.drawable.ic_clock, context.getString(R.string.label_qs_24h), prefs.use24HourClock, accent, if (prefs.use24HourClock) "24h" else "12h") {
            callbacks.onUpdatePrefs { it.copy(use24HourClock = !it.use24HourClock) }
        }, tileParams(context, endMargin = 4))
        r2.addView(quickTile(context, R.drawable.ic_lock, context.getString(R.string.label_qs_vpn), prefs.showVpnPill, accent) {
            callbacks.onUpdatePrefs { it.copy(showVpnPill = !it.showVpnPill) }
        }, tileParams(context, startMargin = 4))
        grid.addView(r2)

        val r3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        r3.addView(quickTile(context, R.drawable.ic_wifi, context.getString(R.string.label_wifi_connected), prefs.colorizeWifiStatus, accent) {
            callbacks.onUpdatePrefs { it.copy(colorizeWifiStatus = !it.colorizeWifiStatus) }
        }, tileParams(context, endMargin = 4))
        r3.addView(quickTile(context, R.drawable.ic_moon, context.getString(R.string.label_screensaver), false, accent, context.getString(R.string.label_qs_preview)) {
            callbacks.onPreviewScreensaver()
        }, tileParams(context, startMargin = 4))
        grid.addView(r3)

        return grid
    }

    // Equal-weight layout params for 2-column quick toggle tiles.
    private fun tileParams(context: Context, startMargin: Int = 0, endMargin: Int = 0) =
        LinearLayout.LayoutParams(0, UiHelpers.dp(context, 64), 1f).apply {
            marginStart = UiHelpers.dp(context, startMargin)
            marginEnd = UiHelpers.dp(context, endMargin)
        }

    // Builds one Quick Toggle tile with icon, bold title, and status subtitle text.
    private fun quickTile(
        context: Context,
        iconRes: Int,
        title: String,
        active: Boolean,
        accent: Int,
        subtitleOverride: String? = null,
        onClick: () -> Unit
    ): LinearLayout {
        val bg = if (active) UiHelpers.withAlpha(accent, 0.30f) else 0x1EFFFFFF
        val focusedBg = if (active) UiHelpers.withAlpha(accent, 0.44f) else 0x36FFFFFF
        val stroke = if (active) UiHelpers.withAlpha(accent, 0.75f) else 0x24FFFFFF
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 10), UiHelpers.dp(context, 12), UiHelpers.dp(context, 10))
            background = UiHelpers.focusableBackground(context, bg, focusedBg, stroke, UiHelpers.COLOR_WHITE, 16f)
            addView(UiHelpers.icon(context, iconRes, 20, if (active) accent else UiHelpers.COLOR_TEXT_SECONDARY), LinearLayout.LayoutParams(UiHelpers.dp(context, 20), UiHelpers.dp(context, 20)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(UiHelpers.label(context, title, 12.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply { maxLines = 1 })
                val sub = subtitleOverride ?: context.getString(if (active) R.string.label_on else R.string.label_off)
                addView(UiHelpers.label(context, sub, 11f, if (active) accent else UiHelpers.COLOR_TEXT_MUTED).apply {
                    maxLines = 1
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener { onClick() }
        }
    }

    // Horizontal row of crisp XML vector wallpaper Theme Preset swatches with labels.
    private fun buildThemeRow(
        context: Context,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            LauncherTheme.entries.forEachIndexed { idx, theme ->
                val selected = prefs.theme == theme
                val card = FrameLayout(context).apply {
                    isFocusable = true
                    isClickable = true
                    layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 64), 1f).apply {
                        if (idx > 0) marginStart = UiHelpers.dp(context, 6)
                    }
                    background = UiHelpers.focusableBackground(
                        context,
                        normalFill = theme.baseColor,
                        focusedFill = theme.baseColor,
                        normalStroke = if (selected) theme.accentColor else 0x33FFFFFF,
                        focusedStroke = UiHelpers.COLOR_WHITE,
                        radiusDp = 14f,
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
                        textSize = 10.5f
                        setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
                        typeface = UiHelpers.bodyFont(context)
                        gravity = Gravity.CENTER
                        setBackgroundColor(0x66000000)
                        setPadding(UiHelpers.dp(context, 4), UiHelpers.dp(context, 3), UiHelpers.dp(context, 4), UiHelpers.dp(context, 3))
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
                    UiHelpers.attachFocusScale(this, 1.05f)
                    setOnClickListener { onUpdatePrefs { it.copy(theme = theme) } }
                }
                addView(card)
            }
        }
    }

    // Segmented Focus Highlight style selector chips (Glow / Crisp / Glass).
    private fun buildFocusStyleRow(
        context: Context,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        val accent = prefs.theme.accentColor
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            FocusStyle.entries.forEachIndexed { idx, style ->
                val selected = prefs.focusStyle == style
                addView(TextView(context).apply {
                    text = style.label
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isClickable = true
                    minimumHeight = UiHelpers.dp(context, 48)
                    setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                    typeface = UiHelpers.bodyFont(context)
                    layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1f).apply {
                        if (idx > 0) marginStart = UiHelpers.dp(context, 8)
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
                    setOnClickListener { onUpdatePrefs { it.copy(focusStyle = style) } }
                })
            }
        }
    }

    // Accessible - / value / + stepper row with leading vector icon and label.
    private fun buildStepperRow(
        context: Context,
        iconRes: Int,
        title: String,
        value: Int,
        min: Int,
        max: Int,
        accent: Int,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 6), UiHelpers.dp(context, 6), UiHelpers.dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 6)
            }
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 14f, 0x1EFFFFFF)
            addView(UiHelpers.icon(context, iconRes, 18, accent), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, title, 13f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_remove, "Decrease $title", 48) {
                if (value > min) onChanged(value - 1)
            })
            addView(UiHelpers.label(context, value.toString(), 15f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 34), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_add, "Increase $title", 48) {
                if (value < max) onChanged(value + 1)
            })
        }
    }

    // Full-width switch row with leading vector icon, text label, and On/Off badge.
    private fun buildSwitchRow(
        context: Context,
        iconRes: Int,
        title: String,
        checked: Boolean,
        accent: Int,
        onToggle: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            minimumHeight = UiHelpers.dp(context, 48)
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 8), UiHelpers.dp(context, 12), UiHelpers.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 6)
            }
            background = UiHelpers.focusableBackground(context, 0x18FFFFFF, 0x32FFFFFF, 0x1EFFFFFF, UiHelpers.COLOR_WHITE, 14f)
            addView(UiHelpers.icon(context, iconRes, 18, if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, title, 13f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = context.getString(if (checked) R.string.label_on else R.string.label_off)
                textSize = 11f
                setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
                setPadding(UiHelpers.dp(context, 10), UiHelpers.dp(context, 4), UiHelpers.dp(context, 10), UiHelpers.dp(context, 4))
                background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
            })
            setOnClickListener { onToggle() }
        }
    }

    // Card wrapping the Dynamic Sky Intensity label, live percentage readout, and native SeekBar.
    private fun buildSkyIntensityCard(
        context: Context,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        val percent = (prefs.skyIntensity * 100).toInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 10), UiHelpers.dp(context, 12), UiHelpers.dp(context, 6))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 14f, 0x1EFFFFFF)
        }
        val labelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_sky, 18, prefs.theme.accentColor), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_sky_intensity), 13f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        val pctLabel = UiHelpers.label(context, "$percent%", 12.5f, prefs.theme.accentColor, bold = true)
        labelRow.addView(pctLabel)
        card.addView(labelRow)

        val seekBar = SeekBar(context).apply {
            max = 100
            progress = percent
            progressTintList = ColorStateList.valueOf(prefs.theme.accentColor)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            minimumHeight = UiHelpers.dp(context, 48)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    pctLabel.text = "$p%"
                    if (fromUser) onUpdatePrefs { it.copy(skyIntensity = p / 100f) }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        card.addView(seekBar)
        return card
    }

    // Full footer shortcuts: Preview Screensaver, Set Default Home, System Settings, Reset Defaults.
    private fun buildFooterActions(context: Context, callbacks: Callbacks): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiHelpers.dp(context, 14), 0, 0)
            addView(UiHelpers.pillButton(context, R.drawable.ic_moon, context.getString(R.string.label_launch_screensaver), onClick = callbacks.onPreviewScreensaver).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48)).apply {
                    bottomMargin = UiHelpers.dp(context, 8)
                }
            })
            addView(UiHelpers.pillButton(context, R.drawable.ic_home, context.getString(R.string.label_set_default_home), onClick = callbacks.onOpenDefaultHome).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48)).apply {
                    bottomMargin = UiHelpers.dp(context, 8)
                }
            })
            addView(UiHelpers.pillButton(context, R.drawable.ic_settings, context.getString(R.string.label_tv_settings), onClick = callbacks.onOpenSystemSettings).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48)).apply {
                    bottomMargin = UiHelpers.dp(context, 8)
                }
            })
            addView(UiHelpers.pillButton(context, R.drawable.ic_reset, context.getString(R.string.label_reset_layout), accentTint = UiHelpers.COLOR_ERR_ROSE, bgColor = 0x26FB7185, onClick = callbacks.onResetDefaults).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48))
            })
        }
    }

    // Section heading combining a tiny crisp XML vector icon with uppercase label text.
    private fun sectionHeader(context: Context, iconRes: Int, text: String): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), UiHelpers.dp(context, 16), 0, UiHelpers.dp(context, 8))
            addView(UiHelpers.icon(context, iconRes, 14, UiHelpers.COLOR_TEXT_MUTED), LinearLayout.LayoutParams(UiHelpers.dp(context, 14), UiHelpers.dp(context, 14)).apply {
                marginEnd = UiHelpers.dp(context, 6)
            })
            addView(UiHelpers.label(context, text.uppercase(), 11f, UiHelpers.COLOR_TEXT_MUTED, bold = true))
        }
    }
}
