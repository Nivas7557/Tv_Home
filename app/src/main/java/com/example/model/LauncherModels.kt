// ============================================================================
// File: LauncherModels.kt
// Why it exists: Defines all shared data models, enums, and state holders
//                used across the repository, ViewModel, and Compose UI layers.
// What it does: Represents installed TV apps, theme presets (Aurora, Ambient
//               Glass, Dock Glass, Retro Dusk, Onyx OLED), focus highlight
//               styles, persisted launcher config, live network status,
//               overlay destinations, and the single immutable LauncherUiState.
// ============================================================================
package com.example.model

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.example.R
import com.example.ui.theme.AuroraSky
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.RetroAmber
import com.example.ui.theme.TvVoidBlack

// Immutable snapshot of one launchable Android TV or mobile application on the device
@Immutable
data class TvAppInfo(
    val packageName: String,
    val activityName: String,
    val label: String,
    // True when the app provides an Android TV Leanback launcher entry (and usually a 16:9 banner)
    val isLeanback: Boolean,
    val isSystemApp: Boolean,
    val bannerBitmap: Bitmap?,
    val iconBitmap: Bitmap?,
    // Dominant vibrant color sampled from the app banner/icon to tint the ambient home glow
    val ambientColor: Color,
)

// Controls how the currently focused TV tile renders its highlight border/sheen
enum class FocusHighlightStyle(val id: String, val label: String) {
    // Soft translucent white top sheen paired with glowing outer shadow
    GLASS("glass", "Frosted Glass"),
    // High-contrast crisp border ring suited for pure black OLED displays
    RIM("rim", "Sharp Rim"),
    ;

    companion object {
        // Safely resolves a stored string ID back to an enum value, defaulting to GLASS
        fun fromId(id: String): FocusHighlightStyle =
            entries.firstOrNull { it.id == id } ?: GLASS
    }
}

// Built-in visual themes matching the CleanYourTV theme gallery presets
enum class LauncherThemePreset(
    val id: String,
    val displayName: String,
    val subtitle: String,
    // Optional drawable wallpaper resource; null renders a solid/sky-gradient canvas
    val wallpaperRes: Int?,
    val baseColor: Color,
    val accentColor: Color,
    val defaultDockBand: Boolean,
    val defaultDockGlass: Boolean,
    val defaultAmbientGlow: Boolean,
    val defaultSkyIntensity: Int,
    val defaultFocusStyle: FocusHighlightStyle,
) {
    AURORA(
        id = "aurora",
        displayName = "Aurora",
        subtitle = "Teal & violet night sky with tinted glass dock",
        wallpaperRes = R.drawable.img_wallpaper_aurora_1798292188570,
        baseColor = Color(0xFF060B13),
        accentColor = AuroraTeal,
        defaultDockBand = true,
        defaultDockGlass = true,
        defaultAmbientGlow = true,
        defaultSkyIntensity = 45,
        defaultFocusStyle = FocusHighlightStyle.GLASS,
    ),
    AMBIENT_GLASS(
        id = "ambient_glass",
        displayName = "Ambient Glass",
        subtitle = "Alpine twilight horizon with frosted glass bar",
        wallpaperRes = R.drawable.img_wallpaper_ambient_1798292188608,
        baseColor = Color(0xFF070B12),
        accentColor = AuroraSky,
        defaultDockBand = true,
        defaultDockGlass = true,
        defaultAmbientGlow = true,
        defaultSkyIntensity = 30,
        defaultFocusStyle = FocusHighlightStyle.GLASS,
    ),
    DOCK_GLASS(
        id = "dock_glass",
        displayName = "Dock Glass",
        subtitle = "Single dark sky with glowing frosted dock",
        wallpaperRes = null,
        baseColor = Color(0xFF05080F),
        accentColor = AuroraViolet,
        defaultDockBand = true,
        defaultDockGlass = true,
        defaultAmbientGlow = true,
        defaultSkyIntensity = 70,
        defaultFocusStyle = FocusHighlightStyle.GLASS,
    ),
    RETRO(
        id = "retro",
        displayName = "Retro Dusk",
        subtitle = "Obsidian waves with copper rim highlights",
        wallpaperRes = R.drawable.img_wallpaper_retro_1798292188458,
        baseColor = TvVoidBlack,
        accentColor = RetroAmber,
        defaultDockBand = false,
        defaultDockGlass = false,
        defaultAmbientGlow = false,
        defaultSkyIntensity = 15,
        defaultFocusStyle = FocusHighlightStyle.RIM,
    ),
    ONYX(
        id = "onyx",
        displayName = "Onyx OLED",
        subtitle = "Pure black minimal canvas with crisp white rim",
        wallpaperRes = null,
        baseColor = Color(0xFF000000),
        accentColor = Color(0xFFE2E8F0),
        defaultDockBand = false,
        defaultDockGlass = false,
        defaultAmbientGlow = true,
        defaultSkyIntensity = 0,
        defaultFocusStyle = FocusHighlightStyle.RIM,
    ),
    ;

    companion object {
        // Resolves a persisted theme ID back to a preset, falling back to AURORA
        fun fromId(id: String): LauncherThemePreset =
            entries.firstOrNull { it.id == id } ?: AURORA
    }
}

// Persisted user preferences and custom app layout ordering stored via DataStore
@Immutable
data class LauncherConfig(
    val themeId: String = LauncherThemePreset.AURORA.id,
    val dockBand: Boolean = true,
    val dockGlass: Boolean = true,
    val ambientGlow: Boolean = true,
    val topMenu: Boolean = false,
    val vpnPill: Boolean = true,
    val wifiStatusColor: Boolean = true,
    val use24HourClock: Boolean = false,
    val showAppLibraryTile: Boolean = true,
    val skyIntensity: Int = 55,
    val columns: Int = 5,
    val dockSlots: Int = 5,
    val focusStyle: FocusHighlightStyle = FocusHighlightStyle.GLASS,
    val dockOrder: List<String> = emptyList(),
    val gridOrder: List<String> = emptyList(),
    val hiddenPackages: Set<String> = emptySet(),
) {
    // Convenience accessor that maps themeId to its full LauncherThemePreset definition
    val activeTheme: LauncherThemePreset
        get() = LauncherThemePreset.fromId(themeId)
}

// Network transport types shown in the top bar connectivity pill
enum class ConnectionType {
    WIFI,
    ETHERNET,
    CELLULAR,
    OFFLINE,
}

// Live device network and VPN snapshot updated by NetworkMonitor
@Immutable
data class NetworkStatus(
    val connectionType: ConnectionType = ConnectionType.OFFLINE,
    // True when Android confirmed actual internet reachability (not a captive portal)
    val isValidated: Boolean = false,
    val isVpnActive: Boolean = false,
)

// Modal overlays rendered directly above the Home screen without losing scroll/focus context
enum class LauncherOverlay {
    NONE,
    TOP_MENU,
    SETTINGS,
    APP_LIBRARY,
    SCREENSAVER,
}

// Single source of truth for everything rendered on the TV Home launcher screen
@Immutable
data class LauncherUiState(
    val isLoading: Boolean = true,
    val config: LauncherConfig = LauncherConfig(),
    val allApps: List<TvAppInfo> = emptyList(),
    val dockApps: List<TvAppInfo> = emptyList(),
    val gridApps: List<TvAppInfo> = emptyList(),
    val hiddenApps: List<TvAppInfo> = emptyList(),
    val focusedPackage: String? = null,
    val networkStatus: NetworkStatus = NetworkStatus(),
    val activeOverlay: LauncherOverlay = LauncherOverlay.NONE,
    // Non-null while the long-press / Menu action dialog is open for a specific app
    val tileMenuApp: TvAppInfo? = null,
    // Non-null while the user is actively moving/reordering this package around the dock or grid
    val movingPackage: String? = null,
    // Saved order snapshots used to restore the previous layout if the user cancels reordering
    val moveSnapshotDock: List<String> = emptyList(),
    val moveSnapshotGrid: List<String> = emptyList(),
    val librarySearchQuery: String = "",
    val statusMessage: String? = null,
    val currentTimeMillis: Long = System.currentTimeMillis(),
) {
    // Returns the currently focused app, falling back to the first dock or grid item for spotlight display
    val focusedApp: TvAppInfo?
        get() = allApps.firstOrNull { it.packageName == focusedPackage }
            ?: dockApps.firstOrNull()
            ?: gridApps.firstOrNull()

    // Convenience flag indicating whether reorder mode controls should be active
    val isReordering: Boolean
        get() = movingPackage != null
}
