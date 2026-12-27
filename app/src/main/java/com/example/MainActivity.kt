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

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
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
import com.example.ui.FocusRouter
import com.example.ui.LauncherMetrics
import com.example.ui.LinearShelfView
import com.example.ui.OverlayBuilders
import com.example.ui.SettingsPanelBuilder
import com.example.ui.ShelfDotIndicatorView
import com.example.ui.SkyGlowView
import com.example.ui.UiHelpers
import com.example.ui.VoiceSearchOverlayBuilder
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
    private var hasLoadedApps: Boolean = false
    private var topBarBuiltWide: Boolean? = null
    private var renderedReorderPkg: String? = null

    // Voice Search, Quick Settings & App Library overlay handles.
    private var voiceController: VoiceSearchOverlayBuilder.Controller? = null
    private var quickSettingsHandle: SettingsPanelBuilder.Handle? = null
    private var appLibraryHandle: OverlayBuilders.AppLibraryHandle? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceListening: Boolean = false
    private var pendingAutoListen: Boolean = false
    private var isOverlayClosing: Boolean = false
    private var currentHeroTitle: String = ""
    private val reqRecordAudio: Int = 4102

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
    private lateinit var heroRowView: LinearLayout
    private lateinit var heroTitleText: TextView
    private lateinit var shelfDotIndicator: ShelfDotIndicatorView
    private lateinit var linearShelf: LinearShelfView
    private lateinit var bottomSpacerView: View
    private lateinit var reorderBarSlot: FrameLayout
    private lateinit var overlaySlot: FrameLayout

    // Live clock & network button references refreshed in-place without re-inflating views.
    private var clockTextView: TextView? = null
    private var dateTextView: TextView? = null
    private var networkButtonView: LinearLayout? = null
    private var networkIconView: ImageView? = null
    private var networkLabelView: TextView? = null

    // System minute-tick receiver keeps Home clock exact with zero 15s background polling.
    private var isTimeReceiverRegistered: Boolean = false
    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClockText()
            skyGlowView.refreshTimeOfDayIfNeeded()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo)
            }
        }
    }

    // 5-minute Auto-Idle screensaver timeout.
    private val idleTimeoutMs = 5 * 60 * 1000L
    private val idleRunnable = Runnable {
        if (activeOverlay == ActiveOverlay.NONE && reorderingPackage == null) {
            openOverlay(ActiveOverlay.SCREENSAVER)
        }
    }

    // Resets the 5-minute auto-idle counter whenever user interacts via remote or touch.
    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(idleRunnable)
        mainHandler.postDelayed(idleRunnable, idleTimeoutMs)
    }

    // OLED pixel drift & clock ticker active strictly while screensaver is displayed.
    private val screensaverTicker = object : Runnable {
        override fun run() {
            if (activeOverlay != ActiveOverlay.SCREENSAVER) return
            updateClockText()
            driftStep = (driftStep + 1) % 20
            if (driftStep == 0) applyScreensaverDrift()
            mainHandler.postDelayed(this, 1000L)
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
        renderTopBar(forceRebuild = true)

        // React smoothly to preference changes without tearing down views unnecessarily.
        prefsRepo.setOnChangeListener { updated ->
            val prev = prefs
            prefs = updated
            val themeOrGlowChanged = prev.theme != updated.theme ||
                prev.ambientGlowEnabled != updated.ambientGlowEnabled ||
                prev.skyIntensity != updated.skyIntensity
            val focusStyleChanged = prev.focusStyle != updated.focusStyle
            val structureChanged = prev.appOrder != updated.appOrder ||
                prev.hiddenPackages != updated.hiddenPackages ||
                prev.showLibraryTile != updated.showLibraryTile

            if (themeOrGlowChanged) applyThemeAndSky()
            if (prev.use24HourClock != updated.use24HourClock) updateClockText()
            if (prev.colorizeWifiStatus != updated.colorizeWifiStatus) updateNetworkPillInPlace()
            if (prev.visibleSlots != updated.visibleSlots) updateShelfMetrics()

            if (structureChanged && hasLoadedApps) {
                val targetEntries = buildTargetEntries()
                if (!entriesMatchCurrentShelf(targetEntries)) {
                    renderShelfApps(targetEntries)
                } else {
                    reconfigureShelfTilesInPlace()
                }
            } else if (themeOrGlowChanged || focusStyleChanged) {
                reconfigureShelfTilesInPlace()
            }

            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                quickSettingsHandle?.updateState(updated, networkStatus, pairingInfo)
            } else if (activeOverlay == ActiveOverlay.APP_LIBRARY && prev.hiddenPackages != updated.hiddenPackages) {
                appLibraryHandle?.updateHiddenPackages?.invoke(updated.hiddenPackages)
            }
        }

        // Keep Wi-Fi pill and remote pairing IP fresh in-place when connectivity changes.
        networkMonitor.start { status ->
            networkStatus = status
            TvRemoteBridge.refreshNetworkInfo()
            updateNetworkPillInPlace()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                quickSettingsHandle?.updateState(prefs, status, pairingInfo)
            }
        }

        // Refresh shelf automatically whenever apps are installed or removed.
        appRepo.startObservingPackages { refreshApps() }
        refreshApps()

        // Attach companion Wi-Fi remote bridge (displayed strictly inside Quick Settings / Top Menu).
        TvRemoteBridge.attach(this) { info ->
            pairingInfo = info
            when (activeOverlay) {
                ActiveOverlay.QUICK_SETTINGS -> quickSettingsHandle?.updateState(prefs, networkStatus, info)
                ActiveOverlay.TOP_MENU -> updateTopMenuPairingInPlace(info)
                else -> Unit
            }
        }
    }

    // Pressing hardware TV Home while already running returns cleanly to Hero Slot 0.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (reorderingPackage != null) {
            finishReorder()
        }
        if (activeOverlay != ActiveOverlay.NONE) {
            closeOverlay(animate = false)
        }
        resetIdleTimer()
        if (shelfEntries.isNotEmpty()) {
            linearShelf.post { linearShelf.moveToIndex(0, animate = true, transferFocus = true) }
        }
    }

    // Adapts spacing, top bar, and carousel geometry smoothly on TV/tablet orientation or window-size changes.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyContentInsets()
        val sm = LauncherMetrics.computeScreenMetrics(this)
        clockTextView?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.clockTextSizeSp)
        dateTextView?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.dateTextSizeSp)
        heroTitleText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.heroTitleSizeSp)
        (linearShelf.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = sm.shelfHeightPx
            linearShelf.layoutParams = lp
        }
        (bottomSpacerView.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = if (isWideScreen()) 0.56f else 0.44f
            bottomSpacerView.layoutParams = lp
        }
        (reorderBarSlot.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = sm.safeBottomPaddingPx + sm.itemGapPx
            reorderBarSlot.layoutParams = lp
        }
        val wide = sm.isWide
        if (topBarBuiltWide != wide) {
            renderTopBar(forceRebuild = true)
        }
        updateShelfMetrics()
        if (activeOverlay != ActiveOverlay.NONE) {
            renderOverlay(isRefresh = true)
        }
    }

    // Resumes minute-tick listener, shelf glow, and restores hero focus only when needed.
    override fun onResume() {
        super.onResume()
        resetIdleTimer()
        updateClockText()
        skyGlowView.refreshTimeOfDayIfNeeded()
        registerTimeReceiver()
        linearShelf.setPaused(activeOverlay != ActiveOverlay.NONE)
        if (activeOverlay == ActiveOverlay.SCREENSAVER) {
            mainHandler.removeCallbacks(screensaverTicker)
            mainHandler.post(screensaverTicker)
        } else if (activeOverlay == ActiveOverlay.NONE && !topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
            linearShelf.post {
                if (activeOverlay == ActiveOverlay.NONE && !topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
                    val activeChild = linearShelf.getActiveChild()
                    if (activeChild != null && !activeChild.hasFocus()) {
                        activeChild.requestFocus()
                    }
                }
            }
        }
    }

    // Pauses clock ticker, idle breathing glow, and voice recognition while launcher is covered.
    override fun onPause() {
        super.onPause()
        unregisterTimeReceiver()
        stopVoiceListening(destroy = true)
        linearShelf.setPaused(true)
        mainHandler.removeCallbacks(idleRunnable)
        mainHandler.removeCallbacks(screensaverTicker)
    }

    // Detaches TvRemoteBridge and releases all observers cleanly on destroy.
    override fun onDestroy() {
        unregisterTimeReceiver()
        stopVoiceListening(destroy = true)
        voiceController?.release()
        voiceController = null
        quickSettingsHandle = null
        appLibraryHandle = null
        TvRemoteBridge.detach(this)
        mainHandler.removeCallbacksAndMessages(null)
        prefsRepo.setOnChangeListener(null)
        networkMonitor.stop()
        appRepo.stop()
        super.onDestroy()
    }

    private fun registerTimeReceiver() {
        if (isTimeReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(timeTickReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(timeTickReceiver, filter)
            }
            isTimeReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterTimeReceiver() {
        if (!isTimeReceiverRegistered) return
        isTimeReceiverRegistered = false
        try {
            unregisterReceiver(timeTickReceiver)
        } catch (_: Throwable) {
        }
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

        // Dynamic responsive dimensions computed from screen width, height, and DPI.
        val sm = LauncherMetrics.computeScreenMetrics(this)

        // Airy breathing room between top bar and hero app showcase.
        mainContent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        // Hero app title right above the carousel with animated dot indicator tucked directly beside it.
        val heroGapPx = (sm.heroTitleSizeSp * 0.34f * sm.density).toInt().coerceIn(UiHelpers.dp(this, 10), UiHelpers.dp(this, 22))
        heroRowView = object : LinearLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val totalW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                // Measure indicator first so long titles truncate cleanly without pushing dots off-screen.
                val indSpecW = MeasureSpec.makeMeasureSpec(totalW.coerceAtLeast(0), MeasureSpec.AT_MOST)
                val indSpecH = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                shelfDotIndicator.measure(indSpecW, indSpecH)
                val maxTitleW = (totalW - shelfDotIndicator.measuredWidth - heroGapPx).coerceAtLeast(0)
                heroTitleText.maxWidth = maxTitleW
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
            val padH = (sm.safeHorizontalPaddingPx * 0.25f).toInt()
            // Generous gap above the carousel keeps hero tile lift + outer bloom cleanly separated.
            setPadding(padH, 0, padH, sm.sectionGapPx)
        }
        heroTitleText = UiHelpers.label(
            this,
            "",
            sm.heroTitleSizeSp,
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = true,
            bold = true,
            crispShadow = true
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        shelfDotIndicator = ShelfDotIndicatorView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = heroGapPx
                gravity = Gravity.CENTER_VERTICAL
                topMargin = (sm.heroTitleSizeSp * 0.08f * sm.density).toInt()
            }
        }
        heroRowView.addView(heroTitleText)
        heroRowView.addView(shelfDotIndicator)
        mainContent.addView(heroRowView)

        // Single-row linear carousel anchored at Slot 1 (2nd cell) with dynamic shelf height.
        linearShelf = LinearShelfView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                sm.shelfHeightPx
            )
            onRowWidthChanged = { widthPx ->
                lastRowWidthPx = widthPx
                updateShelfMetrics()
            }
            onActiveIndexChanged = { index ->
                updateHeroForIndex(index)
            }
            onEscapeUp = {
                val target = FocusRouter.getLastTopBarFocus()?.takeIf { it.isShown && it.isFocusable }
                    ?: FocusRouter.findFirstFocusable(topBarContainer)
                target?.requestFocus()
            }
        }
        mainContent.addView(linearShelf)

        // Balanced lower breathing room raises the apps row gracefully off the bottom edge.
        bottomSpacerView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                if (wide) 0.56f else 0.44f
            )
        }
        mainContent.addView(bottomSpacerView)
        rootFrame.addView(mainContent, matchParent())

        // Layer 4: Floating reorder bar shown only while rearranging tiles.
        reorderBarSlot = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        rootFrame.addView(
            reorderBarSlot,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = sm.safeBottomPaddingPx + sm.itemGapPx
            }
        )

        // Layer 5: Modal overlays (Quick Settings, Voice Search, Top Menu, Tile Menu, App Library, Screensaver).
        overlaySlot = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        rootFrame.addView(overlaySlot, matchParent())
    }

    // Applies safe screen-edge + system-bar inset margins dynamically so nothing hides under overscan.
    private fun applyContentInsets() {
        val sm = LauncherMetrics.computeScreenMetrics(this)
        val baseH = sm.safeHorizontalPaddingPx
        val baseTop = sm.safeTopPaddingPx
        val baseBottom = sm.safeBottomPaddingPx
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

    // Builds the minimal top bar once per layout mode and updates network badge in-place thereafter.
    private fun renderTopBar(forceRebuild: Boolean = false) {
        val sm = LauncherMetrics.computeScreenMetrics(this)
        val wide = sm.isWide
        if (!forceRebuild && topBarBuiltWide == wide && topBarContainer.childCount > 0) {
            updateNetworkPillInPlace()
            return
        }
        topBarBuiltWide = wide
        topBarContainer.removeAllViews()

        // Left: Crisp bold Time with icon-accented Weekday & Date neatly underneath.
        val clockCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = sm.itemGapPx
            }
        }
        val tvClock = UiHelpers.label(
            this,
            "",
            sm.clockTextSizeSp,
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = true,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            letterSpacing = -0.02f
        }
        val dateIconPx = (sm.dateTextSizeSp * sm.density * 1.05f).toInt().coerceAtLeast(UiHelpers.dp(this, 14))
        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(this@MainActivity, 2), (sm.dateTextSizeSp * 0.25f).toInt(), 0, 0)
        }
        dateRow.addView(
            UiHelpers.iconPx(this, R.drawable.ic_clock, dateIconPx, UiHelpers.COLOR_TEXT_SECONDARY),
            LinearLayout.LayoutParams(dateIconPx, dateIconPx).apply {
                marginEnd = UiHelpers.dp(this@MainActivity, 6)
            }
        )
        val tvDate = UiHelpers.label(
            this,
            "",
            sm.dateTextSizeSp,
            UiHelpers.COLOR_TEXT_SECONDARY,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        dateRow.addView(tvDate)
        clockTextView = tvClock
        dateTextView = tvDate
        clockCol.addView(tvClock)
        clockCol.addView(dateRow)
        topBarContainer.addView(clockCol)
        updateClockText()

        // Right: Status pills and quick settings.
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, UiHelpers.dp(this@MainActivity, 4), 0, 0)
        }
        val gap = (sm.pillHeightPx * 0.18f).toInt().coerceIn(UiHelpers.dp(this, 6), UiHelpers.dp(this, 12))

        // Voice Search button: dynamic pill on wide/TV, dynamic circle on mobile.
        actions.addView(
            if (wide) {
                UiHelpers.dynamicPillButton(
                    this,
                    R.drawable.ic_search,
                    getString(R.string.label_search),
                    sm.pillHeightPx,
                    sm.pillIconSizePx,
                    sm.pillTextSizeSp,
                    contentDescription = getString(R.string.cd_voice_search)
                ) {
                    openOverlay(ActiveOverlay.VOICE_SEARCH)
                }
            } else {
                UiHelpers.dynamicCircleIconButton(
                    this,
                    R.drawable.ic_search,
                    getString(R.string.cd_voice_search),
                    sm.pillHeightPx
                ) {
                    openOverlay(ActiveOverlay.VOICE_SEARCH)
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                marginEnd = gap
            }
        )

        // TV Inputs switcher button: dynamic pill on wide/TV, dynamic circle on mobile.
        actions.addView(
            if (wide) {
                UiHelpers.dynamicPillButton(
                    this,
                    R.drawable.ic_inputs,
                    getString(R.string.label_inputs),
                    sm.pillHeightPx,
                    sm.pillIconSizePx,
                    sm.pillTextSizeSp
                ) {
                    if (!appRepo.openTvInputs()) {
                        Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                UiHelpers.dynamicCircleIconButton(
                    this,
                    R.drawable.ic_inputs,
                    getString(R.string.label_inputs),
                    sm.pillHeightPx
                ) {
                    if (!appRepo.openTvInputs()) {
                        Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                marginEnd = gap
            }
        )

        val netBtn = if (wide) {
            UiHelpers.dynamicPillButton(
                this,
                R.drawable.ic_wifi,
                getString(R.string.label_wifi_connected),
                sm.pillHeightPx,
                sm.pillIconSizePx,
                sm.pillTextSizeSp,
                contentDescription = getString(R.string.cd_wifi)
            ) {
                appRepo.openWifiSettings()
            }
        } else {
            UiHelpers.dynamicCircleIconButton(
                this,
                R.drawable.ic_wifi,
                getString(R.string.cd_wifi),
                sm.pillHeightPx
            ) {
                appRepo.openWifiSettings()
            }
        }
        networkButtonView = netBtn
        networkIconView = (0 until netBtn.childCount).firstNotNullOfOrNull { netBtn.getChildAt(it) as? ImageView }
        networkLabelView = (0 until netBtn.childCount).firstNotNullOfOrNull { netBtn.getChildAt(it) as? TextView }
        actions.addView(
            netBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                marginEnd = gap
            }
        )
        updateNetworkPillInPlace()

        // Settings gear icon button: honors user's Compact Gear Menu preference vs direct Quick Settings drawer.
        actions.addView(
            UiHelpers.dynamicCircleIconButton(
                this,
                R.drawable.ic_settings,
                getString(R.string.cd_settings),
                sm.pillHeightPx
            ) {
                openOverlay(if (prefs.compactTopMenu) ActiveOverlay.TOP_MENU else ActiveOverlay.QUICK_SETTINGS)
            }
        )
        // Track last focused top bar button for seamless escape/return navigation.
        for (i in 0 until actions.childCount) {
            val child = actions.getChildAt(i)
            val prev = child.onFocusChangeListener
            child.setOnFocusChangeListener { v, hasFocus ->
                prev?.onFocusChange(v, hasFocus)
                if (hasFocus) FocusRouter.recordTopBarFocus(v)
            }
        }

        topBarContainer.addView(actions)
    }

    // Mutates top-bar network icon, tint, and label in-place without destroying views or dropping focus.
    private fun updateNetworkPillInPlace() {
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
        val baseLabel = when {
            networkStatus.isEthernet -> getString(R.string.label_ethernet_connected)
            networkStatus.isWifi -> getString(R.string.label_wifi_connected)
            else -> getString(R.string.label_offline)
        }
        val netLabel = if (networkStatus.isConnected && networkStatus.isVpnActive) {
            "$baseLabel • VPN"
        } else {
            baseLabel
        }
        networkIconView?.apply {
            setImageResource(netIcon)
            imageTintList = ColorStateList.valueOf(netTint)
        }
        networkLabelView?.text = netLabel
        networkButtonView?.contentDescription = netLabel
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

    // Discovers installed apps asynchronously and updates the carousel only when app metadata changed.
    private fun refreshApps() {
        appRepo.loadInstalledApps { apps ->
            if (isFinishing || isDestroyed) return@loadInstalledApps
            val firstLoad = !hasLoadedApps
            hasLoadedApps = true
            val changed = firstLoad ||
                apps.size != installedApps.size ||
                apps.zip(installedApps).any { (a, b) ->
                    a.packageName != b.packageName ||
                        a.label != b.label ||
                        a.isLeanback != b.isLeanback ||
                        a.ambientColor != b.ambientColor ||
                        (a.bannerDrawable != null) != (b.bannerDrawable != null)
                }
            installedApps = apps
            if (changed) {
                renderShelfApps()
                if (activeOverlay == ActiveOverlay.APP_LIBRARY) {
                    renderOverlay(isRefresh = true)
                }
            }
        }
    }

    // Returns visible installed apps sorted by user reorder preference, then alphabetically.
    private fun visibleOrderedApps(): List<TvAppInfo> {
        val visible = installedApps.filterNot { prefs.hiddenPackages.contains(it.packageName) }
        val orderMap = prefs.appOrder.withIndex().associate { (i, pkg) -> pkg to i }
        return visible.sortedWith(compareBy({ orderMap[it.packageName] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
    }

    private fun buildTargetEntries(): List<ShelfEntry> {
        val ordered = visibleOrderedApps()
        val entries = mutableListOf<ShelfEntry>()
        for (app in ordered) entries.add(ShelfEntry.App(app))
        if (prefs.showLibraryTile) entries.add(ShelfEntry.Library)
        return entries
    }

    private fun entriesMatchCurrentShelf(target: List<ShelfEntry>): Boolean {
        if (target.size != shelfEntries.size || target.size != linearShelf.childCount) return false
        return target.zip(shelfEntries).all { (a, b) ->
            when {
                a is ShelfEntry.Library && b is ShelfEntry.Library -> true
                a is ShelfEntry.App && b is ShelfEntry.App -> a.info.packageName == b.info.packageName &&
                    a.info.label == b.info.label &&
                    a.info.ambientColor == b.info.ambientColor &&
                    (a.info.bannerDrawable != null) == (b.info.bannerDrawable != null)
                else -> false
            }
        }
    }

    // Populates the single-row 5-slot LinearShelfView cleanly with FocusGlowTileViews.
    private fun renderShelfApps(precomputedEntries: List<ShelfEntry>? = null) {
        val prevIdx = linearShelf.activeIndex
        val entries = precomputedEntries ?: buildTargetEntries()
        shelfEntries = entries

        updateShelfMetrics()
        linearShelf.removeAllViews()
        for (entry in entries) {
            val tile = when (entry) {
                is ShelfEntry.App -> buildAppTile(entry.info)
                is ShelfEntry.Library -> buildLibraryTile()
            }
            linearShelf.addView(tile)
        }

        updateShelfMetrics()
        if (entries.isNotEmpty()) {
            val reorderIdx = reorderingPackage?.let { pkg ->
                entries.indexOfFirst { it is ShelfEntry.App && it.info.packageName == pkg }
            }?.takeIf { it >= 0 }
            val restored = (reorderIdx ?: prevIdx).coerceIn(0, entries.lastIndex)
            val shouldFocus = activeOverlay == ActiveOverlay.NONE &&
                !topBarContainer.hasFocus() &&
                !reorderBarSlot.hasFocus()
            linearShelf.moveToIndex(restored, animate = false, transferFocus = shouldFocus)
            updateHeroForIndex(restored)
        } else if (hasLoadedApps) {
            heroTitleText.text = getString(R.string.label_empty_home)
            shelfDotIndicator.updateState(0, 0, prefs.theme.accentColor, animate = false)
        }
    }

    // Recomputes proportional single-row dimensions from live container width and dynamic shelf height.
    private fun updateShelfMetrics() {
        val sm = LauncherMetrics.computeScreenMetrics(this)
        val rowW = if (lastRowWidthPx > 0) {
            lastRowWidthPx
        } else {
            resources.displayMetrics.widthPixels - (sm.safeHorizontalPaddingPx * 2)
        }
        val layout = LauncherMetrics.computeRowLayout(
            context = this,
            rowWidthPx = rowW,
            preferredSlots = prefs.visibleSlots,
            isWideScreen = isWideScreen(),
            availableHeightPx = sm.shelfHeightPx
        )
        linearShelf.updateLayout(layout)
    }

    // Updates theme, focus style, and ambient glow on live shelf tiles in-place with zero flicker.
    private fun reconfigureShelfTilesInPlace() {
        for (i in 0 until linearShelf.childCount) {
            val tile = linearShelf.getChildAt(i) as? FocusGlowTileView ?: continue
            val entry = shelfEntries.getOrNull(i) ?: continue
            val color = when (entry) {
                is ShelfEntry.App -> entry.info.ambientColor
                is ShelfEntry.Library -> prefs.theme.accentColor
            }
            val moving = entry is ShelfEntry.App && reorderingPackage == entry.info.packageName
            tile.configure(prefs, color, moving)
        }
    }

    // Smoothly cross-fades the big hero app title with a micro drift and updates ambient glow.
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

        if (currentHeroTitle != nextTitle) {
            currentHeroTitle = nextTitle
            val shiftPx = UiHelpers.dpF(this, 6f)
            heroTitleText.animate().cancel()
            heroTitleText.animate()
                .alpha(0f)
                .translationY(shiftPx)
                .setDuration(LauncherMetrics.HERO_TEXT_OUT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .withEndAction {
                    heroTitleText.text = currentHeroTitle
                    heroTitleText.translationY = -shiftPx
                    heroTitleText.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(LauncherMetrics.HERO_TEXT_IN_MS)
                        .setInterpolator(LauncherMetrics.GLIDE_EASE)
                        .withLayer()
                        .start()
                }
                .start()
        }
        shelfDotIndicator.updateState(
            count = shelfEntries.size,
            activeIndex = index,
            accentColor = glowColor,
            animate = true
        )
        skyGlowView.animateGlowTo(glowColor)
    }

    // Builds one clean 16:9 rounded tile with intelligent fill:
    //   - TV Leanback banner -> full-bleed edge-to-edge 16:9 rounded crop.
    //   - Standard square icon -> dominant-color ambient gradient fill + centered icon.
    private fun buildAppTile(app: TvAppInfo): FocusGlowTileView {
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
                // Crystal-clear translucent jewel tint allowing wallpaper & ambient glow to shine through cleanly.
                val vibrantEdge = LauncherMetrics.tintWithDominant(prefs.theme.surfaceColor, app.ambientColor, 0.72f, 92)
                val clearCenter = LauncherMetrics.tintWithDominant(prefs.theme.baseColor, app.ambientColor, 0.45f, 28)
                val deepEdge = LauncherMetrics.tintWithDominant(prefs.theme.baseColor, app.ambientColor, 0.50f, 108)
                val intelligentBackdrop = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(vibrantEdge, clearCenter, deepEdge)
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

                // Soft glowing radial bloom directly behind the centered app icon (resized dynamically on size changes).
                val haloSize = (linearShelf.tileHeight.takeIf { it > 0 } ?: UiHelpers.dp(this@MainActivity, 108))
                val iconGlow = View(this@MainActivity).apply {
                    tag = "tile_halo"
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
                    tag = "tile_icon"
                    setImageDrawable(app.iconDrawable)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                addView(iconView, FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER))
            }

            setOnFocusChangeListener { _, hasFocus ->
                val idx = linearShelf.indexOfChild(this)
                if (idx < 0) return@setOnFocusChangeListener
                if (hasFocus) {
                    if (linearShelf.activeIndex != idx) {
                        linearShelf.moveToIndex(idx, animate = true, transferFocus = false)
                    } else {
                        linearShelf.syncGlowStates()
                        updateHeroForIndex(idx)
                    }
                } else {
                    linearShelf.syncGlowStates()
                }
            }

            setOnClickListener {
                val idx = linearShelf.indexOfChild(this)
                if (idx < 0) return@setOnClickListener
                if (reorderingPackage != null) {
                    finishReorder()
                } else if (linearShelf.activeIndex != idx) {
                    linearShelf.moveToIndex(idx, animate = true, transferFocus = false)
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
    private fun buildLibraryTile(): FocusGlowTileView {
        return FocusGlowTileView(this, prefs, prefs.theme.accentColor).apply {
            configure(prefs, prefs.theme.accentColor, false)
            contentDescription = getString(R.string.cd_app_library)
            addView(
                UiHelpers.icon(this@MainActivity, R.drawable.ic_apps, 40, prefs.theme.accentColor),
                FrameLayout.LayoutParams(UiHelpers.dp(this@MainActivity, 40), UiHelpers.dp(this@MainActivity, 40), Gravity.CENTER)
            )
            setOnFocusChangeListener { _, hasFocus ->
                val idx = linearShelf.indexOfChild(this)
                if (idx < 0) return@setOnFocusChangeListener
                if (hasFocus) {
                    if (linearShelf.activeIndex != idx) {
                        linearShelf.moveToIndex(idx, animate = true, transferFocus = false)
                    } else {
                        linearShelf.syncGlowStates()
                        updateHeroForIndex(idx)
                    }
                } else {
                    linearShelf.syncGlowStates()
                }
            }
            setOnClickListener {
                val idx = linearShelf.indexOfChild(this)
                if (idx < 0) return@setOnClickListener
                if (linearShelf.activeIndex != idx) {
                    linearShelf.moveToIndex(idx, animate = true, transferFocus = false)
                } else {
                    openOverlay(ActiveOverlay.APP_LIBRARY)
                }
            }
        }
    }

    // Shows or hides the floating reorder control bar without recreating it while shifting tiles.
    private fun renderReorderBar() {
        val pkg = reorderingPackage
        if (pkg == null) {
            renderedReorderPkg = null
            reorderBarSlot.removeAllViews()
            return
        }
        if (renderedReorderPkg == pkg && reorderBarSlot.childCount > 0) return
        val app = installedApps.firstOrNull { it.packageName == pkg } ?: return
        renderedReorderPkg = pkg
        reorderBarSlot.removeAllViews()
        val bar = OverlayBuilders.buildReorderBar(
            this,
            appLabel = app.label,
            onMove = { dx, _ -> shiftReorderedTile(pkg, dx) },
            onDone = { finishReorder() },
            onCancel = { cancelReorder() }
        ).apply {
            alpha = 0f
            translationY = UiHelpers.dpF(this@MainActivity, 14f)
            animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
        reorderBarSlot.addView(bar)
    }

    // Enters tile reorder mode storing original order for one-tap cancel.
    private fun startReorder(pkg: String) {
        preReorderOrder = prefs.appOrder
        reorderingPackage = pkg
        closeOverlay(animate = false)
        reconfigureShelfTilesInPlace()
        val targetIdx = shelfEntries.indexOfFirst { it is ShelfEntry.App && it.info.packageName == pkg }
        if (targetIdx >= 0) {
            linearShelf.moveToIndex(targetIdx, animate = true, transferFocus = true)
        }
        renderReorderBar()
    }

    // Shifts a tile left/right inside the linear carousel in-place without destroying views or reorder-bar focus.
    private fun shiftReorderedTile(pkg: String, dx: Int) {
        if (dx == 0) return
        val visibleOrder = visibleOrderedApps().map { it.packageName }.toMutableList()
        val idx = visibleOrder.indexOf(pkg)
        if (idx == -1) return
        val target = (idx + dx).coerceIn(0, visibleOrder.lastIndex)
        if (target == idx) return

        val movedPkg = visibleOrder.removeAt(idx)
        visibleOrder.add(target, movedPkg)

        // Update live shelfEntries + move child View in-place BEFORE updating prefsRepo so listener sees zero diff.
        val mutableEntries = shelfEntries.toMutableList()
        if (idx in mutableEntries.indices && target in mutableEntries.indices) {
            val entry = mutableEntries.removeAt(idx)
            mutableEntries.add(target, entry)
            shelfEntries = mutableEntries
            val keepShelfFocus = !reorderBarSlot.hasFocus()
            linearShelf.moveChildView(idx, target, transferFocus = keepShelfFocus)
            updateHeroForIndex(target)
        }

        val hiddenTail = prefs.appOrder.filter { prefs.hiddenPackages.contains(it) }
        prefsRepo.update { it.copy(appOrder = visibleOrder + hiddenTail) }
    }

    // Saves the reordered row and exits reorder mode.
    private fun finishReorder() {
        reorderingPackage = null
        renderReorderBar()
        reconfigureShelfTilesInPlace()
        linearShelf.post {
            val active = linearShelf.getActiveChild()
            if (active != null && !active.hasFocus()) active.requestFocus()
        }
    }

    // Restores the pre-reorder order and exits reorder mode cleanly even if no movement occurred.
    private fun cancelReorder() {
        val original = preReorderOrder
        reorderingPackage = null
        renderReorderBar()
        val orderChanged = prefs.appOrder != original
        if (orderChanged) {
            prefsRepo.update { it.copy(appOrder = original) }
        }
        reconfigureShelfTilesInPlace()
        linearShelf.post {
            val active = linearShelf.getActiveChild()
            if (active != null && !active.hasFocus()) active.requestFocus()
        }
    }

    // Opens the requested overlay panel cleanly and routes focus inside.
    private fun openOverlay(overlay: ActiveOverlay) {
        isOverlayClosing = false
        overlaySlot.animate().cancel()
        overlaySlot.alpha = 1f
        overlaySlot.translationY = 0f
        if (activeOverlay != overlay) {
            voiceController?.release()
            voiceController = null
            quickSettingsHandle = null
            appLibraryHandle = null
            screensaverClockRef = null
        }
        activeOverlay = overlay
        linearShelf.setPaused(true)
        renderOverlay(isRefresh = false)
        when (overlay) {
            ActiveOverlay.SCREENSAVER -> {
                mainHandler.removeCallbacks(screensaverTicker)
                mainHandler.post(screensaverTicker)
            }
            ActiveOverlay.VOICE_SEARCH -> {
                mainHandler.removeCallbacks(screensaverTicker)
                voiceController?.focusMic()
                if (pendingAutoListen) {
                    pendingAutoListen = false
                    overlaySlot.post { toggleVoiceListening() }
                }
            }
            else -> {
                mainHandler.removeCallbacks(screensaverTicker)
                overlaySlot.post {
                    val target = FocusRouter.findFirstFocusable(overlaySlot)
                    target?.requestFocus()
                }
            }
        }
    }

    // Smoothly fades/dismisses the active overlay before tearing down views and restoring hero focus.
    private fun closeOverlay(animate: Boolean = true) {
        if (activeOverlay == ActiveOverlay.NONE) return
        if (animate && isOverlayClosing) return
        stopVoiceListening(destroy = true)

        val finishClose = {
            voiceController?.release()
            voiceController = null
            quickSettingsHandle = null
            appLibraryHandle = null
            activeOverlay = ActiveOverlay.NONE
            isOverlayClosing = false
            screensaverClockRef = null
            mainHandler.removeCallbacks(screensaverTicker)
            overlaySlot.animate().cancel()
            overlaySlot.removeAllViews()
            overlaySlot.alpha = 1f
            overlaySlot.translationY = 0f
            linearShelf.setPaused(false)
            if (!topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
                linearShelf.post {
                    if (activeOverlay == ActiveOverlay.NONE && !topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
                        linearShelf.getActiveChild()?.requestFocus()
                    }
                }
            }
        }

        if (!animate || overlaySlot.childCount == 0) {
            finishClose()
            return
        }

        isOverlayClosing = true
        val exitChild = overlaySlot.getChildAt(0)
        if (activeOverlay == ActiveOverlay.QUICK_SETTINGS && exitChild != null) {
            val panelView = (exitChild as? android.view.ViewGroup)?.getChildAt(0)
            exitChild.animate()
                .alpha(0f)
                .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
            if (panelView != null) {
                panelView.animate()
                    .translationX((panelView.width + UiHelpers.dp(this, 24)).toFloat())
                    .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withLayer()
                    .withEndAction { finishClose() }
                    .start()
                return
            }
        }

        overlaySlot.animate()
            .alpha(0f)
            .translationY(UiHelpers.dpF(this, 8f))
            .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
            .setInterpolator(LauncherMetrics.GLIDE_EASE)
            .withLayer()
            .withEndAction { finishClose() }
            .start()
    }

    // Updates live pairing info inside open TOP_MENU in-place without recreating the menu views.
    private fun updateTopMenuPairingInPlace(info: TvRemoteBridge.PairingInfo?) {
        if (info == null) return
        val badge = overlaySlot.findViewWithTag<TextView>("top_menu_pairing_badge") ?: return
        val ip = info.ip.takeIf { it != "0.0.0.0" } ?: getString(R.string.label_offline)
        badge.text = "${getString(R.string.label_ip)}: $ip  •  ${info.wifiPort}\n${getString(R.string.label_pin)}: ${info.pairCode}"
    }

    // Builds and displays the active modal overlay (preserving scroll & focus when refreshing in-place).
    private fun renderOverlay(isRefresh: Boolean = false) {
        val savedScrollY = if (isRefresh && activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
            quickSettingsHandle?.scrollView?.scrollY ?: 0
        } else 0
        val savedFocusTag = if (isRefresh && activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
            overlaySlot.findFocus()?.tag as? String
        } else null

        if (activeOverlay != ActiveOverlay.QUICK_SETTINGS) quickSettingsHandle = null
        if (activeOverlay != ActiveOverlay.APP_LIBRARY) appLibraryHandle = null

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
                val handle = SettingsPanelBuilder.build(
                    this,
                    prefs = prefs,
                    networkStatus = networkStatus,
                    pairingInfo = pairingInfo,
                    isWideScreen = isWideScreen(),
                    animateEnter = !isRefresh,
                    restoreScrollY = savedScrollY,
                    callbacks = SettingsPanelBuilder.Callbacks(
                        onClose = { closeOverlay(animate = false) },
                        onUpdatePrefs = { transform -> prefsRepo.update(transform) },
                        onPreviewSkyIntensity = { intensity ->
                            skyGlowView.configure(prefs.theme.baseColor, prefs.ambientGlowEnabled, intensity)
                        },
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
                        },
                        onOpenTvInputs = {
                            if (!appRepo.openTvInputs()) {
                                Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenWifiSettings = { appRepo.openWifiSettings() },
                        onOpenDisplaySettings = { appRepo.openDisplaySettings() },
                        onOpenSoundSettings = { appRepo.openSoundSettings() },
                        onOpenBluetoothSettings = { appRepo.openBluetoothSettings() },
                        onOpenManageApps = { appRepo.openManageAppsSettings() },
                        onOpenAppLibrary = { openOverlay(ActiveOverlay.APP_LIBRARY) },
                        onOpenDateSettings = { appRepo.openDateSettings() }
                    )
                )
                quickSettingsHandle = handle
                overlaySlot.addView(handle.root, matchParent())
                if (savedFocusTag != null) {
                    handle.root.post {
                        handle.root.findViewWithTag<View>(savedFocusTag)?.requestFocus()
                    }
                }
            }

            ActiveOverlay.APP_LIBRARY -> {
                val handle = OverlayBuilders.buildAppLibrary(
                    this,
                    allApps = installedApps,
                    prefs = prefs,
                    isWideScreen = isWideScreen(),
                    onDismiss = { closeOverlay() },
                    onLaunchApp = { app ->
                        closeOverlay(animate = false)
                        appRepo.launchApp(app)
                    },
                    onRestoreHidden = { pkg ->
                        prefsRepo.update { it.copy(hiddenPackages = it.hiddenPackages - pkg) }
                    }
                )
                appLibraryHandle = handle
                overlaySlot.addView(handle.root, matchParent())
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

            ActiveOverlay.VOICE_SEARCH -> {
                val controller = VoiceSearchOverlayBuilder.build(
                    this,
                    allApps = installedApps,
                    prefs = prefs,
                    callbacks = VoiceSearchOverlayBuilder.Callbacks(
                        onDismiss = { closeOverlay() },
                        onToggleMic = { toggleVoiceListening() },
                        onLaunchApp = { app ->
                            closeOverlay(animate = false)
                            appRepo.launchApp(app)
                        },
                        onSearchMedia = { query ->
                            if (appRepo.openMediaSearch(query)) {
                                closeOverlay()
                            } else {
                                Toast.makeText(
                                    this,
                                    getString(R.string.label_no_search_handler, query),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onSearchDevice = { query ->
                            if (appRepo.openContentSearch(query)) {
                                closeOverlay()
                            } else {
                                Toast.makeText(
                                    this,
                                    getString(R.string.label_no_search_handler, query),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onOpenInputs = {
                            if (!appRepo.openTvInputs()) {
                                Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenSettings = { openOverlay(ActiveOverlay.QUICK_SETTINGS) }
                    )
                )
                voiceController = controller
                overlaySlot.addView(controller.root, matchParent())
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

    // Toggles microphone voice capture, checking availability and runtime permission safely.
    private fun toggleVoiceListening() {
        if (isVoiceListening) {
            stopVoiceListening(destroy = false)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceController?.setListening(false, getString(R.string.label_voice_unavailable))
            voiceController?.setStatus(getString(R.string.label_voice_unavailable), isError = true)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            voiceController?.setStatus(getString(R.string.label_voice_permission_needed))
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqRecordAudio)
            return
        }
        startSpeechRecognition()
    }

    // Starts Android SpeechRecognizer streaming RMS levels and partial text into the search overlay.
    private fun startSpeechRecognition() {
        try {
            val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                speechRecognizer = it
                it.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isVoiceListening = true
                        voiceController?.setListening(true, getString(R.string.label_voice_listening))
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {
                        voiceController?.setRmsDb(rmsdB)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        voiceController?.setStatus(getString(R.string.label_voice_processing))
                    }

                    override fun onError(error: Int) {
                        isVoiceListening = false
                        val msgRes = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            R.string.label_voice_no_match
                        } else {
                            R.string.label_voice_ready
                        }
                        voiceController?.setListening(false, getString(msgRes))
                    }

                    override fun onResults(results: Bundle?) {
                        isVoiceListening = false
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        voiceController?.setListening(false, getString(R.string.label_voice_ready))
                        if (text.isNotEmpty()) {
                            voiceController?.setQuery(text)
                            val exactApp = installedApps.firstOrNull { it.label.equals(text, ignoreCase = true) }
                            if (exactApp != null) {
                                closeOverlay()
                                appRepo.launchApp(exactApp)
                            }
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            voiceController?.setQuery(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            isVoiceListening = true
            voiceController?.setListening(true, getString(R.string.label_voice_listening))
            recognizer.startListening(intent)
        } catch (_: Throwable) {
            isVoiceListening = false
            voiceController?.setListening(false, getString(R.string.label_voice_unavailable))
            voiceController?.setStatus(getString(R.string.label_voice_unavailable), isError = true)
        }
    }

    // Stops active voice recognition cleanly and optionally releases the SpeechRecognizer instance.
    private fun stopVoiceListening(destroy: Boolean) {
        isVoiceListening = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            if (destroy) {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        } catch (_: Throwable) {
            if (destroy) speechRecognizer = null
        }
        voiceController?.setListening(false, getString(R.string.label_voice_ready))
    }

    // Resumes voice capture immediately once the user grants microphone permission.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqRecordAudio) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (activeOverlay == ActiveOverlay.VOICE_SEARCH) {
                    startSpeechRecognition()
                }
            } else {
                voiceController?.setStatus(getString(R.string.label_voice_permission_needed), isError = true)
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

    // Resets idle timer on screen touches (mobile / touchscreen TVs).
    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        resetIdleTimer()
        return super.dispatchTouchEvent(ev)
    }

    // Handles TV remote Back, Menu, D-Pad routing via FocusRouter, and Reorder mode.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        resetIdleTimer()

        // 1. Screensaver wakes on any remote key press (DPAD / OK / Back / Menu).
        if (activeOverlay == ActiveOverlay.SCREENSAVER) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                closeOverlay()
            }
            return true
        }

        // 2. Back button handling (highest priority)
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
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

        // 3. Remote Search / Voice Assist hardware key launches Voice Search directly
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_SEARCH || event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST)
        ) {
            if (activeOverlay != ActiveOverlay.VOICE_SEARCH) {
                pendingAutoListen = true
                openOverlay(ActiveOverlay.VOICE_SEARCH)
            } else {
                toggleVoiceListening()
            }
            return true
        }

        // 4. Menu button toggles Quick Settings or tile context menu
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (activeOverlay == ActiveOverlay.NONE) {
                val active = shelfEntries.getOrNull(linearShelf.activeIndex)
                if (active is ShelfEntry.App) {
                    selectedTileApp = active.info
                    openOverlay(ActiveOverlay.TILE_MENU)
                } else {
                    openOverlay(if (prefs.compactTopMenu) ActiveOverlay.TOP_MENU else ActiveOverlay.QUICK_SETTINGS)
                }
            } else {
                closeOverlay()
            }
            return true
        }

        // 5. Modal Overlay Open: Delegate to FocusRouter to trap navigation inside the open overlay
        if (activeOverlay != ActiveOverlay.NONE) {
            if (FocusRouter.handleOverlayKeyEvent(event, overlaySlot)) {
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 6. Reorder mode: D-Pad Left/Right on shelf moves tile; Down enters bar, Up returns to shelf
        if (event.action == KeyEvent.ACTION_DOWN) {
            val pkg = reorderingPackage
            if (pkg != null) {
                if (reorderBarSlot.hasFocus()) {
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        linearShelf.getActiveChild()?.requestFocus()
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        shiftReorderedTile(pkg, -1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        shiftReorderedTile(pkg, 1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        FocusRouter.findFirstFocusable(reorderBarSlot)?.requestFocus()
                        return true
                    }
                }
            }

            // 7. Down key from Top Bar drops focus into active carousel hero cell
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && topBarContainer.hasFocus()) {
                linearShelf.getActiveChild()?.requestFocus()
                return true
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
