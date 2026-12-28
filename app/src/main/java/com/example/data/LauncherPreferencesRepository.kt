/*
 * ============================================================================
 * File: LauncherPreferencesRepository.kt
 * Why it exists: Persists minimalist TV Home preferences (theme, focus style,
 *                visible slots, clock format, custom order, hidden apps).
 * What it does: Wraps Android's SharedPreferences with typed pure Kotlin state
 *               and instant listener callbacks — zero extra libraries needed.
 * ============================================================================
 */
package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.R
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme

class LauncherPreferencesRepository(private val context: Context) {

    // Private SharedPreferences file keeping settings compact (< 4 KB).
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // UI change listener invoked immediately after every saved update.
    private var listener: ((LauncherPreferences) -> Unit)? = null

    // Baseline defaults sourced from res/values/config.xml instead of hardcoded literals.
    private val defaultPrefs: LauncherPreferences = readConfigDefaults()

    // In-memory snapshot to prevent repeated disk reads during glide frames.
    @Volatile
    var current: LauncherPreferences = readFromDisk()
        private set

    // Registers a callback triggered whenever preferences change.
    fun setOnChangeListener(onChange: ((LauncherPreferences) -> Unit)?) {
        listener = onChange
    }

    private fun readConfigDefaults(): LauncherPreferences {
        return try {
            val res = context.resources
            LauncherPreferences(
                theme = LauncherTheme.fromId(res.getString(R.string.default_theme_id)),
                focusStyle = FocusStyle.fromId(res.getString(R.string.default_glass_style)),
                visibleSlots = res.getInteger(R.integer.default_dock_slots).coerceIn(3, 7),
                ambientGlowEnabled = res.getBoolean(R.bool.ambient_glow),
                compactTopMenu = res.getBoolean(R.bool.top_menu),
                colorizeWifiStatus = res.getBoolean(R.bool.wifi_status_color),
                use24HourClock = false,
                showGreeting = true,
                autoRamClear = true,
                showLibraryTile = false,
                skyIntensity = (res.getInteger(R.integer.default_sky_intensity) / 100f).coerceIn(0f, 1f)
            )
        } catch (_: Throwable) {
            LauncherPreferences()
        }
    }

    // Restores all saved preferences safely with bounded slot count (3..7).
    private fun readFromDisk(): LauncherPreferences {
        return LauncherPreferences(
            theme = LauncherTheme.fromId(prefs.getString(KEY_THEME, defaultPrefs.theme.id)),
            focusStyle = FocusStyle.fromId(prefs.getString(KEY_FOCUS_STYLE, defaultPrefs.focusStyle.id)),
            visibleSlots = prefs.getInt(KEY_VISIBLE_SLOTS, defaultPrefs.visibleSlots).coerceIn(3, 7),
            ambientGlowEnabled = prefs.getBoolean(KEY_AMBIENT_GLOW, defaultPrefs.ambientGlowEnabled),
            compactTopMenu = prefs.getBoolean(KEY_COMPACT_MENU, defaultPrefs.compactTopMenu),
            colorizeWifiStatus = prefs.getBoolean(KEY_COLOR_WIFI, defaultPrefs.colorizeWifiStatus),
            use24HourClock = prefs.getBoolean(KEY_CLOCK_24H, defaultPrefs.use24HourClock),
            showGreeting = prefs.getBoolean(KEY_SHOW_GREETING, defaultPrefs.showGreeting),
            showAmPm = prefs.getBoolean(KEY_SHOW_AM_PM, defaultPrefs.showAmPm),
            showDate = prefs.getBoolean(KEY_SHOW_DATE, defaultPrefs.showDate),
            autoRamClear = prefs.getBoolean(KEY_AUTO_RAM_CLEAR, defaultPrefs.autoRamClear),
            showLibraryTile = false,
            skyIntensity = prefs.getFloat(KEY_SKY_INTENSITY, defaultPrefs.skyIntensity).coerceIn(0f, 1f),
            appOrder = decodeList(prefs.getString(KEY_APP_ORDER, "")),
            hiddenPackages = decodeList(prefs.getString(KEY_HIDDEN_SET, "")).toSet(),
            wallpaperMode = prefs.getString(KEY_WP_MODE, defaultPrefs.wallpaperMode) ?: LauncherPreferences.WALLPAPER_PRESET,
            wallpaperPaths = decodeList(prefs.getString(KEY_WP_PATHS, "")),
            wallpaperSlideSecs = prefs.getInt(KEY_WP_INTERVAL, defaultPrefs.wallpaperSlideSecs).coerceIn(10, 600),
            wallpaperZoom = prefs.getFloat(KEY_WP_ZOOM, defaultPrefs.wallpaperZoom).coerceIn(1.0f, 2.5f),
            wallpaperOffsetX = prefs.getFloat(KEY_WP_OX, defaultPrefs.wallpaperOffsetX).coerceIn(-1f, 1f),
            wallpaperOffsetY = prefs.getFloat(KEY_WP_OY, defaultPrefs.wallpaperOffsetY).coerceIn(-1f, 1f),
            wallpaperDim = prefs.getFloat(KEY_WP_DIM, defaultPrefs.wallpaperDim).coerceIn(0f, 0.75f),
            glassTransparency = prefs.getFloat(KEY_GLASS_TRANSPARENCY, defaultPrefs.glassTransparency).coerceIn(0.50f, 0.99f)
        )
    }

    // Applies transformation, persists asynchronously via apply(), and notifies UI only if changed.
    fun update(transform: (LauncherPreferences) -> LauncherPreferences) {
        val next = transform(current)
        if (next == current) return
        current = next
        prefs.edit()
            .putString(KEY_THEME, next.theme.id)
            .putString(KEY_FOCUS_STYLE, next.focusStyle.id)
            .putInt(KEY_VISIBLE_SLOTS, next.visibleSlots)
            .putBoolean(KEY_AMBIENT_GLOW, next.ambientGlowEnabled)
            .putBoolean(KEY_COMPACT_MENU, next.compactTopMenu)
            .putBoolean(KEY_COLOR_WIFI, next.colorizeWifiStatus)
            .putBoolean(KEY_CLOCK_24H, next.use24HourClock)
            .putBoolean(KEY_SHOW_GREETING, next.showGreeting)
            .putBoolean(KEY_SHOW_AM_PM, next.showAmPm)
            .putBoolean(KEY_SHOW_DATE, next.showDate)
            .putBoolean(KEY_AUTO_RAM_CLEAR, next.autoRamClear)
            .putBoolean(KEY_SHOW_LIBRARY, false)
            .putFloat(KEY_SKY_INTENSITY, next.skyIntensity)
            .putString(KEY_APP_ORDER, encodeList(next.appOrder))
            .putString(KEY_HIDDEN_SET, encodeList(next.hiddenPackages.toList()))
            .putString(KEY_WP_MODE, next.wallpaperMode)
            .putString(KEY_WP_PATHS, encodeList(next.wallpaperPaths))
            .putInt(KEY_WP_INTERVAL, next.wallpaperSlideSecs)
            .putFloat(KEY_WP_ZOOM, next.wallpaperZoom)
            .putFloat(KEY_WP_OX, next.wallpaperOffsetX)
            .putFloat(KEY_WP_OY, next.wallpaperOffsetY)
            .putFloat(KEY_WP_DIM, next.wallpaperDim)
            .putFloat(KEY_GLASS_TRANSPARENCY, next.glassTransparency.coerceIn(0.50f, 0.99f))
            .apply()
        listener?.invoke(next)
    }

    // Clears all saved tweaks back to factory defaults.
    fun resetDefaults() {
        prefs.edit().clear().apply()
        current = defaultPrefs
        listener?.invoke(defaultPrefs)
    }

    // Serializes a package list cleanly with a separator invalid in Android package names.
    private fun encodeList(items: List<String>): String {
        return items.filter { it.isNotBlank() }.distinct().joinToString(SEPARATOR)
    }

    // Splits a serialized package string back into a Kotlin list.
    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }
    }

    companion object {
        private const val PREFS_NAME = "tv_home_prefs"
        private const val SEPARATOR = "|"

        private const val KEY_THEME = "theme"
        private const val KEY_FOCUS_STYLE = "focus_style"
        private const val KEY_VISIBLE_SLOTS = "visible_slots"
        private const val KEY_AMBIENT_GLOW = "ambient_glow"
        private const val KEY_COMPACT_MENU = "compact_menu"
        private const val KEY_COLOR_WIFI = "color_wifi"
        private const val KEY_CLOCK_24H = "clock_24h"
        private const val KEY_SHOW_GREETING = "show_greeting"
        private const val KEY_SHOW_AM_PM = "show_am_pm"
        private const val KEY_SHOW_DATE = "show_date"
        private const val KEY_AUTO_RAM_CLEAR = "auto_ram_clear"
        private const val KEY_SHOW_LIBRARY = "show_library"
        private const val KEY_SKY_INTENSITY = "sky_intensity"
        private const val KEY_APP_ORDER = "app_order"
        private const val KEY_HIDDEN_SET = "hidden_set"
        private const val KEY_WP_MODE = "wp_mode"
        private const val KEY_WP_PATHS = "wp_paths"
        private const val KEY_WP_INTERVAL = "wp_interval"
        private const val KEY_WP_ZOOM = "wp_zoom"
        private const val KEY_WP_OX = "wp_ox"
        private const val KEY_WP_OY = "wp_oy"
        private const val KEY_WP_DIM = "wp_dim"
        private const val KEY_GLASS_TRANSPARENCY = "glass_transparency"
    }
}
