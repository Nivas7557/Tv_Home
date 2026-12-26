/*
 * ============================================================================
 * File: SettingsPanelBuilder.kt
 * Why it exists: Constructs the authentic Android TV Quick Settings side-sheet
 *                inspired by modern TV launchers: direct slide-in panel from
 *                the right edge, quick toggle tiles, and direct access to All
 *                Settings categories (Network, Display, Sound, Remotes, Apps,
 *                System, TV Home customization) with zero third-party brands.
 * What it does: Pure Kotlin + Android Views with resolution-proportional metrics,
 *               smooth cubic-bezier entry/exit slide, and accessible 48dp targets.
 * ============================================================================
 */
package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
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
import android.widget.Toast
import com.example.BuildConfig
import com.example.R
import com.example.TvRemoteBridge
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SettingsPanelBuilder {

    // Decoupled callbacks for every system action and launcher tweak.
    data class Callbacks(
        val onClose: () -> Unit,
        val onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit,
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

    // Builds the full frosted glass Quick Settings drawer with smooth slide animation.
    fun build(
        context: Context,
        prefs: LauncherPreferences,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        isWideScreen: Boolean,
        callbacks: Callbacks
    ): FrameLayout {
        val metrics = LauncherMetrics.computeScreenMetrics(context)
        val panelWidth = if (isWideScreen) metrics.quickSettingsPanelWidthPx else FrameLayout.LayoutParams.MATCH_PARENT

        lateinit var smoothClose: () -> Unit

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x9902050A.toInt())
            isClickable = true
            setOnClickListener { smoothClose() }
        }

        val panelLp = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.MATCH_PARENT).apply {
            gravity = if (isWideScreen) Gravity.END else Gravity.CENTER
            if (isWideScreen) {
                setMargins(0, 0, 0, 0)
            } else {
                val m = UiHelpers.dp(context, 10)
                setMargins(m, m, m, m)
            }
        }

        val padH = (panelWidth * (if (isWideScreen) 0.052f else 0.045f)).toInt()
            .coerceIn(UiHelpers.dp(context, 16), UiHelpers.dp(context, 26))
        val padV = UiHelpers.dp(context, 18)

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(padH, padV, padH, padV)
            isClickable = true

            // Smooth right-side slide-in animation on wide/TV screens.
            if (isWideScreen) {
                translationX = panelWidth.toFloat()
                animate()
                    .translationX(0f)
                    .setDuration(LauncherMetrics.GLIDE_DURATION_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .start()
            }
        }

        smoothClose = {
            if (isWideScreen) {
                panel.animate()
                    .translationX(panelWidth.toFloat())
                    .setDuration(200L)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withEndAction { callbacks.onClose() }
                    .start()
            } else {
                callbacks.onClose()
            }
        }

        // Header: Title + Clock + Version + Close button
        panel.addView(buildHeader(context, prefs.use24HourClock, smoothClose))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = UiHelpers.dp(context, 12)
            }
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, UiHelpers.dp(context, 24))
        }

        // 1. Quick Action Tiles Grid (Interactive instant tiles: Inputs, Display, Sound, Wi-Fi, Remotes, Ambient)
        content.addView(sectionHeader(context, R.drawable.ic_tune, context.getString(R.string.label_quick_settings)))
        content.addView(buildQuickActionTiles(context, prefs, callbacks))

        // 2. All Settings Section (Categorized system and launcher settings)
        content.addView(sectionHeader(context, R.drawable.ic_settings, context.getString(R.string.label_all_settings)))

        // Category A: Network & Internet
        content.addView(buildCategoryCard(
            context = context,
            iconRes = R.drawable.ic_wifi,
            title = context.getString(R.string.label_network_internet),
            subtitle = if (pairingInfo?.isListening == true && pairingInfo.ip != "0.0.0.0") "${context.getString(R.string.label_wifi_connected)} (${pairingInfo.ip})" else context.getString(R.string.label_waiting_network),
            actionLabel = context.getString(R.string.label_open_network_settings),
            onAction = { callbacks.onOpenWifiSettings() }
        ))

        // Category B: Display & Sound
        content.addView(buildDisplayAndSoundCard(context, prefs, callbacks))

        // Category C: Remotes & Accessories (Interactive Mobile Remote Pairing Bridge)
        content.addView(buildRemotePairingCard(context, pairingInfo, prefs.theme.accentColor, callbacks))

        // Category D: Apps & Library
        content.addView(buildAppsCategoryCard(context, callbacks))

        // Category E: TV Home Customization (Themes, Focus Style, Columns, App Library tile)
        content.addView(buildLauncherCustomizerCard(context, prefs, callbacks.onUpdatePrefs))

        // Category F: System Preferences (Screensaver, Default Home, Date/Time, System Settings, Reset)
        content.addView(buildSystemCategoryCard(context, callbacks))

        scroll.addView(content)
        panel.addView(scroll)
        backdrop.addView(panel, panelLp)
        return backdrop
    }

    // Header bar displaying app name, live time, version tag, and close button.
    private fun buildHeader(context: Context, use24H: Boolean, onClose: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_tune, 22, UiHelpers.COLOR_CYAN), LinearLayout.LayoutParams(UiHelpers.dp(context, 22), UiHelpers.dp(context, 22)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                val timeStr = SimpleDateFormat(if (use24H) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date())
                val appTitle = "${context.getString(R.string.app_name)}  •  $timeStr"
                addView(UiHelpers.label(context, appTitle, 17.5f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true))
                val subText = "${context.getString(R.string.label_quick_settings)}  |  v${BuildConfig.VERSION_NAME}"
                addView(UiHelpers.label(context, subText, 11f, UiHelpers.COLOR_TEXT_MUTED).apply {
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(titleCol)
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_close, context.getString(R.string.cd_close), onClick = onClose))
        }
    }

    // Quick Action 2-column tiles: Inputs, Display, Sound, Wi-Fi, Remotes, Ambient, 24h Clock, App Glow.
    private fun buildQuickActionTiles(
        context: Context,
        prefs: LauncherPreferences,
        callbacks: Callbacks
    ): LinearLayout {
        val accent = prefs.theme.accentColor
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Row 1: Inputs & Display
        val r1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
        }
        r1.addView(quickActionTile(context, R.drawable.ic_inputs, context.getString(R.string.label_inputs), active = true, accent = accent, subtitle = context.getString(R.string.label_open_app)) {
            callbacks.onOpenTvInputs()
        }, tileParams(context, endMargin = 4))
        r1.addView(quickActionTile(context, R.drawable.ic_sky, context.getString(R.string.label_display), active = false, accent = accent, subtitle = context.getString(R.string.label_open_app)) {
            callbacks.onOpenDisplaySettings()
        }, tileParams(context, startMargin = 4))
        grid.addView(r1)

        // Row 2: Sound & Wi-Fi
        val r2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        r2.addView(quickActionTile(context, R.drawable.ic_sound, context.getString(R.string.label_sound), active = false, accent = accent, subtitle = context.getString(R.string.label_open_app)) {
            callbacks.onOpenSoundSettings()
        }, tileParams(context, endMargin = 4))
        r2.addView(quickActionTile(context, R.drawable.ic_wifi, context.getString(R.string.label_wifi_connected), active = true, accent = accent, subtitle = context.getString(R.string.label_open_app)) {
            callbacks.onOpenWifiSettings()
        }, tileParams(context, startMargin = 4))
        grid.addView(r2)

        // Row 3: Remotes & Ambient Screensaver
        val r3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        r3.addView(quickActionTile(context, R.drawable.ic_bluetooth, context.getString(R.string.label_bluetooth_remotes), active = false, accent = accent, subtitle = context.getString(R.string.label_open_app)) {
            callbacks.onOpenBluetoothSettings()
        }, tileParams(context, endMargin = 4))
        r3.addView(quickActionTile(context, R.drawable.ic_moon, context.getString(R.string.label_screensaver), active = false, accent = accent, subtitle = context.getString(R.string.label_qs_preview)) {
            callbacks.onPreviewScreensaver()
        }, tileParams(context, startMargin = 4))
        grid.addView(r3)

        // Row 4: 24h Clock & App Glow Toggles
        val r4 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        r4.addView(quickActionTile(context, R.drawable.ic_clock, context.getString(R.string.label_qs_24h), active = prefs.use24HourClock, accent = accent, subtitle = if (prefs.use24HourClock) "24h" else "12h") {
            callbacks.onUpdatePrefs { it.copy(use24HourClock = !it.use24HourClock) }
        }, tileParams(context, endMargin = 4))
        r4.addView(quickActionTile(context, R.drawable.ic_glow, context.getString(R.string.label_qs_glow), active = prefs.ambientGlowEnabled, accent = accent) {
            callbacks.onUpdatePrefs { it.copy(ambientGlowEnabled = !it.ambientGlowEnabled) }
        }, tileParams(context, startMargin = 4))
        grid.addView(r4)

        return grid
    }

    // Equal-weight layout params for 2-column quick action tiles.
    private fun tileParams(context: Context, startMargin: Int = 0, endMargin: Int = 0) =
        LinearLayout.LayoutParams(0, UiHelpers.dp(context, 66), 1f).apply {
            marginStart = UiHelpers.dp(context, startMargin)
            marginEnd = UiHelpers.dp(context, endMargin)
        }

    // High-contrast interactive quick action tile with focus zoom and ripple.
    private fun quickActionTile(
        context: Context,
        iconRes: Int,
        title: String,
        active: Boolean,
        accent: Int,
        subtitle: String? = null,
        onClick: () -> Unit
    ): LinearLayout {
        val bg = if (active) UiHelpers.withAlpha(accent, 0.28f) else 0x1EFFFFFF
        val focusedBg = if (active) UiHelpers.withAlpha(accent, 0.44f) else 0x36FFFFFF
        val stroke = if (active) UiHelpers.withAlpha(accent, 0.70f) else 0x24FFFFFF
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
                val sub = subtitle ?: context.getString(if (active) R.string.label_on else R.string.label_off)
                addView(UiHelpers.label(context, sub, 11f, if (active) accent else UiHelpers.COLOR_TEXT_MUTED).apply {
                    maxLines = 1
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
            UiHelpers.attachFocusScale(this, 1.04f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }

    // Generic category card container for All Settings sections.
    private fun buildCategoryCard(
        context: Context,
        iconRes: Int,
        title: String,
        subtitle: String,
        actionLabel: String,
        onAction: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 16f, 0x1EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, iconRes, 18, UiHelpers.COLOR_CYAN), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiHelpers.label(context, title, 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true))
                addView(UiHelpers.label(context, subtitle, 11.5f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
        }
        card.addView(header)

        card.addView(UiHelpers.pillButton(context, iconRes, actionLabel, onClick = onAction).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 44)).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
        })
        return card
    }

    // Display & Sound card with interactive Sky Intensity slider + Display and Sound intent buttons.
    private fun buildDisplayAndSoundCard(
        context: Context,
        prefs: LauncherPreferences,
        callbacks: Callbacks
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 16f, 0x1EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_sky, 18, prefs.theme.accentColor), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_display_sound), 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        // Live Dynamic Sky Intensity Slider
        val percent = (prefs.skyIntensity * 100).toInt()
        val sliderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
            addView(UiHelpers.label(context, context.getString(R.string.label_sky_intensity), 12.5f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        val pctLabel = UiHelpers.label(context, "$percent%", 12f, prefs.theme.accentColor, bold = true)
        sliderRow.addView(pctLabel)
        card.addView(sliderRow)

        val seekBar = SeekBar(context).apply {
            max = 100
            progress = percent
            progressTintList = ColorStateList.valueOf(prefs.theme.accentColor)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            minimumHeight = UiHelpers.dp(context, 44)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    pctLabel.text = "$p%"
                    if (fromUser) callbacks.onUpdatePrefs { it.copy(skyIntensity = p / 100f) }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        card.addView(seekBar)

        // Display & Sound system intent buttons
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 8)
            }
        }
        actionsRow.addView(UiHelpers.pillButton(context, R.drawable.ic_sky, context.getString(R.string.label_open_display_settings)) {
            callbacks.onOpenDisplaySettings()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginEnd = UiHelpers.dp(context, 4)
        })
        actionsRow.addView(UiHelpers.pillButton(context, R.drawable.ic_sound, context.getString(R.string.label_open_sound_settings)) {
            callbacks.onOpenSoundSettings()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginStart = UiHelpers.dp(context, 4)
        })
        card.addView(actionsRow)

        return card
    }

    // Remotes & Accessories card with live IP/Port/PIN metrics, Copy Code button, and Bluetooth shortcut.
    private fun buildRemotePairingCard(
        context: Context,
        info: TvRemoteBridge.PairingInfo?,
        accent: Int,
        callbacks: Callbacks
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(
                context,
                UiHelpers.withAlpha(accent, 0.14f),
                16f,
                UiHelpers.withAlpha(accent, 0.40f)
            )
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_remote, 19, accent), LinearLayout.LayoutParams(UiHelpers.dp(context, 19), UiHelpers.dp(context, 19)).apply {
                marginEnd = UiHelpers.dp(context, 8)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_remote_pairing), 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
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

        // Action Buttons: Copy Code + Bluetooth Settings
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
        }
        btnRow.addView(UiHelpers.pillButton(context, R.drawable.ic_remote, context.getString(R.string.label_copy_remote_code), accentTint = accent) {
            val bridgeSnippet = """
                // TV Home Remote Pairing:
                // IP: $ipText | Port: $portText | PIN: $pinText
                TvRemoteBridge.attach(this) { info ->
                    // Display on pairing screen
                }
            """.trimIndent()
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("TVHomeRemote", bridgeSnippet))
            Toast.makeText(context, R.string.label_code_copied, Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginEnd = UiHelpers.dp(context, 4)
        })
        btnRow.addView(UiHelpers.pillButton(context, R.drawable.ic_bluetooth, context.getString(R.string.label_open_bluetooth_settings)) {
            callbacks.onOpenBluetoothSettings()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginStart = UiHelpers.dp(context, 4)
        })
        card.addView(btnRow)

        return card
    }

    // Small metric pill for IP, Port, and PIN values.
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

    // Apps category card linking to in-app App Library and system applications list.
    private fun buildAppsCategoryCard(context: Context, callbacks: Callbacks): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 16f, 0x1EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_apps, 18, UiHelpers.COLOR_CYAN), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(UiHelpers.label(context, context.getString(R.string.label_apps_settings), 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true))
                addView(UiHelpers.label(context, context.getString(R.string.label_all_apps), 11.5f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(col)
        }
        card.addView(header)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
        }
        btnRow.addView(UiHelpers.pillButton(context, R.drawable.ic_apps, context.getString(R.string.label_app_library)) {
            callbacks.onOpenAppLibrary()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginEnd = UiHelpers.dp(context, 4)
        })
        btnRow.addView(UiHelpers.pillButton(context, R.drawable.ic_settings, context.getString(R.string.label_open_apps_settings)) {
            callbacks.onOpenManageApps()
        }, LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
            marginStart = UiHelpers.dp(context, 4)
        })
        card.addView(btnRow)
        return card
    }

    // TV Home customizer card: Theme swatches, Focus style chips, and Carousel columns stepper.
    private fun buildLauncherCustomizerCard(
        context: Context,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 16f, 0x1EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_palette, 18, prefs.theme.accentColor), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_launcher_customization), 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        // Theme Swatches
        card.addView(UiHelpers.label(context, context.getString(R.string.label_theme_section).uppercase(), 10f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
            setPadding(0, UiHelpers.dp(context, 12), 0, UiHelpers.dp(context, 6))
        })
        card.addView(buildThemeRow(context, prefs, onUpdatePrefs))

        // Focus Highlight Style Chips
        card.addView(UiHelpers.label(context, context.getString(R.string.label_focus_style).uppercase(), 10f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply {
            setPadding(0, UiHelpers.dp(context, 12), 0, UiHelpers.dp(context, 6))
        })
        card.addView(buildFocusStyleRow(context, prefs, onUpdatePrefs))

        // Columns Stepper
        card.addView(buildStepperRow(context, R.drawable.ic_slots, context.getString(R.string.label_columns), prefs.visibleSlots, 3, 7, prefs.theme.accentColor) { v ->
            onUpdatePrefs { it.copy(visibleSlots = v) }
        }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = UiHelpers.dp(context, 10)
        })

        // Show App Library Tile Switch
        card.addView(buildSwitchRow(context, R.drawable.ic_apps, context.getString(R.string.label_show_library_pill), prefs.showLibraryTile, prefs.theme.accentColor) {
            onUpdatePrefs { p -> p.copy(showLibraryTile = !p.showLibraryTile) }
        })

        return card
    }

    // System preferences section: Default Home, Date/Time, TV Settings, Reset Layout.
    private fun buildSystemCategoryCard(context: Context, callbacks: Callbacks): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 12), UiHelpers.dp(context, 14), UiHelpers.dp(context, 12))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 16f, 0x1EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 10)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_settings, 18, UiHelpers.COLOR_TEXT_PRIMARY), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_system_preferences), 13.5f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        card.addView(UiHelpers.pillButton(context, R.drawable.ic_home, context.getString(R.string.label_set_default_home)) {
            callbacks.onOpenDefaultHome()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 44)).apply {
                topMargin = UiHelpers.dp(context, 10)
            }
        })
        card.addView(UiHelpers.pillButton(context, R.drawable.ic_clock, context.getString(R.string.label_open_date_settings)) {
            callbacks.onOpenDateSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 44)).apply {
                topMargin = UiHelpers.dp(context, 6)
            }
        })
        card.addView(UiHelpers.pillButton(context, R.drawable.ic_settings, context.getString(R.string.label_tv_settings)) {
            callbacks.onOpenSystemSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 44)).apply {
                topMargin = UiHelpers.dp(context, 6)
            }
        })
        card.addView(UiHelpers.pillButton(context, R.drawable.ic_reset, context.getString(R.string.label_reset_layout), accentTint = UiHelpers.COLOR_ERR_ROSE, bgColor = 0x26FB7185) {
            callbacks.onResetDefaults()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 44)).apply {
                topMargin = UiHelpers.dp(context, 6)
            }
        })
        return card
    }

    // Horizontal row of crisp XML vector wallpaper Theme Preset swatches with labels.
    private fun buildThemeRow(
        context: Context,
        prefs: LauncherPreferences,
        onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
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
                        textSize = 10f
                        setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
                        typeface = UiHelpers.bodyFont(context)
                        gravity = Gravity.CENTER
                        setBackgroundColor(0x66000000)
                        setPadding(UiHelpers.dp(context, 2), UiHelpers.dp(context, 3), UiHelpers.dp(context, 2), UiHelpers.dp(context, 3))
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
                    UiHelpers.attachFocusScale(this, 1.05f)
                    setOnClickListener {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK)
                        onUpdatePrefs { it.copy(theme = theme) }
                    }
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
            tag = "horizontal_row"
            FocusStyle.entries.forEachIndexed { idx, style ->
                val selected = prefs.focusStyle == style
                addView(TextView(context).apply {
                    text = style.label
                    textSize = 12f
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isClickable = true
                    minimumHeight = UiHelpers.dp(context, 44)
                    setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                    typeface = UiHelpers.bodyFont(context)
                    layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 44), 1f).apply {
                        if (idx > 0) marginStart = UiHelpers.dp(context, 6)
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
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onToggle()
            }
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
