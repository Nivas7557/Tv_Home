// ============================================================================
// File: MainActivity.kt
// Why it exists: Serves as the single entry-point Activity for TV Home
//                (declared as both LAUNCHER, LEANBACK_LAUNCHER, and HOME).
// What it does: Enables edge-to-edge dark system bars, binds LauncherViewModel,
//               renders HomeScreen beneath animated modal overlays (Top Menu,
//               Quick Settings Panel, App Library, Tile Actions, Screensaver),
//               shows status snackbars, and resets to Home when pressing Home.
// ============================================================================
package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.LauncherOverlay
import com.example.ui.screens.AppLibraryOverlay
import com.example.ui.screens.ClockScreensaverScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsOverlay
import com.example.ui.screens.TileActionOverlay
import com.example.ui.screens.TopMenuOverlay
import com.example.ui.theme.CleanYourTvTheme
import com.example.ui.theme.TvSurfaceElevated
import com.example.ui.theme.TvTextPrimary
import com.example.viewmodel.LauncherViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    // Sets up edge-to-edge dark window chrome and mounts the Compose TV launcher hierarchy
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val accentColor = uiState.config.activeTheme.accentColor
            val snackbarHostState = remember { SnackbarHostState() }

            // Display transient user feedback messages (e.g., pinned, hidden, reset) as snackbars
            LaunchedEffect(uiState.statusMessage) {
                val msg = uiState.statusMessage ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg)
                viewModel.clearStatusMessage()
            }

            // Pressing Back during reorder mode on Home saves the new layout and exits reorder mode
            BackHandler(
                enabled = uiState.isReordering &&
                    uiState.activeOverlay == LauncherOverlay.NONE &&
                    uiState.tileMenuApp == null,
            ) {
                viewModel.finishMove()
            }

            CleanYourTvTheme(accentColor = accentColor) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Always-present base layer: clock, spotlight, frosted dock, and app grid
                    HomeScreen(
                        uiState = uiState,
                        onAppFocused = viewModel::onAppFocused,
                        onLaunchApp = viewModel::launchApp,
                        onOpenTileMenu = viewModel::openTileMenu,
                        onMoveDirection = viewModel::moveSelectedBy,
                        onFinishMove = viewModel::finishMove,
                        onCancelMove = viewModel::cancelMove,
                        onInputsClick = viewModel::openTvInputs,
                        onWifiClick = viewModel::openWifiSettings,
                        onOpenOverlay = viewModel::showOverlay,
                    )

                    // Overlay 1: Compact Google TV-style top gear menu
                    AnimatedVisibility(
                        visible = uiState.activeOverlay == LauncherOverlay.TOP_MENU,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        TopMenuOverlay(
                            networkStatus = uiState.networkStatus,
                            accentColor = accentColor,
                            onInputsClick = viewModel::openTvInputs,
                            onWifiClick = viewModel::openWifiSettings,
                            onScreensaverClick = { viewModel.showOverlay(LauncherOverlay.SCREENSAVER) },
                            onLauncherSettingsClick = { viewModel.showOverlay(LauncherOverlay.SETTINGS) },
                            onHomeSettingsClick = viewModel::openHomeSettings,
                            onSystemSettingsClick = viewModel::openSystemSettings,
                            onDismiss = viewModel::closeOverlay,
                        )
                    }

                    // Overlay 2: Android TV Quick Settings Panel with instant customization tweaks
                    AnimatedVisibility(
                        visible = uiState.activeOverlay == LauncherOverlay.SETTINGS,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        SettingsOverlay(
                            config = uiState.config,
                            onSelectTheme = viewModel::selectTheme,
                            onDockBandChange = viewModel::setDockBand,
                            onDockGlassChange = viewModel::setDockGlass,
                            onAmbientGlowChange = viewModel::setAmbientGlow,
                            onTopMenuChange = viewModel::setTopMenu,
                            onVpnPillChange = viewModel::setVpnPill,
                            onWifiColorChange = viewModel::setWifiStatusColor,
                            on24HourClockChange = viewModel::set24HourClock,
                            onShowLibraryTileChange = viewModel::setShowLibraryTile,
                            onSkyIntensityChange = viewModel::setSkyIntensity,
                            onColumnsChange = viewModel::setColumns,
                            onDockSlotsChange = viewModel::setDockSlots,
                            onFocusStyleChange = viewModel::setFocusStyle,
                            onPreviewScreensaver = { viewModel.showOverlay(LauncherOverlay.SCREENSAVER) },
                            onOpenHomeSettings = viewModel::openHomeSettings,
                            onOpenSystemSettings = viewModel::openSystemSettings,
                            onResetDefaults = viewModel::resetDefaults,
                            onDismiss = viewModel::closeOverlay,
                        )
                    }

                    // Overlay 3: Searchable App Library and Hidden Apps restore hub
                    AnimatedVisibility(
                        visible = uiState.activeOverlay == LauncherOverlay.APP_LIBRARY,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        AppLibraryOverlay(
                            allApps = uiState.allApps,
                            hiddenPackages = uiState.config.hiddenPackages,
                            dockPackages = uiState.dockApps.map { it.packageName }.toSet(),
                            searchQuery = uiState.librarySearchQuery,
                            accentColor = accentColor,
                            onSearchChange = viewModel::updateLibrarySearch,
                            onLaunchApp = viewModel::launchApp,
                            onRestoreToHome = viewModel::restoreToHome,
                            onTogglePinDock = viewModel::pinOrUnpinDock,
                            onDismiss = viewModel::closeOverlay,
                        )
                    }

                    // Overlay 4: Long-press / Menu-key action dialog for a specific app tile
                    val selectedApp = uiState.tileMenuApp
                    AnimatedVisibility(
                        visible = selectedApp != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        if (selectedApp != null) {
                            TileActionOverlay(
                                app = selectedApp,
                                isPinnedInDock = uiState.dockApps.any { it.packageName == selectedApp.packageName },
                                accentColor = accentColor,
                                onOpen = {
                                    viewModel.dismissTileMenu()
                                    viewModel.launchApp(selectedApp)
                                },
                                onMove = { viewModel.startMove(selectedApp) },
                                onTogglePin = { viewModel.pinOrUnpinDock(selectedApp) },
                                onHide = { viewModel.hideFromHome(selectedApp) },
                                onAppInfo = { viewModel.openAppInfo(selectedApp) },
                                onDismiss = viewModel::dismissTileMenu,
                            )
                        }
                    }

                    // Overlay 5: Burn-in-safe drifting OLED Clock Screensaver
                    AnimatedVisibility(
                        visible = uiState.activeOverlay == LauncherOverlay.SCREENSAVER,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        ClockScreensaverScreen(
                            currentTimeMillis = uiState.currentTimeMillis,
                            use24HourClock = uiState.config.use24HourClock,
                            accentColor = accentColor,
                            onWake = viewModel::closeOverlay,
                        )
                    }

                    // Floating dark snackbar host for action confirmations
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 24.dp, start = 20.dp, end = 20.dp),
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(16.dp),
                            containerColor = TvSurfaceElevated,
                            contentColor = TvTextPrimary,
                        )
                    }
                }
            }
        }
    }

    // Standard Home launcher contract: pressing the remote's Home key returns cleanly to the root screen
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            viewModel.dismissTileMenu()
            viewModel.closeOverlay()
            viewModel.finishMove()
        }
    }
}
