// ============================================================================
// File: LauncherViewModel.kt
// Why it exists: Holds and coordinates all state and user actions for TV Home
//                following the MVVM architecture pattern.
// What it does: Combines installed apps, DataStore preferences, live network
//               status, and a gentle clock tick into one StateFlow<LauncherUiState>.
//               Handles launching apps, pinning/unpinning dock favorites, hiding
//               and restoring apps, D-pad/touch reordering, and settings updates.
// ============================================================================
package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDiscoveryRepository
import com.example.data.LauncherPreferencesRepository
import com.example.data.NetworkMonitor
import com.example.model.FocusHighlightStyle
import com.example.model.LauncherConfig
import com.example.model.LauncherOverlay
import com.example.model.LauncherThemePreset
import com.example.model.LauncherUiState
import com.example.model.TvAppInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = LauncherPreferencesRepository(application)
    private val appRepo = AppDiscoveryRepository(application)
    private val networkMonitor = NetworkMonitor(application)

    private val installedApps = MutableStateFlow<List<TvAppInfo>>(emptyList())
    private val appsLoaded = MutableStateFlow(false)

    private val _uiState = MutableStateFlow(LauncherUiState())
    val uiState: StateFlow<LauncherUiState> = _uiState.asStateFlow()

    init {
        // Reload the installed app list whenever packages are added, updated, or removed
        viewModelScope.launch {
            appRepo.observePackageChanges().collect {
                installedApps.value = appRepo.loadInstalledApps()
                appsLoaded.value = true
            }
        }

        // Merge preferences, installed apps, and live connectivity into a single UI state stream
        viewModelScope.launch {
            combine(
                prefsRepo.configFlow,
                installedApps,
                networkMonitor.observeNetworkStatus(),
                appsLoaded,
            ) { config, apps, netStatus, loaded ->
                Triple(config, apps, netStatus) to loaded
            }.collect { (triple, loaded) ->
                val (config, apps, netStatus) = triple
                val partitioned = partitionApps(apps, config)
                _uiState.update { current ->
                    // Preserve focus on the current app if it is still visible; otherwise pick the first tile
                    val validFocus = current.focusedPackage?.takeIf { pkg ->
                        partitioned.dock.any { it.packageName == pkg } ||
                            partitioned.grid.any { it.packageName == pkg }
                    } ?: partitioned.dock.firstOrNull()?.packageName
                        ?: partitioned.grid.firstOrNull()?.packageName

                    current.copy(
                        isLoading = !loaded,
                        config = config,
                        allApps = apps,
                        dockApps = partitioned.dock,
                        gridApps = partitioned.grid,
                        hiddenApps = partitioned.hidden,
                        focusedPackage = validFocus,
                        networkStatus = netStatus,
                    )
                }
            }
        }

        // Lightweight clock ticker refreshing every 10s to keep the minute display accurate
        viewModelScope.launch {
            while (isActive) {
                _uiState.update { it.copy(currentTimeMillis = System.currentTimeMillis()) }
                delay(10_000L)
            }
        }
    }

    // Internal helper container separating Home dock, Home grid, and hidden apps
    private data class PartitionedApps(
        val dock: List<TvAppInfo>,
        val grid: List<TvAppInfo>,
        val hidden: List<TvAppInfo>,
    )

    // Splits discovered apps into dock favorites, main grid, and hidden sections using saved ordering
    private fun partitionApps(
        apps: List<TvAppInfo>,
        config: LauncherConfig,
    ): PartitionedApps {
        val byPkg = apps.associateBy { it.packageName }
        val hidden = apps.filter { it.packageName in config.hiddenPackages }
        val visible = apps.filter { it.packageName !in config.hiddenPackages }
        val visibleByPkg = visible.associateBy { it.packageName }

        val dockList = mutableListOf<TvAppInfo>()
        val used = mutableSetOf<String>()

        if (config.dockOrder.isNotEmpty()) {
            // Respect the user's explicit dock order up to the configured dock slot limit
            for (pkg in config.dockOrder) {
                if (dockList.size >= config.dockSlots) break
                val app = visibleByPkg[pkg] ?: continue
                if (used.add(pkg)) dockList += app
            }
        } else {
            // On first launch, auto-populate the dock with top sorted apps (Leanback TV apps first)
            for (app in visible) {
                if (dockList.size >= config.dockSlots) break
                if (used.add(app.packageName)) dockList += app
            }
        }

        // Restore explicitly ordered grid apps next
        val gridList = mutableListOf<TvAppInfo>()
        for (pkg in config.gridOrder) {
            val app = visibleByPkg[pkg] ?: continue
            if (used.add(pkg)) gridList += app
        }

        // Append newly installed or previously unranked visible apps at the end
        for (app in visible) {
            if (used.add(app.packageName)) {
                if (dockList.size < config.dockSlots && config.dockOrder.isEmpty()) {
                    dockList += app
                } else {
                    gridList += app
                }
            }
        }

        val orderedHidden = hidden.sortedBy { byPkg[it.packageName]?.label?.lowercase() ?: it.packageName }
        return PartitionedApps(dock = dockList, grid = gridList, hidden = orderedHidden)
    }

    // Updates the currently focused app so the spotlight title and ambient glow follow D-pad focus
    fun onAppFocused(packageName: String) {
        if (_uiState.value.focusedPackage != packageName) {
            _uiState.update { it.copy(focusedPackage = packageName) }
        }
    }

    // Opens the clicked app, or commits the current move if the user is in reorder mode
    fun launchApp(app: TvAppInfo) {
        if (_uiState.value.isReordering) {
            finishMove()
            return
        }
        val launched = appRepo.launchApp(app)
        if (!launched) {
            showStatus("Unable to open ${app.label}")
        }
    }

    // Opens the Android App Info page for the selected package
    fun openAppInfo(app: TvAppInfo) {
        dismissTileMenu()
        appRepo.openAppInfo(app.packageName)
    }

    // Closes overlays and navigates to Wi-Fi/Network settings
    fun openWifiSettings() {
        closeOverlay()
        appRepo.openWifiSettings()
    }

    // Closes overlays and navigates to main Android system settings
    fun openSystemSettings() {
        closeOverlay()
        appRepo.openSystemSettings()
    }

    // Closes overlays and opens the Default Home App selector
    fun openHomeSettings() {
        closeOverlay()
        appRepo.openHomeSettings()
    }

    // Opens TV hardware input switcher or falls back to display settings
    fun openTvInputs() {
        closeOverlay()
        val opened = appRepo.openTvInputs()
        if (!opened) {
            showStatus("Opened display settings")
        }
    }

    // Displays one modal overlay (Settings, Top Menu, App Library, or Screensaver)
    fun showOverlay(overlay: LauncherOverlay) {
        _uiState.update {
            it.copy(
                activeOverlay = overlay,
                tileMenuApp = null,
                librarySearchQuery = if (overlay == LauncherOverlay.APP_LIBRARY) "" else it.librarySearchQuery,
            )
        }
    }

    // Closes whichever modal overlay is currently open
    fun closeOverlay() {
        _uiState.update { it.copy(activeOverlay = LauncherOverlay.NONE) }
    }

    // Opens the long-press / Menu-key action dialog for a specific app tile
    fun openTileMenu(app: TvAppInfo) {
        _uiState.update {
            it.copy(
                tileMenuApp = app,
                focusedPackage = app.packageName,
            )
        }
    }

    // Dismisses the app tile action dialog
    fun dismissTileMenu() {
        _uiState.update { it.copy(tileMenuApp = null) }
    }

    // Updates the live search text inside the App Library drawer
    fun updateLibrarySearch(query: String) {
        _uiState.update { it.copy(librarySearchQuery = query) }
    }

    // Pins a grid app into the favorites dock, or moves a dock app back down to the grid
    fun pinOrUnpinDock(app: TvAppInfo) {
        dismissTileMenu()
        viewModelScope.launch {
            val state = _uiState.value
            val dock = state.dockApps.map { it.packageName }.toMutableList()
            val grid = state.gridApps.map { it.packageName }.toMutableList()
            val pkg = app.packageName

            if (pkg in dock) {
                dock.remove(pkg)
                if (pkg !in grid) grid.add(0, pkg)
                showStatus("${app.label} moved to grid")
            } else {
                grid.remove(pkg)
                // If the dock is full, demote the rightmost favorite into the top of the grid
                if (dock.size >= state.config.dockSlots) {
                    val demoted = dock.removeAt(dock.lastIndex)
                    grid.add(0, demoted)
                }
                dock.add(pkg)
                showStatus("${app.label} pinned to dock")
            }
            prefsRepo.saveOrders(dock, grid)
        }
    }

    // Hides an app from Home without uninstalling it (can be restored from App Library)
    fun hideFromHome(app: TvAppInfo) {
        dismissTileMenu()
        viewModelScope.launch {
            val state = _uiState.value
            val hidden = state.config.hiddenPackages.toMutableSet().apply { add(app.packageName) }
            val dock = state.dockApps.map { it.packageName }.filterNot { it == app.packageName }
            val grid = state.gridApps.map { it.packageName }.filterNot { it == app.packageName }
            prefsRepo.saveOrders(dock, grid)
            prefsRepo.setHiddenPackages(hidden)
            showStatus("${app.label} hidden — restore anytime in App Library")
        }
    }

    // Restores a previously hidden app back into the Home screen grid
    fun restoreToHome(app: TvAppInfo) {
        viewModelScope.launch {
            val state = _uiState.value
            val hidden = state.config.hiddenPackages.toMutableSet().apply { remove(app.packageName) }
            val dock = state.dockApps.map { it.packageName }
            val grid = state.gridApps.map { it.packageName }.toMutableList()
            if (app.packageName !in dock && app.packageName !in grid) {
                grid.add(0, app.packageName)
            }
            prefsRepo.setHiddenPackages(hidden)
            prefsRepo.saveOrders(dock, grid)
            showStatus("${app.label} restored to Home")
        }
    }

    // Enters reorder mode for the selected app and snapshots the previous order for Cancel support
    fun startMove(app: TvAppInfo) {
        val state = _uiState.value
        _uiState.update {
            it.copy(
                tileMenuApp = null,
                movingPackage = app.packageName,
                focusedPackage = app.packageName,
                moveSnapshotDock = state.dockApps.map { a -> a.packageName },
                moveSnapshotGrid = state.gridApps.map { a -> a.packageName },
            )
        }
    }

    // Shifts the actively moving app horizontally or vertically across the dock and grid
    fun moveSelectedBy(deltaCol: Int, deltaRow: Int) {
        val state = _uiState.value
        val pkg = state.movingPackage ?: return
        val dock = state.dockApps.map { it.packageName }.toMutableList()
        val grid = state.gridApps.map { it.packageName }.toMutableList()
        val cols = state.config.columns.coerceAtLeast(1)

        val dockIndex = dock.indexOf(pkg)
        val gridIndex = grid.indexOf(pkg)

        var changed = false
        if (dockIndex >= 0) {
            // Reordering inside the favorites dock row
            if (deltaCol != 0) {
                val target = (dockIndex + deltaCol).coerceIn(0, (dock.size - 1).coerceAtLeast(0))
                if (target != dockIndex) {
                    dock.removeAt(dockIndex)
                    dock.add(target, pkg)
                    changed = true
                }
            } else if (deltaRow > 0 && grid.isNotEmpty()) {
                // Move down from dock into the first row of the grid
                dock.removeAt(dockIndex)
                val targetGrid = dockIndex.coerceAtMost(grid.size)
                grid.add(targetGrid, pkg)
                changed = true
            }
        } else if (gridIndex >= 0) {
            // Reordering inside the main app grid
            if (deltaCol != 0) {
                val target = (gridIndex + deltaCol).coerceIn(0, (grid.size - 1).coerceAtLeast(0))
                if (target != gridIndex) {
                    grid.removeAt(gridIndex)
                    grid.add(target, pkg)
                    changed = true
                }
            } else if (deltaRow < 0) {
                if (gridIndex < cols) {
                    // Promote from top grid row up into the dock band
                    grid.removeAt(gridIndex)
                    val targetDock = gridIndex.coerceAtMost(dock.size)
                    dock.add(targetDock, pkg)
                    if (dock.size > state.config.dockSlots) {
                        val overflow = dock.removeAt(dock.lastIndex)
                        grid.add(0, overflow)
                    }
                    changed = true
                } else {
                    val target = (gridIndex - cols).coerceAtLeast(0)
                    grid.removeAt(gridIndex)
                    grid.add(target, pkg)
                    changed = true
                }
            } else if (deltaRow > 0) {
                val target = (gridIndex + cols).coerceAtMost((grid.size - 1).coerceAtLeast(0))
                if (target != gridIndex) {
                    grid.removeAt(gridIndex)
                    grid.add(target, pkg)
                    changed = true
                }
            }
        }

        if (changed) {
            viewModelScope.launch {
                prefsRepo.saveOrders(dock, grid)
            }
        }
    }

    // Commits the new app position and exits reorder mode
    fun finishMove() {
        _uiState.update {
            it.copy(
                movingPackage = null,
                moveSnapshotDock = emptyList(),
                moveSnapshotGrid = emptyList(),
            )
        }
    }

    // Exits reorder mode and reverts dock/grid order back to the saved snapshot
    fun cancelMove() {
        val state = _uiState.value
        val snapDock = state.moveSnapshotDock
        val snapGrid = state.moveSnapshotGrid
        _uiState.update {
            it.copy(
                movingPackage = null,
                moveSnapshotDock = emptyList(),
                moveSnapshotGrid = emptyList(),
            )
        }
        if (snapDock.isNotEmpty() || snapGrid.isNotEmpty()) {
            viewModelScope.launch {
                prefsRepo.saveOrders(snapDock, snapGrid)
            }
        }
    }

    // --- Settings update helpers forwarding user choices to DataStore ---

    fun selectTheme(preset: LauncherThemePreset) {
        viewModelScope.launch { prefsRepo.applyTheme(preset) }
    }

    fun setDockBand(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateDockBand(enabled) }
    }

    fun setDockGlass(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateDockGlass(enabled) }
    }

    fun setAmbientGlow(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateAmbientGlow(enabled) }
    }

    fun setTopMenu(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateTopMenu(enabled) }
    }

    fun setVpnPill(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateVpnPill(enabled) }
    }

    fun setWifiStatusColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateWifiStatusColor(enabled) }
    }

    fun set24HourClock(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update24HourClock(enabled) }
    }

    fun setShowLibraryTile(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateShowLibraryTile(enabled) }
    }

    fun setSkyIntensity(value: Int) {
        viewModelScope.launch { prefsRepo.updateSkyIntensity(value) }
    }

    fun setColumns(columns: Int) {
        viewModelScope.launch { prefsRepo.updateColumns(columns) }
    }

    fun setDockSlots(slots: Int) {
        viewModelScope.launch { prefsRepo.updateDockSlots(slots) }
    }

    fun setFocusStyle(style: FocusHighlightStyle) {
        viewModelScope.launch { prefsRepo.updateFocusStyle(style) }
    }

    // Resets all preferences, hidden apps, and ordering back to default values
    fun resetDefaults() {
        viewModelScope.launch {
            prefsRepo.resetDefaults()
            showStatus("Launcher reset to defaults")
        }
    }

    // Clears the transient snackbar message once displayed
    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    // Queues a short snackbar message shown at the bottom of the launcher
    private fun showStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }
}
