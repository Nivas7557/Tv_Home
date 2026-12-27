/*
 * ============================================================================
 * File: OverlayBuilders.kt
 * Why it exists: Constructs secondary TV Home overlays including the compact
 *                gear dropdown menu, tile context menu, searchable App Library,
 *                floating reorder bar, and OLED drifting clock screensaver.
 * What it does: Uses 100% pure Android Views scaled dynamically via
 *               LauncherMetrics with system-bar insets and unclipped focus rings.
 * ============================================================================
 */
package com.example.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateFormat
import android.util.TypedValue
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

    // Builds the compact gear dropdown menu anchored cleanly below the top-right gear icon.
    fun buildTopMenu(
        context: Context,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        onDismiss: () -> Unit,
        onOpenQuickSettings: () -> Unit,
        onOpenAppLibrary: () -> Unit,
        onOpenScreensaver: () -> Unit,
        onOpenSystemSettings: () -> Unit
    ): FrameLayout {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val menuW = (sm.widthPx * (if (sm.isWide) 0.27f else 0.72f)).toInt()
            .coerceIn(UiHelpers.dp(context, 230), UiHelpers.dp(context, 320))
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x9002050A.toInt())
            isClickable = true
            setOnClickListener { onDismiss() }
            alpha = 0f
            animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }
        UiHelpers.applySystemBarInsets(
            backdrop,
            sm.safeHorizontalPaddingPx,
            sm.safeTopPaddingPx,
            sm.safeHorizontalPaddingPx,
            sm.safeBottomPaddingPx
        )
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = UiHelpers.liquidGlassPanelBackground(context, sm.panelRadiusDp * 0.85f)
            setPadding(sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx)
            isClickable = true
            pivotX = menuW.toFloat()
            pivotY = 0f
            scaleX = 0.92f
            scaleY = 0.92f
            translationY = -UiHelpers.dpF(context, 8f)
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
        val lp = FrameLayout.LayoutParams(menuW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = sm.pillHeightPx + sm.itemGapPx
        }

        // Compact live remote pairing summary badge right inside the quick menu.
        if (pairingInfo != null) {
            val ip = pairingInfo.ip.takeIf { it != "0.0.0.0" } ?: context.getString(R.string.label_offline)
            val summary = "${context.getString(R.string.label_ip)}: $ip  •  ${pairingInfo.wifiPort}\n${context.getString(R.string.label_pin)}: ${pairingInfo.pairCode}"
            menu.addView(UiHelpers.label(context, summary, sm.captionTextSizeSp, UiHelpers.COLOR_CYAN, bold = true).apply {
                tag = "top_menu_pairing_badge"
                setPadding(sm.itemGapPx, sm.itemGapPx, sm.itemGapPx, sm.itemGapPx)
                background = UiHelpers.liquidGlassLayer(context, 0x1838BDF8, sm.cardRadiusDp * 0.78f, 0x8838BDF8.toInt(), 1.15f)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = sm.itemGapPx
                }
            })
        }

        menu.addView(menuRow(context, sm, R.drawable.ic_tune, context.getString(R.string.label_quick_settings), onOpenQuickSettings))
        menu.addView(menuRow(context, sm, R.drawable.ic_apps, context.getString(R.string.label_app_library), onOpenAppLibrary))
        menu.addView(menuRow(context, sm, R.drawable.ic_moon, context.getString(R.string.label_screensaver), onOpenScreensaver))
        menu.addView(menuRow(context, sm, R.drawable.ic_settings, context.getString(R.string.label_tv_settings), onOpenSystemSettings))

        backdrop.addView(menu, lp)
        return backdrop
    }

    // Builds the long-press / Menu-key action dialog for a specific TV app tile.
    fun buildTileMenu(
        context: Context,
        app: TvAppInfo,
        onDismiss: () -> Unit,
        onOpen: () -> Unit,
        onMove: () -> Unit,
        onHide: () -> Unit,
        onAppInfo: () -> Unit
    ): FrameLayout {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val cardW = (sm.widthPx * (if (sm.isWide) 0.30f else 0.78f)).toInt()
            .coerceIn(UiHelpers.dp(context, 260), UiHelpers.dp(context, 380))
        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0xAA02050A.toInt())
            isClickable = true
            setOnClickListener { onDismiss() }
            alpha = 0f
            animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = UiHelpers.liquidGlassPanelBackground(context, sm.panelRadiusDp * 0.90f)
            setPadding(sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx, sm.cardPaddingPx)
            isClickable = true
            scaleX = 0.90f
            scaleY = 0.90f
            translationY = UiHelpers.dpF(context, 10f)
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
        val lp = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        }

        // App icon + ellipsized name header.
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), 0, 0, sm.itemGapPx)
            val iconSize = (sm.iconLgPx * 1.3f).toInt()
            val iv = ImageView(context).apply {
                setImageDrawable(app.iconDrawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(iv, LinearLayout.LayoutParams(iconSize, iconSize).apply {
                marginEnd = sm.itemGapPx
            })
            addView(UiHelpers.label(context, app.label, sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(head)

        card.addView(menuRow(context, sm, R.drawable.ic_launch, context.getString(R.string.label_open_app), onOpen))
        card.addView(menuRow(context, sm, R.drawable.ic_move, context.getString(R.string.label_move_app), onMove))
        card.addView(menuRow(context, sm, R.drawable.ic_hide, context.getString(R.string.label_hide_from_home), onHide))
        card.addView(menuRow(context, sm, R.drawable.ic_info, context.getString(R.string.label_app_info), onAppInfo))

        backdrop.addView(card, lp)
        return backdrop
    }

    // Handle allowing in-place hidden badge updates in App Library without losing query, scroll, or focus.
    class AppLibraryHandle(
        val root: FrameLayout,
        val updateHiddenPackages: (Set<String>) -> Unit
    )

    // Builds the searchable App Library overlay with dynamic columns, insets, and cached tiles.
    fun buildAppLibrary(
        context: Context,
        allApps: List<TvAppInfo>,
        prefs: LauncherPreferences,
        isWideScreen: Boolean,
        onDismiss: () -> Unit,
        onLaunchApp: (TvAppInfo) -> Unit,
        onRestoreHidden: (String) -> Unit
    ): AppLibraryHandle {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val focusRoom = UiHelpers.dp(context, 8)
        val root = FrameLayout(context).apply {
            setBackgroundColor(0xCC050A14.toInt())
            isClickable = true
            alpha = 0f
            animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            translationY = UiHelpers.dpF(context, 16f)
            animate()
                .translationY(0f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS + 30L)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
        UiHelpers.applySystemBarInsets(
            column,
            sm.safeHorizontalPaddingPx,
            sm.safeTopPaddingPx,
            sm.safeHorizontalPaddingPx,
            sm.safeBottomPaddingPx
        )

        // Top header bar with dynamic icon, title, and close button.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_apps, sm.iconLgPx, prefs.theme.accentColor),
                LinearLayout.LayoutParams(sm.iconLgPx, sm.iconLgPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_app_library), (sm.heroTitleSizeSp * 0.56f).coerceIn(20f, 34f), UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_close, context.getString(R.string.cd_close), sm.pillHeightPx, onClick = onDismiss))
        }
        column.addView(header)

        // Dynamic search bar capsule filtering installed apps live.
        val searchH = (sm.pillHeightPx * 1.06f).toInt()
        val searchBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sm.cardPaddingPx, 0, sm.cardPaddingPx, 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, searchH).apply {
                topMargin = sm.itemGapPx
                bottomMargin = sm.itemGapPx
            }
            background = UiHelpers.liquidGlassLayer(context, 0x10FFFFFF, 999f, 0x9CFFFFFF.toInt(), 1.4f, specularStrength = 1.15f)
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_search, sm.iconMdPx, UiHelpers.COLOR_TEXT_SECONDARY),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
        }
        val editText = EditText(context).apply {
            hint = context.getString(R.string.label_search_apps)
            setHintTextColor(UiHelpers.COLOR_TEXT_MUTED)
            setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sm.bodyTextSizeSp * 1.06f)
            background = null
            isSingleLine = true
            typeface = UiHelpers.bodyFont(context)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        searchBox.addView(editText)
        column.addView(searchBox)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }
        val cols = when {
            isWideScreen && sm.widthPx >= (1200 * sm.density).toInt() -> 6
            isWideScreen -> 5
            else -> 3
        }
        val grid = GridLayout(context).apply {
            columnCount = cols
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val iconSizePx = (sm.pillHeightPx * 1.05f).toInt().coerceIn(UiHelpers.dp(context, 42), UiHelpers.dp(context, 64))
        val tileGap = (sm.itemGapPx * 0.65f).toInt()

        var currentHidden = prefs.hiddenPackages
        data class CachedTile(
            val app: TvAppInfo,
            val labelLower: String,
            val view: LinearLayout,
            val hiddenBadge: TextView
        )

        // Pre-build all app tiles ONCE so typing or restoring never allocates views/drawables.
        val cachedTiles = allApps.map { app ->
            val hiddenBadge = UiHelpers.label(
                context,
                context.getString(R.string.label_add_to_home),
                sm.captionTextSizeSp * 0.90f,
                prefs.theme.accentColor,
                bold = true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                visibility = if (currentHidden.contains(app.packageName)) View.VISIBLE else View.GONE
            }
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setPadding(sm.itemGapPx, sm.cardPaddingPx, sm.itemGapPx, sm.itemGapPx)
                background = UiHelpers.focusableBackground(context, 0x10FFFFFF, 0x2EFFFFFF, 0x78FFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp)
                val iconView = ImageView(context).apply {
                    setImageDrawable(app.iconDrawable)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                addView(iconView, LinearLayout.LayoutParams(iconSizePx, iconSizePx))
                addView(UiHelpers.label(context, app.label, sm.captionTextSizeSp * 1.04f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, sm.itemGapPx, 0, 0)
                })
                addView(hiddenBadge)
                UiHelpers.attachFocusScale(this, 1.05f)
                setOnClickListener {
                    if (currentHidden.contains(app.packageName)) {
                        onRestoreHidden(app.packageName)
                    } else {
                        onLaunchApp(app)
                    }
                }
            }
            CachedTile(app, app.label.lowercase(), tile, hiddenBadge)
        }

        var lastFilteredPackages: List<String>? = null
        fun populateGrid(query: String) {
            val q = query.trim().lowercase()
            val filtered = if (q.isEmpty()) cachedTiles else cachedTiles.filter { it.labelLower.contains(q) }
            val nextPackages = filtered.map { it.app.packageName }
            if (nextPackages == lastFilteredPackages) return
            lastFilteredPackages = nextPackages

            grid.removeAllViews()
            for (item in filtered) {
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(tileGap, tileGap, tileGap, tileGap)
                }
                grid.addView(item.view, lp)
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

        return AppLibraryHandle(root) { updatedHidden ->
            currentHidden = updatedHidden
            for (item in cachedTiles) {
                item.hiddenBadge.visibility = if (updatedHidden.contains(item.app.packageName)) View.VISIBLE else View.GONE
            }
        }
    }

    // Builds the compact floating horizontal reorder bar (Left / Right / Done / Cancel).
    fun buildReorderBar(
        context: Context,
        appLabel: String,
        onMove: (dx: Int, dy: Int) -> Unit,
        onDone: () -> Unit,
        onCancel: () -> Unit
    ): LinearLayout {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            background = UiHelpers.liquidGlassPanelBackground(context, 999f, 0xBD08101E.toInt(), 0xC8FFFFFF.toInt())
            setPadding(sm.cardPaddingPx, sm.itemGapPx / 2, sm.itemGapPx, sm.itemGapPx / 2)

            val maxLabelW = (sm.widthPx * 0.28f).toInt().coerceAtLeast(UiHelpers.dp(context, 70))
            addView(UiHelpers.label(context, appLabel, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = maxLabelW
                setPadding(0, 0, sm.itemGapPx, 0)
            })
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_arrow_left, context.getString(R.string.label_move_left), sm.pillHeightPx) { onMove(-1, 0) })
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_arrow_right, context.getString(R.string.label_move_right), sm.pillHeightPx) { onMove(1, 0) }.apply {
                layoutParams = LinearLayout.LayoutParams(sm.pillHeightPx, sm.pillHeightPx).apply {
                    marginStart = sm.itemGapPx / 2
                }
            })
            addView(
                UiHelpers.dynamicPillButton(
                    context,
                    R.drawable.ic_check,
                    context.getString(R.string.label_done),
                    sm.pillHeightPx,
                    sm.iconSmPx,
                    sm.bodyTextSizeSp,
                    accentTint = Color.BLACK,
                    bgColor = UiHelpers.COLOR_OK_GREEN,
                    focusedBg = UiHelpers.COLOR_OK_GREEN,
                    onClick = onDone
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                        marginStart = sm.itemGapPx
                    }
                }
            )
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_close, context.getString(R.string.label_cancel), sm.pillHeightPx, onClick = onCancel).apply {
                layoutParams = LinearLayout.LayoutParams(sm.pillHeightPx, sm.pillHeightPx).apply {
                    marginStart = sm.itemGapPx / 2
                }
            })
        }
    }

    // Builds the OLED burn-in-safe drifting ambient clock screensaver scaled dynamically.
    fun buildScreensaver(
        context: Context,
        use24h: Boolean,
        onWake: () -> Unit
    ): Pair<FrameLayout, TextView> {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
            setOnClickListener { onWake() }
            alpha = 0f
            animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS + 120L).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }
        UiHelpers.applySystemBarInsets(
            root,
            sm.safeHorizontalPaddingPx,
            sm.safeTopPaddingPx,
            sm.safeHorizontalPaddingPx,
            sm.safeBottomPaddingPx
        )

        val clockCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val now = Date()
        val timePattern = if (use24h) "HH:mm" else "h:mm"
        val timeStr = SimpleDateFormat(timePattern, Locale.getDefault()).format(now)
        val dateStr = DateFormat.format("EEEE, MMMM d", now).toString()

        val saverClockSp = (sm.clockTextSizeSp * 1.55f).coerceIn(54f, 118f)
        val timeView = UiHelpers.label(context, timeStr, saverClockSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true).apply {
            alpha = 0.92f
        }
        val dateView = UiHelpers.label(context, dateStr, sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY)
        val hintView = UiHelpers.label(context, context.getString(R.string.label_screensaver_hint), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, sm.sectionGapPx, 0, 0)
        }
        clockCol.addView(timeView)
        clockCol.addView(dateView)
        clockCol.addView(hintView)

        root.addView(clockCol, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return root to timeView
    }

    // Reusable dynamic >=48dp accessible row inside dropdown and tile context menus.
    private fun menuRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        onClick: () -> Unit
    ): LinearLayout {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.65f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            minimumHeight = sm.pillHeightPx
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.6f).toInt()
            }
            background = UiHelpers.focusableBackground(context, 0x0CFFFFFF, 0x2EFFFFFF, 0x44FFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconMdPx, UiHelpers.COLOR_TEXT_PRIMARY),
                LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp * 1.05f, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onClick()
            }
        }
    }
}
