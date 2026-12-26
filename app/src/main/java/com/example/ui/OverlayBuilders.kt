/*
 * ============================================================================
 * File: OverlayBuilders.kt
 * Why it exists: Constructs secondary TV Home overlays including the compact
 *                gear dropdown menu, tile context menu, searchable App Library,
 *                floating reorder bar, and OLED drifting clock screensaver.
 * What it does: Uses 100% pure Android Framework Views, EditText, GridLayout,
 *               ScrollView, and XML vector drawables with zero Compose overhead.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.TvRemoteBridge
import com.example.model.LauncherPreferences
import com.example.model.TvAppInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OverlayBuilders {

    // Builds the compact gear dropdown menu anchored near the top-right corner.
    fun buildTopMenu(
        context: Context,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        onDismiss: () -> Unit,
        onOpenQuickSettings: () -> Unit,
        onOpenAppLibrary: () -> Unit,
        onOpenScreensaver: () -> Unit,
        onOpenSystemSettings: () -> Unit
    ): FrameLayout {
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x6602050A)
            isClickable = true
            setOnClickListener { onDismiss() }
        }
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 12), UiHelpers.dp(context, 12), UiHelpers.dp(context, 12))
            isClickable = true
        }
        val lp = FrameLayout.LayoutParams(UiHelpers.dp(context, 270), FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, UiHelpers.dp(context, 72), UiHelpers.dp(context, 24), 0)
        }

        // Compact live remote pairing summary badge right inside the quick menu.
        if (pairingInfo != null) {
            val ip = pairingInfo.ip.takeIf { it != "0.0.0.0" } ?: "Offline"
            val summary = "IP: $ip  •  ${pairingInfo.wifiPort}\nPIN: ${pairingInfo.pairCode}"
            menu.addView(UiHelpers.label(context, summary, 11.5f, UiHelpers.COLOR_CYAN, bold = true).apply {
                setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 8), UiHelpers.dp(context, 12), UiHelpers.dp(context, 10))
                background = UiHelpers.roundRect(context, 0x2238BDF8, 12f, 0x4438BDF8)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = UiHelpers.dp(context, 8)
                }
            })
        }

        menu.addView(menuRow(context, R.drawable.ic_tune, context.getString(R.string.label_quick_settings), onOpenQuickSettings))
        menu.addView(menuRow(context, R.drawable.ic_apps, context.getString(R.string.label_app_library), onOpenAppLibrary))
        menu.addView(menuRow(context, R.drawable.ic_moon, context.getString(R.string.label_screensaver), onOpenScreensaver))
        menu.addView(menuRow(context, R.drawable.ic_settings, context.getString(R.string.label_tv_settings), onOpenSystemSettings))

        backdrop.addView(menu, lp)
        return backdrop
    }

    // Builds the long-press / Menu-key action dialog for a specific TV app tile.
    fun buildTileMenu(
        context: Context,
        app: TvAppInfo,
        isPinnedInDock: Boolean,
        onDismiss: () -> Unit,
        onOpen: () -> Unit,
        onMove: () -> Unit,
        onToggleDock: () -> Unit,
        onHide: () -> Unit,
        onAppInfo: () -> Unit
    ): FrameLayout {
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x8802050A.toInt())
            isClickable = true
            setOnClickListener { onDismiss() }
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(UiHelpers.dp(context, 16), UiHelpers.dp(context, 16), UiHelpers.dp(context, 16), UiHelpers.dp(context, 16))
            isClickable = true
        }
        val lp = FrameLayout.LayoutParams(UiHelpers.dp(context, 310), FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        }

        // App icon + name header.
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 6), 0, 0, UiHelpers.dp(context, 12))
            val iv = ImageView(context).apply {
                setImageDrawable(app.iconDrawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(iv, LinearLayout.LayoutParams(UiHelpers.dp(context, 36), UiHelpers.dp(context, 36)).apply {
                marginEnd = UiHelpers.dp(context, 12)
            })
            addView(UiHelpers.label(context, app.label, 17f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                maxLines = 1
            })
        }
        card.addView(head)

        card.addView(menuRow(context, R.drawable.ic_launch, context.getString(R.string.label_open_app), onOpen))
        card.addView(menuRow(context, R.drawable.ic_move, context.getString(R.string.label_move_app), onMove))
        card.addView(
            menuRow(
                context,
                R.drawable.ic_pin,
                context.getString(if (isPinnedInDock) R.string.label_unpin_from_dock else R.string.label_pin_to_dock),
                onToggleDock
            )
        )
        card.addView(menuRow(context, R.drawable.ic_hide, context.getString(R.string.label_hide_from_home), onHide))
        card.addView(menuRow(context, R.drawable.ic_info, context.getString(R.string.label_app_info), onAppInfo))

        backdrop.addView(card, lp)
        return backdrop
    }

    // Builds the full-screen searchable App Library with hidden app restore controls.
    fun buildAppLibrary(
        context: Context,
        allApps: List<TvAppInfo>,
        prefs: LauncherPreferences,
        isWideScreen: Boolean,
        onDismiss: () -> Unit,
        onLaunchApp: (TvAppInfo) -> Unit,
        onRestoreHidden: (String) -> Unit
    ): FrameLayout {
        val root = FrameLayout(context).apply {
            setBackgroundColor(0xE8060A13.toInt())
            isClickable = true
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padH = UiHelpers.dp(context, if (isWideScreen) 44 else 18)
            setPadding(padH, UiHelpers.dp(context, 24), padH, UiHelpers.dp(context, 20))
        }

        // Top header bar with title and close button.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiHelpers.icon(context, R.drawable.ic_apps, 24, prefs.theme.accentColor), LinearLayout.LayoutParams(UiHelpers.dp(context, 24), UiHelpers.dp(context, 24)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
            addView(UiHelpers.label(context, context.getString(R.string.label_app_library), 24f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_close, context.getString(R.string.cd_close), onClick = onDismiss))
        }
        column.addView(header)

        // Search input field filtering installed apps live.
        val searchBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 4), UiHelpers.dp(context, 14), UiHelpers.dp(context, 4))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 48)).apply {
                topMargin = UiHelpers.dp(context, 14)
                bottomMargin = UiHelpers.dp(context, 14)
            }
            background = UiHelpers.roundRect(context, 0x22FFFFFF, 999f, 0x33FFFFFF)
            addView(UiHelpers.icon(context, R.drawable.ic_search, 18, UiHelpers.COLOR_TEXT_SECONDARY), LinearLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18)).apply {
                marginEnd = UiHelpers.dp(context, 10)
            })
        }
        val editText = EditText(context).apply {
            hint = context.getString(R.string.label_search_apps)
            setHintTextColor(UiHelpers.COLOR_TEXT_MUTED)
            setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
            background = null
            isSingleLine = true
            typeface = UiHelpers.bodyFont(context)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        searchBox.addView(editText)
        column.addView(searchBox)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cols = if (isWideScreen) 5 else 3
        val grid = GridLayout(context).apply {
            columnCount = cols
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // Helper rebuilding the visible app tiles whenever the search query changes.
        fun populateGrid(query: String) {
            grid.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = allApps.filter { q.isEmpty() || it.label.lowercase().contains(q) }
            for (app in filtered) {
                val isHidden = prefs.hiddenPackages.contains(app.packageName)
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isClickable = true
                    setPadding(UiHelpers.dp(context, 10), UiHelpers.dp(context, 14), UiHelpers.dp(context, 10), UiHelpers.dp(context, 12))
                    background = UiHelpers.focusableBackground(context, 0x1AFFFFFF, 0x36FFFFFF, 0x1EFFFFFF, UiHelpers.COLOR_WHITE, 18f)
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = GridLayout.LayoutParams.WRAP_CONTENT
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(UiHelpers.dp(context, 6), UiHelpers.dp(context, 6), UiHelpers.dp(context, 6), UiHelpers.dp(context, 6))
                    }
                    val iconView = ImageView(context).apply {
                        setImageDrawable(app.iconDrawable)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    addView(iconView, LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48)))
                    addView(UiHelpers.label(context, app.label, 12f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setPadding(0, UiHelpers.dp(context, 8), 0, 0)
                    })
                    if (isHidden) {
                        addView(UiHelpers.label(context, context.getString(R.string.label_add_to_home), 10f, prefs.theme.accentColor, bold = true).apply {
                            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                        })
                    }
                    UiHelpers.attachFocusScale(this, 1.05f)
                    setOnClickListener {
                        if (isHidden) onRestoreHidden(app.packageName) else onLaunchApp(app)
                    }
                }
                grid.addView(tile)
            }
        }

        populateGrid("")
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populateGrid(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        body.addView(grid)
        scroll.addView(body)
        column.addView(scroll)
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return root
    }

    // Builds the floating directional control bar shown while rearranging app tiles.
    fun buildReorderBar(
        context: Context,
        appLabel: String,
        onMove: (dx: Int, dy: Int) -> Unit,
        onDone: () -> Unit,
        onCancel: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(UiHelpers.dp(context, 14), UiHelpers.dp(context, 8), UiHelpers.dp(context, 12), UiHelpers.dp(context, 8))

            addView(UiHelpers.label(context, appLabel, 13f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                setPadding(0, 0, UiHelpers.dp(context, 10), 0)
            })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_arrow_left, context.getString(R.string.label_move_left), 48) { onMove(-1, 0) })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_arrow_right, context.getString(R.string.label_move_right), 48) { onMove(1, 0) })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_arrow_up, context.getString(R.string.label_move_up), 48) { onMove(0, -1) })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_arrow_down, context.getString(R.string.label_move_down), 48) { onMove(0, 1) })
            addView(UiHelpers.pillButton(context, R.drawable.ic_check, context.getString(R.string.label_done), accentTint = Color.BLACK, bgColor = UiHelpers.COLOR_OK_GREEN, focusedBg = UiHelpers.COLOR_OK_GREEN, onClick = onDone).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(context, 48)).apply {
                    marginStart = UiHelpers.dp(context, 6)
                }
            })
            addView(UiHelpers.circleIconButton(context, R.drawable.ic_close, context.getString(R.string.label_cancel), 48, onClick = onCancel).apply {
                layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 48), UiHelpers.dp(context, 48)).apply {
                    marginStart = UiHelpers.dp(context, 4)
                }
            })
        }
    }

    // Builds the OLED burn-in-safe drifting ambient clock screensaver overlay.
    fun buildScreensaver(
        context: Context,
        use24h: Boolean,
        onWake: () -> Unit
    ): Pair<FrameLayout, TextView> {
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
            setOnClickListener { onWake() }
        }

        val clockCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val now = Date()
        val timePattern = if (use24h) "HH:mm" else "h:mm"
        val timeStr = SimpleDateFormat(timePattern, Locale.getDefault()).format(now)
        val dateStr = DateFormat.format("EEEE, MMMM d", now).toString()

        val timeView = UiHelpers.label(context, timeStr, 86f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true).apply {
            alpha = 0.92f
        }
        val dateView = UiHelpers.label(context, dateStr, 18f, UiHelpers.COLOR_TEXT_SECONDARY)
        val hintView = UiHelpers.label(context, context.getString(R.string.label_screensaver_hint), 12f, UiHelpers.COLOR_TEXT_MUTED).apply {
            setPadding(0, UiHelpers.dp(context, 22), 0, 0)
        }
        clockCol.addView(timeView)
        clockCol.addView(dateView)
        clockCol.addView(hintView)

        root.addView(clockCol, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return root to timeView
    }

    // Reusable 48dp accessible row inside dropdown and tile context menus.
    private fun menuRow(
        context: Context,
        iconRes: Int,
        title: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            minimumHeight = UiHelpers.dp(context, 48)
            setPadding(UiHelpers.dp(context, 12), UiHelpers.dp(context, 10), UiHelpers.dp(context, 12), UiHelpers.dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 4)
            }
            background = UiHelpers.focusableBackground(context, 0x00000000, 0x2FFFFFFF, Color.TRANSPARENT, UiHelpers.COLOR_WHITE, 14f)
            addView(UiHelpers.icon(context, iconRes, 19, UiHelpers.COLOR_TEXT_PRIMARY), LinearLayout.LayoutParams(UiHelpers.dp(context, 19), UiHelpers.dp(context, 19)).apply {
                marginEnd = UiHelpers.dp(context, 12)
            })
            addView(UiHelpers.label(context, title, 14f, UiHelpers.COLOR_TEXT_PRIMARY))
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener { onClick() }
        }
    }
}
