// ============================================================================
// File: LauncherPreferencesRepository.kt
// Why it exists: Persists user launcher settings and custom app ordering locally
//                so choices survive app restarts and device reboots.
// What it does: Wraps Jetpack DataStore Preferences and exposes a reactive
//               Flow<LauncherConfig> along with suspend setters for themes,
//               dock/grid options, clock preferences, hidden apps, and ordering.
// ============================================================================
package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.FocusHighlightStyle
import com.example.model.LauncherConfig
import com.example.model.LauncherThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Singleton DataStore instance scoped to the application Context
private val Context.launcherDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cleanyourtv_config",
)

class LauncherPreferencesRepository(private val context: Context) {

    // Typed preference keys mirroring CleanYourTV's config.xml / config.json options
    private object Keys {
        val THEME_ID = stringPreferencesKey("theme_id")
        val DOCK_BAND = booleanPreferencesKey("dock_band")
        val DOCK_GLASS = booleanPreferencesKey("dock_glass")
        val AMBIENT_GLOW = booleanPreferencesKey("ambient_glow")
        val TOP_MENU = booleanPreferencesKey("top_menu")
        val VPN_PILL = booleanPreferencesKey("vpn_pill")
        val WIFI_STATUS_COLOR = booleanPreferencesKey("wifi_status_color")
        val USE_24H_CLOCK = booleanPreferencesKey("use_24h_clock")
        val SHOW_APP_LIBRARY_TILE = booleanPreferencesKey("show_app_library_tile")
        val SKY_INTENSITY = intPreferencesKey("sky_intensity")
        val COLUMNS = intPreferencesKey("columns")
        val DOCK_SLOTS = intPreferencesKey("dock_slots")
        val FOCUS_STYLE = stringPreferencesKey("focus_style")
        val DOCK_ORDER = stringPreferencesKey("dock_order")
        val GRID_ORDER = stringPreferencesKey("grid_order")
        val HIDDEN_PACKAGES = stringSetPreferencesKey("hidden_packages")
    }

    // Reactive stream emitting an updated LauncherConfig whenever any preference changes
    val configFlow: Flow<LauncherConfig> = context.launcherDataStore.data.map { prefs ->
        LauncherConfig(
            themeId = prefs[Keys.THEME_ID] ?: LauncherThemePreset.AURORA.id,
            dockBand = prefs[Keys.DOCK_BAND] ?: true,
            dockGlass = prefs[Keys.DOCK_GLASS] ?: true,
            ambientGlow = prefs[Keys.AMBIENT_GLOW] ?: true,
            topMenu = prefs[Keys.TOP_MENU] ?: false,
            vpnPill = prefs[Keys.VPN_PILL] ?: true,
            wifiStatusColor = prefs[Keys.WIFI_STATUS_COLOR] ?: true,
            use24HourClock = prefs[Keys.USE_24H_CLOCK] ?: false,
            showAppLibraryTile = prefs[Keys.SHOW_APP_LIBRARY_TILE] ?: true,
            // Clamp numeric settings to safe UI ranges in case stored data was edited or out of bounds
            skyIntensity = (prefs[Keys.SKY_INTENSITY] ?: 55).coerceIn(0, 100),
            columns = (prefs[Keys.COLUMNS] ?: 5).coerceIn(2, 7),
            dockSlots = (prefs[Keys.DOCK_SLOTS] ?: 5).coerceIn(3, 7),
            focusStyle = FocusHighlightStyle.fromId(
                prefs[Keys.FOCUS_STYLE] ?: FocusHighlightStyle.GLASS.id,
            ),
            dockOrder = decodeList(prefs[Keys.DOCK_ORDER]),
            gridOrder = decodeList(prefs[Keys.GRID_ORDER]),
            hiddenPackages = prefs[Keys.HIDDEN_PACKAGES] ?: emptySet(),
        )
    }

    // Applies a theme preset and updates all visual defaults associated with that preset
    suspend fun applyTheme(preset: LauncherThemePreset) {
        context.launcherDataStore.edit { prefs ->
            prefs[Keys.THEME_ID] = preset.id
            prefs[Keys.DOCK_BAND] = preset.defaultDockBand
            prefs[Keys.DOCK_GLASS] = preset.defaultDockGlass
            prefs[Keys.AMBIENT_GLOW] = preset.defaultAmbientGlow
            prefs[Keys.SKY_INTENSITY] = preset.defaultSkyIntensity
            prefs[Keys.FOCUS_STYLE] = preset.defaultFocusStyle.id
        }
    }

    // Toggles whether a background panel band is drawn behind the favorites dock row
    suspend fun updateDockBand(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.DOCK_BAND] = enabled }
    }

    // Toggles translucent frosted-glass styling vs dark solid fill for the dock band
    suspend fun updateDockGlass(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.DOCK_GLASS] = enabled }
    }

    // Toggles the radial ambient glow tinted by the currently focused app tile
    suspend fun updateAmbientGlow(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.AMBIENT_GLOW] = enabled }
    }

    // Toggles compact Google TV-style single gear button vs separate top bar pills
    suspend fun updateTopMenu(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.TOP_MENU] = enabled }
    }

    // Toggles visibility of the VPN status pill in the top bar
    suspend fun updateVpnPill(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.VPN_PILL] = enabled }
    }

    // Toggles semantic green/amber/red tinting on the Wi-Fi status icon
    suspend fun updateWifiStatusColor(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.WIFI_STATUS_COLOR] = enabled }
    }

    // Switches between 24-hour and 12-hour clock formatting on Home and Screensaver
    suspend fun update24HourClock(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.USE_24H_CLOCK] = enabled }
    }

    // Shows or hides the trailing App Library shortcut tile in the home app grid
    suspend fun updateShowLibraryTile(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.SHOW_APP_LIBRARY_TILE] = enabled }
    }

    // Persists clock-synced dynamic sky gradient opacity (0 = off, 100 = strongest)
    suspend fun updateSkyIntensity(value: Int) {
        context.launcherDataStore.edit { it[Keys.SKY_INTENSITY] = value.coerceIn(0, 100) }
    }

    // Persists the desired number of app tiles per row in the home grid
    suspend fun updateColumns(columns: Int) {
        context.launcherDataStore.edit { it[Keys.COLUMNS] = columns.coerceIn(2, 7) }
    }

    // Persists how many favorite apps can live in the top dock band
    suspend fun updateDockSlots(slots: Int) {
        context.launcherDataStore.edit { it[Keys.DOCK_SLOTS] = slots.coerceIn(3, 7) }
    }

    // Persists the selected focus highlight style (GLASS sheen vs sharp RIM border)
    suspend fun updateFocusStyle(style: FocusHighlightStyle) {
        context.launcherDataStore.edit { it[Keys.FOCUS_STYLE] = style.id }
    }

    // Saves the exact ordered package lists for both the dock row and main app grid
    suspend fun saveOrders(dockOrder: List<String>, gridOrder: List<String>) {
        context.launcherDataStore.edit { prefs ->
            prefs[Keys.DOCK_ORDER] = encodeList(dockOrder)
            prefs[Keys.GRID_ORDER] = encodeList(gridOrder)
        }
    }

    // Saves the set of package names hidden from the Home screen (restorable via App Library)
    suspend fun setHiddenPackages(hidden: Set<String>) {
        context.launcherDataStore.edit { it[Keys.HIDDEN_PACKAGES] = hidden }
    }

    // Clears all stored preferences so the launcher reverts cleanly to factory defaults
    suspend fun resetDefaults() {
        context.launcherDataStore.edit { it.clear() }
    }

    // Serializes an ordered list of package names into a pipe-delimited string for DataStore
    private fun encodeList(list: List<String>): String =
        list.filter { it.isNotBlank() }.joinToString("|")

    // Restores a pipe-delimited string back into an ordered list of package names
    private fun decodeList(raw: String?): List<String> =
        if (raw.isNullOrBlank()) emptyList() else raw.split("|").filter { it.isNotBlank() }
}
