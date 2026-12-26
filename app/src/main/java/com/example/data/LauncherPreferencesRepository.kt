/*
 * ============================================================================
 * File: LauncherPreferencesRepository.kt
 * Why it exists: Persists every Quick Settings tweak, theme choice, dock list,
 *                custom tile order, and hidden apps cleanly on the device.
 * What it does: Wraps Android's lightweight SharedPreferences with typed pure
 *               Kotlin getters/setters and instant callback notification so
 *               no DataStore, Room, or Coroutines libraries are needed.
 * ============================================================================
 */
package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.FocusStyle
import com.example.model.LauncherPreferences
import com.example.model.LauncherTheme
import com.example.model.TileShape

class LauncherPreferencesRepository(context: Context) {

    // Private preferences file storing only compact text/boolean settings (< 4 KB).
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Optional UI change listener triggered immediately after every mutation.
    private var listener: ((LauncherPreferences) -> Unit)? = null

    // In-memory snapshot so reads during layout/focus events avoid repeated disk parsing.
    @Volatile
    var current: LauncherPreferences = readFromDisk()
        private set

    // Registers a callback invoked whenever preferences are updated.
    fun setOnChangeListener(onChange: ((LauncherPreferences) -> Unit)?) {
        listener = onChange
    }

    // Reads all saved fields from SharedPreferences and validates safe bounds.
    private fun readFromDisk(): LauncherPreferences {
        return LauncherPreferences(
            theme = LauncherTheme.fromId(prefs.getString(KEY_THEME, LauncherTheme.AURORA.id)),
            focusStyle = FocusStyle.fromId(prefs.getString(KEY_FOCUS_STYLE, FocusStyle.GLOW.id)),
            tileShape = TileShape.fromId(prefs.getString(KEY_TILE_SHAPE, TileShape.SQUIRCLE.id)),
            dockSlots = prefs.getInt(KEY_DOCK_SLOTS, 5).coerceIn(3, 7),
            gridColumns = prefs.getInt(KEY_GRID_COLUMNS, 5).coerceIn(3, 7),
            showDockBand = prefs.getBoolean(KEY_DOCK_BAND, true),
            frostedDockGlass = prefs.getBoolean(KEY_DOCK_GLASS, true),
            ambientGlowEnabled = prefs.getBoolean(KEY_AMBIENT_GLOW, true),
            compactTopMenu = prefs.getBoolean(KEY_COMPACT_MENU, true),
            showVpnPill = prefs.getBoolean(KEY_VPN_PILL, true),
            colorizeWifiStatus = prefs.getBoolean(KEY_COLOR_WIFI, true),
            use24HourClock = prefs.getBoolean(KEY_CLOCK_24H, false),
            showLibraryTile = prefs.getBoolean(KEY_SHOW_LIBRARY, true),
            skyIntensity = prefs.getFloat(KEY_SKY_INTENSITY, 0.6f).coerceIn(0f, 1f),
            dockPackages = decodeList(prefs.getString(KEY_DOCK_LIST, "")),
            appOrder = decodeList(prefs.getString(KEY_APP_ORDER, "")),
            hiddenPackages = decodeList(prefs.getString(KEY_HIDDEN_SET, "")).toSet()
        )
    }

    // Updates in-memory state, persists asynchronously with apply(), and notifies UI.
    fun update(transform: (LauncherPreferences) -> LauncherPreferences) {
        val next = transform(current)
        current = next
        prefs.edit()
            .putString(KEY_THEME, next.theme.id)
            .putString(KEY_FOCUS_STYLE, next.focusStyle.id)
            .putString(KEY_TILE_SHAPE, next.tileShape.id)
            .putInt(KEY_DOCK_SLOTS, next.dockSlots)
            .putInt(KEY_GRID_COLUMNS, next.gridColumns)
            .putBoolean(KEY_DOCK_BAND, next.showDockBand)
            .putBoolean(KEY_DOCK_GLASS, next.frostedDockGlass)
            .putBoolean(KEY_AMBIENT_GLOW, next.ambientGlowEnabled)
            .putBoolean(KEY_COMPACT_MENU, next.compactTopMenu)
            .putBoolean(KEY_VPN_PILL, next.showVpnPill)
            .putBoolean(KEY_COLOR_WIFI, next.colorizeWifiStatus)
            .putBoolean(KEY_CLOCK_24H, next.use24HourClock)
            .putBoolean(KEY_SHOW_LIBRARY, next.showLibraryTile)
            .putFloat(KEY_SKY_INTENSITY, next.skyIntensity)
            .putString(KEY_DOCK_LIST, encodeList(next.dockPackages))
            .putString(KEY_APP_ORDER, encodeList(next.appOrder))
            .putString(KEY_HIDDEN_SET, encodeList(next.hiddenPackages.toList()))
            .apply()
        listener?.invoke(next)
    }

    // Restores all preferences and custom layout ordering back to factory defaults.
    fun resetDefaults() {
        prefs.edit().clear().apply()
        val fresh = LauncherPreferences()
        current = fresh
        listener?.invoke(fresh)
    }

    // Serializes a string list using a safe separator that never appears in package names.
    private fun encodeList(items: List<String>): String {
        return items.filter { it.isNotBlank() }.distinct().joinToString(SEPARATOR)
    }

    // Parses a previously encoded package list back into a clean Kotlin List.
    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }
    }

    companion object {
        private const val PREFS_NAME = "tv_home_prefs"
        private const val SEPARATOR = "|"

        private const val KEY_THEME = "theme"
        private const val KEY_FOCUS_STYLE = "focus_style"
        private const val KEY_TILE_SHAPE = "tile_shape"
        private const val KEY_DOCK_SLOTS = "dock_slots"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_DOCK_BAND = "dock_band"
        private const val KEY_DOCK_GLASS = "dock_glass"
        private const val KEY_AMBIENT_GLOW = "ambient_glow"
        private const val KEY_COMPACT_MENU = "compact_menu"
        private const val KEY_VPN_PILL = "vpn_pill"
        private const val KEY_COLOR_WIFI = "color_wifi"
        private const val KEY_CLOCK_24H = "clock_24h"
        private const val KEY_SHOW_LIBRARY = "show_library"
        private const val KEY_SKY_INTENSITY = "sky_intensity"
        private const val KEY_DOCK_LIST = "dock_list"
        private const val KEY_APP_ORDER = "app_order"
        private const val KEY_HIDDEN_SET = "hidden_set"
    }
}
