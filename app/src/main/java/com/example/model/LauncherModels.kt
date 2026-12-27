/*
 * ============================================================================
 * File: LauncherModels.kt
 * Why it exists: Defines pure Kotlin data models, theme presets, and settings
 *                shared across the lightweight TV Home launcher.
 * What it does: Stores app entry metadata, network state, theme palettes
 *               (ARGB Ints backed by crisp XML vector wallpapers), and user
 *               preferences with zero Jetpack Compose or AndroidX dependencies.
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
    // Pure black OLED-friendly minimalist mode using only subtle dynamic sky wash.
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

// D-pad focus highlight style selectable in Quick Settings.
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
    val isVpnActive: Boolean = false,
    val ssid: String? = null
)

// Persisted minimalist user customization flags and custom ordering.
data class LauncherPreferences(
    val theme: LauncherTheme = LauncherTheme.AURORA,
    val focusStyle: FocusStyle = FocusStyle.GLOW,
    val visibleSlots: Int = 5,
    val ambientGlowEnabled: Boolean = true,
    val compactTopMenu: Boolean = false,
    val colorizeWifiStatus: Boolean = true,
    val use24HourClock: Boolean = false,
    val showGreeting: Boolean = true,
    val autoRamClear: Boolean = false,
    val showLibraryTile: Boolean = false,
    val skyIntensity: Float = 0.55f,
    val appOrder: List<String> = emptyList(),
    val hiddenPackages: Set<String> = emptySet(),
    val wallpaperMode: String = WALLPAPER_PRESET,
    val wallpaperPaths: List<String> = emptyList(),
    val wallpaperSlideSecs: Int = 30,
    val wallpaperZoom: Float = 1.0f,
    val wallpaperOffsetX: Float = 0f,
    val wallpaperOffsetY: Float = 0f,
    val wallpaperDim: Float = 0.16f,
    val glassTransparency: Float = 0.78f
) {
    companion object {
        const val WALLPAPER_PRESET = "preset"
        const val WALLPAPER_SINGLE = "single"
        const val WALLPAPER_SLIDES = "slides"
    }
}

// Tracks which full-screen or floating overlay panel is currently open.
enum class ActiveOverlay {
    NONE,
    TOP_MENU,
    WIFI_PANEL,
    CUSTOMIZE_PANEL,
    QUICK_SETTINGS,
    NOTIFICATIONS,
    WALLPAPER_ADJUST,
    APP_LIBRARY,
    TILE_MENU,
    VOICE_SEARCH,
    SCREENSAVER
}
