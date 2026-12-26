/*
 * ============================================================================
 * File: MainActivity.kt
 * Why it exists: Entry-point Android TV Home launcher written in 100% pure
 *                Kotlin + Android Framework Views (zero Jetpack Compose, zero
 *                Material, zero AndroidX runtime dependencies).
 * What it does: Renders the minimal CleanTV / Projectivy-inspired interface:
 *               - Top left: Big crisp Time with Weekday & Date underneath
 *               - Top right: Inputs (on TV), Wi-Fi status, and Quick Settings
 *               - Center stage: Big hero app title directly above a single-row
 *                 5-slot LinearShelfView ([ — , A(FOCUS) , B , C , D(small) ])
 *                 with FocusGlowTileView diagonal shimmer & breathing glow.
 *               - Quick Settings holds TvRemoteBridge IP/Port/PIN pairing info.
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
import com.example.ui.FocusGlowTileView
import com.example.ui.LauncherMetrics
import com.example.ui.LinearShelfView
import com.example.ui.OverlayBuilders
import com.example.ui.SettingsPanelBuilder
import com.example.ui.SkyGlowView
import com.example.ui.UiHelpers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    // Core pure-Kotlin repositories for apps, preferences, and live network status.
    private lateinit var prefsRepo: LauncherPreferencesRepository
    private lateinit var appRepo: AppDiscoveryRepository
    private lateinit var networkMonitor: NetworkMonitor

    // Main-thread handler driving the live clock tick and screensaver pixel drift.
    private val mainHandler = Handler(Looper.getMainLooper())

    // Mutable Activity UI state (zero ViewModel dependency).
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
    private var lastRowWidthPx: Int = 0

    // Sealed entry representing an installed app or the trailing App Library tile.
    private sealed class ShelfEntry {
        data class App(val info: TvAppInfo) : ShelfEntry()
        object Library : ShelfEntry()
    }

    // Layered root containers.
    private lateinit var rootFrame: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var skyGlowView: SkyGlowView
    private lateinit var mainContent: LinearLayout
    private lateinit var topBarContainer: LinearLayout
    private lateinit var heroTitleText: TextView
    private lateinit var heroCounterText: TextView
    private lateinit var linearShelf: LinearShelfView
    private lateinit var reorderBarSlot: FrameLayout
    private lateinit var overlaySlot: FrameLayout

    // Live clock references refreshed without re-inflating views.
    private var clockTextView: TextView? = null
    private var dateTextView: TextView? = null

    // Periodic clock refresh runnable (1s during screensaver, 15s on home).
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

    // Initializes minimal TV Home layout, loads apps/settings, and attaches TvRemoteBridge.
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
        renderShelfApps()

        // React instantly whenever Quick Settings tweaks or custom ordering change.
        prefsRepo.setOnChangeListener { updated ->
            prefs = updated
            applyThemeAndSky()
            renderTopBar()
            renderShelfApps()
            renderReorderBar()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.APP_LIBRARY) {
                renderOverlay()
            }
        }

        // Keep Wi-Fi pill and remote pairing IP fresh when connectivity changes.
        networkMonitor.start { status ->
            networkStatus = status
            TvRemoteBridge.refreshNetworkInfo()
            renderTopBar()
        }

        // Refresh shelf automatically whenever apps are installed or removed.
        appRepo.startObservingPackages { refreshApps() }
        refreshApps()

        // Attach companion Wi-Fi remote bridge (displayed strictly inside Quick Settings).
        TvRemoteBridge.attach(this) { info ->
            pairingInfo = info
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.TOP_MENU) {
                renderOverlay()
            }
        }
    }

    // Resumes live clock ticks and focuses Slot 1 (hero anchor) when returning Home.
    override fun onResume() {
        super.onResume()
        updateClockText()
        mainHandler.removeCallbacks(clockTicker)
        mainHandler.post(clockTicker)
        if (activeOverlay == ActiveOverlay.NONE) {
            linearShelf.post { linearShelf.getActiveChild()?.requestFocus() }
        }
    }

    // Pauses clock ticker while launcher is hidden to keep TV CPU idle.
    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(clockTicker)
    }

    // Detaches TvRemoteBridge and releases all observers cleanly on destroy.
    override fun onDestroy() {
        TvRemoteBridge.detach(this)
        mainHandler.removeCallbacks(clockTicker)
        prefsRepo.setOnChangeListener(null)
        networkMonitor.stop()
        appRepo.stop()
        super.onDestroy()
    }

    // Enables dark edge-to-edge full-screen system bars across API 24–37+.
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

    // Constructs the serene Projectivy / CleanTV layout: Top Bar + Big Hero Title + Single-Row Carousel.
    private fun buildBaseLayout() {
        val wide = isWideScreen()
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
        }

        // Layer 1: Crisp XML vector wallpaper.
        wallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.cd_wallpaper)
        }
        rootFrame.addView(wallpaperView, matchParent())

        // Layer 2: Dynamic clock-synced sky wash & focused app ambient glow.
        skyGlowView = SkyGlowView(this)
        rootFrame.addView(skyGlowView, matchParent())

        // Layer 3: Main clean TV Home column.
        mainContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        applyContentInsets()

        // Top Bar: Big Time + Weekday/Date on left; Inputs/Wi-Fi/Quick Settings on right.
        topBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            clipChildren = false
        }
        mainContent.addView(
            topBarContainer,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        // Airy breathing room between top bar and hero app showcase.
        mainContent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        // Big CleanTV / Projectivy-style hero app title right above the linear carousel row.
        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(UiHelpers.dp(this@MainActivity, if (wide) 8 else 4), 0, UiHelpers.dp(this@MainActivity, 8), UiHelpers.dp(this@MainActivity, 14))
        }
        heroTitleText = UiHelpers.label(
            this,
            "",
            if (wide) 42f else 30f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = true,
            bold = true
        ).apply {
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        heroCounterText = UiHelpers.label(this, "", 13f, UiHelpers.COLOR_TEXT_MUTED).apply {
            maxLines = 1
            setPadding(UiHelpers.dp(this@MainActivity, 12), 0, 0, UiHelpers.dp(this@MainActivity, 6))
        }
        heroRow.addView(heroTitleText)
        heroRow.addView(heroCounterText)
        mainContent.addView(heroRow)

        // Single-row 5-slot linear carousel anchored at Slot 1 (2nd cell).
        linearShelf = LinearShelfView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiHelpers.dp(this@MainActivity, if (wide) 190 else 172)
            ).apply {
                bottomMargin = UiHelpers.dp(this@MainActivity, if (wide) 28 else 20)
            }
            onRowWidthChanged = { widthPx ->
                lastRowWidthPx = widthPx
                updateShelfMetrics()
            }
            onActiveIndexChanged = { index ->
                updateHeroForIndex(index)
            }
            onEscapeUp = {
                topBarContainer.requestFocus()
            }
        }
        mainContent.addView(linearShelf)
        rootFrame.addView(mainContent, matchParent())

        // Layer 4: Floating reorder bar shown only while rearranging tiles.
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
        val baseH = UiHelpers.dp(this, if (wide) 40 else 18)
        val baseTop = UiHelpers.dp(this, if (wide) 28 else 16)
        val baseBottom = UiHelpers.dp(this, if (wide) 20 else 14)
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

    // Updates XML vector wallpaper and dynamic SkyGlowView parameters from selected theme.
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

    // Builds the minimal top bar: Big Time + Weekday/Date left, Inputs + Wi-Fi + Quick Settings right.
    private fun renderTopBar() {
        topBarContainer.removeAllViews()
        val wide = isWideScreen()

        // Left: Big crisp Time with Weekday & Date neatly underneath.
        val clockCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvClock = UiHelpers.label(this, "", if (wide) 54f else 38f, UiHelpers.COLOR_TEXT_PRIMARY, isDisplay = true).apply {
            maxLines = 1
        }
        val tvDate = UiHelpers.label(this, "", if (wide) 15f else 13f, UiHelpers.COLOR_TEXT_SECONDARY).apply {
            maxLines = 1
            setPadding(UiHelpers.dp(this@MainActivity, 2), UiHelpers.dp(this@MainActivity, 4), 0, 0)
        }
        clockTextView = tvClock
        dateTextView = tvDate
        clockCol.addView(tvClock)
        clockCol.addView(tvDate)
        topBarContainer.addView(clockCol)
        updateClockText()

        // Right: Minimalist status pills ONLY (no remote clutter on home screen).
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiHelpers.dp(this@MainActivity, 6), 0, 0)
        }
        val gap = UiHelpers.dp(this, 8)

        if (wide) {
            actions.addView(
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
        val netLabel = if (wide) {
            when {
                networkStatus.isEthernet -> getString(R.string.label_ethernet_connected)
                networkStatus.isWifi -> getString(R.string.label_wifi_connected)
                else -> getString(R.string.label_offline)
            }
        } else ""

        actions.addView(
            if (netLabel.isNotEmpty()) {
                UiHelpers.pillButton(this, netIcon, netLabel, accentTint = netTint, contentDescription = getString(R.string.cd_wifi)) {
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

        if (prefs.showVpnPill && wide) {
            val vpnIcon = if (networkStatus.isVpnActive) R.drawable.ic_lock else R.drawable.ic_lock_open
            val vpnTint = if (networkStatus.isVpnActive) UiHelpers.COLOR_OK_GREEN else UiHelpers.COLOR_TEXT_MUTED
            val vpnText = getString(if (networkStatus.isVpnActive) R.string.label_vpn_on else R.string.label_vpn_off)
            actions.addView(
                UiHelpers.pillButton(this, vpnIcon, vpnText, accentTint = vpnTint, contentDescription = getString(R.string.cd_vpn)) {
                    appRepo.openSystemSettings()
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, UiHelpers.dp(this, 48)).apply {
                    marginEnd = gap
                }
            )
        }

        actions.addView(
            UiHelpers.circleIconButton(
                this,
                if (prefs.compactTopMenu) R.drawable.ic_settings else R.drawable.ic_tune,
                getString(R.string.cd_settings),
                48
            ) {
                openOverlay(if (prefs.compactTopMenu) ActiveOverlay.TOP_MENU else ActiveOverlay.QUICK_SETTINGS)
            }
        )

        topBarContainer.addView(actions)
    }

    // Updates big clock digits and Weekday + Date line.
    private fun updateClockText() {
        val now = Date()
        val timeFmt = SimpleDateFormat(if (prefs.use24HourClock) "HH:mm" else "h:mm", Locale.getDefault())
        val timeStr = timeFmt.format(now)
        val dateStr = DateFormat.format("EEEE, MMMM d", now).toString()

        clockTextView?.text = timeStr
        dateTextView?.text = dateStr
        screensaverClockRef?.text = timeStr
    }

    // Discovers installed apps asynchronously and updates the single-row carousel.
    private fun refreshApps() {
        appRepo.loadInstalledApps { apps ->
            installedApps = apps
            renderShelfApps()
        }
    }

    // Returns visible installed apps sorted by user reorder preference, then alphabetically.
    private fun visibleOrderedApps(): List<TvAppInfo> {
        val visible = installedApps.filterNot { prefs.hiddenPackages.contains(it.packageName) }
        val orderMap = prefs.appOrder.withIndex().associate { (i, pkg) -> pkg to i }
        return visible.sortedWith(compareBy({ orderMap[it.packageName] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
    }

    // Populates the single-row 5-slot LinearShelfView cleanly with FocusGlowTileViews.
    private fun renderShelfApps() {
        val prevIdx = linearShelf.activeIndex
        val ordered = visibleOrderedApps()

        val entries = mutableListOf<ShelfEntry>()
        for (app in ordered) entries.add(ShelfEntry.App(app))
        if (prefs.showLibraryTile) entries.add(ShelfEntry.Library)
        shelfEntries = entries

        updateShelfMetrics()
        linearShelf.removeAllViews()
        entries.forEachIndexed { idx, entry ->
            val tile = when (entry) {
                is ShelfEntry.App -> buildAppTile(entry.info, idx)
                is ShelfEntry.Library -> buildLibraryTile(idx)
            }
            linearShelf.addView(tile)
        }

        updateShelfMetrics()
        if (entries.isNotEmpty()) {
            val restored = prevIdx.coerceIn(0, entries.lastIndex)
            linearShelf.moveToIndex(restored, animate = false, transferFocus = activeOverlay == ActiveOverlay.NONE)
            updateHeroForIndex(restored)
        } else {
            heroTitleText.text = getString(R.string.label_empty_home)
            heroCounterText.text = ""
        }
    }

    // Recomputes proportional single-row dimensions from live container width.
    private fun updateShelfMetrics() {
        val rowW = if (lastRowWidthPx > 0) {
            lastRowWidthPx
        } else {
            resources.displayMetrics.widthPixels - UiHelpers.dp(this, if (isWideScreen()) 80 else 36)
        }
        val layout = LauncherMetrics.computeRowLayout(
            context = this,
            rowWidthPx = rowW,
            preferredSlots = prefs.visibleSlots,
            isWideScreen = isWideScreen()
        )
        linearShelf.updateLayout(layout)
    }

    // Smoothly fades the big hero app title above the carousel and updates SkyGlowView ambient hue.
    private fun updateHeroForIndex(index: Int) {
        val entry = shelfEntries.getOrNull(index) ?: return
        val nextTitle = when (entry) {
            is ShelfEntry.App -> entry.info.label
            is ShelfEntry.Library -> getString(R.string.label_app_library)
        }
        val glowColor = when (entry) {
            is ShelfEntry.App -> entry.info.ambientColor
            is ShelfEntry.Library -> prefs.theme.accentColor
        }

        if (heroTitleText.text != nextTitle) {
            heroTitleText.animate().alpha(0f).setDuration(80L).withEndAction {
                heroTitleText.text = nextTitle
                heroTitleText.animate().alpha(1f).setDuration(140L).start()
            }.start()
        }
        heroCounterText.text = "${index + 1} / ${shelfEntries.size}"
        skyGlowView.animateGlowTo(glowColor)
    }

    // Builds one clean 16:9 rounded tile with intelligent fill:
    //   - TV Leanback banner -> full-bleed edge-to-edge 16:9 rounded crop.
    //   - Standard square icon -> dominant-color ambient gradient fill + centered icon.
    private fun buildAppTile(app: TvAppInfo, slotIndex: Int): FocusGlowTileView {
        val isMoving = reorderingPackage == app.packageName
        return FocusGlowTileView(this, prefs, app.ambientColor).apply {
            configure(prefs, app.ambientColor, isMoving)
            contentDescription = app.label

            val hasBanner = app.bannerDrawable != null
            if (hasBanner) {
                // True 16:9 full-bleed rounded banner fill.
                val bannerView = ImageView(this@MainActivity).apply {
                    setImageDrawable(app.bannerDrawable)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                addView(
                    bannerView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            } else {
                // Intelligent 16:9 fill using the icon's extracted dominant color palette.
                val deepTone = LauncherMetrics.tintWithDominant(prefs.theme.baseColor, app.ambientColor, 0.42f, 255)
                val vibrantTone = LauncherMetrics.tintWithDominant(prefs.theme.surfaceColor, app.ambientColor, 0.72f, 255)
                val intelligentBackdrop = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(vibrantTone, deepTone)
                )
                val fillLayer = View(this@MainActivity).apply {
                    background = intelligentBackdrop
                }
                addView(
                    fillLayer,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )

                // Soft glowing radial bloom directly behind the centered app icon.
                val haloSize = (linearShelf.tileHeight.takeIf { it > 0 } ?: UiHelpers.dp(this@MainActivity, 108))
                val iconGlow = View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        gradientType = GradientDrawable.RADIAL_GRADIENT
                        gradientRadius = haloSize * 0.55f
                        colors = intArrayOf(
                            UiHelpers.withAlpha(app.ambientColor, 0.48f),
                            Color.TRANSPARENT
                        )
                    }
                }
                addView(iconGlow, FrameLayout.LayoutParams(haloSize, haloSize, Gravity.CENTER))

                // Centered crisp app icon scaled proportionally (~56% of 16:9 tile height).
                val iconPx = ((linearShelf.tileHeight.takeIf { it > 0 } ?: UiHelpers.dp(this@MainActivity, 108)) * 0.56f).toInt()
                val iconView = ImageView(this@MainActivity).apply {
                    setImageDrawable(app.iconDrawable)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                addView(iconView, FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER))
            }

            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    if (linearShelf.activeIndex != slotIndex) {
                        linearShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                    } else {
                        setGlowActive(true)
                        updateHeroForIndex(slotIndex)
                    }
                } else {
                    setGlowActive(false)
                }
            }

            setOnClickListener {
                if (reorderingPackage != null) {
                    finishReorder()
                } else if (linearShelf.activeIndex != slotIndex) {
                    linearShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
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

    // Builds the trailing App Library icon tile matching FocusGlowTileView aesthetics.
    private fun buildLibraryTile(slotIndex: Int): FocusGlowTileView {
        return FocusGlowTileView(this, prefs, prefs.theme.accentColor).apply {
            contentDescription = getString(R.string.cd_app_library)
            addView(
                UiHelpers.icon(this@MainActivity, R.drawable.ic_apps, 40, prefs.theme.accentColor),
                FrameLayout.LayoutParams(UiHelpers.dp(this@MainActivity, 40), UiHelpers.dp(this@MainActivity, 40), Gravity.CENTER)
            )
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    if (linearShelf.activeIndex != slotIndex) {
                        linearShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                    } else {
                        setGlowActive(true)
                        updateHeroForIndex(slotIndex)
                    }
                } else {
                    setGlowActive(false)
                }
            }
            setOnClickListener {
                if (linearShelf.activeIndex != slotIndex) {
                    linearShelf.moveToIndex(slotIndex, animate = true, transferFocus = false)
                } else {
                    openOverlay(ActiveOverlay.APP_LIBRARY)
                }
            }
        }
    }

    // Shows or hides the floating reorder control bar while shifting tiles horizontally.
    private fun renderReorderBar() {
        reorderBarSlot.removeAllViews()
        val pkg = reorderingPackage ?: return
        val app = installedApps.firstOrNull { it.packageName == pkg } ?: return
        reorderBarSlot.addView(
            OverlayBuilders.buildReorderBar(
                this,
                appLabel = app.label,
                onMove = { dx, _ -> shiftReorderedTile(pkg, dx) },
                onDone = { finishReorder() },
                onCancel = { cancelReorder() }
            )
        )
    }

    // Enters tile reorder mode storing original order for one-tap cancel.
    private fun startReorder(pkg: String) {
        preReorderOrder = visibleOrderedApps().map { it.packageName }
        reorderingPackage = pkg
        closeOverlay()
        renderShelfApps()
        renderReorderBar()
    }

    // Shifts a tile left/right inside the linear carousel and smoothly follows focus.
    private fun shiftReorderedTile(pkg: String, dx: Int) {
        if (dx == 0) return
        val order = visibleOrderedApps().map { it.packageName }.toMutableList()
        val idx = order.indexOf(pkg)
        if (idx == -1) return
        val target = (idx + dx).coerceIn(0, order.lastIndex)
        if (target == idx) return
        val item = order.removeAt(idx)
        order.add(target, item)
        prefsRepo.update { it.copy(appOrder = order) }
        linearShelf.post { linearShelf.moveToIndex(target, animate = true, transferFocus = true) }
    }

    // Saves the reordered row and exits reorder mode.
    private fun finishReorder() {
        reorderingPackage = null
        renderReorderBar()
        renderShelfApps()
    }

    // Restores the pre-reorder order and exits reorder mode.
    private fun cancelReorder() {
        val original = preReorderOrder
        reorderingPackage = null
        prefsRepo.update { it.copy(appOrder = original) }
        renderReorderBar()
    }

    // Opens the requested overlay panel cleanly.
    private fun openOverlay(overlay: ActiveOverlay) {
        activeOverlay = overlay
        renderOverlay()
        if (overlay == ActiveOverlay.SCREENSAVER) {
            mainHandler.removeCallbacks(clockTicker)
            mainHandler.post(clockTicker)
        }
    }

    // Closes active overlay and returns focus directly to Slot 1 hero tile.
    private fun closeOverlay() {
        activeOverlay = ActiveOverlay.NONE
        screensaverClockRef = null
        overlaySlot.removeAllViews()
        mainHandler.removeCallbacks(clockTicker)
        mainHandler.post(clockTicker)
        linearShelf.post { linearShelf.getActiveChild()?.requestFocus() }
    }

    // Builds and displays the active modal overlay.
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
                overlaySlot.addView(
                    OverlayBuilders.buildTileMenu(
                        this,
                        app = app,
                        onDismiss = { closeOverlay() },
                        onOpen = {
                            closeOverlay()
                            appRepo.launchApp(app)
                        },
                        onMove = { startReorder(app.packageName) },
                        onHide = {
                            prefsRepo.update { p -> p.copy(hiddenPackages = p.hiddenPackages + app.packageName) }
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

    // Gently shifts the screensaver clock every 20 seconds to protect OLED screens.
    private fun applyScreensaverDrift() {
        val parent = screensaverClockRef?.parent as? View ?: return
        val offsetX = ((-32..32).random()).toFloat()
        val offsetY = ((-24..24).random()).toFloat()
        parent.animate().translationX(offsetX).translationY(offsetY).setDuration(900L).start()
    }

    // Handles TV remote Back, Menu, Top Bar -> Carousel drop, and Left/Right reorder keys.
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
                        else -> return true
                    }
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (activeOverlay == ActiveOverlay.NONE) {
                        val active = shelfEntries.getOrNull(linearShelf.activeIndex)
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
                    if (activeOverlay == ActiveOverlay.NONE && topBarContainer.hasFocus()) {
                        linearShelf.getActiveChild()?.requestFocus()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val pkg = reorderingPackage
                    if (pkg != null && activeOverlay == ActiveOverlay.NONE) {
                        shiftReorderedTile(pkg, if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // Detects wide TV/tablet landscape layout vs compact phone portrait layout.
    private fun isWideScreen(): Boolean {
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            resources.configuration.screenWidthDp >= 600
    }

    // Convenience helper creating MATCH_PARENT FrameLayout params.
    private fun matchParent() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )
}
