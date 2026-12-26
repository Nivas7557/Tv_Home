/*
 * ============================================================================
 * File: MainActivity.kt
 * Why it exists: Entry-point Android TV Home launcher Activity written in 100%
 *                pure Kotlin + Android Framework Views (zero Jetpack Compose,
 *                zero Material, zero AndroidX runtime dependencies).
 * What it does: Connects TvRemoteBridge for Wi-Fi companion remote testing,
 *               renders the XML vector wallpaper + live SkyGlowView, displays
 *               the clock, status pills, spotlight header, and the cinematic
 *               3-band ConveyorShelfView populated with FocusGlowTileViews
 *               (breathing halo, dominant icon backlight, shimmer sweep, and
 *               Squircle/Classic/Circle/Heart silhouettes), plus Quick Settings,
 *               App Library, Reorder Mode, and OLED drifting Clock Screensaver.
 * ============================================================================
 */
package com.example

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.data.AppDiscoveryRepository
import com.example.data.LauncherPreferencesRepository
import com.example.data.NetworkMonitor
import com.example.model.ActiveOverlay
import com.example.model.LauncherPreferences
import com.example.model.NetworkStatus
import com.example.model.TvAppInfo
import com.example.ui.ConveyorShelfView
import com.example.ui.FocusGlowTileView
import com.example.ui.LauncherMetrics
import com.example.ui.OverlayBuilders
import com.example.ui.SettingsPanelBuilder
import com.example.ui.SkyGlowView
import com.example.ui.UiHelpers
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    // Core pure-Kotlin repositories for apps, preferences, and live network status.
    private lateinit var prefsRepo: LauncherPreferencesRepository
    private lateinit var appRepo: AppDiscoveryRepository
    private lateinit var networkMonitor: NetworkMonitor

    // Main-thread handler driving the live clock tick and screensaver pixel drift.
    private val mainHandler = Handler(Looper.getMainLooper())

    // Mutable UI state held cleanly inside the Activity (no ViewModel library overhead).
    private var prefs: LauncherPreferences = LauncherPreferences()
    private var installedApps: List<TvAppInfo> = emptyList()
    private var shelfEntries: List<ShelfEntry> = emptyList()
    private var networkStatus: NetworkStatus = NetworkStatus()
    private var pairingInfo: TvRemoteBridge.PairingInfo? = null
    private var activeOverlay: ActiveOverlay = ActiveOverlay.NONE
    private var selectedTileApp: TvAppInfo? = null
    private var reorderingPackage: String? = null
    private var preReorderOrder: List<String> = emptyList()
    private var screensaverClockRef: TextView? = null
    private var driftStep: Int = 0

    // Tracks last measured stage viewport size so tile geometry adapts fluidly to TV/mobile changes.
    private var lastStageW: Int = 0
    private var lastStageH: Int = 0

    // Sealed entry representing either an installed app or the trailing App Library tile.
    private sealed class ShelfEntry {
        data class App(val info: TvAppInfo, val isPinnedDock: Boolean) : ShelfEntry()
        object Library : ShelfEntry()
    }

    // Root layered containers keeping wallpaper, glow, top bar, conveyor, and overlays crisp.
    private lateinit var rootFrame: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var skyGlowView: SkyGlowView
    private lateinit var mainContent: LinearLayout
    private lateinit var topBarContainer: LinearLayout
    private lateinit var spotlightText: TextView
    private lateinit var spotlightMetaText: TextView
    private lateinit var conveyorShelf: ConveyorShelfView
    private lateinit var reorderBarSlot: FrameLayout
    private lateinit var overlaySlot: FrameLayout

    // Live clock labels updated periodically without inflating layouts.
    private var clockTextView: TextView? = null
    private var dateTextView: TextView? = null

    // Periodic clock refresh runnable (every second while screensaver is up, else every 15s).
    private val clockTicker = object : Runnable {
        override fun run() {
            updateClockText()
            if (activeOverlay == ActiveOverlay.SCREENSAVER) {
                driftStep = (driftStep + 1) % 20
                if (driftStep == 0) applyScreensaverDrift()
                mainHandler.postDelayed(this, 1000L)
            } else {
                mainHandler.postDelayed(this, 15_000L)
            }
        }
    }

    // Initializes the launcher UI, loads persisted settings, discovers apps, and attaches TvRemoteBridge.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureEdgeToEdge()

        prefsRepo = LauncherPreferencesRepository(this)
        appRepo = AppDiscoveryRepository(this)
        networkMonitor = NetworkMonitor(this)
        prefs = prefsRepo.current

        buildBaseLayout()
        setContentView(rootFrame)
        applyThemeAndSky()
        renderTopBar()
        renderConveyorApps()

        // React instantly whenever Quick Settings tweaks, theme, tile shape, or ordering change.
        prefsRepo.setOnChangeListener { updated ->
            prefs = updated
            applyThemeAndSky()
            renderTopBar()
            renderConveyorApps()
            renderReorderBar()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.APP_LIBRARY) {
                renderOverlay()
            }
        }

        // Start observing network link changes to keep status pills & remote IP fresh.
        networkMonitor.start { status ->
            networkStatus = status
            TvRemoteBridge.refreshNetworkInfo()
            renderTopBar()
        }

        // Start observing package installs/removals so newly installed TV apps appear automatically.
        appRepo.startObservingPackages { refreshApps() }
        refreshApps()

        // Attach companion Wi-Fi TV Remote bridge for mobile testing.
        TvRemoteBridge.attach(this) { info ->
            // Display on your TV pairing screen:
            // IP: info.ip | Port: info.wifiPort | PIN: info.pairCode
            pairingInfo = info
            renderTopBar()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.TOP_MENU) {
                renderOverlay()
            }
        }
    }

    // Starts the clock ticker and focuses the anchored conveyor tile on foreground resume.
    override fun onResume() {
        super.onResume()
        updateClockText()
        mainHandler.removeCallbacks(clockTicker)
        mainHandler.post(clockTicker)
        if (activeOverlay == ActiveOverlay.NONE) {
            conveyorShelf.post { conveyorShelf.getActiveChild()?.requestFocus() }
        }
    }

    // Stops clock updates while hidden in background to save TV CPU cycles.
    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(clockTicker)
    }

    // Releases listeners, package receiver, network callback, and detaches TvRemoteBridge cleanly.
    override fun onDestroy() {
        TvRemoteBridge.detach(this)
        mainHandler.removeCallbacks(clockTicker)
        prefsRepo.setOnChangeListener(null)
        networkMonitor.stop()
        appRepo.stop()
        super.onDestroy()
    }

    // Enables dark edge-to-edge full-screen bars across API 24 through API 37+.
    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    // Builds the full-screen TV launcher hierarchy with the 3-band ConveyorShelfView taking center stage.
    private fun buildBaseLayout() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
        }

        // Layer 1: Crisp XML vector wallpaper scaled to fill any TV or phone aspect ratio.
        wallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.cd_wallpaper)
        }
        rootFrame.addView(wallpaperView, matchParent())

        // Layer 2: Hardware-accelerated clock-synced sky wash + animated ambient app glow.
        skyGlowView = SkyGlowView(this)
        rootFrame.addView(skyGlowView, matchParent())

        // Layer 3: Main TV launcher layout — Top Bar + Spotlight Header + 3-Band Conveyor Stage.
        mainContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        applyContentInsets()

        topBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
        }
        mainContent.addView(
            topBarContainer,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        // Spotlight row showing focused app title, favorite badge, and subtle conveyor counter.
        val spotlightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(UiHelpers.dp(this@MainActivity, 6), UiHelpers.dp(this@MainActivity, 14), UiHelpers.dp(this@MainActivity, 6), UiHelpers.dp(this@MainActivity, 6))
        }
        spotlightText = UiHelpers.label(this, "", 22f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true, bold = true).apply {
            alpha = 0.96f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        spotlightMetaText = UiHelpers.label(this, "", 12f, UiHelpers.COLOR_TEXT_MUTED).apply {
            maxLines = 1
        }
        spotlightRow.addView(spotlightText)
        spotlightRow.addView(spotlightMetaText)
        mainContent.addView(spotlightRow)

        // Full-stage 3-band perspective Cinema Conveyor Shelf with fixed Center-Left anchor.
        conveyorShelf = ConveyorShelfView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = UiHelpers.dp(this@MainActivity, 6)
            }
            onStageSizeChanged = { w, h ->
                lastStageW = w
                lastStageH = h
                updateConveyorMetrics()
            }
            onActiveIndexChanged = { index ->
                updateSpotlightForIndex(index)
            }
            onEscapeUp = {
                topBarContainer.requestFocus()
            }
        }
        mainContent.addView(conveyorShelf)
        rootFrame.addView(mainContent, matchParent())

        // Layer 4: Floating reorder control bar anchored at bottom-center when moving tiles.
        reorderBarSlot = FrameLayout(this)
        rootFrame.addView(
            reorderBarSlot,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = UiHelpers.dp(this@MainActivity, 20)
            }
        )

        // Layer 5: Modal overlays (Quick Settings, Top Menu, Tile Menu, App Library, Screensaver).
        overlaySlot = FrameLayout(this)
        rootFrame.addView(overlaySlot, matchParent())
    }

    // Applies safe screen-edge + system-bar inset margins so nothing hides under cutouts or TV overscan.
    private fun applyContentInsets() {
        val wide = isWideScreen()
        val baseH = UiHelpers.dp(this, if (wide) 36 else 16)
        val baseTop = UiHelpers.dp(this, if (wide) 22 else 14)
        val baseBottom = UiHelpers.dp(this, if (wide) 18 else 12)
        mainContent.setPadding(baseH, baseTop, baseH, baseBottom)

        mainContent.setOnApplyWindowInsetsListener { v, insets ->
            val topInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetTop
            }
            val bottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            val leftInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).left
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetLeft
            }
            val rightInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).right
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetRight
            }
            v.setPadding(baseH + leftInset, baseTop + topInset, baseH + rightInset, baseBottom + bottomInset)
            insets
        }
    }

    // Updates wallpaper vector resource and dynamic SkyGlowView parameters from current theme.
    private fun applyThemeAndSky() {
        val theme = prefs.theme
        if (theme.wallpaperRes != null) {
            wallpaperView.visibility = View.VISIBLE
            wallpaperView.setImageResource(theme.wallpaperRes)
        } else {
            wallpaperView.setImageDrawable(null)
            wallpaperView.visibility = View.GONE
            rootFrame.setBackgroundColor(theme.baseColor)
        }
        skyGlowView.configure(theme.baseColor, prefs.ambientGlowEnabled, prefs.skyIntensity)
        skyGlowView.animateGlowTo(theme.accentColor)
    }

    // Rebuilds the top bar with clock, greeting, network pills, live Remote PIN pill, and Settings button.
    private fun renderTopBar() {
        topBarContainer.removeAllViews()
        val wide = isWideScreen()

        // Left block: Live Outfit clock + greeting + date.
        val clockCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvClock = UiHelpers.label(this, "", if (wide) 36f else 28f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true).apply {
            maxLines = 1
        }
        val tvDate = UiHelpers.label(this, "", if (wide) 12.5f else 11.5f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            maxLines = 1
            setPadding(0, UiHelpers.dp(this@MainActivity, 2), 0, 0)
        }
        clockTextView = tvClock
        dateTextView = tvDate
        clockCol.addView(tvClock)
        clockCol.addView(tvDate)
        topBarContainer.addView(clockCol)
        updateClockText()

        // Right block: Status pills.
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val gap = UiHelpers.dp(this, 6)

        // Compact Mobile Remote Pairing badge pill (tapping opens Quick Settings showing full IP/Port/PIN).
        val pinLabel = if (wide && pairingInfo != null) {
            "${getString(R.string.label_pin)} ${pairingInfo!!.pairCode}"
        } else {
            ""
        }
        actionsRow.addView(
            if (pinLabel.isNotEmpty()) {
                UiHelpers.pillButton(
                    this, R.drawable.ic_remote, pinLabel,
                    accentTint = prefs.theme.accentColor,
                    contentDescription = getString(R.string.cd_remote)
                ) { openOverlay(ActiveOverlay.QUICK_SETTINGS) }
            } else {
                UiHelpers.circleIconButton(
                    this, R.drawable.ic_remote, getString(R.string.cd_remote), 48,
                    tint = prefs.theme.accentColor
                ) { openOverlay(ActiveOverlay.QUICK_SETTINGS) }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(this, 48)).apply {
                marginEnd = gap
            }
        )

        // TV Inputs pill (shown cleanly on wide/TV layouts).
        if (wide) {
            actionsRow.addView(
                UiHelpers.pillButton(this, R.drawable.ic_inputs, getString(R.string.label_inputs)) {
                    if (!appRepo.openTvInputs()) {
                        Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                    }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(this, 48)).apply {
                    marginEnd = gap
                }
            )
        }

        // Network connectivity status pill (Wi-Fi / Ethernet / Offline).
        val netIcon = when {
            networkStatus.isEthernet -> R.drawable.ic_ethernet
            networkStatus.isWifi -> R.drawable.ic_wifi
            else -> R.drawable.ic_wifi_off
        }
        val netTint = if (prefs.colorizeWifiStatus) {
            if (networkStatus.isConnected) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_ERR_ROSE
        } else {
            UiHelpers.COLOR_TEXT_PRIMARY
        }
        val netText = if (wide) {
            when {
                networkStatus.isEthernet -> getString(R.string.label_ethernet_connected)
                networkStatus.isWifi -> getString(R.string.label_wifi_connected)
                else -> getString(R.string.label_offline)
            }
        } else ""
        actionsRow.addView(
            if (netText.isNotEmpty()) {
                UiHelpers.pillButton(this, netIcon, netText, accentTint = netTint, contentDescription = getString(R.string.cd_wifi)) {
                    appRepo.openWifiSettings()
                }
            } else {
                UiHelpers.circleIconButton(this, netIcon, getString(R.string.cd_wifi), 48, tint = netTint) {
                    appRepo.openWifiSettings()
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(this, 48)).apply {
                marginEnd = gap
            }
        )

        // Optional VPN status pill shown on wide screens when enabled in Quick Settings.
        if (prefs.showVpnPill && wide) {
            val vpnIcon = if (networkStatus.isVpnActive) R.drawable.ic_lock else R.drawable.ic_lock_open
            val vpnTint = if (networkStatus.isVpnActive) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_TEXT_MUTED
            val vpnText = getString(if (networkStatus.isVpnActive) R.string.label_vpn_on else R.string.label_vpn_off)
            actionsRow.addView(
                UiHelpers.pillButton(this, vpnIcon, vpnText, accentTint = vpnTint, contentDescription = getString(R.string.cd_vpn)) {
                    appRepo.openSystemSettings()
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(this, 48)).apply {
                    marginEnd = gap
                }
            )
        }

        // Settings gear button opens either compact Quick Menu dropdown or full Quick Settings panel.
        actionsRow.addView(
            UiHelpers.circleIconButton(
                this,
                if (prefs.compactTopMenu) R.drawable.ic_settings else R.drawable.ic_tune,
                getString(R.string.cd_settings),
                48
            ) {
                openOverlay(if (prefs.compactTopMenu) ActiveOverlay.TOP_MENU else ActiveOverlay.QUICK_SETTINGS)
            }
        )

        topBarContainer.addView(actionsRow)
    }

    // Updates clock digits, greeting line, and screensaver text cleanly.
    private fun updateClockText() {
        val now = Date()
        val timeFmt = SimpleDateFormat(if (prefs.use24HourClock) "HH:mm" else "h:mm", Locale.getDefault())
        val timeStr = timeFmt.format(now)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = getString(
            when (hour) {
                in 5..11 -> R.string.label_greeting_morning
                in 12..16 -> R.string.label_greeting_afternoon
                in 17..21 -> R.string.label_greeting_evening
                else -> R.string.label_greeting_night
            }
        )
        val dateStr = DateFormat.format("EEE, MMM d", now).toString()

        clockTextView?.text = timeStr
        dateTextView?.text = "$greeting  •  $dateStr"
        screensaverClockRef?.text = timeStr
    }

    // Queries installed apps asynchronously and seeds default favorite dock entries on first launch.
    private fun refreshApps() {
        appRepo.loadInstalledApps { apps ->
            installedApps = apps
            if (prefs.dockPackages.isEmpty() && apps.isNotEmpty()) {
                val seededDock = apps.take(prefs.dockSlots).map { it.packageName }
                prefsRepo.update { it.copy(dockPackages = seededDock) }
            } else {
                renderConveyorApps()
            }
        }
    }

    // Computes ordered visible apps placing pinned favorites first so they anchor the center conveyor band.
    private fun visibleOrderedApps(): List<TvAppInfo> {
        val visible = installedApps.filterNot { prefs.hiddenPackages.contains(it.packageName) }
        val orderMap = prefs.appOrder.withIndex().associate { (i, pkg) -> pkg to i }
        val dockSet = prefs.dockPackages.toSet()
        return visible.sortedWith(
            compareBy(
                { if (dockSet.contains(it.packageName)) 0 else 1 },
                { orderMap[it.packageName] ?: Int.MAX_VALUE },
                { it.label.lowercase() }
            )
        )
    }

    // Rebuilds all FocusGlowTileViews inside the 3-band ConveyorShelfView cleanly.
    private fun renderConveyorApps() {
        val previousIndex = conveyorShelf.activeIndex
        val ordered = visibleOrderedApps()
        val dockSet = prefs.dockPackages.toSet()

        val entries = mutableListOf<ShelfEntry>()
        for (app in ordered) {
            entries.add(ShelfEntry.App(app, isPinnedDock = dockSet.contains(app.packageName)))
        }
        if (prefs.showLibraryTile) {
            entries.add(ShelfEntry.Library)
        }
        shelfEntries = entries

        conveyorShelf.removeAllViews()
        entries.forEachIndexed { idx, entry ->
            val tileView = when (entry) {
                is ShelfEntry.App -> buildGlowAppTile(entry.info, entry.isPinnedDock, idx)
                is ShelfEntry.Library -> buildGlowLibraryTile(idx)
            }
            conveyorShelf.addView(tileView)
        }

        updateConveyorMetrics()
        if (entries.isNotEmpty()) {
            val restored = previousIndex.coerceIn(0, entries.lastIndex)
            conveyorShelf.moveToIndex(restored, animate = false, transferFocus = activeOverlay == ActiveOverlay.NONE)
            updateSpotlightForIndex(restored)
        } else {
            spotlightText.text = getString(R.string.label_empty_home)
            spotlightMetaText.text = ""
        }
    }

    // Recomputes proportional tile size, gap, and columns from real available stage dimensions.
    private fun updateConveyorMetrics() {
        val w = if (lastStageW > 0) lastStageW else resources.displayMetrics.widthPixels - UiHelpers.dp(this, 48)
        val h = if (lastStageH > 0) lastStageH else (resources.displayMetrics.heightPixels * 0.62f).toInt()
        val layout = LauncherMetrics.computeStageLayout(
            context = this,
            stageWidthPx = w,
            stageHeightPx = h,
            preferredCols = prefs.gridColumns,
            isWideScreen = isWideScreen()
        )
        conveyorShelf.updateMetrics(layout)
    }

    // Updates the Spotlight title, counter, and live SkyGlowView dominant backlight color.
    private fun updateSpotlightForIndex(index: Int) {
        val entry = shelfEntries.getOrNull(index) ?: return
        val total = shelfEntries.size
        when (entry) {
            is ShelfEntry.App -> {
                spotlightText.text = entry.info.label
                val favBadge = if (entry.isPinnedDock) "★  •  " else ""
                spotlightMetaText.text = "$favBadge${index + 1} / $total  •  ${getString(R.string.label_conveyor_hint)}"
                skyGlowView.animateGlowTo(entry.info.ambientColor)
            }
            is ShelfEntry.Library -> {
                spotlightText.text = getString(R.string.label_app_library)
                spotlightMetaText.text = "${index + 1} / $total"
                skyGlowView.animateGlowTo(prefs.theme.accentColor)
            }
        }
    }

    // Builds one cinematic FocusGlowTileView wrapping an app banner/icon + subtle label + pin dot.
    private fun buildGlowAppTile(app: TvAppInfo, isPinnedDock: Boolean, slotIndex: Int): FocusGlowTileView {
        val isMoving = reorderingPackage == app.packageName
        return FocusGlowTileView(this, prefs, app.ambientColor).apply {
            configure(prefs, app.ambientColor, isMoving)
            contentDescription = app.label

            val inner = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val pad = UiHelpers.dp(this@MainActivity, 10)
                setPadding(pad, pad, pad, UiHelpers.dp(this@MainActivity, 8))
            }

            val showBanner = app.bannerDrawable != null && isWideScreen()
            val visual = ImageView(this@MainActivity).apply {
                setImageDrawable(if (showBanner) app.bannerDrawable else app.iconDrawable)
                scaleType = if (showBanner) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                layoutParams = if (showBanner) {
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                } else {
                    LinearLayout.LayoutParams(UiHelpers.dp(this@MainActivity, 52), UiHelpers.dp(this@MainActivity, 52))
                }
                if (showBanner) {
                    clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = UiHelpers.dpF(this@MainActivity, 10f) }
                }
            }
            inner.addView(visual)

            val labelText = if (isPinnedDock) "★ ${app.label}" else app.label
            inner.addView(
                UiHelpers.label(this@MainActivity, labelText, 12f, UiHelpers.COLOR_TEXT_PRIMARY, bold = isPinnedDock).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setPadding(0, UiHelpers.dp(this@MainActivity, 6), 0, 0)
                }
            )

            addView(inner, matchParent())

            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    if (conveyorShelf.activeIndex != slotIndex) {
                        conveyorShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                    } else {
                        setGlowActive(true)
                        updateSpotlightForIndex(slotIndex)
                    }
                } else {
                    setGlowActive(false)
                }
            }

            setOnClickListener {
                if (reorderingPackage != null) {
                    finishReorder()
                } else if (conveyorShelf.activeIndex != slotIndex) {
                    conveyorShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                } else {
                    appRepo.launchApp(app)
                }
            }

            setOnLongClickListener {
                selectedTileApp = app
                openOverlay(ActiveOverlay.TILE_MENU)
                true
            }
        }
    }

    // Builds the trailing App Library tile matching the active FocusGlowTileView silhouette.
    private fun buildGlowLibraryTile(slotIndex: Int): FocusGlowTileView {
        return FocusGlowTileView(this, prefs, prefs.theme.accentColor).apply {
            contentDescription = getString(R.string.cd_app_library)

            val inner = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val pad = UiHelpers.dp(this@MainActivity, 10)
                setPadding(pad, pad, pad, pad)
                addView(UiHelpers.icon(this@MainActivity, R.drawable.ic_apps, 38, prefs.theme.accentColor))
                addView(
                    UiHelpers.label(this@MainActivity, getString(R.string.label_all_apps), 12f, UiHelpers.COLOR_TEXT_PRIMARY, bold = true).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setPadding(0, UiHelpers.dp(this@MainActivity, 8), 0, 0)
                    }
                )
            }
            addView(inner, matchParent())

            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    if (conveyorShelf.activeIndex != slotIndex) {
                        conveyorShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                    } else {
                        setGlowActive(true)
                        updateSpotlightForIndex(slotIndex)
                    }
                } else {
                    setGlowActive(false)
                }
            }

            setOnClickListener {
                if (conveyorShelf.activeIndex != slotIndex) {
                    conveyorShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                } else {
                    openOverlay(ActiveOverlay.APP_LIBRARY)
                }
            }
        }
    }

    // Displays or clears the floating reorder bar while moving a tile inside the conveyor.
    private fun renderReorderBar() {
        reorderBarSlot.removeAllViews()
        val pkg = reorderingPackage ?: return
        val app = installedApps.firstOrNull { it.packageName == pkg } ?: return
        val bar = OverlayBuilders.buildReorderBar(
            this,
            appLabel = app.label,
            onMove = { dx, dy -> shiftReorderedTile(pkg, dx, dy) },
            onDone = { finishReorder() },
            onCancel = { cancelReorder() }
        )
        reorderBarSlot.addView(bar)
    }

    // Enters interactive tile reorder mode and saves original order for one-tap cancel.
    private fun startReorder(pkg: String) {
        preReorderOrder = visibleOrderedApps().map { it.packageName }
        reorderingPackage = pkg
        closeOverlay()
        renderConveyorApps()
        renderReorderBar()
    }

    // Shifts the active tile across the conveyor order list and glides focus to follow it.
    private fun shiftReorderedTile(pkg: String, dx: Int, dy: Int) {
        val currentOrder = visibleOrderedApps().map { it.packageName }.toMutableList()
        val idx = currentOrder.indexOf(pkg)
        if (idx == -1) return
        val delta = dx + (dy * conveyorShelf.columns)
        val target = (idx + delta).coerceIn(0, currentOrder.lastIndex)
        if (target == idx) return
        val item = currentOrder.removeAt(idx)
        currentOrder.add(target, item)
        prefsRepo.update { it.copy(appOrder = currentOrder) }
        conveyorShelf.post { conveyorShelf.moveToIndex(target, animate = true, transferFocus = true) }
    }

    // Confirms the current tile order and exits reorder mode.
    private fun finishReorder() {
        reorderingPackage = null
        renderReorderBar()
        renderConveyorApps()
    }

    // Restores the pre-reorder order and exits reorder mode.
    private fun cancelReorder() {
        val original = preReorderOrder
        reorderingPackage = null
        prefsRepo.update { it.copy(appOrder = original) }
        renderReorderBar()
    }

    // Switches to a target overlay and rebuilds overlaySlot cleanly.
    private fun openOverlay(overlay: ActiveOverlay) {
        activeOverlay = overlay
        renderOverlay()
        if (overlay == ActiveOverlay.SCREENSAVER) {
            mainHandler.removeCallbacks(clockTicker)
            mainHandler.post(clockTicker)
        }
    }

    // Closes any open overlay and returns focus smoothly to the anchored conveyor tile.
    private fun closeOverlay() {
        activeOverlay = ActiveOverlay.NONE
        screensaverClockRef = null
        overlaySlot.removeAllViews()
        mainHandler.removeCallbacks(clockTicker)
        mainHandler.post(clockTicker)
        conveyorShelf.post { conveyorShelf.getActiveChild()?.requestFocus() }
    }

    // Builds and attaches the currently active overlay view on top of the launcher.
    private fun renderOverlay() {
        overlaySlot.removeAllViews()
        when (activeOverlay) {
            ActiveOverlay.NONE -> Unit

            ActiveOverlay.TOP_MENU -> {
                overlaySlot.addView(
                    OverlayBuilders.buildTopMenu(
                        this,
                        pairingInfo = pairingInfo,
                        onDismiss = { closeOverlay() },
                        onOpenQuickSettings = { openOverlay(ActiveOverlay.QUICK_SETTINGS) },
                        onOpenAppLibrary = { openOverlay(ActiveOverlay.APP_LIBRARY) },
                        onOpenScreensaver = { openOverlay(ActiveOverlay.SCREENSAVER) },
                        onOpenSystemSettings = {
                            closeOverlay()
                            appRepo.openSystemSettings()
                        }
                    ),
                    matchParent()
                )
            }

            ActiveOverlay.QUICK_SETTINGS -> {
                overlaySlot.addView(
                    SettingsPanelBuilder.build(
                        this,
                        prefs = prefs,
                        pairingInfo = pairingInfo,
                        isWideScreen = isWideScreen(),
                        callbacks = SettingsPanelBuilder.Callbacks(
                            onClose = { closeOverlay() },
                            onUpdatePrefs = { transform -> prefsRepo.update(transform) },
                            onPreviewScreensaver = { openOverlay(ActiveOverlay.SCREENSAVER) },
                            onOpenDefaultHome = { appRepo.openDefaultHomePicker() },
                            onOpenSystemSettings = { appRepo.openSystemSettings() },
                            onResetDefaults = {
                                prefsRepo.resetDefaults()
                                refreshApps()
                            },
                            onRefreshRemote = {
                                TvRemoteBridge.refreshNetworkInfo()
                                Toast.makeText(this, R.string.label_remote_connected, Toast.LENGTH_SHORT).show()
                            }
                        )
                    ),
                    matchParent()
                )
            }

            ActiveOverlay.APP_LIBRARY -> {
                overlaySlot.addView(
                    OverlayBuilders.buildAppLibrary(
                        this,
                        allApps = installedApps,
                        prefs = prefs,
                        isWideScreen = isWideScreen(),
                        onDismiss = { closeOverlay() },
                        onLaunchApp = { app ->
                            closeOverlay()
                            appRepo.launchApp(app)
                        },
                        onRestoreHidden = { pkg ->
                            prefsRepo.update { it.copy(hiddenPackages = it.hiddenPackages - pkg) }
                        }
                    ),
                    matchParent()
                )
            }

            ActiveOverlay.TILE_MENU -> {
                val app = selectedTileApp ?: return closeOverlay()
                val pinned = prefs.dockPackages.contains(app.packageName)
                overlaySlot.addView(
                    OverlayBuilders.buildTileMenu(
                        this,
                        app = app,
                        isPinnedInDock = pinned,
                        onDismiss = { closeOverlay() },
                        onOpen = {
                            closeOverlay()
                            appRepo.launchApp(app)
                        },
                        onMove = { startReorder(app.packageName) },
                        onToggleDock = {
                            prefsRepo.update { p ->
                                val nextDock = if (pinned) {
                                    p.dockPackages - app.packageName
                                } else {
                                    (p.dockPackages + app.packageName).take(p.dockSlots)
                                }
                                p.copy(dockPackages = nextDock)
                            }
                            closeOverlay()
                        },
                        onHide = {
                            prefsRepo.update { p ->
                                p.copy(
                                    hiddenPackages = p.hiddenPackages + app.packageName,
                                    dockPackages = p.dockPackages - app.packageName
                                )
                            }
                            closeOverlay()
                        },
                        onAppInfo = {
                            closeOverlay()
                            appRepo.openAppInfo(app.packageName)
                        }
                    ),
                    matchParent()
                )
            }

            ActiveOverlay.SCREENSAVER -> {
                val (view, clockTv) = OverlayBuilders.buildScreensaver(this, prefs.use24HourClock) {
                    closeOverlay()
                }
                screensaverClockRef = clockTv
                overlaySlot.addView(view, matchParent())
            }
        }
    }

    // Gently nudges the screensaver clock a few pixels to prevent OLED panel burn-in.
    private fun applyScreensaverDrift() {
        val parent = screensaverClockRef?.parent as? View ?: return
        val offsetX = ((-32..32).random()).toFloat()
        val offsetY = ((-24..24).random()).toFloat()
        parent.animate().translationX(offsetX).translationY(offsetY).setDuration(900L).start()
    }

    // Intercepts TV remote Back, Menu, and Reorder arrow keys cleanly across all modes.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        activeOverlay != ActiveOverlay.NONE -> {
                            closeOverlay()
                            return true
                        }
                        reorderingPackage != null -> {
                            finishReorder()
                            return true
                        }
                        else -> return true // Prevent Back from closing the Home launcher.
                    }
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (activeOverlay == ActiveOverlay.NONE) {
                        val active = shelfEntries.getOrNull(conveyorShelf.activeIndex)
                        if (active is ShelfEntry.App) {
                            selectedTileApp = active.info
                            openOverlay(ActiveOverlay.TILE_MENU)
                        } else {
                            openOverlay(ActiveOverlay.QUICK_SETTINGS)
                        }
                    } else {
                        closeOverlay()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    // Drop cleanly from Top Bar straight back into the anchored conveyor slot.
                    if (activeOverlay == ActiveOverlay.NONE && topBarContainer.hasFocus()) {
                        conveyorShelf.getActiveChild()?.requestFocus()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val pkg = reorderingPackage
                    if (pkg != null && activeOverlay == ActiveOverlay.NONE) {
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> shiftReorderedTile(pkg, -1, 0)
                            KeyEvent.KEYCODE_DPAD_RIGHT -> shiftReorderedTile(pkg, 1, 0)
                            KeyEvent.KEYCODE_DPAD_UP -> shiftReorderedTile(pkg, 0, -1)
                        }
                        return true
                    }
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                val pkg = reorderingPackage
                if (pkg != null && activeOverlay == ActiveOverlay.NONE) {
                    shiftReorderedTile(pkg, 0, 1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // Detects wide TV/tablet landscape layout vs compact handheld portrait layout.
    private fun isWideScreen(): Boolean {
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            resources.configuration.screenWidthDp >= 600
    }

    // Convenience helper producing MATCH_PARENT FrameLayout params.
    private fun matchParent() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )
}
