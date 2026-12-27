/*
 * ============================================================================
 * File: AppDiscoveryRepository.kt
 * Why it exists: Discovers installed TV and phone apps, extracts ambient glow
 *                colors from icons, and launches apps or TV system screens.
 * What it does: Uses Android PackageManager with Play-policy-compliant intent
 *               queries (no QUERY_ALL_PACKAGES), listens for app installs or
 *               uninstalls via BroadcastReceiver, and runs icon sampling on a
 *               single background ExecutorService to keep D-pad scrolling smooth.
 * ============================================================================
 */
package com.example.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.example.model.TvAppInfo
import java.util.concurrent.Executors

class AppDiscoveryRepository(private val context: Context) {

    // Background single-thread executor prevents PackageManager queries from blocking UI frames.
    private val executor = Executors.newSingleThreadExecutor()

    // Main-thread handler delivers finished app lists safely back to the Activity UI.
    private val mainHandler = Handler(Looper.getMainLooper())

    // Broadcast receiver that triggers refresh whenever apps are installed, updated, or removed.
    private var packageReceiver: BroadcastReceiver? = null
    private var pendingRefreshRunnable: Runnable? = null

    @Volatile
    private var isStopped = false

    // Loads all launchable Leanback and standard apps asynchronously and returns them on main thread.
    fun loadInstalledApps(onLoaded: (List<TvAppInfo>) -> Unit) {
        if (isStopped || executor.isShutdown) return
        try {
            executor.execute {
                if (isStopped) return@execute
                val apps = queryAppsSync()
                mainHandler.post {
                    if (!isStopped) {
                        onLoaded(apps)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    // Performs synchronous PackageManager resolution using explicit MAIN launcher intents.
    private fun queryAppsSync(): List<TvAppInfo> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val discovered = LinkedHashMap<String, TvAppInfo>()

        // 1. Query Android TV Leanback launcher entries first so TV banners take priority.
        val leanbackIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        val leanbackList = queryActivitiesCompat(pm, leanbackIntent)
        for (info in leanbackList) {
            val act = info.activityInfo ?: continue
            val pkg = act.packageName ?: continue
            if (pkg == selfPkg || discovered.containsKey(pkg)) continue

            val label = act.loadLabel(pm).toString().trim().ifEmpty { pkg }
            val banner = safeLoadBanner(pm, act.packageName, act.name)
            val icon = safeLoadDrawable { act.loadIcon(pm) }
            val glowColor = extractAmbientColor(banner ?: icon, label)

            discovered[pkg] = TvAppInfo(
                packageName = pkg,
                label = label,
                activityName = act.name,
                isLeanback = true,
                iconDrawable = icon,
                bannerDrawable = banner,
                ambientColor = glowColor
            )
        }

        // 2. Query standard mobile launcher entries so sideloaded phone apps also appear.
        val mobileIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val mobileList = queryActivitiesCompat(pm, mobileIntent)
        for (info in mobileList) {
            val act = info.activityInfo ?: continue
            val pkg = act.packageName ?: continue
            if (pkg == selfPkg || discovered.containsKey(pkg)) continue

            val label = act.loadLabel(pm).toString().trim().ifEmpty { pkg }
            val icon = safeLoadDrawable { act.loadIcon(pm) }
            val glowColor = extractAmbientColor(icon, label)

            discovered[pkg] = TvAppInfo(
                packageName = pkg,
                label = label,
                activityName = act.name,
                isLeanback = false,
                iconDrawable = icon,
                bannerDrawable = null,
                ambientColor = glowColor
            )
        }

        // Return apps sorted alphabetically for predictable default grid ordering.
        return discovered.values.sortedBy { it.label.lowercase() }
    }

    // API-safe wrapper for queryIntentActivities covering Android 13+ ResolveInfoFlags.
    @Suppress("DEPRECATION")
    private fun queryActivitiesCompat(pm: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(intent, 0)
        }

    // Safely loads a TV app's wide Leanback banner if declared in its manifest.
    private fun safeLoadBanner(pm: PackageManager, pkg: String, activityName: String): Drawable? {
        return try {
            val component = ComponentName(pkg, activityName)
            pm.getActivityBanner(component) ?: pm.getApplicationBanner(pkg)
        } catch (_: Throwable) {
            null
        }
    }

    // Safely loads an app icon catching missing or broken third-party resources.
    private fun safeLoadDrawable(loader: () -> Drawable?): Drawable? {
        return try {
            loader()
        } catch (_: Throwable) {
            null
        }
    }

    // Downsamples the icon/banner to 16x16 without mutating the live Drawable's bounds.
    private fun extractAmbientColor(drawable: Drawable?, fallbackSeed: String): Int {
        if (drawable == null) return fallbackHueColor(fallbackSeed)
        var bitmap: Bitmap? = null
        val prevBounds = android.graphics.Rect(drawable.bounds)
        return try {
            val size = 16
            bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)

            var rSum = 0f
            var gSum = 0f
            var bSum = 0f
            var weightSum = 0f
            val hsv = FloatArray(3)

            for (y in 0 until size) {
                for (x in 0 until size) {
                    val px = bitmap.getPixel(x, y)
                    if (Color.alpha(px) < 120) continue
                    Color.colorToHSV(px, hsv)
                    // Favor saturated mid-bright colors so white/black edges don't mute the glow.
                    val weight = hsv[1] * (0.35f + hsv[2] * 0.65f)
                    if (weight < 0.08f) continue
                    rSum += Color.red(px) * weight
                    gSum += Color.green(px) * weight
                    bSum += Color.blue(px) * weight
                    weightSum += weight
                }
            }

            if (weightSum <= 0.1f) {
                fallbackHueColor(fallbackSeed)
            } else {
                val avg = Color.rgb(
                    (rSum / weightSum).toInt().coerceIn(0, 255),
                    (gSum / weightSum).toInt().coerceIn(0, 255),
                    (bSum / weightSum).toInt().coerceIn(0, 255)
                )
                Color.colorToHSV(avg, hsv)
                hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
                hsv[2] = hsv[2].coerceIn(0.55f, 0.88f)
                Color.HSVToColor(hsv)
            }
        } catch (_: Throwable) {
            fallbackHueColor(fallbackSeed)
        } finally {
            try {
                drawable.bounds = prevBounds
            } catch (_: Throwable) {
            }
            bitmap?.recycle()
        }
    }

    // Deterministic pleasant hue when an app icon is monochrome or unreadable.
    private fun fallbackHueColor(seed: String): Int {
        val hue = ((seed.hashCode() and 0x7FFFFFFF) % 360).toFloat()
        return Color.HSVToColor(floatArrayOf(hue, 0.58f, 0.78f))
    }

    // Registers a debounced receiver to notify the UI when packages are added, changed, or removed.
    fun startObservingPackages(onChanged: () -> Unit) {
        if (packageReceiver != null || isStopped) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (isStopped) return
                // Skip intermediate REMOVAL event during app updates; ADDED/REPLACED fires right after.
                if (intent?.action == Intent.ACTION_PACKAGE_REMOVED &&
                    intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                ) {
                    return
                }
                pendingRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    if (!isStopped) onChanged()
                }
                pendingRefreshRunnable = runnable
                mainHandler.postDelayed(runnable, 350L)
            }
        }
        packageReceiver = receiver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    // Unregisters the package receiver and shuts down background work cleanly on Activity destroy.
    fun stop() {
        isStopped = true
        pendingRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRefreshRunnable = null
        mainHandler.removeCallbacksAndMessages(null)
        packageReceiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        packageReceiver = null
        executor.shutdownNow()
    }

    // Launches the target app using Leanback intent first, falling back to standard launch intent.
    fun launchApp(app: TvAppInfo): Boolean {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(app.packageName)
            ?: pm.getLaunchIntentForPackage(app.packageName)
            ?: Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(app.packageName, app.activityName)
            }
        return startSafe(intent)
    }

    // Opens the Android system App Info screen for uninstalling or clearing cache.
    fun openAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startSafe(intent)
    }

    // Represents a discovered hardware TV input (HDMI, AV, Tuner) for the inline Inputs drawer.
    data class TvInputSource(
        val id: String,
        val label: String
    )

    // Lists available hardware TV input sources via TvInputManager without extra permissions.
    fun getTvInputs(): List<TvInputSource> {
        return try {
            val mgr = context.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager
                ?: return emptyList()
            mgr.tvInputList.mapNotNull { info ->
                if (!info.isPassthroughInput) return@mapNotNull null
                val label = info.loadLabel(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: info.id.substringAfterLast('/').ifEmpty { "Input" }
                TvInputSource(id = info.id, label = label)
            }.sortedBy { it.label.lowercase() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    // Switches directly to the chosen TV hardware input URI when supported by the TV platform.
    fun openTvInput(inputId: String): Boolean {
        return try {
            val uri = android.media.tv.TvContract.buildChannelUriForPassthroughInput(inputId)
            startSafe(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Throwable) {
            openTvInputs()
        }
    }

    // Opens the TV Inputs switcher if supported, returning false when unavailable on phones/emulators.
    fun openTvInputs(): Boolean {
        val tvInputIntent = Intent("android.media.tv.action.VIEW_INPUTS")
        if (startSafe(tvInputIntent)) return true
        val leanbackSettings = Intent(Intent.ACTION_MAIN).apply {
            addCategory("android.intent.category.LEANBACK_SETTINGS")
        }
        if (startSafe(leanbackSettings)) return true
        return startSafe(Intent(Settings.ACTION_DISPLAY_SETTINGS))
    }

    // Opens the lightweight OS Wi-Fi/Internet quick panel on Android 10+ (fallback to Wi-Fi settings).
    fun openInternetPanel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (startSafe(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))) return
        }
        openWifiSettings()
    }

    // Opens Android Wi-Fi settings panel.
    fun openWifiSettings() {
        if (!startSafe(Intent(Settings.ACTION_WIFI_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android System Settings root screen.
    fun openSystemSettings() {
        startSafe(Intent(Settings.ACTION_SETTINGS))
    }

    // Opens the system Default Home App picker so users can pin TV Home permanently.
    fun openDefaultHomePicker() {
        if (!startSafe(Intent(Settings.ACTION_HOME_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android Display settings.
    fun openDisplaySettings() {
        if (!startSafe(Intent(Settings.ACTION_DISPLAY_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android Sound & Audio settings.
    fun openSoundSettings() {
        if (!startSafe(Intent(Settings.ACTION_SOUND_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android Bluetooth & Remotes settings.
    fun openBluetoothSettings() {
        if (!startSafe(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android Apps & Applications management screen.
    fun openManageAppsSettings() {
        if (!startSafe(Intent(Settings.ACTION_APPLICATION_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Opens Android Date & Time system settings.
    fun openDateSettings() {
        if (!startSafe(Intent(Settings.ACTION_DATE_SETTINGS))) {
            startSafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // Launches generic media discovery across installed TV/media apps for the spoken or typed query.
    fun openMediaSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) return false
        val mediaIntent = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(android.app.SearchManager.QUERY, clean)
        }
        if (startSafe(mediaIntent)) return true
        return openContentSearch(clean)
    }

    // Launches standard Android device/web content search intent safely with zero hardcoded app packages.
    fun openContentSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) return false
        val webSearch = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(android.app.SearchManager.QUERY, clean)
        }
        if (startSafe(webSearch)) return true
        val genericSearch = Intent(Intent.ACTION_SEARCH).apply {
            putExtra(android.app.SearchManager.QUERY, clean)
        }
        return startSafe(genericSearch)
    }

    // Starts any external intent with NEW_TASK flag and catches missing-handler errors safely.
    private fun startSafe(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
