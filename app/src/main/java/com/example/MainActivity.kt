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
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import com.example.data.NotificationFeedService
import com.example.data.WallpaperRepository
import com.example.model.ActiveOverlay
import com.example.model.LauncherPreferences
import com.example.model.NetworkStatus
import com.example.model.TvAppInfo
import com.example.ui.FocusGlowTileView
import com.example.ui.FocusRouter
import com.example.ui.KiteWifiView
import com.example.ui.LauncherMetrics
import com.example.ui.LinearShelfView
import com.example.ui.NotificationBellView
import com.example.ui.NotificationPanelBuilder
import com.example.ui.OverlayBuilders
import com.example.ui.RollingClockView
import com.example.ui.SettingsPanelBuilder
import com.example.ui.ShelfDotIndicatorView
import com.example.ui.SkyGlowView
import com.example.ui.UiHelpers
import com.example.ui.VoiceSearchOverlayBuilder
import com.example.ui.WallpaperAdjusterBuilder
import com.example.ui.WifiPanelBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

class MainActivity : Activity() {

    // Core pure-Kotlin repositories for apps, preferences, wallpapers, and live network status.
    private lateinit var prefsRepo: LauncherPreferencesRepository
    private lateinit var appRepo: AppDiscoveryRepository
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var wallpaperRepo: WallpaperRepository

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

    // Voice Search, Quick Settings, Notifications, Wallpaper Adjuster & App Library handles.
    private var voiceController: VoiceSearchOverlayBuilder.Controller? = null
    private var quickSettingsHandle: SettingsPanelBuilder.Handle? = null
    private var wifiPanelHandle: WifiPanelBuilder.Handle? = null
    private var notificationPanelHandle: NotificationPanelBuilder.Handle? = null
    private var wallpaperAdjustHandle: WallpaperAdjusterBuilder.Handle? = null
    private var appLibraryHandle: OverlayBuilders.AppLibraryHandle? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceListening: Boolean = false
    private var pendingAutoListen: Boolean = false
    private var isOverlayClosing: Boolean = false
    private var currentHeroTitle: String = ""
    private val reqRecordAudio: Int = 4102
    private val reqPickWpSingle: Int = 4103
    private val reqPickWpSlides: Int = 4104

    // Custom wallpaper runtime state (minimal RAM: only active bitmap ref retained).
    private var currentWallpaperBitmap: Bitmap? = null
    private var currentWallpaperFile: String? = null
    private var currentSlideIndex: Int = 0
    private var isActivityPaused: Boolean = false

    // Tabbed drawer navigation + Sleep Timer + Auto RAM Clear runtime state.
    private var pendingDrawerTab: Int = SettingsPanelBuilder.TAB_LAUNCHER
    private var pendingDrawerSubMenu: String? = null
    private var savedDrawerTab: Int = SettingsPanelBuilder.TAB_LAUNCHER
    private var sleepEndElapsedMs: Long = 0L
    private var lastPausedAtMs: Long = 0L
    private var currentNotifications: List<NotificationFeedService.NotifItem> = emptyList()

    // Sealed entry representing an installed app or the trailing App Library tile.
    private sealed class ShelfEntry {
        data class App(val info: TvAppInfo) : ShelfEntry()
        object Library : ShelfEntry()
    }

    // Layered root containers.
    private lateinit var rootFrame: FrameLayout
    private lateinit var wallpaperBackView: ImageView
    private lateinit var wallpaperView: ImageView
    private lateinit var wallpaperDimView: View
    private lateinit var skyGlowView: SkyGlowView
    private lateinit var mainContent: LinearLayout
    private lateinit var studioBackdropView: View
    private lateinit var topHeaderRow: LinearLayout
    private lateinit var topBarContainer: LinearLayout
    private lateinit var heroRowView: LinearLayout
    private lateinit var heroClockCol: LinearLayout
    private lateinit var heroShowcaseWrap: LinearLayout
    private lateinit var heroTitleText: TextView
    private lateinit var shelfDotIndicator: ShelfDotIndicatorView
    private lateinit var linearShelf: LinearShelfView
    private lateinit var bottomSpacerView: View
    private lateinit var reorderBarSlot: FrameLayout
    private lateinit var overlaySlot: FrameLayout

    // Live clock, greeting, sleep badge, kite Wi-Fi & notification bell references updated in-place.
    private var greetingTextView: TextView? = null
    private var rollingClockView: RollingClockView? = null
    private var dateRowView: View? = null
    private var weekdayTextView: TextView? = null
    private var dateTextView: TextView? = null
    private var sleepBadgeView: TextView? = null
    private var kiteWifiView: KiteWifiView? = null
    private var ramPillView: LinearLayout? = null
    private var ramPillIconView: ImageView? = null
    private var ramPillTextView: TextView? = null
    private var notificationBellView: NotificationBellView? = null
    private var customizeBtnView: View? = null
    private var quickSettingsBtnView: View? = null

    // System minute-tick receiver keeps Home clock exact with zero 15s background polling.
    private var isTimeReceiverRegistered: Boolean = false
    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClockText(animate = true)
            updateRamPillInPlace()
            skyGlowView.refreshTimeOfDayIfNeeded()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo, remainingSleepMins())
            }
        }
    }

    // Sleep timer countdown ticker checking remaining minutes cleanly without waking CPU aggressively.
    private val sleepTimerRunnable = object : Runnable {
        override fun run() {
            if (sleepEndElapsedMs <= 0L) return
            val remainingMs = sleepEndElapsedMs - SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) {
                sleepEndElapsedMs = 0L
                updateSleepBadge()
                if (prefs.autoRamClear) performRamBoost(silent = true)
                if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                    quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo, 0)
                }
                openOverlay(ActiveOverlay.SCREENSAVER)
                return
            }
            updateSleepBadge()
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo, remainingSleepMins())
            }
            mainHandler.postDelayed(this, minOf(remainingMs, 30_000L))
        }
    }

    // 5-minute Auto-Idle screensaver timeout.
    private val idleTimeoutMs = 5 * 60 * 1000L
    private val idleRunnable = Runnable {
        if (activeOverlay == ActiveOverlay.NONE && reorderingPackage == null) {
            if (prefs.autoRamClear) performRamBoost(silent = true)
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
        wallpaperRepo = WallpaperRepository(this)
        prefs = prefsRepo.current

        buildBaseLayout()
        setContentView(rootFrame)
        applyThemeAndSky()
        renderTopBar(forceRebuild = true)

        // React smoothly to preference changes without tearing down views unnecessarily.
        prefsRepo.setOnChangeListener { updated ->
            val prev = prefs
            prefs = updated
            val wallpaperChanged = prev.wallpaperMode != updated.wallpaperMode ||
                prev.wallpaperPaths != updated.wallpaperPaths ||
                prev.wallpaperSlideSecs != updated.wallpaperSlideSecs ||
                prev.wallpaperZoom != updated.wallpaperZoom ||
                prev.wallpaperOffsetX != updated.wallpaperOffsetX ||
                prev.wallpaperOffsetY != updated.wallpaperOffsetY ||
                prev.wallpaperDim != updated.wallpaperDim
            val themeOrGlowChanged = prev.theme != updated.theme ||
                prev.ambientGlowEnabled != updated.ambientGlowEnabled ||
                prev.skyIntensity != updated.skyIntensity ||
                wallpaperChanged
            val focusStyleChanged = prev.focusStyle != updated.focusStyle
            val structureChanged = prev.appOrder != updated.appOrder ||
                prev.hiddenPackages != updated.hiddenPackages ||
                prev.showLibraryTile != updated.showLibraryTile

            if (themeOrGlowChanged) applyThemeAndSky()
            if (prev.use24HourClock != updated.use24HourClock ||
                prev.showGreeting != updated.showGreeting ||
                prev.showAmPm != updated.showAmPm ||
                prev.showDate != updated.showDate
            ) {
                updateClockText(animate = true)
            }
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

            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL) {
                quickSettingsHandle?.updateState(updated, networkStatus, pairingInfo, remainingSleepMins())
            } else if (activeOverlay == ActiveOverlay.WIFI_PANEL) {
                wifiPanelHandle?.updateState(networkStatus, pairingInfo)
            } else if (activeOverlay == ActiveOverlay.APP_LIBRARY && prev.hiddenPackages != updated.hiddenPackages) {
                appLibraryHandle?.updateHiddenPackages?.invoke(updated.hiddenPackages)
            }
            if (themeOrGlowChanged) {
                notificationBellView?.setNotificationCount(currentNotifications.size, updated.theme.accentColor)
            }
        }

        // Keep kite Wi-Fi status and remote pairing IP fresh in-place when connectivity changes.
        networkMonitor.start { status ->
            networkStatus = status
            TvRemoteBridge.refreshNetworkInfo()
            updateNetworkPillInPlace()
            if (activeOverlay == ActiveOverlay.WIFI_PANEL) {
                wifiPanelHandle?.updateState(status, pairingInfo)
            } else if (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL) {
                quickSettingsHandle?.updateState(prefs, status, pairingInfo, remainingSleepMins())
            }
        }

        // Event-driven zero-polling notification listener updating only bell dot & open panel.
        NotificationFeedService.setListener { items ->
            currentNotifications = items
            notificationBellView?.setNotificationCount(items.size, prefs.theme.accentColor)
            if (activeOverlay == ActiveOverlay.NOTIFICATIONS) {
                notificationPanelHandle?.updateItems(items, NotificationFeedService.isAccessGranted(this))
            }
        }

        // Refresh shelf automatically whenever apps are installed or removed.
        appRepo.startObservingPackages { refreshApps() }
        refreshApps()

        // Attach companion Wi-Fi remote bridge (displayed strictly inside Launcher drawer / Top Menu).
        TvRemoteBridge.attach(this) { info ->
            pairingInfo = info
            when (activeOverlay) {
                ActiveOverlay.WIFI_PANEL -> wifiPanelHandle?.updateState(networkStatus, info)
                ActiveOverlay.QUICK_SETTINGS, ActiveOverlay.CUSTOMIZE_PANEL ->
                    quickSettingsHandle?.updateState(prefs, networkStatus, info, remainingSleepMins())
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
        val wide = sm.isWide
        greetingTextView?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.greetingTextSizeSp)
        rollingClockView?.setTextSizeSp(sm.clockTextSizeSp)
        weekdayTextView?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.dateTextSizeSp)
        dateTextView?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (sm.dateTextSizeSp * 0.94f).coerceAtLeast(15f))
        heroTitleText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sm.heroTitleSizeSp)
        applyHeroRowOrientation(wide, sm)
        (linearShelf.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = sm.shelfHeightPx
            linearShelf.layoutParams = lp
        }
        (bottomSpacerView.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = if (wide) 0.56f else 0.44f
            bottomSpacerView.layoutParams = lp
        }
        (reorderBarSlot.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = sm.safeBottomPaddingPx + sm.itemGapPx
            reorderBarSlot.layoutParams = lp
        }
        if (topBarBuiltWide != wide) {
            renderTopBar(forceRebuild = true)
        }
        updateShelfMetrics()
        if (activeOverlay != ActiveOverlay.NONE) {
            renderOverlay(isRefresh = true)
        }
    }

    // Resumes minute-tick listener, shelf glow, slideshow, silent Auto RAM Clear, and restores focus.
    override fun onResume() {
        super.onResume()
        isActivityPaused = false
        resetIdleTimer()
        if (prefs.autoRamClear && lastPausedAtMs > 0L && (SystemClock.elapsedRealtime() - lastPausedAtMs) > 30_000L) {
            performRamBoost(silent = true)
        }
        updateClockText()
        updateRamPillInPlace()
        skyGlowView.refreshTimeOfDayIfNeeded()
        registerTimeReceiver()
        scheduleWallpaperSlideshowIfNeeded()
        val overlayOpen = activeOverlay != ActiveOverlay.NONE
        linearShelf.setPaused(overlayOpen)
        kiteWifiView?.setPaused(overlayOpen)
        notificationBellView?.setPaused(overlayOpen)
        if (sleepEndElapsedMs > 0L) {
            mainHandler.removeCallbacks(sleepTimerRunnable)
            mainHandler.post(sleepTimerRunnable)
        }
        if (activeOverlay == ActiveOverlay.NOTIFICATIONS) {
            notificationPanelHandle?.updateItems(currentNotifications, NotificationFeedService.isAccessGranted(this))
        }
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

    // Pauses clock ticker, slideshow, idle glow, kite swing, bell pulse, and voice recognition while covered.
    override fun onPause() {
        super.onPause()
        isActivityPaused = true
        lastPausedAtMs = SystemClock.elapsedRealtime()
        unregisterTimeReceiver()
        stopVoiceListening(destroy = true)
        linearShelf.setPaused(true)
        kiteWifiView?.setPaused(true)
        notificationBellView?.setPaused(true)
        mainHandler.removeCallbacks(idleRunnable)
        mainHandler.removeCallbacks(screensaverTicker)
        mainHandler.removeCallbacks(sleepTimerRunnable)
        mainHandler.removeCallbacks(wallpaperSlideRunnable)
    }

    // Detaches TvRemoteBridge and releases all observers cleanly on destroy.
    override fun onDestroy() {
        unregisterTimeReceiver()
        stopVoiceListening(destroy = true)
        voiceController?.release()
        voiceController = null
        quickSettingsHandle = null
        notificationPanelHandle = null
        wallpaperAdjustHandle = null
        appLibraryHandle = null
        wallpaperRepo.evictCache()
        NotificationFeedService.setListener(null)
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

        // Layer 1: Wallpaper back-buffer (for smooth cross-fade slides) + live wallpaper view + dim layer.
        wallpaperBackView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        rootFrame.addView(wallpaperBackView, matchParent())

        wallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.cd_wallpaper)
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (prefs.wallpaperMode != LauncherPreferences.WALLPAPER_PRESET && currentWallpaperBitmap != null) {
                    applyWallpaperTransform(v as ImageView, currentWallpaperBitmap, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
                }
            }
        }
        rootFrame.addView(wallpaperView, matchParent())

        wallpaperDimView = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = prefs.wallpaperDim
            visibility = View.GONE
        }
        rootFrame.addView(wallpaperDimView, matchParent())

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

        // Dynamic responsive dimensions computed from screen width, height, and DPI.
        val sm = LauncherMetrics.computeScreenMetrics(this)

        // Top-Left Clock Column: Large Time-based Wishes + Monumental Clock + Date/Sleep badge.
        heroClockCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        val tvGreeting = UiHelpers.label(
            this,
            "",
            sm.greetingTextSizeSp,
            0xEBF0F8FF.toInt(),
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(0, 0, 0, UiHelpers.dp(this@MainActivity, 2))
        }
        val clockView = RollingClockView(this).apply {
            setTextSizeSp(sm.clockTextSizeSp)
        }
        val dateIconPx = (sm.dateTextSizeSp * sm.density * 1.05f).toInt().coerceAtLeast(UiHelpers.dp(this, 16))
        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, UiHelpers.dp(this@MainActivity, 4), 0, 0)
        }
        dateRow.addView(
            UiHelpers.iconPx(this, R.drawable.ic_clock, dateIconPx, UiHelpers.COLOR_TEXT_SECONDARY),
            LinearLayout.LayoutParams(dateIconPx, dateIconPx).apply {
                marginEnd = UiHelpers.dp(this@MainActivity, 8)
                topMargin = UiHelpers.dp(this@MainActivity, 3)
            }
        )
        val weekDateCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        val tvWeekday = UiHelpers.label(
            this,
            "",
            sm.dateTextSizeSp,
            UiHelpers.COLOR_TEXT_PRIMARY,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
        }
        val dateLineRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiHelpers.dp(this@MainActivity, 2), 0, 0)
        }
        val tvDate = UiHelpers.label(
            this,
            "",
            (sm.dateTextSizeSp * 0.94f).coerceAtLeast(15f),
            UiHelpers.COLOR_TEXT_SECONDARY,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
        }
        val tvSleep = UiHelpers.label(
            this,
            "",
            (sm.dateTextSizeSp * 0.84f).coerceIn(12f, 17f),
            UiHelpers.COLOR_OK_GREEN,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            visibility = View.GONE
            setPadding(UiHelpers.dp(this@MainActivity, 10), 0, 0, 0)
        }
        dateLineRow.addView(tvDate)
        dateLineRow.addView(tvSleep)
        weekDateCol.addView(tvWeekday)
        weekDateCol.addView(dateLineRow)
        dateRow.addView(weekDateCol)
        greetingTextView = tvGreeting
        rollingClockView = clockView
        dateRowView = dateRow
        weekdayTextView = tvWeekday
        dateTextView = tvDate
        sleepBadgeView = tvSleep
        heroClockCol.addView(tvGreeting)
        heroClockCol.addView(clockView)
        heroClockCol.addView(dateRow)

        // Top Bar Actions (Right): Search, pill-less Kite Wi-Fi, Notifications Bell, Customize & Quick Settings.
        topBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        // Top Header Row pairs Top-Left Wishes + Clock + Date with Top-Right action pills cleanly.
        topHeaderRow = LinearLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        mainContent.addView(
            topHeaderRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        // Airy breathing room between top header and lower centered hero app title + shelf.
        mainContent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        // Center area aligns the Hero app title + animated dot indicator directly above the apps shelf.
        val heroGapPx = (sm.heroTitleSizeSp * 0.34f * sm.density).toInt().coerceIn(UiHelpers.dp(this, 10), UiHelpers.dp(this, 22))
        heroShowcaseWrap = object : LinearLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val totalW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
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
        heroShowcaseWrap.addView(heroTitleText)
        heroShowcaseWrap.addView(shelfDotIndicator)

        heroRowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            val padH = (sm.safeHorizontalPaddingPx * 0.2f).toInt()
            setPadding(padH, 0, padH, sm.sectionGapPx)
        }
        heroRowView.addView(
            heroShowcaseWrap,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        applyHeroRowOrientation(wide, sm)
        mainContent.addView(heroRowView)
        updateClockText(animate = false)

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

        // Layer 3b: Studio lighting backdrop (soft cool-blue cinema wash + radial key light when panels open).
        val baseVignette = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x62081530, 0x7A040C1E, 0x8F020714.toInt())
        )
        val studioBlueGlow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.84f, 0.24f)
            gradientRadius = resources.displayMetrics.widthPixels.coerceAtLeast(1080) * 0.72f
            colors = intArrayOf(0x3838BDF8, 0x1A1E40AF, 0x00030816)
        }
        studioBackdropView = View(this).apply {
            background = LayerDrawable(arrayOf(baseVignette, studioBlueGlow))
            alpha = 0f
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        rootFrame.addView(studioBackdropView, matchParent())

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

    // Advances custom wallpaper slideshow cleanly with a smooth GPU alpha cross-fade.
    private val wallpaperSlideRunnable = object : Runnable {
        override fun run() {
            if (isActivityPaused || activeOverlay == ActiveOverlay.SCREENSAVER || activeOverlay == ActiveOverlay.WALLPAPER_ADJUST) return
            if (prefs.wallpaperMode != LauncherPreferences.WALLPAPER_SLIDES) return
            val valid = wallpaperRepo.existingValidNames(prefs.wallpaperPaths)
            if (valid.size <= 1) return
            currentSlideIndex = (currentSlideIndex + 1) % valid.size
            val nextFile = valid[currentSlideIndex]
            showCustomWallpaperFile(nextFile, crossFade = true)
            mainHandler.postDelayed(this, (prefs.wallpaperSlideSecs.coerceIn(10, 600) * 1000L))
        }
    }

    private fun scheduleWallpaperSlideshowIfNeeded() {
        mainHandler.removeCallbacks(wallpaperSlideRunnable)
        if (isActivityPaused || prefs.wallpaperMode != LauncherPreferences.WALLPAPER_SLIDES) return
        val valid = wallpaperRepo.existingValidNames(prefs.wallpaperPaths)
        if (valid.size <= 1) return
        mainHandler.postDelayed(wallpaperSlideRunnable, (prefs.wallpaperSlideSecs.coerceIn(10, 600) * 1000L))
    }

    private fun applyWallpaperTransform(
        view: ImageView,
        bmp: Bitmap?,
        zoom: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        if (bmp == null || bmp.isRecycled) return
        WallpaperRepository.applyTransformMatrix(view, bmp.width, bmp.height, view.width, view.height, zoom, offsetX, offsetY)
    }

    private fun showCustomWallpaperFile(fileName: String, crossFade: Boolean) {
        val reqW = resources.displayMetrics.widthPixels.coerceAtLeast(640)
        val reqH = resources.displayMetrics.heightPixels.coerceAtLeast(360)
        val prevBmp = currentWallpaperBitmap
        if (currentWallpaperFile == fileName && prevBmp != null && !prevBmp.isRecycled) {
            wallpaperView.visibility = View.VISIBLE
            wallpaperView.setImageBitmap(prevBmp)
            applyWallpaperTransform(wallpaperView, prevBmp, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
            return
        }
        wallpaperRepo.loadAsync(fileName, reqW, reqH) { bmp ->
            if (isFinishing || isDestroyed || bmp == null) return@loadAsync
            if (prefs.wallpaperMode == LauncherPreferences.WALLPAPER_PRESET) return@loadAsync
            if (crossFade && prevBmp != null && !prevBmp.isRecycled) {
                wallpaperBackView.setImageBitmap(prevBmp)
                wallpaperBackView.visibility = View.VISIBLE
                applyWallpaperTransform(wallpaperBackView, prevBmp, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
                wallpaperView.alpha = 0f
                wallpaperView.setImageBitmap(bmp)
                wallpaperView.visibility = View.VISIBLE
                applyWallpaperTransform(wallpaperView, bmp, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
                wallpaperView.animate()
                    .alpha(1f)
                    .setDuration(680L)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withEndAction {
                        wallpaperBackView.setImageDrawable(null)
                        wallpaperBackView.visibility = View.GONE
                    }
                    .start()
            } else {
                wallpaperBackView.setImageDrawable(null)
                wallpaperBackView.visibility = View.GONE
                wallpaperView.alpha = 1f
                wallpaperView.setImageBitmap(bmp)
                wallpaperView.visibility = View.VISIBLE
                applyWallpaperTransform(wallpaperView, bmp, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
            }
            currentWallpaperBitmap = bmp
            currentWallpaperFile = fileName
        }
    }

    // Updates XML vector wallpaper or custom single/slideshow wallpaper + dim overlay + SkyGlowView.
    private fun applyThemeAndSky() {
        val theme = prefs.theme
        val validCustom = if (prefs.wallpaperMode != LauncherPreferences.WALLPAPER_PRESET) {
            wallpaperRepo.existingValidNames(prefs.wallpaperPaths)
        } else {
            emptyList()
        }
        if (validCustom.isNotEmpty()) {
            wallpaperDimView.visibility = View.VISIBLE
            wallpaperDimView.alpha = prefs.wallpaperDim.coerceIn(0f, 0.75f)
            currentSlideIndex = currentSlideIndex.coerceIn(0, validCustom.lastIndex)
            val targetFile = if (prefs.wallpaperMode == LauncherPreferences.WALLPAPER_SLIDES) {
                validCustom[currentSlideIndex]
            } else {
                validCustom.first()
            }
            showCustomWallpaperFile(targetFile, crossFade = false)
            scheduleWallpaperSlideshowIfNeeded()
        } else {
            mainHandler.removeCallbacks(wallpaperSlideRunnable)
            currentWallpaperFile = null
            currentWallpaperBitmap = null
            wallpaperBackView.setImageDrawable(null)
            wallpaperBackView.visibility = View.GONE
            val dimAlpha = prefs.wallpaperDim.coerceIn(0f, 0.75f)
            wallpaperDimView.alpha = dimAlpha
            wallpaperDimView.visibility = if (dimAlpha > 0.01f && theme != com.example.model.LauncherTheme.OLED_DARK) View.VISIBLE else View.GONE
            wallpaperView.alpha = 1f
            wallpaperView.scaleType = ImageView.ScaleType.FIT_XY
            if (theme.gradientColors.size >= 2 && theme != com.example.model.LauncherTheme.OLED_DARK) {
                wallpaperView.visibility = View.VISIBLE
                wallpaperView.setImageDrawable(
                    UiHelpers.multiGradientBackground(this, theme.gradientColors, randomSeed = prefs.themePatternSeed)
                )
            } else {
                wallpaperView.setImageDrawable(null)
                wallpaperView.visibility = View.GONE
            }
            rootFrame.setBackgroundColor(theme.baseColor)
        }
        skyGlowView.configure(theme.baseColor, prefs.ambientGlowEnabled, prefs.skyIntensity)
        skyGlowView.animateGlowTo(theme.accentColor)
    }

    // Opens Android's zero-permission document picker for single photo or multiple slideshow photos.
    private fun launchWallpaperPicker(multiple: Boolean) {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, if (multiple) reqPickWpSlides else reqPickWpSingle)
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.label_wp_import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode != reqPickWpSingle && requestCode != reqPickWpSlides) return

        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        if (uris.isEmpty()) return

        val isSingle = requestCode == reqPickWpSingle
        wallpaperRepo.importImages(
            uris = uris,
            existing = if (isSingle) prefs.wallpaperPaths else wallpaperRepo.existingValidNames(prefs.wallpaperPaths),
            replaceAll = isSingle
        ) { savedNames, added ->
            if (isFinishing || isDestroyed) return@importImages
            if (added <= 0) {
                Toast.makeText(this, R.string.label_wp_import_failed, Toast.LENGTH_SHORT).show()
                return@importImages
            }
            currentSlideIndex = 0
            prefsRepo.update { p ->
                p.copy(
                    wallpaperMode = if (isSingle || savedNames.size == 1) LauncherPreferences.WALLPAPER_SINGLE else LauncherPreferences.WALLPAPER_SLIDES,
                    wallpaperPaths = savedNames,
                    wallpaperZoom = if (isSingle) 1.0f else p.wallpaperZoom,
                    wallpaperOffsetX = if (isSingle) 0f else p.wallpaperOffsetX,
                    wallpaperOffsetY = if (isSingle) 0f else p.wallpaperOffsetY
                )
            }
            Toast.makeText(this, R.string.label_wp_saved, Toast.LENGTH_SHORT).show()
        }
    }

    // Anchors Wishes + Clock + Date at Top-Left alongside Top-Right action pills on wide/TV, or cleanly below them on portrait.
    private fun applyHeroRowOrientation(wide: Boolean, sm: LauncherMetrics.ScreenMetrics) {
        topHeaderRow.removeAllViews()
        heroClockCol.gravity = Gravity.START
        if (wide) {
            topHeaderRow.orientation = LinearLayout.HORIZONTAL
            topHeaderRow.gravity = Gravity.TOP
            topHeaderRow.addView(
                heroClockCol,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginEnd = sm.itemGapPx
                }
            )
            topHeaderRow.addView(
                topBarContainer,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        } else {
            topHeaderRow.orientation = LinearLayout.VERTICAL
            topHeaderRow.gravity = Gravity.TOP
            topHeaderRow.addView(
                topBarContainer,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            topHeaderRow.addView(
                heroClockCol,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = sm.itemGapPx
                }
            )
        }
        heroShowcaseWrap.gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
    }

    // Builds the minimal right-aligned top bar: Search | WI-FI pill (pendulum SSID) | Bell | Customize | Quick Settings.
    private fun renderTopBar(forceRebuild: Boolean = false) {
        val sm = LauncherMetrics.computeScreenMetrics(this)
        val wide = sm.isWide
        if (!forceRebuild && topBarBuiltWide == wide && topBarContainer.childCount > 0) {
            updateNetworkPillInPlace()
            updateRamPillInPlace()
            return
        }
        topBarBuiltWide = wide
        topBarContainer.removeAllViews()
        topBarContainer.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        topBarContainer.gravity = if (wide) (Gravity.END or Gravity.CENTER_VERTICAL) else Gravity.END

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            clipChildren = false
            clipToPadding = false
            setPadding(0, UiHelpers.dp(this@MainActivity, 4), 0, 0)
        }
        val gap = (sm.pillHeightPx * 0.18f).toInt().coerceIn(UiHelpers.dp(this, 6), UiHelpers.dp(this, 12))
        val iconTouch = maxOf(sm.pillHeightPx, UiHelpers.dp(this, 48))

        // 1. Voice Search button: dynamic pill on wide/TV, dynamic circle on mobile.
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

        // 2. Live RAM Usage Pill (free/total MB) — clicking boosts memory with smooth feedback animation.
        val ramPill = buildTopBarRamPill(sm)
        ramPillView = ramPill
        updateRamPillInPlace()
        if (wide) {
            actions.addView(
                ramPill,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                    marginEnd = gap
                }
            )
        }

        // 3. Crystal-glass WI-FI pill with connected network name hanging beneath like a swaying pendulum.
        val kiteWifi = KiteWifiView(
            this,
            pillHeightPx = sm.pillHeightPx,
            iconSizePx = sm.pillIconSizePx,
            textSizeSp = sm.pillTextSizeSp
        ) {
            if (activeOverlay == ActiveOverlay.WIFI_PANEL) {
                closeOverlay()
            } else {
                openOverlay(ActiveOverlay.WIFI_PANEL)
            }
        }
        kiteWifiView = kiteWifi
        actions.addView(
            kiteWifi,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = gap
            }
        )
        updateNetworkPillInPlace()

        // 4. Notifications bell with pulsing glowing dot indicator when unread notifications exist.
        val bell = NotificationBellView(this, sm.pillHeightPx) {
            if (activeOverlay == ActiveOverlay.NOTIFICATIONS) {
                closeOverlay()
            } else {
                openOverlay(ActiveOverlay.NOTIFICATIONS)
            }
        }
        bell.setNotificationCount(currentNotifications.size, prefs.theme.accentColor)
        notificationBellView = bell
        actions.addView(
            bell,
            LinearLayout.LayoutParams(iconTouch, iconTouch).apply {
                marginEnd = gap
            }
        )

        // 5. Dedicated Customize button (rolls down Wallpaper, Theme, Focus Style, Glow, Slots).
        val customizeBtn = UiHelpers.dynamicCircleIconButton(
            this,
            R.drawable.ic_palette,
            getString(R.string.label_tab_customize),
            sm.pillHeightPx
        ) {
            if (activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL) {
                closeOverlay()
            } else {
                pendingDrawerTab = SettingsPanelBuilder.TAB_CUSTOMIZE
                pendingDrawerSubMenu = null
                openOverlay(ActiveOverlay.CUSTOMIZE_PANEL)
            }
        }
        customizeBtnView = customizeBtn
        actions.addView(
            customizeBtn,
            LinearLayout.LayoutParams(iconTouch, iconTouch).apply {
                marginEnd = gap
            }
        )

        // 6. Dedicated Quick Settings gear (rolls down Inputs, Sleep Timer, RAM Booster, Remote Pairing, System Settings icon).
        val qsBtn = UiHelpers.dynamicCircleIconButton(
            this,
            R.drawable.ic_settings,
            getString(R.string.label_quick_settings),
            sm.pillHeightPx
        ) {
            if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
                closeOverlay()
            } else {
                pendingDrawerTab = SettingsPanelBuilder.TAB_LAUNCHER
                pendingDrawerSubMenu = null
                openOverlay(ActiveOverlay.QUICK_SETTINGS)
            }
        }
        quickSettingsBtnView = qsBtn
        actions.addView(qsBtn, LinearLayout.LayoutParams(iconTouch, iconTouch))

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

        if (!wide) {
            val prevFocus = ramPill.onFocusChangeListener
            ramPill.setOnFocusChangeListener { v, hasFocus ->
                prevFocus?.onFocusChange(v, hasFocus)
                if (hasFocus) FocusRouter.recordTopBarFocus(v)
            }
            topBarContainer.addView(
                ramPill,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                    topMargin = (gap * 0.7f).toInt()
                }
            )
        }
    }

    // Builds the crystal-glass live RAM usage pill (free MB/total MB) that boosts memory on click.
    private fun buildTopBarRamPill(sm: LauncherMetrics.ScreenMetrics): LinearLayout {
        val radiusDp = (sm.pillHeightPx / 2f) / resources.displayMetrics.density
        val padH = (sm.pillHeightPx * 0.34f).toInt()
        val padV = (sm.pillHeightPx * 0.14f).toInt()
        val iconSizePx = (sm.pillIconSizePx * 0.92f).toInt().coerceAtLeast(UiHelpers.dp(this, 16))
        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_glow)
            imageTintList = ColorStateList.valueOf(UiHelpers.COLOR_OK_GREEN)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val textView = UiHelpers.label(
            this,
            SettingsPanelBuilder.ramSummary(this),
            sm.pillTextSizeSp * 0.94f,
            UiHelpers.COLOR_TEXT_PRIMARY,
            bold = true,
            crispShadow = true
        ).apply {
            maxLines = 1
            fontFeatureSettings = "tnum"
        }
        ramPillIconView = iconView
        ramPillTextView = textView
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            tag = "top_bar_ram_pill"
            minimumHeight = maxOf(sm.pillHeightPx, UiHelpers.dp(this@MainActivity, 48))
            minimumWidth = maxOf(sm.pillHeightPx, UiHelpers.dp(this@MainActivity, 48))
            setPadding(padH, padV, padH, padV)
            background = UiHelpers.focusableBackground(
                this@MainActivity,
                normalFill = UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.10f),
                focusedFill = UiHelpers.withAlpha(UiHelpers.COLOR_OK_GREEN, 0.28f),
                normalStroke = 0xAAFFFFFF.toInt(),
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = radiusDp
            )
            addView(iconView, LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                marginEnd = (iconSizePx * 0.42f).toInt()
            })
            addView(textView)
            UiHelpers.attachFocusScale(this, 1.05f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                boostRamFromPill()
            }
        }
    }

    private fun updateRamPillInPlace() {
        val summary = SettingsPanelBuilder.ramSummary(this)
        ramPillTextView?.text = summary
        ramPillView?.contentDescription = "${getString(R.string.label_ram_booster)}: $summary"
    }

    private fun boostRamFromPill() {
        ramPillIconView?.apply {
            animate().cancel()
            animate().rotationBy(360f).setDuration(420L).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }
        ramPillView?.apply {
            animate().cancel()
            animate()
                .scaleX(1.08f)
                .scaleY(1.08f)
                .setDuration(140L)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
                }
                .start()
        }
        ramPillTextView?.let { tv ->
            tv.setTextColor(UiHelpers.COLOR_OK_GREEN)
            mainHandler.postDelayed({ tv.setTextColor(UiHelpers.COLOR_TEXT_PRIMARY) }, 950L)
        }
        performRamBoost(silent = false)
    }

    // Mutates kite-string Wi-Fi indicator in-place without destroying views or dropping focus.
    private fun updateNetworkPillInPlace() {
        kiteWifiView?.updateStatus(networkStatus, colorize = true)
    }

    // Updates time-based greeting, flip-rolling clock digits + superscript AM/PM, Weekday/Date lines, and sleep badge.
    private fun updateClockText(animate: Boolean = false) {
        val now = Date()
        val timeFmt = SimpleDateFormat(if (prefs.use24HourClock) "HH:mm" else "h:mm", Locale.getDefault())
        val timeStr = timeFmt.format(now)
        val amPmStr = SimpleDateFormat("a", Locale.ENGLISH).format(now)
        val weekStr = DateFormat.format("EEEE", now).toString()
        val dateStr = DateFormat.format("MMMM d", now).toString()

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greetingRes = when (hour) {
            in 5..11 -> R.string.label_greeting_morning
            in 12..16 -> R.string.label_greeting_afternoon
            in 17..20 -> R.string.label_greeting_evening
            else -> R.string.label_greeting_night
        }
        val greetingPrefix = when (hour) {
            in 5..11 -> "☀ "
            in 12..16 -> "🌤 "
            in 17..20 -> "🌆 "
            else -> "🌙 "
        }
        greetingTextView?.apply {
            visibility = if (prefs.showGreeting) View.VISIBLE else View.GONE
            text = greetingPrefix + getString(greetingRes)
        }

        rollingClockView?.setTime(
            timeStr = timeStr,
            amPmStr = amPmStr,
            showAmPm = !prefs.use24HourClock && prefs.showAmPm,
            animate = animate
        )
        dateRowView?.visibility = if (prefs.showDate) View.VISIBLE else View.GONE
        weekdayTextView?.text = weekStr
        dateTextView?.text = dateStr
        screensaverClockRef?.text = timeStr
        updateSleepBadge()
    }

    private fun remainingSleepMins(): Int {
        if (sleepEndElapsedMs <= 0L) return 0
        val leftMs = sleepEndElapsedMs - SystemClock.elapsedRealtime()
        if (leftMs <= 0L) return 0
        return ceil(leftMs / 60_000.0).toInt().coerceAtLeast(1)
    }

    private fun setSleepTimer(mins: Int) {
        mainHandler.removeCallbacks(sleepTimerRunnable)
        if (mins <= 0) {
            sleepEndElapsedMs = 0L
            Toast.makeText(this, R.string.label_sleep_timer_cancelled, Toast.LENGTH_SHORT).show()
        } else {
            sleepEndElapsedMs = SystemClock.elapsedRealtime() + mins * 60_000L
            mainHandler.postDelayed(sleepTimerRunnable, 30_000L)
            Toast.makeText(this, getString(R.string.label_sleep_timer_set, mins), Toast.LENGTH_SHORT).show()
        }
        updateSleepBadge()
        if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
            quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo, remainingSleepMins())
        }
    }

    private fun updateSleepBadge() {
        val left = remainingSleepMins()
        sleepBadgeView?.apply {
            if (left > 0) {
                visibility = View.VISIBLE
                text = "⏲ ${left}m"
            } else {
                visibility = View.GONE
            }
        }
    }

    // Trims unused cached wallpaper bitmaps, requests GC, and reports real free device RAM via ActivityManager.
    private fun performRamBoost(silent: Boolean): String {
        wallpaperRepo.trimCacheKeep(currentWallpaperFile)
        System.gc()
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val freeMb = if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            (info.availMem / (1024L * 1024L)).toInt()
        } else {
            val rt = Runtime.getRuntime()
            val usedBytes = rt.totalMemory() - rt.freeMemory()
            ((rt.maxMemory() - usedBytes).coerceAtLeast(0L) / (1024L * 1024L)).toInt()
        }
        val msg = getString(R.string.label_ram_cleaned, freeMb)
        updateRamPillInPlace()
        if (!silent) {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        if (activeOverlay == ActiveOverlay.QUICK_SETTINGS) {
            quickSettingsHandle?.updateState(prefs, networkStatus, pairingInfo, remainingSleepMins())
        }
        return msg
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
            notificationPanelHandle = null
            wallpaperAdjustHandle = null
            appLibraryHandle = null
            screensaverClockRef = null
        }
        activeOverlay = overlay
        mainContent.visibility = if (overlay == ActiveOverlay.WALLPAPER_ADJUST) View.INVISIBLE else View.VISIBLE
        val showStudioDim = overlay != ActiveOverlay.WALLPAPER_ADJUST && overlay != ActiveOverlay.SCREENSAVER
        applyStudioBackdrop(showStudioDim)
        applyScreensaverBrightness(overlay == ActiveOverlay.SCREENSAVER)
        linearShelf.setPaused(true)
        kiteWifiView?.setPaused(true)
        notificationBellView?.setPaused(true)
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

    // Smoothly fades/rolls-up the active overlay before tearing down views and restoring triggering button focus.
    private fun closeOverlay(animate: Boolean = true) {
        if (activeOverlay == ActiveOverlay.NONE) return
        if (animate && isOverlayClosing) return
        val closingOverlay = activeOverlay
        stopVoiceListening(destroy = true)

        val finishClose = {
            voiceController?.release()
            voiceController = null
            quickSettingsHandle = null
            wifiPanelHandle = null
            notificationPanelHandle = null
            wallpaperAdjustHandle = null
            appLibraryHandle = null
            activeOverlay = ActiveOverlay.NONE
            isOverlayClosing = false
            screensaverClockRef = null
            mainContent.visibility = View.VISIBLE
            applyStudioBackdrop(false)
            applyScreensaverBrightness(false)
            mainHandler.removeCallbacks(screensaverTicker)
            overlaySlot.animate().cancel()
            overlaySlot.removeAllViews()
            overlaySlot.alpha = 1f
            overlaySlot.translationY = 0f
            linearShelf.setPaused(false)
            kiteWifiView?.setPaused(false)
            notificationBellView?.setPaused(false)
            scheduleWallpaperSlideshowIfNeeded()
            when (closingOverlay) {
                ActiveOverlay.WALLPAPER_ADJUST -> {
                    pendingDrawerTab = SettingsPanelBuilder.TAB_CUSTOMIZE
                    pendingDrawerSubMenu = SettingsPanelBuilder.SUBMENU_WALLPAPER
                    openOverlay(ActiveOverlay.CUSTOMIZE_PANEL)
                }
                ActiveOverlay.WIFI_PANEL -> kiteWifiView?.post { kiteWifiView?.requestFocus() }
                ActiveOverlay.NOTIFICATIONS -> notificationBellView?.post { notificationBellView?.requestFocus() }
                ActiveOverlay.CUSTOMIZE_PANEL -> customizeBtnView?.post { customizeBtnView?.requestFocus() }
                ActiveOverlay.QUICK_SETTINGS -> quickSettingsBtnView?.post { quickSettingsBtnView?.requestFocus() }
                else -> if (!topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
                    linearShelf.post {
                        if (activeOverlay == ActiveOverlay.NONE && !topBarContainer.hasFocus() && !reorderBarSlot.hasFocus()) {
                            linearShelf.getActiveChild()?.requestFocus()
                        }
                    }
                }
            }
        }

        if (!animate || overlaySlot.childCount == 0) {
            finishClose()
            return
        }

        isOverlayClosing = true
        applyStudioBackdrop(false)
        val exitChild = overlaySlot.getChildAt(0)
        val rollDownPanel = when (closingOverlay) {
            ActiveOverlay.WIFI_PANEL -> wifiPanelHandle?.panel
            ActiveOverlay.NOTIFICATIONS -> notificationPanelHandle?.panel
            ActiveOverlay.CUSTOMIZE_PANEL, ActiveOverlay.QUICK_SETTINGS -> quickSettingsHandle?.panel
            else -> null
        }
        if (rollDownPanel != null && exitChild != null) {
            exitChild.animate()
                .alpha(0f)
                .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
            rollDownPanel.pivotY = 0f
            rollDownPanel.animate()
                .scaleY(0.88f)
                .alpha(0f)
                .translationY(-UiHelpers.dpF(this, 10f))
                .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .withEndAction { finishClose() }
                .start()
            return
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

    // Smoothly applies studio dim + cool blue key light + gentle depth/blur to Home behind open sub-panels.
    private fun applyStudioBackdrop(active: Boolean) {
        studioBackdropView.animate().cancel()
        mainContent.animate().cancel()
        if (active) {
            if (studioBackdropView.visibility != View.VISIBLE) {
                studioBackdropView.alpha = 0f
                studioBackdropView.visibility = View.VISIBLE
            }
            studioBackdropView.animate()
                .alpha(1f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
            mainContent.animate()
                .scaleX(0.985f)
                .scaleY(0.985f)
                .setDuration(LauncherMetrics.OVERLAY_ENTER_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val blur = RenderEffect.createBlurEffect(10f, 10f, Shader.TileMode.CLAMP)
                mainContent.setRenderEffect(blur)
                wallpaperView.setRenderEffect(RenderEffect.createBlurEffect(6f, 6f, Shader.TileMode.CLAMP))
                wallpaperBackView.setRenderEffect(RenderEffect.createBlurEffect(6f, 6f, Shader.TileMode.CLAMP))
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mainContent.setRenderEffect(null)
                wallpaperView.setRenderEffect(null)
                wallpaperBackView.setRenderEffect(null)
            }
            mainContent.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .start()
            if (studioBackdropView.visibility == View.VISIBLE) {
                studioBackdropView.animate()
                    .alpha(0f)
                    .setDuration(LauncherMetrics.OVERLAY_EXIT_MS)
                    .setInterpolator(LauncherMetrics.GLIDE_EASE)
                    .withEndAction { studioBackdropView.visibility = View.GONE }
                    .start()
            }
        }
    }

    // Dims display panel brightness gently while screensaver/sleep mode is active and restores system brightness on wake.
    private fun applyScreensaverBrightness(dim: Boolean) {
        val attrs = window.attributes
        val target = if (dim) 0.06f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (attrs.screenBrightness != target) {
            attrs.screenBrightness = target
            window.attributes = attrs
        }
    }

    // Updates live pairing info inside open TOP_MENU in-place without recreating the menu views.
    private fun updateTopMenuPairingInPlace(info: TvRemoteBridge.PairingInfo?) {
        if (info == null) return
        val badge = overlaySlot.findViewWithTag<TextView>("top_menu_pairing_badge") ?: return
        val ip = info.ip.takeIf { it != "0.0.0.0" } ?: getString(R.string.label_offline)
        badge.text = "${getString(R.string.label_ip)}: $ip  •  ${info.wifiPort}\n${getString(R.string.label_pin)}: ${info.pairCode}"
    }

    // Computes consistent vertical anchor directly beneath the top-bar pill row for all roll-down panels.
    private fun topBarPanelAnchorPx(): Int {
        val anchorView = quickSettingsBtnView ?: notificationBellView ?: customizeBtnView
        val loc = IntArray(2)
        if (anchorView != null && anchorView.height > 0) {
            anchorView.getLocationOnScreen(loc)
            return loc[1] + anchorView.height + UiHelpers.dp(this, 10)
        }
        val sm = LauncherMetrics.computeScreenMetrics(this)
        return sm.safeTopPaddingPx + sm.pillHeightPx + UiHelpers.dp(this, 16)
    }

    // Builds and displays the active modal overlay (preserving scroll & focus when refreshing in-place).
    private fun renderOverlay(isRefresh: Boolean = false) {
        val isPanelOverlay = activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL
        val savedScrollY = if (isRefresh && isPanelOverlay) {
            quickSettingsHandle?.scrollView?.scrollY ?: 0
        } else 0
        val savedFocusTag = if (isRefresh && isPanelOverlay) {
            overlaySlot.findFocus()?.tag as? String
        } else null

        if (!isPanelOverlay) quickSettingsHandle = null
        if (activeOverlay != ActiveOverlay.WIFI_PANEL) wifiPanelHandle = null
        if (activeOverlay != ActiveOverlay.NOTIFICATIONS) notificationPanelHandle = null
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

            ActiveOverlay.WIFI_PANEL -> {
                val handle = WifiPanelBuilder.build(
                    this,
                    networkStatus = networkStatus,
                    pairingInfo = pairingInfo,
                    accentColor = prefs.theme.accentColor,
                    topAnchorOffsetPx = topBarPanelAnchorPx(),
                    onDismiss = { closeOverlay() },
                    onRefresh = {
                        networkMonitor.refreshNow { fresh ->
                            networkStatus = fresh
                            TvRemoteBridge.refreshNetworkInfo()
                            updateNetworkPillInPlace()
                            if (activeOverlay == ActiveOverlay.WIFI_PANEL) {
                                wifiPanelHandle?.updateState(fresh, pairingInfo)
                            }
                        }
                    },
                    onOpenInternetPanel = { appRepo.openInternetPanel() },
                    onOpenWifiSettings = { appRepo.openWifiSettings() },
                    glassTransparency = prefs.glassTransparency
                )
                wifiPanelHandle = handle
                overlaySlot.addView(handle.root, matchParent())
            }

            ActiveOverlay.NOTIFICATIONS -> {
                val handle = NotificationPanelBuilder.build(
                    this,
                    items = currentNotifications,
                    accessGranted = NotificationFeedService.isAccessGranted(this),
                    accentColor = prefs.theme.accentColor,
                    topAnchorOffsetPx = topBarPanelAnchorPx(),
                    onDismiss = { closeOverlay() },
                    onOpenItem = { key ->
                        closeOverlay(animate = false)
                        NotificationFeedService.open(this, key)
                    },
                    onDismissItem = { key ->
                        NotificationFeedService.dismiss(key)
                    },
                    onClearAll = {
                        NotificationFeedService.clearAll()
                    },
                    onOpenAccessSettings = {
                        closeOverlay(animate = false)
                        NotificationFeedService.openAccessSettings(this)
                    },
                    glassTransparency = prefs.glassTransparency
                )
                notificationPanelHandle = handle
                overlaySlot.addView(handle.root, matchParent())
            }

            ActiveOverlay.CUSTOMIZE_PANEL, ActiveOverlay.QUICK_SETTINGS -> {
                val tabToOpen = if (activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL) {
                    SettingsPanelBuilder.TAB_CUSTOMIZE
                } else {
                    SettingsPanelBuilder.TAB_LAUNCHER
                }
                val subMenuToOpen = if (isRefresh) null else pendingDrawerSubMenu
                pendingDrawerSubMenu = null

                val handle = SettingsPanelBuilder.build(
                    this,
                    prefs = prefs,
                    networkStatus = networkStatus,
                    pairingInfo = pairingInfo,
                    sleepRemainingMins = remainingSleepMins(),
                    initialTab = tabToOpen,
                    initialSubMenu = subMenuToOpen,
                    animateEnter = !isRefresh,
                    restoreScrollY = savedScrollY,
                    topAnchorOffsetPx = topBarPanelAnchorPx(),
                    callbacks = SettingsPanelBuilder.Callbacks(
                        onClose = { closeOverlay(animate = false) },
                        onUpdatePrefs = { transform -> prefsRepo.update(transform) },
                        onPreviewSkyIntensity = { intensity ->
                            skyGlowView.configure(prefs.theme.baseColor, prefs.ambientGlowEnabled, intensity)
                        },
                        onPreviewScreensaver = { openOverlay(ActiveOverlay.SCREENSAVER) },
                        onOpenDefaultHome = { appRepo.openDefaultHomePicker() },
                        onOpenSystemSettings = { appRepo.openSystemSettings() },
                        onOpenAppLibrary = { openOverlay(ActiveOverlay.APP_LIBRARY) },
                        onResetDefaults = {
                            prefsRepo.resetDefaults()
                            refreshApps()
                        },
                        onOpenInternetPanel = { appRepo.openInternetPanel() },
                        onOpenWifiSettings = { appRepo.openWifiSettings() },
                        onRefreshNetwork = {
                            networkMonitor.refreshNow { fresh ->
                                networkStatus = fresh
                                TvRemoteBridge.refreshNetworkInfo()
                                updateNetworkPillInPlace()
                                if (activeOverlay == ActiveOverlay.WIFI_PANEL) {
                                    wifiPanelHandle?.updateState(fresh, pairingInfo)
                                }
                            }
                        },
                        onGetTvInputs = { appRepo.getTvInputs() },
                        onOpenTvInput = { inputId ->
                            val ok = appRepo.openTvInput(inputId)
                            if (!ok) Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                            ok
                        },
                        onOpenInputsPicker = {
                            if (!appRepo.openTvInputs()) {
                                Toast.makeText(this, R.string.label_no_inputs, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSetSleepTimer = { mins -> setSleepTimer(mins) },
                        onBoostRam = { performRamBoost(silent = false) },
                        onOpenDisplaySettings = { appRepo.openDisplaySettings() },
                        onOpenSoundSettings = { appRepo.openSoundSettings() },
                        onPickWallpaperSingle = { launchWallpaperPicker(multiple = false) },
                        onPickWallpaperSlides = { launchWallpaperPicker(multiple = true) },
                        onOpenWallpaperAdjuster = { openOverlay(ActiveOverlay.WALLPAPER_ADJUST) },
                        onClearWallpaper = {
                            wallpaperRepo.clearAll()
                            currentSlideIndex = 0
                            prefsRepo.update { p ->
                                p.copy(
                                    wallpaperMode = LauncherPreferences.WALLPAPER_PRESET,
                                    wallpaperPaths = emptyList(),
                                    wallpaperZoom = 1.0f,
                                    wallpaperOffsetX = 0f,
                                    wallpaperOffsetY = 0f
                                )
                            }
                        },
                        onPreviewWallpaperDim = { dim ->
                            val d = dim.coerceIn(0f, 0.75f)
                            wallpaperDimView.alpha = d
                            wallpaperDimView.visibility = if (d > 0.01f && prefs.theme != com.example.model.LauncherTheme.OLED_DARK) View.VISIBLE else View.GONE
                        },
                        onPreviewGlassTransparency = { tr ->
                            quickSettingsHandle?.panel?.background = UiHelpers.liquidGlassPanelBackground(
                                this,
                                radiusDp = 22f,
                                tintColor = UiHelpers.panelGlassTintColor(tr),
                                strokeColor = 0xE6FFFFFF.toInt()
                            )
                        },
                        onLoadWallpaperPreview = { fileName, cb ->
                            wallpaperRepo.loadAsync(fileName, 480, 270, cb)
                        }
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

            ActiveOverlay.WALLPAPER_ADJUST -> {
                val handle = WallpaperAdjusterBuilder.build(
                    this,
                    initialZoom = prefs.wallpaperZoom,
                    initialOffsetX = prefs.wallpaperOffsetX,
                    initialOffsetY = prefs.wallpaperOffsetY,
                    initialDim = prefs.wallpaperDim,
                    accentColor = prefs.theme.accentColor,
                    onLiveChange = { zoom, ox, oy, dim ->
                        wallpaperDimView.alpha = dim.coerceIn(0f, 0.75f)
                        applyWallpaperTransform(wallpaperView, currentWallpaperBitmap, zoom, ox, oy)
                    },
                    onSave = { zoom, ox, oy, dim ->
                        prefsRepo.update { p ->
                            p.copy(
                                wallpaperZoom = zoom,
                                wallpaperOffsetX = ox,
                                wallpaperOffsetY = oy,
                                wallpaperDim = dim
                            )
                        }
                        Toast.makeText(this, R.string.label_wp_saved, Toast.LENGTH_SHORT).show()
                        closeOverlay(animate = false)
                    },
                    onCancel = {
                        wallpaperDimView.alpha = prefs.wallpaperDim
                        applyWallpaperTransform(wallpaperView, currentWallpaperBitmap, prefs.wallpaperZoom, prefs.wallpaperOffsetX, prefs.wallpaperOffsetY)
                        closeOverlay(animate = false)
                    }
                )
                wallpaperAdjustHandle = handle
                overlaySlot.addView(handle.root, matchParent())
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

        // 2. Back button handling (highest priority; collapses open inline sub-menu first before closing drawer)
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            when {
                (activeOverlay == ActiveOverlay.QUICK_SETTINGS || activeOverlay == ActiveOverlay.CUSTOMIZE_PANEL) && quickSettingsHandle?.handleBack() == true -> {
                    return true
                }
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
                    openOverlay(ActiveOverlay.QUICK_SETTINGS)
                }
            } else {
                closeOverlay()
            }
            return true
        }

        // 5. Modal Overlay Open: Delegate Wallpaper Adjuster D-pad pan first, else FocusRouter
        if (activeOverlay == ActiveOverlay.WALLPAPER_ADJUST && event.action == KeyEvent.ACTION_DOWN) {
            val focused = overlaySlot.findFocus()
            if (focused == null || focused !is android.widget.SeekBar) {
                val isControlRow = focused?.parent?.let { it is View && it.tag == "horizontal_row" } == true
                if (!isControlRow && wallpaperAdjustHandle?.handleDpadPan(event.keyCode) == true) {
                    return true
                }
            }
        }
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

            // 7. Down key from Top Bar moves to second-row RAM pill if stacked vertically, else active carousel hero cell
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && topBarContainer.hasFocus()) {
                val rp = ramPillView
                if (topBarBuiltWide != true && rp != null && rp.parent === topBarContainer && !rp.hasFocus()) {
                    rp.requestFocus()
                    return true
                }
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
