/*
 * ============================================================================
 * File: SettingsPanelBuilder.kt
 * Why it exists: Constructs the crystal-clear right-edge TV Home drawer split
 *                into two focused master tabs (Launcher | Customize) with a
 *                top-right System Settings button and auto-closing inline
 *                roll-down sub-menus (Wi-Fi, Inputs, Sleep Timer, Remote,
 *                Theme, Focus Style) featuring safe TV D-pad focus routing.
 * What it does: 100% pure Kotlin + Android Views, zero duplicates, zero
 *               volume/brightness/mute clutter, >=48dp accessible touch targets.
 * ============================================================================
 */
package com.example.ui

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.FocusFinder
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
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
import com.example.data.AppDiscoveryRepository
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme
import com.example.model.NetworkStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SettingsPanelBuilder {

    const val TAB_LAUNCHER = 0
    const val TAB_CUSTOMIZE = 1
    const val SUBMENU_INPUTS = "inputs"
    const val SUBMENU_SLEEP = "sleep"
    const val SUBMENU_REMOTE = "remote"
    const val SUBMENU_THEME = "theme"
    const val SUBMENU_FOCUS = "focus"
    const val SUBMENU_WALLPAPER = "wallpaper"

    // Decoupled callbacks for Launcher Settings, Customize, Wi-Fi, Inputs, Sleep Timer, Wallpaper, and RAM actions.
    data class Callbacks(
        val onClose: () -> Unit,
        val onUpdatePrefs: ((LauncherPreferences) -> LauncherPreferences) -> Unit,
        val onPreviewSkyIntensity: (Float) -> Unit,
        val onPreviewScreensaver: () -> Unit,
        val onOpenDefaultHome: () -> Unit,
        val onOpenSystemSettings: () -> Unit,
        val onOpenAppLibrary: () -> Unit,
        val onResetDefaults: () -> Unit,
        val onOpenInternetPanel: () -> Unit,
        val onOpenWifiSettings: () -> Unit,
        val onRefreshNetwork: () -> Unit,
        val onGetTvInputs: () -> List<AppDiscoveryRepository.TvInputSource>,
        val onOpenTvInput: (String) -> Boolean,
        val onOpenInputsPicker: () -> Unit,
        val onSetSleepTimer: (Int) -> Unit,
        val onBoostRam: () -> String,
        val onOpenDisplaySettings: () -> Unit = {},
        val onOpenSoundSettings: () -> Unit = {},
        val onPickWallpaperSingle: () -> Unit = {},
        val onPickWallpaperSlides: () -> Unit = {},
        val onOpenWallpaperAdjuster: () -> Unit = {},
        val onClearWallpaper: () -> Unit = {},
        val onPreviewWallpaperDim: (Float) -> Unit = {},
        val onPreviewGlassTransparency: (Float) -> Unit = {},
        val onLoadWallpaperPreview: (String, (android.graphics.Bitmap?) -> Unit) -> Unit = { _, cb -> cb(null) }
    )

    // Handle exposing live state refresh, scroll offset, tab state, and inline sub-menu Back handling.
    class Handle(
        val root: FrameLayout,
        val scrollView: ScrollView,
        val panel: LinearLayout? = null,
        private val onUpdateState: (LauncherPreferences, NetworkStatus, TvRemoteBridge.PairingInfo?, Int) -> Unit,
        private val onHandleBack: () -> Boolean,
        private val onActiveTab: () -> Int
    ) {
        fun updateState(
            prefs: LauncherPreferences,
            networkStatus: NetworkStatus,
            pairingInfo: TvRemoteBridge.PairingInfo?,
            sleepRemainingMins: Int
        ) {
            onUpdateState(prefs, networkStatus, pairingInfo, sleepRemainingMins)
        }

        // Collapses an expanded inline sub-menu first before closing the whole drawer.
        fun handleBack(): Boolean = onHandleBack()

        fun activeTab(): Int = onActiveTab()
    }

    private class ExpandableRef(
        val trigger: LinearLayout,
        val icon: ImageView,
        val title: TextView,
        val sub: TextView,
        val arrow: TextView,
        val container: LinearLayout
    )

    private class SwitchRef(
        val root: LinearLayout,
        val icon: ImageView,
        val badge: TextView
    )

    // Builds a standalone crystal-glass roll-down panel (Quick Settings OR Customize) anchored below the top bar.
    fun build(
        context: Context,
        prefs: LauncherPreferences,
        networkStatus: NetworkStatus,
        pairingInfo: TvRemoteBridge.PairingInfo?,
        sleepRemainingMins: Int,
        initialTab: Int = TAB_LAUNCHER,
        initialSubMenu: String? = null,
        animateEnter: Boolean = true,
        restoreScrollY: Int = 0,
        topAnchorOffsetPx: Int = 0,
        callbacks: Callbacks
    ): Handle {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val isWide = sm.isWide
        val panelWidth = if (isWide) {
            minOf((sm.widthPx * 0.40f).toInt(), UiHelpers.dp(context, 440)).coerceAtLeast(UiHelpers.dp(context, 310))
        } else {
            (sm.widthPx - sm.safeHorizontalPaddingPx * 2).coerceAtLeast(UiHelpers.dp(context, 270))
        }
        val edgeMargin = sm.safeHorizontalPaddingPx
        val padH = sm.cardPaddingPx
        val padV = sm.cardPaddingPx
        val focusRoom = UiHelpers.dp(context, 6)

        var currentPrefs = prefs
        var currentNet = networkStatus
        var currentPair = pairingInfo
        var currentSleepMins = sleepRemainingMins
        var activeTab = if (initialTab == TAB_CUSTOMIZE) TAB_CUSTOMIZE else TAB_LAUNCHER
        var isClosing = false

        val allSubMenus = ArrayList<ExpandableRef>()
        var expandedRef: ExpandableRef? = null

        lateinit var smoothClose: () -> Unit

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { smoothClose() }
            if (animateEnter) {
                alpha = 0f
                animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
            }
        }

        val resolvedTopOffset = if (topAnchorOffsetPx > 0) {
            topAnchorOffsetPx
        } else {
            sm.safeTopPaddingPx + UiHelpers.dp(context, 56)
        }
        val maxPanelH = (sm.heightPx - resolvedTopOffset - sm.safeBottomPaddingPx - UiHelpers.dp(context, 14))
            .coerceAtLeast(UiHelpers.dp(context, 220))
        val panelLp = FrameLayout.LayoutParams(panelWidth, maxPanelH).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = resolvedTopOffset
            marginEnd = edgeMargin
            marginStart = edgeMargin
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiHelpers.liquidGlassPanelBackground(
                context,
                radiusDp = 22f,
                tintColor = UiHelpers.panelGlassTintColor(prefs.glassTransparency),
                strokeColor = 0xE6FFFFFF.toInt()
            )
            elevation = UiHelpers.dpF(context, 18f)
            setPadding(padH - focusRoom, padV, padH - focusRoom, padV - focusRoom)
            clipChildren = true
            clipToPadding = true
            isClickable = true
            pivotY = 0f
            if (animateEnter) {
                scaleY = 0.88f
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
        }

        smoothClose = {
            if (!isClosing) {
                isClosing = true
                backdrop.animate().cancel()
                panel.animate().cancel()
                backdrop.animate().alpha(0f).setDuration(LauncherMetrics.OVERLAY_EXIT_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
                panel.pivotY = 0f
                panel.animate()
                    .scaleY(0.88f)
                    .alpha(0f)
                    .translationY(-UiHelpers.dpF(context, 10f))
                    .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withLayer()
                    .withEndAction { callbacks.onClose() }
                    .start()
            }
        }

        // Fixed Header: Standalone title ("Quick Settings" OR "Customize"), top-right System Settings icon on Quick Settings, Close button.
        val header = buildHeader(
            context = context,
            sm = sm,
            use24H = prefs.use24HourClock,
            accent = prefs.theme.accentColor,
            onOpenSystemSettings = callbacks.onOpenSystemSettings,
            onClose = smoothClose
        )
        header.setPadding(focusRoom, 0, focusRoom, sm.itemGapPx)
        val headerTitleTv = header.findViewWithTag<TextView>("qs_header_title")
        val sysSettingsBtn = header.findViewWithTag<View>("qs_btn_system_settings")
        sysSettingsBtn?.visibility = if (activeTab == TAB_LAUNCHER) View.VISIBLE else View.GONE
        panel.addView(header)

        // Internal tab bar kept hidden — Quick Settings & Customize now open independently from the Top Bar.
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        val tabLauncherBtn = buildTabButton(context, sm, R.drawable.ic_tune, context.getString(R.string.label_tab_launcher), "qs_tab_launcher")
        val tabCustomizeBtn = buildTabButton(context, sm, R.drawable.ic_palette, context.getString(R.string.label_tab_customize), "qs_tab_customize")
        val halfGap = sm.itemGapPx / 2

        // Crisp 1dp hairline separating fixed header+tabs from clipped scrollable body.
        panel.addView(
            View(context).apply { setBackgroundColor(0x28FFFFFF) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 1)).apply {
                marginStart = focusRoom
                marginEnd = focusRoom
            }
        )

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = sm.itemGapPx / 2
            }
        }

        val launcherBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }
        val customizeBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }

        // Collapse helper keeping arrow rotation and focus state tidy.
        fun collapseRef(ref: ExpandableRef) {
            if (ref.container.visibility == View.VISIBLE) {
                ref.container.animate().cancel()
                ref.container.visibility = View.GONE
                ref.arrow.animate().rotation(0f).setDuration(150L).start()
                if (expandedRef === ref) expandedRef = null
            }
        }

        fun collapseAll() {
            allSubMenus.forEach { collapseRef(it) }
        }

        // Generic auto-closing inline roll-down drawer with smooth spring reveal & Up/Down parent exit.
        fun toggleSubMenu(ref: ExpandableRef, findTargetFocus: () -> View?, onOpened: (() -> Unit)? = null) {
            val willOpen = ref.container.visibility != View.VISIBLE
            allSubMenus.forEach { if (it !== ref) collapseRef(it) }
            if (willOpen) {
                expandedRef = ref
                onOpened?.invoke()
                ref.arrow.animate().rotation(180f).setDuration(180L).start()
                ref.container.alpha = 0f
                ref.container.scaleY = 0.92f
                ref.container.pivotY = 0f
                ref.container.visibility = View.VISIBLE
                ref.container.animate()
                    .alpha(1f)
                    .scaleY(1f)
                    .setDuration(200L)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withLayer()
                    .start()

                // Register Up/Down exit callback on the inline sub-menu for FocusRouter.
                ref.container.setTag(FocusRouter.INLINE_EXIT_TAG_ID) { dir: Int ->
                    collapseRef(ref)
                    if (dir == View.FOCUS_UP) {
                        ref.trigger.requestFocus()
                        true
                    } else if (dir == View.FOCUS_DOWN) {
                        val searchAnchor = (ref.trigger.parent as? LinearLayout)?.takeIf { it.tag == "horizontal_row" } ?: ref.trigger
                        val nextDown = FocusFinder.getInstance().findNextFocus(scroll, searchAnchor, View.FOCUS_DOWN)
                        if (nextDown != null && nextDown !== ref.trigger && !FocusRouter.isDescendantOf(nextDown, ref.container)) {
                            nextDown.requestFocus()
                        } else {
                            ref.trigger.requestFocus()
                        }
                        true
                    } else false
                }

                ref.container.post {
                    val rect = android.graphics.Rect()
                    ref.container.getDrawingRect(rect)
                    scroll.requestChildRectangleOnScreen(ref.container, rect, false)
                    findTargetFocus()?.requestFocus()
                }
            } else {
                collapseRef(ref)
            }
        }

        // Auto-collapse any open inline drawer when D-pad focus moves outside it & its trigger.
        val focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
            val active = expandedRef ?: return@OnGlobalFocusChangeListener
            if (newFocus != null &&
                !FocusRouter.isDescendantOf(newFocus, active.container) &&
                newFocus !== active.trigger &&
                !FocusRouter.isDescendantOf(newFocus, active.trigger)
            ) {
                collapseRef(active)
            }
        }
        panel.viewTreeObserver.addOnGlobalFocusChangeListener(focusWatcher)
        panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                panel.viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatcher)
            }
        })

        // ===================== TAB 1: QUICK SETTINGS (2-COLUMN GLASS GRID) =====================
        // Wi-Fi lives in its own top-bar roll-down panel (no duplicate card here).
        // Row 1: TV Inputs | Sleep Timer (both expand full-width inline right below Row 1!)
        val inputsRef = createGridExpandableTile(context, sm, R.drawable.ic_inputs, context.getString(R.string.label_inputs), "qs_card_inputs")
        allSubMenus.add(inputsRef)
        fun rebuildInputsDrawerContent() {
            inputsRef.container.removeAllViews()
            val sources = callbacks.onGetTvInputs()
            if (sources.isEmpty()) {
                inputsRef.container.addView(
                    UiHelpers.label(context, context.getString(R.string.label_inputs_none), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = sm.itemGapPx
                        }
                    }
                )
            } else {
                sources.forEach { src ->
                    inputsRef.container.addView(
                        UiHelpers.dynamicPillButton(context, R.drawable.ic_inputs, src.label, sm.pillHeightPx, sm.iconSmPx, sm.bodyTextSizeSp) {
                            callbacks.onOpenTvInput(src.id)
                            smoothClose()
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx).apply {
                                bottomMargin = (sm.itemGapPx * 0.65f).toInt()
                            }
                        }
                    )
                }
            }
            inputsRef.container.addView(
                UiHelpers.dynamicPillButton(context, R.drawable.ic_inputs, context.getString(R.string.label_open_inputs_picker), sm.pillHeightPx, sm.iconSmPx, sm.captionTextSizeSp * 1.05f, accentTint = currentPrefs.theme.accentColor) {
                    callbacks.onOpenInputsPicker()
                }.apply { tag = "qs_inputs_picker_btn" },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx)
            )
        }
        inputsRef.trigger.setOnClickListener {
            toggleSubMenu(inputsRef, { FocusRouter.findFirstFocusable(inputsRef.container) }, onOpened = { rebuildInputsDrawerContent() })
        }

        val sleepOptions = listOf(0, 15, 30, 60, 120)
        val sleepRef = createGridExpandableTile(context, sm, R.drawable.ic_moon, context.getString(R.string.label_sleep_timer), "qs_card_sleep")
        allSubMenus.add(sleepRef)
        val sleepRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
        }
        val sleepChips = mutableListOf<Pair<Int, TextView>>()
        sleepOptions.forEachIndexed { idx, mins ->
            val lbl = if (mins == 0) context.getString(R.string.label_sleep_timer_off) else "${mins}m"
            val chip = TextView(context).apply {
                text = lbl
                textSize = sm.captionTextSizeSp * 1.02f
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                tag = "qs_sleep_$mins"
                minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))
                typeface = UiHelpers.bodyFont(context, bold = true)
                layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f).apply {
                    if (idx > 0) marginStart = (sm.itemGapPx * 0.45f).toInt()
                }
                UiHelpers.attachFocusScale(this, 1.04f)
                setOnClickListener {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callbacks.onSetSleepTimer(mins)
                    collapseRef(sleepRef)
                    sleepRef.trigger.requestFocus()
                }
            }
            sleepChips.add(mins to chip)
            sleepRow.addView(chip)
        }
        sleepRef.container.addView(sleepRow)
        sleepRef.trigger.setOnClickListener {
            toggleSubMenu(sleepRef, {
                val activeChip = sleepChips.firstOrNull { (m, _) ->
                    if (currentSleepMins <= 0) m == 0 else m >= currentSleepMins
                }?.second
                activeChip ?: sleepChips.firstOrNull()?.second
            })
        }
        launcherBody.addView(twoColRow(context, sm, inputsRef.trigger, sleepRef.trigger))
        launcherBody.addView(inputsRef.container)
        launcherBody.addView(sleepRef.container)

        // Row 2: Display | Sound (explicitly requested 2-col crystal-glass pills)
        val (displayTile, displayIconTv) = buildGridActionTile(
            context, sm, R.drawable.ic_display,
            context.getString(R.string.label_display),
            context.getString(R.string.label_display_sub),
            prefs.theme.accentColor, "qs_btn_display"
        ) {
            callbacks.onOpenDisplaySettings()
        }
        val (soundTile, soundIconTv) = buildGridActionTile(
            context, sm, R.drawable.ic_sound,
            context.getString(R.string.label_sound),
            context.getString(R.string.label_sound_sub),
            prefs.theme.accentColor, "qs_btn_sound"
        ) {
            callbacks.onOpenSoundSettings()
        }
        launcherBody.addView(twoColRow(context, sm, displayTile, soundTile))

        // Row 3: RAM Boost (live heap pill) | Auto RAM Clear (toggle tile)
        var ramSubTvRef: TextView? = null
        val (ramTile, _, ramSubTv) = buildGridActionTileWithSub(
            context, sm, R.drawable.ic_glow,
            context.getString(R.string.label_ram_booster),
            ramSummary(context),
            UiHelpers.COLOR_OK_GREEN, "qs_btn_ram_boost",
            normalFill = UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.14f)
        ) {
            val msg = callbacks.onBoostRam()
            ramSubTvRef?.text = ramSummary(context)
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
        ramSubTvRef = ramSubTv
        val autoRamSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_reset,
            context.getString(R.string.label_auto_ram_short),
            prefs.autoRamClear, prefs.theme.accentColor, "qs_switch_auto_ram"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(autoRamClear = !p.autoRamClear) }
        }
        launcherBody.addView(twoColRow(context, sm, ramTile, autoRamSwitch.root))

        // Row 4: 24h Clock (toggle tile) | Screensaver preview tile
        val clockSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_clock,
            context.getString(R.string.label_24h_clock),
            prefs.use24HourClock, prefs.theme.accentColor, "qs_switch_24h"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(use24HourClock = !p.use24HourClock) }
        }
        val (ssTile, ssIconTv) = buildGridActionTile(
            context, sm, R.drawable.ic_moon,
            context.getString(R.string.label_screensaver),
            context.getString(R.string.label_screensaver_sub),
            prefs.theme.accentColor, "qs_btn_screensaver"
        ) {
            callbacks.onPreviewScreensaver()
        }
        launcherBody.addView(twoColRow(context, sm, clockSwitch.root, ssTile))

        // Row 5: App Library | Default Home
        val (libraryTile, libIconTv) = buildGridActionTile(
            context, sm, R.drawable.ic_apps,
            context.getString(R.string.label_app_library),
            context.getString(R.string.label_library_sub),
            prefs.theme.accentColor, "qs_btn_library"
        ) {
            callbacks.onOpenAppLibrary()
        }
        val (homeTile, homeIconTv) = buildGridActionTile(
            context, sm, R.drawable.ic_home,
            context.getString(R.string.label_default_home_short),
            context.getString(R.string.label_home_sub),
            prefs.theme.accentColor, "qs_btn_home"
        ) {
            callbacks.onOpenDefaultHome()
        }
        launcherBody.addView(twoColRow(context, sm, libraryTile, homeTile))

        // Row 6 (full-width expandable): Mobile Remote Pairing
        val remoteRef = createExpandableCard(context, sm, R.drawable.ic_remote, context.getString(R.string.label_remote_pairing), "qs_card_remote")
        allSubMenus.add(remoteRef)
        val (ipPill, ipValTv) = metricPill(context, sm, context.getString(R.string.label_ip), "—", 1.45f, false, prefs.theme.accentColor)
        val (portPill, portValTv) = metricPill(context, sm, context.getString(R.string.label_port), "—", 0.8f, false, prefs.theme.accentColor)
        val (pinPill, pinValTv) = metricPill(context, sm, context.getString(R.string.label_pin), "------", 1.0f, true, prefs.theme.accentColor)
        val metricsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val gap = (sm.itemGapPx * 0.6f).toInt()
            addView(ipPill)
            addView(portPill.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = gap })
            addView(pinPill.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = gap })
        }
        val remoteHintTv = UiHelpers.label(context, context.getString(R.string.label_remote_hint), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            setPadding(0, sm.itemGapPx, 0, sm.itemGapPx)
        }
        val copyPinBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_remote, context.getString(R.string.label_copy_remote_code),
            sm.pillHeightPx, sm.iconSmPx, sm.captionTextSizeSp * 1.05f, accentTint = prefs.theme.accentColor
        ) {
            val snippet = "IP: ${ipValTv.text} | Port: ${portValTv.text} | PIN: ${pinValTv.text}"
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("TVHomeRemote", snippet))
            Toast.makeText(context, R.string.label_code_copied, Toast.LENGTH_SHORT).show()
        }.apply { tag = "qs_btn_copy_pin" }
        remoteRef.container.apply {
            addView(metricsRow)
            addView(remoteHintTv)
            addView(copyPinBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sm.pillHeightPx))
        }
        remoteRef.trigger.setOnClickListener {
            toggleSubMenu(remoteRef, { copyPinBtn })
        }
        launcherBody.addView(remoteRef.trigger)
        launcherBody.addView(remoteRef.container)

        // ===================== TAB 2: CUSTOMIZE (REDESIGNED WALLPAPER STUDIO + MULTI-GRADIENT THEMES + SHOW SETTINGS) =====================
        // 1. Live Wallpaper Studio card with crisp mini TV screen thumbnail
        val wpRef = createExpandableCard(context, sm, R.drawable.ic_glass, context.getString(R.string.label_wp_studio), "qs_card_wallpaper")
        allSubMenus.add(wpRef)
        val wpThumbHost = FrameLayout(context).apply {
            clipToOutline = true
            background = UiHelpers.roundRect(context, 0x22FFFFFF, 8f, 0x80FFFFFF.toInt(), 1f)
            layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 52), UiHelpers.dp(context, 30)).apply {
                marginEnd = sm.itemGapPx
            }
        }
        val wpThumbImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wpThumbHost.addView(wpThumbImg, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        wpRef.trigger.removeViewAt(0)
        wpRef.trigger.addView(wpThumbHost, 0)

        // Realistic 16:9 simulated TV Home stage preview inside Wallpaper Studio
        val wpPreviewH = UiHelpers.dp(context, 134)
        val wpPreviewBanner = FrameLayout(context).apply {
            clipToOutline = true
            background = UiHelpers.liquidGlassLayer(context, 0xFF0A1424.toInt(), sm.cardRadiusDp * 0.82f, 0x88FFFFFF.toInt(), 1.2f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, wpPreviewH).apply {
                bottomMargin = (sm.itemGapPx * 0.78f).toInt()
            }
        }
        val wpPreviewImg = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = context.getString(R.string.cd_wallpaper)
        }
        val wpPreviewDim = View(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = prefs.wallpaperDim.coerceIn(0f, 0.75f)
        }
        val wpPreviewScrim = View(context).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xB8040812.toInt(), 0x00040812)
            )
        }
        // Miniature TV HUD overlay inside the preview (clock + mini glass tiles) so users preview their real Home look
        val miniClockPreview = UiHelpers.label(context, "10:40", sm.bodyTextSizeSp * 1.15f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true, crispShadow = true).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                marginStart = UiHelpers.dp(context, 12)
                topMargin = UiHelpers.dp(context, 10)
            }
        }
        val miniTilesRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = UiHelpers.dp(context, 10)
                bottomMargin = UiHelpers.dp(context, 28)
            }
            repeat(4) { idx ->
                addView(View(context).apply {
                    background = UiHelpers.roundRect(context, if (idx == 0) 0x55FFFFFF else 0x26FFFFFF, 5f, if (idx == 0) UiHelpers.COLOR_WHITE else 0x66FFFFFF, 0.9f)
                    layoutParams = LinearLayout.LayoutParams(UiHelpers.dp(context, 24), UiHelpers.dp(context, 15)).apply {
                        if (idx > 0) marginStart = UiHelpers.dp(context, 4)
                    }
                })
            }
        }
        val wpPreviewBadge = TextView(context).apply {
            textSize = sm.captionTextSizeSp * 0.76f
            typeface = UiHelpers.bodyFont(context, bold = true)
            setTextColor(Color.BLACK)
            setPadding(UiHelpers.dp(context, 9), UiHelpers.dp(context, 3), UiHelpers.dp(context, 9), UiHelpers.dp(context, 3))
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = UiHelpers.dp(context, 9)
                marginEnd = UiHelpers.dp(context, 9)
            }
        }
        val wpPreviewCaption = UiHelpers.label(context, "", sm.captionTextSizeSp * 0.94f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                marginStart = UiHelpers.dp(context, 12)
                marginEnd = UiHelpers.dp(context, 12)
                bottomMargin = UiHelpers.dp(context, 7)
            }
        }
        wpPreviewBanner.addView(wpPreviewImg, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        wpPreviewBanner.addView(wpPreviewDim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        wpPreviewBanner.addView(wpPreviewScrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 54), Gravity.BOTTOM))
        wpPreviewBanner.addView(miniClockPreview)
        wpPreviewBanner.addView(miniTilesRow)
        wpPreviewBanner.addView(wpPreviewBadge)
        wpPreviewBanner.addView(wpPreviewCaption)
        wpRef.container.addView(wpPreviewBanner)

        // Track last loaded preview key + pattern seed to avoid redundant decodes while supporting instant remixing.
        var lastPreviewKey = ""
        fun refreshWallpaperPreview(p: LauncherPreferences) {
            val useCustom = p.wallpaperPaths.isNotEmpty() && p.wallpaperMode != LauncherPreferences.WALLPAPER_PRESET
            val key = if (useCustom) "custom:${p.wallpaperPaths.first()}" else "preset:${p.theme.id}:${p.themePatternSeed}"
            wpPreviewDim.alpha = p.wallpaperDim.coerceIn(0f, 0.75f)
            if (key == lastPreviewKey) return
            lastPreviewKey = key
            if (useCustom) {
                val first = p.wallpaperPaths.first()
                callbacks.onLoadWallpaperPreview(first) { bmp ->
                    if (lastPreviewKey == key) {
                        if (bmp != null) {
                            wpPreviewImg.scaleType = ImageView.ScaleType.CENTER_CROP
                            wpThumbImg.scaleType = ImageView.ScaleType.CENTER_CROP
                            wpPreviewImg.setImageBitmap(bmp)
                            wpThumbImg.setImageBitmap(bmp)
                        } else {
                            wpPreviewImg.scaleType = ImageView.ScaleType.FIT_XY
                            wpThumbImg.scaleType = ImageView.ScaleType.FIT_XY
                            wpPreviewImg.setImageDrawable(UiHelpers.multiGradientBackground(context, p.theme.gradientColors, randomSeed = p.themePatternSeed))
                            wpThumbImg.setImageDrawable(UiHelpers.multiGradientBackground(context, p.theme.gradientColors, 7f, randomSeed = p.themePatternSeed))
                        }
                    }
                }
            } else {
                wpPreviewImg.scaleType = ImageView.ScaleType.FIT_XY
                wpThumbImg.scaleType = ImageView.ScaleType.FIT_XY
                wpPreviewImg.setImageDrawable(UiHelpers.multiGradientBackground(context, p.theme.gradientColors, randomSeed = p.themePatternSeed))
                wpThumbImg.setImageDrawable(UiHelpers.multiGradientBackground(context, p.theme.gradientColors, 7f, randomSeed = p.themePatternSeed))
            }
        }

        // Sleek 3-segment mode switcher: Themes | Single | Slideshow
        val wpModes = listOf(
            LauncherPreferences.WALLPAPER_PRESET to R.string.label_wp_mode_themes,
            LauncherPreferences.WALLPAPER_SINGLE to R.string.label_wp_mode_single,
            LauncherPreferences.WALLPAPER_SLIDES to R.string.label_wp_mode_slides
        )
        val wpModeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(UiHelpers.dp(context, 4), UiHelpers.dp(context, 4), UiHelpers.dp(context, 4), UiHelpers.dp(context, 4))
            background = UiHelpers.roundRect(context, 0x18FFFFFF, 999f, 0x55FFFFFF, 1f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.72f).toInt()
            }
        }
        val wpModeChips = mutableListOf<Pair<String, TextView>>()
        wpModes.forEachIndexed { idx, (modeId, labelRes) ->
            val chip = TextView(context).apply {
                text = context.getString(labelRes)
                textSize = sm.captionTextSizeSp * 1.02f
                typeface = UiHelpers.bodyFont(context, bold = true)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                isClickable = true
                tag = "qs_wp_mode_$modeId"
                minimumHeight = UiHelpers.dp(context, 48)
                layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1f).apply {
                    if (idx > 0) marginStart = UiHelpers.dp(context, 4)
                }
                UiHelpers.attachFocusScale(this, 1.03f)
                setOnClickListener {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callbacks.onUpdatePrefs { p -> p.copy(wallpaperMode = modeId) }
                }
            }
            wpModeChips.add(modeId to chip)
            wpModeRow.addView(chip)
        }
        wpRef.container.addView(wpModeRow)

        // Mode A container: Vibrant 2-col Random Multi-Gradient Theme Swatch Grid + live Shuffle button
        val wpThemesWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val wpThemesHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(UiHelpers.dp(context, 4), 0, 0, (sm.itemGapPx * 0.55f).toInt())
        }
        wpThemesHeader.addView(UiHelpers.label(context, context.getString(R.string.label_wp_themes_hint), sm.captionTextSizeSp * 0.94f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        wpThemesHeader.addView(
            UiHelpers.dynamicPillButton(
                context,
                R.drawable.ic_glow,
                context.getString(R.string.label_wp_shuffle_mix),
                maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)),
                sm.iconSmPx,
                sm.captionTextSizeSp * 0.94f,
                bgColor = 0x22FFFFFF,
                focusedBg = 0x46FFFFFF
            ) {
                val seed = UiHelpers.nextPatternSeed()
                callbacks.onUpdatePrefs { it.copy(wallpaperMode = LauncherPreferences.WALLPAPER_PRESET, themePatternSeed = seed) }
            }.apply {
                tag = "qs_wp_shuffle_mix"
            }
        )
        wpThemesWrap.addView(wpThemesHeader)
        val wpThemeSwatches = buildThemeSwatchGrid(context, sm, wpThemesWrap, "qs_wp_theme_") { picked, seed ->
            callbacks.onUpdatePrefs { it.copy(theme = picked, wallpaperMode = LauncherPreferences.WALLPAPER_PRESET, themePatternSeed = seed) }
        }
        wpRef.container.addView(wpThemesWrap)

        // Mode B container: Single Custom Photo controls (shown ONLY when Mode == Single)
        val wpPhotoWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val wpPhotoEmptyHint = UiHelpers.label(context, context.getString(R.string.label_wp_empty_photo), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
            setPadding(UiHelpers.dp(context, 6), UiHelpers.dp(context, 4), UiHelpers.dp(context, 6), (sm.itemGapPx * 0.6f).toInt())
        }
        wpPhotoWrap.addView(wpPhotoEmptyHint)
        val wpSingleActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
        }
        val wpPickSingleBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_add, context.getString(R.string.label_wp_pick_single),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp * 1.02f,
            bgColor = 0x24FFFFFF, focusedBg = 0x48FFFFFF
        ) {
            callbacks.onPickWallpaperSingle()
        }.apply {
            tag = "qs_wp_pick_single"
            layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f)
        }
        val wpAdjustSingleBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_tune, context.getString(R.string.label_wp_adjust_short),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp * 1.02f,
            bgColor = 0x1EFFFFFF, focusedBg = 0x44FFFFFF
        ) {
            callbacks.onOpenWallpaperAdjuster()
        }.apply {
            tag = "qs_wp_adjust"
            layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f).apply {
                marginStart = (sm.itemGapPx * 0.55f).toInt()
            }
        }
        wpSingleActionRow.addView(wpPickSingleBtn)
        wpSingleActionRow.addView(wpAdjustSingleBtn)
        wpPhotoWrap.addView(wpSingleActionRow)
        val wpClearSingleBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_close, context.getString(R.string.label_wp_remove_photo),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp,
            accentTint = UiHelpers.COLOR_ERR_ROSE, bgColor = 0x22FB7185, focusedBg = 0x44FB7185
        ) {
            callbacks.onClearWallpaper()
        }.apply {
            tag = "qs_wp_clear"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))).apply {
                topMargin = (sm.itemGapPx * 0.55f).toInt()
            }
        }
        wpPhotoWrap.addView(wpClearSingleBtn)
        wpRef.container.addView(wpPhotoWrap)

        // Mode C container: Slideshow controls (shown ONLY when Mode == Slideshow)
        val wpSlidesWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val wpSlidesEmptyHint = UiHelpers.label(context, context.getString(R.string.label_wp_empty_slides), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
            setPadding(UiHelpers.dp(context, 6), UiHelpers.dp(context, 4), UiHelpers.dp(context, 6), (sm.itemGapPx * 0.6f).toInt())
        }
        wpSlidesWrap.addView(wpSlidesEmptyHint)
        val wpSlidesActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
        }
        val wpPickSlidesBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_add, context.getString(R.string.label_wp_pick_slides),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp * 1.02f,
            bgColor = 0x24FFFFFF, focusedBg = 0x48FFFFFF
        ) {
            callbacks.onPickWallpaperSlides()
        }.apply {
            tag = "qs_wp_pick_slides"
            layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f)
        }
        val wpAdjustSlideBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_tune, context.getString(R.string.label_wp_adjust_short),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp * 1.02f,
            bgColor = 0x1EFFFFFF, focusedBg = 0x44FFFFFF
        ) {
            callbacks.onOpenWallpaperAdjuster()
        }.apply {
            tag = "qs_wp_adjust_slides"
            layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f).apply {
                marginStart = (sm.itemGapPx * 0.55f).toInt()
            }
        }
        wpSlidesActionRow.addView(wpPickSlidesBtn)
        wpSlidesActionRow.addView(wpAdjustSlideBtn)
        wpSlidesWrap.addView(wpSlidesActionRow)

        val wpIntervalOptions = listOf(10 to "10s", 30 to "30s", 60 to "1m", 180 to "3m", 300 to "5m")
        val wpIntervalWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (sm.itemGapPx * 0.68f).toInt(), 0, 0)
        }
        wpIntervalWrap.addView(UiHelpers.label(context, context.getString(R.string.label_wp_interval), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            setPadding(UiHelpers.dp(context, 4), 0, 0, UiHelpers.dp(context, 4))
        })
        val wpIntervalRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
        }
        val wpIntervalChips = mutableListOf<Pair<Int, TextView>>()
        wpIntervalOptions.forEachIndexed { idx, (secs, textLabel) ->
            val chip = TextView(context).apply {
                text = textLabel
                textSize = sm.captionTextSizeSp * 0.94f
                typeface = UiHelpers.bodyFont(context, bold = true)
                gravity = Gravity.CENTER
                maxLines = 1
                isFocusable = true
                isClickable = true
                tag = "qs_wp_interval_$secs"
                minimumHeight = UiHelpers.dp(context, 48)
                layoutParams = LinearLayout.LayoutParams(0, UiHelpers.dp(context, 48), 1f).apply {
                    if (idx > 0) marginStart = (sm.itemGapPx * 0.35f).toInt()
                }
                UiHelpers.attachFocusScale(this, 1.04f)
                setOnClickListener {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callbacks.onUpdatePrefs { p -> p.copy(wallpaperSlideSecs = secs) }
                }
            }
            wpIntervalChips.add(secs to chip)
            wpIntervalRow.addView(chip)
        }
        wpIntervalWrap.addView(wpIntervalRow)
        wpSlidesWrap.addView(wpIntervalWrap)
        val wpClearSlidesBtn = UiHelpers.dynamicPillButton(
            context, R.drawable.ic_close, context.getString(R.string.label_wp_clear_slides),
            maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.captionTextSizeSp,
            accentTint = UiHelpers.COLOR_ERR_ROSE, bgColor = 0x22FB7185, focusedBg = 0x44FB7185
        ) {
            callbacks.onClearWallpaper()
        }.apply {
            tag = "qs_wp_clear_slides"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))).apply {
                topMargin = (sm.itemGapPx * 0.55f).toInt()
            }
        }
        wpSlidesWrap.addView(wpClearSlidesBtn)
        wpRef.container.addView(wpSlidesWrap)

        // Live Background Dim SeekBar (applies cleanly to Themes, Single Photos & Slideshows)
        val wpDimHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), (sm.itemGapPx * 0.72f).toInt(), UiHelpers.dp(context, 4), 0)
        }
        wpDimHeader.addView(UiHelpers.label(context, context.getString(R.string.label_wp_screen_dim), sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val wpDimPctTv = UiHelpers.label(context, "${(prefs.wallpaperDim * 100).toInt()}%", sm.captionTextSizeSp, prefs.theme.accentColor, bold = true)
        wpDimHeader.addView(wpDimPctTv)
        wpRef.container.addView(wpDimHeader)

        val wpDimSeek = SeekBar(context).apply {
            tag = "qs_seek_wp_dim"
            max = 75
            progress = (prefs.wallpaperDim * 100).toInt().coerceIn(0, 75)
            isFocusable = true
            minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))
            progressTintList = ColorStateList.valueOf(prefs.theme.accentColor)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    wpDimPctTv.text = "$value%"
                    wpPreviewDim.alpha = (value / 100f).coerceIn(0f, 0.75f)
                    if (fromUser) callbacks.onPreviewWallpaperDim(value / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val v = (seekBar?.progress ?: 16) / 100f
                    callbacks.onUpdatePrefs { p -> p.copy(wallpaperDim = v) }
                }
            })
        }
        wpRef.container.addView(wpDimSeek)

        wpRef.trigger.setOnClickListener {
            toggleSubMenu(wpRef, {
                wpModeChips.firstOrNull { it.first == currentPrefs.wallpaperMode }?.second ?: wpModeChips.firstOrNull()?.second
            })
        }
        customizeBody.addView(wpRef.trigger)
        customizeBody.addView(wpRef.container)

        // Row 1 (2 cols): Theme Preset (Rainbow/Multi-Gradient 2-col Grid) | Focus Style
        val themeRef = createGridExpandableTile(context, sm, R.drawable.ic_palette, context.getString(R.string.label_theme_section), "qs_card_theme")
        allSubMenus.add(themeRef)
        val themeSwatches = buildThemeSwatchGrid(context, sm, themeRef.container, "qs_theme_") { theme, seed ->
            callbacks.onUpdatePrefs { it.copy(theme = theme, themePatternSeed = seed) }
            collapseRef(themeRef)
            themeRef.trigger.requestFocus()
        }
        themeRef.trigger.setOnClickListener {
            toggleSubMenu(themeRef, {
                themeSwatches.firstOrNull { it.first == currentPrefs.theme }?.second ?: themeSwatches.firstOrNull()?.second
            })
        }

        val focusRef = createGridExpandableTile(context, sm, R.drawable.ic_focus, context.getString(R.string.label_focus_style), "qs_card_focus")
        allSubMenus.add(focusRef)
        val focusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
        }
        val focusChips = mutableListOf<Pair<FocusStyle, TextView>>()
        FocusStyle.entries.forEachIndexed { idx, style ->
            val chip = TextView(context).apply {
                text = style.label
                textSize = sm.captionTextSizeSp * 1.04f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                tag = "qs_focus_${style.id}"
                minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))
                typeface = UiHelpers.bodyFont(context, bold = true)
                layoutParams = LinearLayout.LayoutParams(0, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), 1f).apply {
                    if (idx > 0) marginStart = (sm.itemGapPx * 0.6f).toInt()
                }
                UiHelpers.attachFocusScale(this, 1.04f)
                setOnClickListener {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callbacks.onUpdatePrefs { it.copy(focusStyle = style) }
                    collapseRef(focusRef)
                    focusRef.trigger.requestFocus()
                }
            }
            focusChips.add(style to chip)
            focusRow.addView(chip)
        }
        focusRef.container.addView(focusRow)
        focusRef.trigger.setOnClickListener {
            toggleSubMenu(focusRef, {
                focusChips.firstOrNull { it.first == currentPrefs.focusStyle }?.second ?: focusChips.firstOrNull()?.second
            })
        }
        customizeBody.addView(twoColRow(context, sm, themeRef.trigger, focusRef.trigger))
        customizeBody.addView(themeRef.container)
        customizeBody.addView(focusRef.container)

        // Row 2 (2 cols): Time Wishes | Show AM/PM
        val greetingSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_sky,
            context.getString(R.string.label_greetings_short),
            prefs.showGreeting, prefs.theme.accentColor, "qs_switch_greeting"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(showGreeting = !p.showGreeting) }
        }
        val amPmSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_clock,
            context.getString(R.string.label_show_ampm),
            prefs.showAmPm, prefs.theme.accentColor, "qs_switch_ampm"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(showAmPm = !p.showAmPm) }
        }
        customizeBody.addView(twoColRow(context, sm, greetingSwitch.root, amPmSwitch.root))

        // Row 3 (2 cols): Show Date | App Glow
        val showDateSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_display,
            context.getString(R.string.label_show_date),
            prefs.showDate, prefs.theme.accentColor, "qs_switch_date"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(showDate = !p.showDate) }
        }
        val glowSwitch = buildGridToggleTile(
            context, sm, R.drawable.ic_glow,
            context.getString(R.string.label_qs_glow),
            prefs.ambientGlowEnabled, prefs.theme.accentColor, "qs_switch_glow"
        ) {
            callbacks.onUpdatePrefs { p -> p.copy(ambientGlowEnabled = !p.ambientGlowEnabled) }
        }
        customizeBody.addView(twoColRow(context, sm, showDateSwitch.root, glowSwitch.root))

        // Dynamic Sky Intensity slider card
        val skyCard = makeCard(context, sm)
        val pctLabel = UiHelpers.label(context, "${(prefs.skyIntensity * 100).toInt()}%", sm.captionTextSizeSp * 1.05f, prefs.theme.accentColor, bold = true)
        skyCard.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_sky, sm.iconSmPx, prefs.theme.accentColor),
                LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_sky_intensity), sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(pctLabel)
        })
        val skySeek = SeekBar(context).apply {
            tag = "qs_seek_sky"
            max = 100
            progress = (prefs.skyIntensity * 100).toInt()
            isFocusable = true
            minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))
            progressTintList = ColorStateList.valueOf(prefs.theme.accentColor)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            setPadding(sm.itemGapPx, sm.itemGapPx / 2, sm.itemGapPx, sm.itemGapPx / 2)
            background = UiHelpers.focusableBackground(context, Color.TRANSPARENT, 0x22FFFFFF, Color.TRANSPARENT, UiHelpers.COLOR_WHITE, sm.cardRadiusDp)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    pctLabel.text = "$p%"
                    if (fromUser) callbacks.onPreviewSkyIntensity(p / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val v = (seekBar?.progress ?: 55) / 100f
                    callbacks.onUpdatePrefs { it.copy(skyIntensity = v) }
                }
            })
        }
        skyCard.addView(skySeek)
        customizeBody.addView(skyCard)

        // Glass Transparency slider card (50% .. 99% crystal-clear optical glass)
        val glassCard = makeCard(context, sm)
        val initGlassPct = (prefs.glassTransparency * 100f).toInt().coerceIn(50, 99)
        val glassPctLabel = UiHelpers.label(context, "$initGlassPct%", sm.captionTextSizeSp * 1.05f, prefs.theme.accentColor, bold = true)
        glassCard.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                UiHelpers.iconPx(context, R.drawable.ic_glass, sm.iconSmPx, prefs.theme.accentColor),
                LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx }
            )
            addView(UiHelpers.label(context, context.getString(R.string.label_glass_transparency), sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(glassPctLabel)
        })
        val glassSeek = SeekBar(context).apply {
            tag = "qs_seek_glass_transparency"
            max = 49 // Maps 0..49 -> 50%..99%
            progress = (initGlassPct - 50).coerceIn(0, 49)
            isFocusable = true
            minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))
            progressTintList = ColorStateList.valueOf(prefs.theme.accentColor)
            thumbTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
            setPadding(sm.itemGapPx, sm.itemGapPx / 2, sm.itemGapPx, sm.itemGapPx / 2)
            background = UiHelpers.focusableBackground(context, Color.TRANSPARENT, 0x22FFFFFF, Color.TRANSPARENT, UiHelpers.COLOR_WHITE, sm.cardRadiusDp)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val pct = (50 + p).coerceIn(50, 99)
                    glassPctLabel.text = "$pct%"
                    val tr = pct / 100f
                    panel.background = UiHelpers.liquidGlassPanelBackground(
                        context,
                        radiusDp = 22f,
                        tintColor = UiHelpers.panelGlassTintColor(tr),
                        strokeColor = 0xE6FFFFFF.toInt()
                    )
                    if (fromUser) callbacks.onPreviewGlassTransparency(tr)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val tr = (50 + (seekBar?.progress ?: 28)).coerceIn(50, 99) / 100f
                    callbacks.onUpdatePrefs { it.copy(glassTransparency = tr) }
                }
            })
        }
        glassCard.addView(glassSeek)
        customizeBody.addView(glassCard)

        // Visible Slots stepper (3..7)
        val (slotsRow, slotsValueTv) = buildStepperRow(
            context, sm, R.drawable.ic_slots, context.getString(R.string.label_columns),
            LauncherMetrics.MIN_SLOTS, LauncherMetrics.MAX_SLOTS, prefs.theme.accentColor,
            getValue = { currentPrefs.visibleSlots }
        ) { nextVal ->
            callbacks.onUpdatePrefs { it.copy(visibleSlots = nextVal) }
        }
        customizeBody.addView(slotsRow)

        // Reset defaults button
        customizeBody.addView(
            UiHelpers.dynamicPillButton(
                context, R.drawable.ic_reset, context.getString(R.string.label_reset_layout),
                maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48)), sm.iconSmPx, sm.bodyTextSizeSp,
                accentTint = UiHelpers.COLOR_ERR_ROSE,
                bgColor = 0x26FB7185
            ) {
                callbacks.onResetDefaults()
            }.apply {
                tag = "qs_btn_reset"
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(sm.pillHeightPx, UiHelpers.dp(context, 48))).apply {
                    topMargin = sm.itemGapPx / 2
                }
            }
        )

        // Tab switcher updates scroll body and styles cleanly with zero rebuild.
        fun styleTabs(accent: Int) {
            fun applyTab(tab: LinearLayout, selected: Boolean) {
                val fill = if (selected) UiHelpers.withAlpha(accent, 0.28f) else 0x0EFFFFFF
                val stroke = if (selected) UiHelpers.withAlpha(accent, 0.95f) else 0x55FFFFFF
                tab.background = UiHelpers.focusableBackground(context, fill, UiHelpers.withAlpha(accent, 0.42f), stroke, UiHelpers.COLOR_WHITE, 999f)
                val icon = (0 until tab.childCount).firstNotNullOfOrNull { tab.getChildAt(it) as? ImageView }
                val tv = (0 until tab.childCount).firstNotNullOfOrNull { tab.getChildAt(it) as? TextView }
                icon?.imageTintList = ColorStateList.valueOf(if (selected) accent else UiHelpers.COLOR_TEXT_SECONDARY)
                tv?.setTextColor(if (selected) UiHelpers.COLOR_TEXT_PRIMARY else UiHelpers.COLOR_TEXT_SECONDARY)
            }
            applyTab(tabLauncherBtn, activeTab == TAB_LAUNCHER)
            applyTab(tabCustomizeBtn, activeTab == TAB_CUSTOMIZE)
        }

        fun switchTab(target: Int, resetScroll: Boolean = true) {
            collapseAll()
            activeTab = target
            scroll.removeAllViews()
            scroll.addView(if (target == TAB_CUSTOMIZE) customizeBody else launcherBody)
            if (resetScroll) scroll.scrollTo(0, 0)
            styleTabs(currentPrefs.theme.accentColor)
        }

        tabLauncherBtn.setOnClickListener {
            tabLauncherBtn.playSoundEffect(android.view.SoundEffectConstants.CLICK)
            switchTab(TAB_LAUNCHER)
        }
        tabCustomizeBtn.setOnClickListener {
            tabCustomizeBtn.playSoundEffect(android.view.SoundEffectConstants.CLICK)
            switchTab(TAB_CUSTOMIZE)
        }

        panel.addView(scroll)
        backdrop.addView(panel, panelLp)

        // Updates every dynamic text, color, badge, and inline sub-menu selection in-place.
        fun applyState(
            nextPrefs: LauncherPreferences,
            nextNet: NetworkStatus,
            nextPair: TvRemoteBridge.PairingInfo?,
            nextSleepMins: Int
        ) {
            currentPrefs = nextPrefs
            currentNet = nextNet
            currentPair = nextPair
            currentSleepMins = nextSleepMins
            val accent = nextPrefs.theme.accentColor

            headerTitleTv.text = if (activeTab == TAB_CUSTOMIZE) {
                context.getString(R.string.label_tab_customize)
            } else {
                context.getString(R.string.label_quick_settings)
            }
            sysSettingsBtn?.visibility = if (activeTab == TAB_LAUNCHER) View.VISIBLE else View.GONE
            styleTabs(accent)

            val ipTxt = nextPair?.ip?.takeIf { it != "0.0.0.0" } ?: "—"

            // Inputs card summary
            val inputsCount = callbacks.onGetTvInputs().size
            inputsRef.icon.imageTintList = ColorStateList.valueOf(accent)
            inputsRef.sub.text = if (inputsCount > 0) "$inputsCount Sources" else context.getString(R.string.label_open_inputs_picker)
            inputsRef.sub.setTextColor(UiHelpers.COLOR_TEXT_SECONDARY)

            // Display, Sound, Screensaver, Library, Default Home tints
            displayIconTv.imageTintList = ColorStateList.valueOf(accent)
            soundIconTv.imageTintList = ColorStateList.valueOf(accent)
            ssIconTv.imageTintList = ColorStateList.valueOf(accent)
            libIconTv.imageTintList = ColorStateList.valueOf(accent)
            homeIconTv.imageTintList = ColorStateList.valueOf(accent)

            // Sleep Timer card & inline chips
            sleepRef.icon.imageTintList = ColorStateList.valueOf(if (nextSleepMins > 0) accent else UiHelpers.COLOR_TEXT_SECONDARY)
            sleepRef.sub.text = if (nextSleepMins > 0) "${nextSleepMins}m left" else context.getString(R.string.label_sleep_timer_off)
            sleepRef.sub.setTextColor(if (nextSleepMins > 0) accent else UiHelpers.COLOR_TEXT_SECONDARY)
            sleepChips.forEach { (mins, chip) ->
                val selected = if (nextSleepMins <= 0) mins == 0 else {
                    mins > 0 && mins == (sleepOptions.filter { it >= nextSleepMins }.minOrNull() ?: 120)
                }
                chip.setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                chip.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = if (selected) accent else 0x10FFFFFF,
                    focusedFill = if (selected) accent else 0x2EFFFFFF,
                    normalStroke = if (selected) accent else 0x70FFFFFF,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = 999f
                )
            }

            // RAM readout & Launcher switches
            ramSubTvRef?.text = ramSummary(context)
            updateSwitchRef(context, autoRamSwitch, nextPrefs.autoRamClear, accent)
            updateSwitchRef(context, clockSwitch, nextPrefs.use24HourClock, accent)

            // Remote Pairing card & inline metrics
            val remoteOnline = nextPair?.isListening == true && nextPair.ip != "0.0.0.0"
            remoteRef.icon.imageTintList = ColorStateList.valueOf(if (remoteOnline) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_WARN_AMBER)
            remoteRef.sub.text = if (remoteOnline) "PIN: ${nextPair?.pairCode}" else context.getString(R.string.label_waiting_network)
            remoteRef.sub.setTextColor(if (remoteOnline) accent else UiHelpers.COLOR_TEXT_SECONDARY)
            ipValTv.text = ipTxt
            portValTv.text = nextPair?.wifiPort?.toString() ?: "—"
            pinValTv.text = nextPair?.pairCode ?: "------"
            remoteHintTv.text = if (ipTxt == "—") context.getString(R.string.label_waiting_network) else context.getString(R.string.label_remote_hint)

            // Customize "Show" toggles & Theme/Focus cards
            updateSwitchRef(context, greetingSwitch, nextPrefs.showGreeting, accent)
            updateSwitchRef(context, amPmSwitch, nextPrefs.showAmPm, accent)
            updateSwitchRef(context, showDateSwitch, nextPrefs.showDate, accent)
            themeRef.icon.imageTintList = ColorStateList.valueOf(accent)
            themeRef.sub.text = nextPrefs.theme.label
            themeRef.sub.setTextColor(accent)
            styleThemeSwatches(context, sm, themeSwatches, nextPrefs.theme)
            styleThemeSwatches(context, sm, wpThemeSwatches, nextPrefs.theme)

            focusRef.icon.imageTintList = ColorStateList.valueOf(accent)
            focusRef.sub.text = nextPrefs.focusStyle.label
            focusRef.sub.setTextColor(accent)
            focusChips.forEach { (style, chip) ->
                val selected = nextPrefs.focusStyle == style
                chip.setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                chip.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = if (selected) accent else 0x10FFFFFF,
                    focusedFill = if (selected) accent else 0x2EFFFFFF,
                    normalStroke = if (selected) accent else 0x70FFFFFF,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = 999f
                )
            }

            // Wallpaper Studio card & mode-aware live controls
            val hasCustomWp = nextPrefs.wallpaperPaths.isNotEmpty()
            val wpActiveCustom = hasCustomWp && nextPrefs.wallpaperMode != LauncherPreferences.WALLPAPER_PRESET
            val wpSummary = when {
                !wpActiveCustom -> nextPrefs.theme.label
                nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_SLIDES -> "${nextPrefs.wallpaperPaths.size} Slides • ${nextPrefs.wallpaperSlideSecs}s"
                else -> context.getString(R.string.label_wp_mode_single)
            }
            wpRef.sub.text = wpSummary
            wpRef.sub.setTextColor(accent)
            wpPreviewBadge.text = when {
                nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_PRESET -> nextPrefs.theme.label.uppercase()
                wpActiveCustom && nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_SLIDES -> "${nextPrefs.wallpaperPaths.size} SLIDES • ${nextPrefs.wallpaperSlideSecs}S"
                wpActiveCustom -> context.getString(R.string.label_wp_mode_single).uppercase()
                else -> context.getString(R.string.label_wp_mode_themes).uppercase()
            }
            wpPreviewBadge.background = UiHelpers.roundRect(context, if (wpActiveCustom) accent else 0xD8FFFFFF.toInt(), 999f)
            wpPreviewCaption.text = when {
                nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_PRESET -> context.getString(R.string.label_wp_themes_hint)
                !hasCustomWp -> context.getString(R.string.label_wp_none)
                nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_SLIDES -> context.getString(R.string.label_wp_count_slides, nextPrefs.wallpaperPaths.size)
                else -> context.getString(R.string.label_wp_count_single)
            }
            refreshWallpaperPreview(nextPrefs)
            wpModeChips.forEach { (modeId, chip) ->
                val selected = nextPrefs.wallpaperMode == modeId
                chip.setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                chip.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = if (selected) accent else Color.TRANSPARENT,
                    focusedFill = if (selected) accent else 0x2EFFFFFF,
                    normalStroke = if (selected) accent else Color.TRANSPARENT,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = 999f
                )
            }

            // Show ONLY contextual controls matching the chosen mode (zero unused clutter)
            val isThemesMode = nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_PRESET
            val isSingleMode = nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_SINGLE
            val isSlidesMode = nextPrefs.wallpaperMode == LauncherPreferences.WALLPAPER_SLIDES
            wpThemesWrap.visibility = if (isThemesMode) View.VISIBLE else View.GONE
            wpPhotoWrap.visibility = if (isSingleMode) View.VISIBLE else View.GONE
            wpSlidesWrap.visibility = if (isSlidesMode) View.VISIBLE else View.GONE

            wpPhotoEmptyHint.visibility = if (!hasCustomWp) View.VISIBLE else View.GONE
            wpAdjustSingleBtn.visibility = if (hasCustomWp) View.VISIBLE else View.GONE
            wpClearSingleBtn.visibility = if (hasCustomWp) View.VISIBLE else View.GONE

            wpSlidesEmptyHint.visibility = if (!hasCustomWp) View.VISIBLE else View.GONE
            wpAdjustSlideBtn.visibility = if (hasCustomWp) View.VISIBLE else View.GONE
            wpClearSlidesBtn.visibility = if (hasCustomWp) View.VISIBLE else View.GONE

            wpIntervalChips.forEach { (secs, chip) ->
                val selected = nextPrefs.wallpaperSlideSecs == secs
                chip.setTextColor(if (selected) Color.BLACK else UiHelpers.COLOR_TEXT_PRIMARY)
                chip.background = UiHelpers.focusableBackground(
                    context,
                    normalFill = if (selected) accent else 0x10FFFFFF,
                    focusedFill = if (selected) accent else 0x2EFFFFFF,
                    normalStroke = if (selected) accent else 0x70FFFFFF,
                    focusedStroke = UiHelpers.COLOR_WHITE,
                    radiusDp = 999f
                )
            }
            wpDimSeek.progressTintList = ColorStateList.valueOf(accent)
            wpDimPctTv.setTextColor(accent)
            wpDimPctTv.text = "${(nextPrefs.wallpaperDim * 100).toInt()}%"

            updateSwitchRef(context, glowSwitch, nextPrefs.ambientGlowEnabled, accent)
            skySeek.progressTintList = ColorStateList.valueOf(accent)
            pctLabel.setTextColor(accent)
            pctLabel.text = "${(nextPrefs.skyIntensity * 100).toInt()}%"
            val glassPct = (nextPrefs.glassTransparency * 100f).toInt().coerceIn(50, 99)
            glassSeek.progressTintList = ColorStateList.valueOf(accent)
            glassPctLabel.setTextColor(accent)
            glassPctLabel.text = "$glassPct%"
            if (glassSeek.progress != glassPct - 50) glassSeek.progress = glassPct - 50
            panel.background = UiHelpers.liquidGlassPanelBackground(
                context,
                radiusDp = 22f,
                tintColor = UiHelpers.panelGlassTintColor(nextPrefs.glassTransparency),
                strokeColor = 0xE6FFFFFF.toInt()
            )
            slotsValueTv.text = nextPrefs.visibleSlots.toString()
        }

        switchTab(activeTab, resetScroll = false)
        applyState(prefs, networkStatus, pairingInfo, sleepRemainingMins)

        if (restoreScrollY > 0) {
            scroll.post { scroll.scrollTo(0, restoreScrollY) }
        }

        // Open requested inline sub-menu synchronously so handleBack() works immediately.
        when (initialSubMenu) {
            SUBMENU_INPUTS -> {
                toggleSubMenu(inputsRef, { FocusRouter.findFirstFocusable(inputsRef.container) }, onOpened = { rebuildInputsDrawerContent() })
            }
            SUBMENU_WALLPAPER -> {
                toggleSubMenu(wpRef, { wpModeChips.firstOrNull { it.first == currentPrefs.wallpaperMode }?.second })
            }
        }

        val handleBack: () -> Boolean = {
            val openRef = expandedRef
            if (openRef != null) {
                collapseRef(openRef)
                openRef.trigger.requestFocus()
                true
            } else {
                false
            }
        }

        return Handle(
            root = backdrop,
            scrollView = scroll,
            panel = panel,
            onUpdateState = ::applyState,
            onHandleBack = handleBack,
            onActiveTab = { activeTab }
        )
    }

    // Header bar displaying app name, live time, version tag, top-right System Settings button, and close button.
    private fun buildHeader(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        use24H: Boolean,
        accent: Int,
        onOpenSystemSettings: () -> Unit,
        onClose: () -> Unit
    ): LinearLayout {
        val gap = (sm.itemGapPx * 0.65f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = gap
                }
                val timeStr = SimpleDateFormat(if (use24H) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date())
                addView(UiHelpers.label(context, "${context.getString(R.string.app_name)}  •  $timeStr", sm.headingTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
                    tag = "qs_header_title"
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(UiHelpers.label(context, "v${BuildConfig.VERSION_NAME}", sm.captionTextSizeSp * 0.92f, UiHelpers.COLOR_TEXT_MUTED).apply {
                    maxLines = 1
                    setPadding(0, UiHelpers.dp(context, 2), 0, 0)
                })
            }
            addView(titleCol)
            // Top-right System Settings shortcut (matches user's attached reference layout).
            addView(
                UiHelpers.dynamicCircleIconButton(
                    context,
                    R.drawable.ic_settings,
                    context.getString(R.string.label_tv_settings),
                    sm.pillHeightPx,
                    tint = accent,
                    onClick = onOpenSystemSettings
                ).apply {
                    tag = "qs_btn_system_settings"
                    layoutParams = LinearLayout.LayoutParams(sm.pillHeightPx, sm.pillHeightPx).apply {
                        marginEnd = gap
                    }
                }
            )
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

    // Accessible >=48dp master tab button for [ Launcher ] / [ Customize ].
    private fun buildTabButton(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        label: String,
        viewTag: String
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = sm.pillHeightPx
            setPadding(sm.itemGapPx, 0, sm.itemGapPx, 0)
            addView(
                UiHelpers.iconPx(context, iconRes, sm.iconSmPx, UiHelpers.COLOR_TEXT_PRIMARY),
                LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = (sm.itemGapPx * 0.55f).toInt() }
            )
            addView(UiHelpers.label(context, label, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            UiHelpers.attachFocusScale(this, 1.03f)
        }
    }

    // Creates an expandable crystal-glass card paired with its hidden inline roll-down sub-menu container.
    private fun createExpandableCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        viewTag: String
    ): ExpandableRef {
        val padH = (sm.cardPaddingPx * 0.85f).toInt()
        val padV = (sm.cardPaddingPx * 0.68f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconMdPx, UiHelpers.COLOR_TEXT_PRIMARY)
        val titleTv = UiHelpers.label(context, title, sm.bodyTextSizeSp * 1.02f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = UiHelpers.label(context, "", sm.captionTextSizeSp, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val arrowTv = UiHelpers.label(context, "▾", sm.bodyTextSizeSp * 1.15f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true)
        val trigger = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = (sm.pillHeightPx * 1.12f).toInt().coerceAtLeast(UiHelpers.dp(context, 52))
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.78f).toInt()
            }
            background = UiHelpers.focusableBackground(context, 0x10FFFFFF, 0x2EFFFFFF, 0x80FFFFFF.toInt(), UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.90f)
            addView(iconView, LinearLayout.LayoutParams(sm.iconMdPx, sm.iconMdPx).apply { marginEnd = sm.itemGapPx })
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = sm.itemGapPx / 2 }
                addView(titleTv)
                addView(subTv)
            }
            addView(col)
            addView(arrowTv)
            UiHelpers.attachFocusScale(this, 1.02f)
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = "inline_sub_menu"
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.85f).toInt()
            }
            background = UiHelpers.liquidGlassLayer(context, 0x14081224, sm.cardRadiusDp * 0.82f, 0x8CFFFFFF.toInt(), 1.15f, specularStrength = 0.88f)
        }
        return ExpandableRef(trigger, iconView, titleTv, subTv, arrowTv, container)
    }

    private fun makeCard(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        fillColor: Int = 0x0EFFFFFF,
        strokeColor: Int = 0x8CFFFFFF.toInt()
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding((sm.cardPaddingPx * 0.85f).toInt(), (sm.cardPaddingPx * 0.72f).toInt(), (sm.cardPaddingPx * 0.85f).toInt(), (sm.cardPaddingPx * 0.65f).toInt())
            background = UiHelpers.liquidGlassLayer(context, fillColor, sm.cardRadiusDp * 0.88f, strokeColor, 1.15f, specularStrength = 0.82f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (sm.itemGapPx * 0.78f).toInt() }
        }
    }

    private fun metricPill(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        title: String,
        value: String,
        weight: Float,
        highlight: Boolean,
        accent: Int
    ): Pair<LinearLayout, TextView> {
        val padH = (sm.cardPaddingPx * 0.50f).toInt()
        val padV = (sm.cardPaddingPx * 0.45f).toInt()
        val valueTv = UiHelpers.label(context, value, if (highlight) sm.bodyTextSizeSp * 1.06f else sm.captionTextSizeSp * 1.04f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = highlight, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.liquidGlassLayer(
                context,
                if (highlight) UiHelpers.withAlpha(accent, 0.18f) else 0x0EFFFFFF,
                sm.cardRadiusDp * 0.72f,
                if (highlight) UiHelpers.withAlpha(accent, 0.85f) else 0x70FFFFFF,
                1.1f
            )
            addView(UiHelpers.label(context, title.uppercase(), sm.captionTextSizeSp * 0.86f, UiHelpers.COLOR_TEXT_MUTED, bold = true).apply { maxLines = 1 })
            addView(valueTv)
        }
        return pill to valueTv
    }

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
                bottomMargin = (sm.itemGapPx * 0.78f).toInt()
            }
            background = UiHelpers.liquidGlassLayer(context, 0x0EFFFFFF, sm.cardRadiusDp * 0.85f, 0x88FFFFFF.toInt(), 1.2f, specularStrength = 0.95f)
            addView(UiHelpers.iconPx(context, iconRes, sm.iconSmPx, accent), LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = sm.itemGapPx })
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_remove, "Decrease $title", sm.pillHeightPx) {
                val cur = getValue()
                if (cur > min) onChanged(cur - 1)
            }.apply { tag = "qs_step_dec" })
            addView(valueTv)
            addView(UiHelpers.dynamicCircleIconButton(context, R.drawable.ic_add, "Increase $title", sm.pillHeightPx) {
                val cur = getValue()
                if (cur < max) onChanged(cur + 1)
            }.apply { tag = "qs_step_inc" })
        }
        return row to valueTv
    }

    private fun updateSwitchRef(context: Context, ref: SwitchRef, checked: Boolean, accent: Int) {
        ref.icon.imageTintList = ColorStateList.valueOf(if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY)
        ref.badge.text = context.getString(if (checked) R.string.label_on else R.string.label_off)
        ref.badge.setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
        ref.badge.background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
    }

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
                bottomMargin = (sm.itemGapPx * 0.78f).toInt()
            }
            background = UiHelpers.focusableBackground(context, 0x0EFFFFFF, 0x2CFFFFFF, 0x80FFFFFF.toInt(), UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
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

    // Creates a sleek 2-column horizontal row container with consistent spacing and focus clipping headroom.
    private fun twoColRow(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        left: View,
        right: View
    ): LinearLayout {
        val halfGap = (sm.itemGapPx * 0.42f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (sm.itemGapPx * 0.72f).toInt() }
            addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = halfGap
            })
            addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = halfGap
            })
        }
    }

    // Compact 2-column crystal-glass expandable tile paired with a full-width roll-down container placed below its row.
    private fun createGridExpandableTile(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        viewTag: String
    ): ExpandableRef {
        val padH = (sm.cardPaddingPx * 0.72f).toInt()
        val padV = (sm.cardPaddingPx * 0.58f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconSmPx, UiHelpers.COLOR_TEXT_PRIMARY)
        val titleTv = UiHelpers.label(context, title, sm.bodyTextSizeSp * 0.96f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = UiHelpers.label(context, "", sm.captionTextSizeSp * 0.90f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val arrowTv = UiHelpers.label(context, "▾", sm.captionTextSizeSp * 1.1f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true)
        val trigger = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = maxOf((sm.pillHeightPx * 1.15f).toInt(), UiHelpers.dp(context, 56))
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(context, 0x10FFFFFF, 0x30FFFFFF, 0x7AFFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
            addView(iconView, LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = (sm.itemGapPx * 0.65f).toInt() })
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = UiHelpers.dp(context, 4) }
                addView(titleTv)
                addView(subTv)
            }
            addView(col)
            addView(arrowTv)
            UiHelpers.attachFocusScale(this, 1.03f)
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = "inline_sub_menu"
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
            setPadding((sm.cardPaddingPx * 0.85f).toInt(), (sm.cardPaddingPx * 0.68f).toInt(), (sm.cardPaddingPx * 0.85f).toInt(), (sm.cardPaddingPx * 0.68f).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (sm.itemGapPx * 0.80f).toInt()
            }
            background = UiHelpers.liquidGlassLayer(context, 0x14081224, sm.cardRadiusDp * 0.82f, 0x8CFFFFFF.toInt(), 1.15f, specularStrength = 0.88f)
        }
        return ExpandableRef(trigger, iconView, titleTv, subTv, arrowTv, container)
    }

    // Compact 2-column crystal-glass action tile returning root + iconView for live theme tint updates.
    private fun buildGridActionTile(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        subtitle: String,
        accent: Int,
        viewTag: String,
        onClick: () -> Unit
    ): Pair<LinearLayout, ImageView> {
        val (tile, icon, _) = buildGridActionTileWithSub(context, sm, iconRes, title, subtitle, accent, viewTag, onClick = onClick)
        return tile to icon
    }

    private fun buildGridActionTileWithSub(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        subtitle: String,
        accent: Int,
        viewTag: String,
        normalFill: Int = 0x10FFFFFF,
        onClick: () -> Unit
    ): Triple<LinearLayout, ImageView, TextView> {
        val padH = (sm.cardPaddingPx * 0.72f).toInt()
        val padV = (sm.cardPaddingPx * 0.58f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconSmPx, accent)
        val titleTv = UiHelpers.label(context, title, sm.bodyTextSizeSp * 0.96f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true, crispShadow = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = UiHelpers.label(context, subtitle, sm.captionTextSizeSp * 0.88f, UiHelpers.COLOR_TEXT_SECONDARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 2), 0, 0)
        }
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = maxOf((sm.pillHeightPx * 1.15f).toInt(), UiHelpers.dp(context, 56))
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(context, normalFill, 0x30FFFFFF, 0x7AFFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
            addView(iconView, LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = (sm.itemGapPx * 0.65f).toInt() })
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
        return Triple(tile, iconView, subTv)
    }

    // Compact 2-column crystal-glass toggle tile with crisp ON/OFF pill badge.
    private fun buildGridToggleTile(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        iconRes: Int,
        title: String,
        checked: Boolean,
        accent: Int,
        viewTag: String,
        onToggle: () -> Unit
    ): SwitchRef {
        val padH = (sm.cardPaddingPx * 0.72f).toInt()
        val padV = (sm.cardPaddingPx * 0.58f).toInt()
        val iconView = UiHelpers.iconPx(context, iconRes, sm.iconSmPx, if (checked) accent else UiHelpers.COLOR_TEXT_SECONDARY)
        val badgeView = TextView(context).apply {
            text = context.getString(if (checked) R.string.label_on else R.string.label_off)
            textSize = sm.captionTextSizeSp * 0.86f
            typeface = UiHelpers.bodyFont(context, bold = true)
            setTextColor(if (checked) Color.BLACK else UiHelpers.COLOR_TEXT_SECONDARY)
            setPadding((sm.itemGapPx * 0.72f).toInt(), UiHelpers.dp(context, 3), (sm.itemGapPx * 0.72f).toInt(), UiHelpers.dp(context, 3))
            background = UiHelpers.roundRect(context, if (checked) accent else 0x26FFFFFF, 999f)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = viewTag
            minimumHeight = maxOf((sm.pillHeightPx * 1.15f).toInt(), UiHelpers.dp(context, 56))
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(context, 0x10FFFFFF, 0x30FFFFFF, 0x7AFFFFFF, UiHelpers.COLOR_WHITE, sm.cardRadiusDp * 0.85f)
            addView(iconView, LinearLayout.LayoutParams(sm.iconSmPx, sm.iconSmPx).apply { marginEnd = (sm.itemGapPx * 0.55f).toInt() })
            addView(UiHelpers.label(context, title, sm.bodyTextSizeSp * 0.94f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiHelpers.dp(context, 4)
                }
            })
            addView(badgeView)
            UiHelpers.attachFocusScale(this, 1.03f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onToggle()
            }
        }
        return SwitchRef(root, iconView, badgeView)
    }

    // Builds a 2-column grid of vivid randomized 5-6 color Multi-Gradient Theme swatches.
    private fun buildThemeSwatchGrid(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        host: LinearLayout,
        tagPrefix: String,
        onSelect: (LauncherTheme, Long) -> Unit
    ): List<Pair<LauncherTheme, FrameLayout>> {
        val swatches = mutableListOf<Pair<LauncherTheme, FrameLayout>>()
        val swatchH = (sm.pillHeightPx * 1.15f).toInt().coerceAtLeast(UiHelpers.dp(context, 56))
        val halfGap = (sm.itemGapPx * 0.42f).toInt()
        val pairs = LauncherTheme.entries.chunked(2)
        pairs.forEachIndexed { rowIdx, pair ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                tag = "horizontal_row"
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx < pairs.lastIndex) bottomMargin = (sm.itemGapPx * 0.55f).toInt()
                }
            }
            pair.forEachIndexed { colIdx, theme ->
                val bgImage = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_XY
                    setImageDrawable(
                        UiHelpers.multiGradientBackground(
                            context,
                            theme.gradientColors,
                            sm.cardRadiusDp * 0.72f,
                            randomSeed = UiHelpers.nextPatternSeed()
                        )
                    )
                }
                val card = FrameLayout(context).apply {
                    isFocusable = true
                    isClickable = true
                    tag = "$tagPrefix${theme.id}"
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(0, swatchH, 1f).apply {
                        if (colIdx == 0) marginEnd = halfGap else marginStart = halfGap
                    }
                    addView(bgImage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                    addView(View(context).apply {
                        background = android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                            intArrayOf(0xB0020610.toInt(), 0x00020610)
                        )
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, UiHelpers.dp(context, 30), Gravity.BOTTOM))
                    addView(TextView(context).apply {
                        text = theme.label
                        textSize = sm.captionTextSizeSp * 0.90f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
                        typeface = UiHelpers.bodyFont(context, bold = true)
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setPadding(UiHelpers.dp(context, 9), 0, UiHelpers.dp(context, 24), UiHelpers.dp(context, 5))
                        setShadowLayer(4f, 0f, 1.5f, 0xA0000000.toInt())
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
                    addView(ImageView(context).apply {
                        tag = "theme_check"
                        setImageResource(R.drawable.ic_check)
                        imageTintList = ColorStateList.valueOf(Color.BLACK)
                        setPadding(UiHelpers.dp(context, 3), UiHelpers.dp(context, 3), UiHelpers.dp(context, 3), UiHelpers.dp(context, 3))
                        background = UiHelpers.roundRect(context, theme.accentColor, 999f)
                        visibility = View.GONE
                    }, FrameLayout.LayoutParams(UiHelpers.dp(context, 18), UiHelpers.dp(context, 18), Gravity.TOP or Gravity.END).apply {
                        topMargin = UiHelpers.dp(context, 6)
                        marginEnd = UiHelpers.dp(context, 6)
                    })
                    UiHelpers.attachFocusScale(this, 1.035f)
                    setOnClickListener {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK)
                        val newSeed = UiHelpers.nextPatternSeed()
                        bgImage.setImageDrawable(
                            UiHelpers.multiGradientBackground(
                                context,
                                theme.gradientColors,
                                sm.cardRadiusDp * 0.72f,
                                randomSeed = newSeed
                            )
                        )
                        onSelect(theme, newSeed)
                    }
                }
                swatches.add(theme to card)
                row.addView(card)
            }
            if (pair.size == 1) {
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = halfGap })
            }
            host.addView(row)
        }
        return swatches
    }

    private fun styleThemeSwatches(
        context: Context,
        sm: LauncherMetrics.ScreenMetrics,
        swatches: List<Pair<LauncherTheme, FrameLayout>>,
        activeTheme: LauncherTheme
    ) {
        swatches.forEach { (theme, card) ->
            val selected = theme == activeTheme
            card.foreground = UiHelpers.focusableBackground(
                context,
                normalFill = Color.TRANSPARENT,
                focusedFill = 0x20FFFFFF,
                normalStroke = if (selected) theme.accentColor else 0x52FFFFFF,
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = sm.cardRadiusDp * 0.72f,
                strokeNormalDp = if (selected) 2.2f else 1f,
                strokeFocusedDp = 2.6f
            )
            card.findViewWithTag<View>("theme_check")?.visibility = if (selected) View.VISIBLE else View.GONE
        }
    }

    // Returns real device system RAM readout (free/total MB) via ActivityManager, falling back to JVM heap if unavailable.
    fun ramSummary(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            if (info.totalMem > 0L) {
                val availMb = info.availMem / (1024L * 1024L)
                val totalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
                return "$availMb/$totalMb MB"
            }
        }
        val rt = Runtime.getRuntime()
        val maxMb = (rt.maxMemory() / (1024 * 1024)).coerceAtLeast(1)
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val freeMb = (maxMb - usedMb).coerceAtLeast(0L)
        return "$freeMb/$maxMb MB"
    }
}
