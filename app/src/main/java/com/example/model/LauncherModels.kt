/*
 * ============================================================================
 * File: LauncherModels.kt
 * Why it exists: Defines all pure Kotlin data models, theme presets, and enums
 *                shared across the launcher's data layer and Android View UI.
 * What it does: Stores app entry metadata, network state, user customization
 *               preferences, theme color palettes (as ARGB Ints), and overlay
 *               identifiers with zero Jetpack Compose or AndroidX dependencies.
 * ============================================================================
 */
package com.example.model

import android.graphics.drawable.Drawable
import com.example.R

// Supported visual themes backed exclusively by crisp XML vector drawables
// so the APK ships zero heavy raster wallpaper bitmaps.
enum class LauncherTheme(
    val id: String,
    val label: String,
    val wallpaperRes: Int?,
    val baseColor: Int,
    val accentColor: Int,
    val secondaryAccent: Int,
    val surfaceColor: Int
) {
    // Deep arctic obsidian theme paired with the Aurora vector ribbon sky.
    AURORA(
        id = "aurora",
        label = "Aurora",
        wallpaperRes = R.drawable.wp_aurora,
        baseColor = 0xFF04070D.toInt(),
        accentColor = 0xFF2DD4BF.toInt(),
        secondaryAccent = 0xFF38BDF8.toInt(),
        surfaceColor = 0xFF0E1726.toInt()
    ),
    // Calm midnight slate theme with soft blue-violet layered vector waves.
    AMBIENT(
        id = "ambient",
        label = "Ambient",
        wallpaperRes = R.drawable.wp_ambient,
        baseColor = 0xFF090D16.toInt(),
        accentColor = 0xFF60A5FA.toInt(),
        secondaryAccent = 0xFFA78BFA.toInt(),
        surfaceColor = 0xFF131B2C.toInt()
    ),
    // Warm twilight plum & sunset amber mountain silhouette vector wallpaper.
    DUSK(
        id = "dusk",
        label = "Dusk",
        wallpaperRes = R.drawable.wp_dusk,
        baseColor = 0xFF0E0B1A.toInt(),
        accentColor = 0xFFFB923C.toInt(),
        secondaryAccent = 0xFFF43F5E.toInt(),
        surfaceColor = 0xFF21132A.toInt()
    ),
    // Pure black OLED-friendly minimalist mode using only dynamic sky tint.
    OLED_DARK(
        id = "oled",
        label = "Pure OLED",
        wallpaperRes = null,
        baseColor = 0xFF000000.toInt(),
        accentColor = 0xFF22D3EE.toInt(),
        secondaryAccent = 0xFFE2E8F0.toInt(),
        surfaceColor = 0xFF0D1016.toInt()
    );

    companion object {
        // Safely resolves a stored theme string back to a valid enum value.
        fun fromId(id: String?): LauncherTheme {
            return entries.firstOrNull { it.id == id } ?: AURORA
        }
    }
}

// D-pad and touch focus ring visual style selectable in Quick Settings.
enum class FocusStyle(val id: String, val label: String) {
    GLOW("glow", "Glow"),
    CRISP("crisp", "Crisp"),
    GLASS("glass", "Glass");

    companion object {
        // Safely restores focus style preference with Glow as default.
        fun fromId(id: String?): FocusStyle {
            return entries.firstOrNull { it.id == id } ?: GLOW
        }
    }
}

// Selectable app tile silhouette geometry rendered by FocusGlowTileView.
enum class TileShape(val id: String, val label: String, val cornerRatio: Float) {
    SQUIRCLE("squircle", "Squircle", 0.24f),
    CLASSIC("classic", "Classic", 0.14f),
    CIRCLE("circle", "Circle", 0.50f),
    HEART("heart", "Heart", 0.42f);

    companion object {
        // Restores persisted tile silhouette safely with Squircle as default.
        fun fromId(id: String?): TileShape {
            return entries.firstOrNull { it.id == id } ?: SQUIRCLE
        }
    }
}

// Represents one launchable application discovered via PackageManager.
data class TvAppInfo(
    val packageName: String,
    val label: String,
    val activityName: String,
    val isLeanback: Boolean,
    val iconDrawable: Drawable?,
    val bannerDrawable: Drawable?,
    val ambientColor: Int
)

// Real-time connectivity snapshot delivered by NetworkMonitor.
data class NetworkStatus(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val isEthernet: Boolean = false,
    val isVpnActive: Boolean = false
)

// Persisted user customization flags and layout ordering stored in SharedPreferences.
data class LauncherPreferences(
    val theme: LauncherTheme = LauncherTheme.AURORA,
    val focusStyle: FocusStyle = FocusStyle.GLOW,
    val tileShape: TileShape = TileShape.SQUIRCLE,
    val dockSlots: Int = 5,
    val gridColumns: Int = 5,
    val showDockBand: Boolean = true,
    val frostedDockGlass: Boolean = true,
    val ambientGlowEnabled: Boolean = true,
    val compactTopMenu: Boolean = true,
    val showVpnPill: Boolean = true,
    val colorizeWifiStatus: Boolean = true,
    val use24HourClock: Boolean = false,
    val showLibraryTile: Boolean = true,
    val skyIntensity: Float = 0.6f,
    val dockPackages: List<String> = emptyList(),
    val appOrder: List<String> = emptyList(),
    val hiddenPackages: Set<String> = emptySet()
)

// Tracks which full-screen or floating overlay panel is currently open.
enum class ActiveOverlay {
    NONE,
    TOP_MENU,
    QUICK_SETTINGS,
    APP_LIBRARY,
    TILE_MENU,
    SCREENSAVER
}
