/*
 * ============================================================================
 * File: LauncherModels.kt
 * Why it exists: Defines pure Kotlin data models, multi-gradient & rainbow
 *                theme presets, and settings shared across TV Home.
 * What it does: Stores app entry metadata, network state, vibrant multi-stop
 *               theme palettes, and user preferences with zero AndroidX deps.
 * ============================================================================
 */
package com.example.model

import android.graphics.drawable.Drawable

// Supported visual themes backed by vibrant multi-stop gradients & rainbow prism shaders.
enum class LauncherTheme(
    val id: String,
    val label: String,
    val gradientColors: IntArray,
    val baseColor: Int,
    val accentColor: Int,
    val secondaryAccent: Int,
    val surfaceColor: Int
) {
    // Rich multi-spectrum 6-color Prism Rainbow palette.
    RAINBOW(
        id = "rainbow",
        label = "Prism Rainbow",
        gradientColors = intArrayOf(
            0xFF280B4B.toInt(),
            0xFF7E1D6F.toInt(),
            0xFFD9480F.toInt(),
            0xFF0F766E.toInt(),
            0xFF1D4ED8.toInt(),
            0xFFCA8A04.toInt()
        ),
        baseColor = 0xFF160B2E.toInt(),
        accentColor = 0xFF38BDF8.toInt(),
        secondaryAccent = 0xFFF472B6.toInt(),
        surfaceColor = 0xFF1C1338.toInt()
    ),
    // Deep arctic aurora 6-color emerald, cyan, violet, and sapphire northern lights mix.
    AURORA(
        id = "aurora",
        label = "Aurora",
        gradientColors = intArrayOf(
            0xFF041024.toInt(),
            0xFF0A3A54.toInt(),
            0xFF0D7C72.toInt(),
            0xFF145388.toInt(),
            0xFF312E81.toInt(),
            0xFF065F46.toInt()
        ),
        baseColor = 0xFF04070D.toInt(),
        accentColor = 0xFF2DD4BF.toInt(),
        secondaryAccent = 0xFF38BDF8.toInt(),
        surfaceColor = 0xFF0E1726.toInt()
    ),
    // Warm sunset spectrum mixing 6 plum, magenta, ruby, coral, amber, and indigo tones.
    SUNSET_SPECTRUM(
        id = "sunset",
        label = "Sunset Glow",
        gradientColors = intArrayOf(
            0xFF1E0830.toInt(),
            0xFF6B1D73.toInt(),
            0xFFBE185D.toInt(),
            0xFFEA580C.toInt(),
            0xFFF59E0B.toInt(),
            0xFF3730A3.toInt()
        ),
        baseColor = 0xFF1B092B.toInt(),
        accentColor = 0xFFFB923C.toInt(),
        secondaryAccent = 0xFFF43F5E.toInt(),
        surfaceColor = 0xFF28122E.toInt()
    ),
    // Electric ultraviolet, magenta, cyan, teal, cobalt, and orchid 6-color cyber prism.
    CYBER_PRISM(
        id = "cyber",
        label = "Neon Prism",
        gradientColors = intArrayOf(
            0xFF0B0524.toInt(),
            0xFF5B21B6.toInt(),
            0xFFDB2777.toInt(),
            0xFF0284C7.toInt(),
            0xFF0D9488.toInt(),
            0xFF4338CA.toInt()
        ),
        baseColor = 0xFF09051F.toInt(),
        accentColor = 0xFFE879F9.toInt(),
        secondaryAccent = 0xFF22D3EE.toInt(),
        surfaceColor = 0xFF181036.toInt()
    ),
    // Layered ocean mist 6-color cobalt, cerulean, aqua, indigo, and seafoam mix.
    AMBIENT(
        id = "ambient",
        label = "Ocean Mist",
        gradientColors = intArrayOf(
            0xFF061026.toInt(),
            0xFF1D4ED8.toInt(),
            0xFF0891B2.toInt(),
            0xFF4F46E5.toInt(),
            0xFF0F766E.toInt(),
            0xFF1E1B4B.toInt()
        ),
        baseColor = 0xFF090D16.toInt(),
        accentColor = 0xFF60A5FA.toInt(),
        secondaryAccent = 0xFFA78BFA.toInt(),
        surfaceColor = 0xFF131B2C.toInt()
    ),
    // Emerald, jade, lagoon, moss, and cyan 6-color rainforest gradient mix.
    EMERALD_AURA(
        id = "emerald",
        label = "Emerald Aura",
        gradientColors = intArrayOf(
            0xFF041410.toInt(),
            0xFF065F46.toInt(),
            0xFF10B981.toInt(),
            0xFF0284C7.toInt(),
            0xFF115E59.toInt(),
            0xFF3F6212.toInt()
        ),
        baseColor = 0xFF041410.toInt(),
        accentColor = 0xFF34D399.toInt(),
        secondaryAccent = 0xFF2DD4BF.toInt(),
        surfaceColor = 0xFF0B241E.toInt()
    ),
    // Warm twilight plum, crimson, tangerine, violet, and midnight blue 6-color dusk mix.
    DUSK(
        id = "dusk",
        label = "Twilight Dusk",
        gradientColors = intArrayOf(
            0xFF0E091A.toInt(),
            0xFF4A155A.toInt(),
            0xFF9D174D.toInt(),
            0xFFC2410C.toInt(),
            0xFF312E81.toInt(),
            0xFF7C2D12.toInt()
        ),
        baseColor = 0xFF0E0B1A.toInt(),
        accentColor = 0xFFF472B6.toInt(),
        secondaryAccent = 0xFFFB923C.toInt(),
        surfaceColor = 0xFF21132A.toInt()
    ),
    // Pure black OLED-friendly minimalist mode using only subtle dynamic sky wash.
    OLED_DARK(
        id = "oled",
        label = "Pure OLED",
        gradientColors = intArrayOf(
            0xFF000000.toInt(),
            0xFF030712.toInt(),
            0xFF000000.toInt()
        ),
        baseColor = 0xFF000000.toInt(),
        accentColor = 0xFF22D3EE.toInt(),
        secondaryAccent = 0xFFE2E8F0.toInt(),
        surfaceColor = 0xFF0D1016.toInt()
    );

    val wallpaperRes: Int?
        get() = null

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
    val showAmPm: Boolean = true,
    val showDate: Boolean = true,
    val autoRamClear: Boolean = true,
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
    val glassTransparency: Float = 0.78f,
    val themePatternSeed: Long = kotlin.random.Random.nextLong()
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
