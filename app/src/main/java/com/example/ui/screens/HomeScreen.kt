// ============================================================================
// File: HomeScreen.kt
// Why it exists: Implements the primary Apple TV-style Home screen layout.
// What it does: Combines AtmosphericBackdrop, TvTopBar, focused app spotlight
//               title, the frosted-glass Favorites dock band, the full app grid
//               (plus App Library tile), empty/loading states, and a floating
//               reorder bar so apps can be arranged via either touch or D-pad.
// ============================================================================
package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.LauncherOverlay
import com.example.model.LauncherUiState
import com.example.model.TvAppInfo
import com.example.ui.components.AppLibraryTile
import com.example.ui.components.AtmosphericBackdrop
import com.example.ui.components.TvAppTile
import com.example.ui.components.TvTopBar
import com.example.ui.theme.TvGlassRim
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary

// Primary TV Home screen adapting seamlessly between portrait phones and widescreen TV displays
@Composable
fun HomeScreen(
    uiState: LauncherUiState,
    onAppFocused: (String) -> Unit,
    onLaunchApp: (TvAppInfo) -> Unit,
    onOpenTileMenu: (TvAppInfo) -> Unit,
    onMoveDirection: (Int, Int) -> Unit,
    onFinishMove: () -> Unit,
    onCancelMove: () -> Unit,
    onInputsClick: () -> Unit,
    onWifiClick: () -> Unit,
    onOpenOverlay: (LauncherOverlay) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = uiState.config.activeTheme
    val focusedApp = uiState.focusedApp
    val ambientColor = focusedApp?.ambientColor ?: theme.accentColor

    Box(modifier = modifier.fillMaxSize()) {
        // Full-bleed atmospheric wallpaper, time-of-day sky gradient, and focused app ambient glow
        AtmosphericBackdrop(
            theme = theme,
            skyIntensity = uiState.config.skyIntensity,
            ambientGlowEnabled = uiState.config.ambientGlow,
            ambientColor = ambientColor,
            currentTimeMillis = uiState.currentTimeMillis,
        )

        // Safe drawing insets keep clock, pills, and dock clear of notches and system bars
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            // Adapt column count dynamically to available container width (compact mobile vs wide TV)
            val isCompact = maxWidth < 600.dp
            val horizontalPad = if (isCompact) 18.dp else 44.dp
            val effectiveGridColumns = if (isCompact) {
                uiState.config.columns.coerceIn(2, 3)
            } else {
                uiState.config.columns.coerceIn(3, 7)
            }
            val effectiveDockColumns = if (isCompact) {
                uiState.dockApps.size.coerceIn(1, 3)
            } else {
                uiState.dockApps.size.coerceIn(1, uiState.config.dockSlots)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = if (isCompact) 16.dp else 28.dp,
                    bottom = 110.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 18.dp else 24.dp),
            ) {
                // Section 1: Greeting, Outfit clock, date, and top bar status pills
                item(key = "top_bar") {
                    TvTopBar(
                        currentTimeMillis = uiState.currentTimeMillis,
                        config = uiState.config,
                        networkStatus = uiState.networkStatus,
                        compactWidth = isCompact,
                        accentColor = theme.accentColor,
                        onInputsClick = onInputsClick,
                        onWifiClick = onWifiClick,
                        onScreensaverClick = { onOpenOverlay(LauncherOverlay.SCREENSAVER) },
                        onSettingsClick = { onOpenOverlay(LauncherOverlay.SETTINGS) },
                        onTopMenuClick = { onOpenOverlay(LauncherOverlay.TOP_MENU) },
                    )
                }

                // Section 2: Hero negative space showing the wallpaper + focused app spotlight title
                item(key = "spotlight_spacer") {
                    Spacer(modifier = Modifier.height(if (isCompact) 36.dp else 88.dp))
                    if (focusedApp != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = focusedApp.label,
                                style = MaterialTheme.typography.headlineMedium,
                                color = TvTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (uiState.isReordering) {
                                    stringResource(R.string.label_reorder_banner, focusedApp.label)
                                } else {
                                    stringResource(
                                        if (uiState.dockApps.any { it.packageName == focusedApp.packageName }) {
                                            R.string.label_dock_section
                                        } else {
                                            R.string.label_all_apps
                                        },
                                    )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (uiState.isReordering) theme.accentColor else TvTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Handle initial app discovery spinner and empty-home edge case gracefully
                if (uiState.isLoading) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = theme.accentColor)
                        }
                    }
                } else if (uiState.dockApps.isEmpty() && uiState.gridApps.isEmpty()) {
                    item(key = "empty_home") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, TvGlassRim.copy(alpha = 0.25f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = null,
                                    tint = theme.accentColor,
                                    modifier = Modifier.size(40.dp),
                                )
                                Text(
                                    text = stringResource(R.string.label_empty_home),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TvTextPrimary,
                                )
                                Button(
                                    onClick = { onOpenOverlay(LauncherOverlay.APP_LIBRARY) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = theme.accentColor,
                                        contentColor = Color.Black,
                                    ),
                                ) {
                                    Text(stringResource(R.string.label_app_library))
                                }
                            }
                        }
                    }
                } else {
                    // Section 3: Signature frosted-glass Favorites dock band
                    if (uiState.dockApps.isNotEmpty()) {
                        item(key = "dock_band") {
                            val showBand = uiState.config.dockBand
                            val glassBand = uiState.config.dockGlass
                            val dockRows = uiState.dockApps.chunked(effectiveDockColumns)

                            val bandModifier = if (showBand) {
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        brush = if (glassBand) {
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.White.copy(alpha = 0.16f),
                                                    Color.White.copy(alpha = 0.06f),
                                                ),
                                            )
                                        } else {
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color(0xD80A0F18),
                                                    Color(0xE8060A11),
                                                ),
                                            )
                                        },
                                        shape = RoundedCornerShape(26.dp),
                                    )
                            } else {
                                Modifier.fillMaxWidth()
                            }

                            Surface(
                                modifier = bandModifier,
                                shape = RoundedCornerShape(26.dp),
                                color = Color.Transparent,
                                border = if (showBand) {
                                    BorderStroke(
                                        width = 1.dp,
                                        color = if (glassBand) {
                                            Color.White.copy(alpha = 0.24f)
                                        } else {
                                            Color.White.copy(alpha = 0.08f)
                                        },
                                    )
                                } else {
                                    null
                                },
                            ) {
                                Column(
                                    modifier = Modifier.padding(
                                        horizontal = if (showBand) 16.dp else 0.dp,
                                        vertical = if (showBand) 16.dp else 6.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    dockRows.forEach { rowApps ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(
                                                if (isCompact) 12.dp else 16.dp,
                                            ),
                                        ) {
                                            rowApps.forEach { app ->
                                                TvAppTile(
                                                    app = app,
                                                    focusStyle = uiState.config.focusStyle,
                                                    accentColor = theme.accentColor,
                                                    isMoving = uiState.movingPackage == app.packageName,
                                                    showLabelBelow = !showBand || isCompact,
                                                    onFocused = { onAppFocused(app.packageName) },
                                                    onClick = { onLaunchApp(app) },
                                                    onLongClick = { onOpenTileMenu(app) },
                                                    onMoveDirection = onMoveDirection,
                                                    onFinishMove = onFinishMove,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            // Fill remaining row slots with spacers so tile widths remain uniform
                                            repeat((effectiveDockColumns - rowApps.size).coerceAtLeast(0)) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Section 4: Full scrollable app grid plus trailing App Library tile
                    if (uiState.gridApps.isNotEmpty() || uiState.config.showAppLibraryTile) {
                        item(key = "grid_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.label_all_apps),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TvTextSecondary,
                                )
                                Text(
                                    text = "${uiState.dockApps.size + uiState.gridApps.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TvTextSecondary.copy(alpha = 0.7f),
                                )
                            }
                        }

                        // Use null as the sentinel representing the trailing App Library tile
                        val totalSlots: List<TvAppInfo?> = uiState.gridApps +
                            if (uiState.config.showAppLibraryTile) listOf(null) else emptyList()
                        val rows = totalSlots.chunked(effectiveGridColumns)

                        items(count = rows.size, key = { idx -> "grid_row_$idx" }) { rowIndex ->
                            val rowItems = rows[rowIndex]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(
                                    if (isCompact) 12.dp else 16.dp,
                                ),
                            ) {
                                rowItems.forEach { app ->
                                    if (app != null) {
                                        TvAppTile(
                                            app = app,
                                            focusStyle = uiState.config.focusStyle,
                                            accentColor = theme.accentColor,
                                            isMoving = uiState.movingPackage == app.packageName,
                                            showLabelBelow = true,
                                            onFocused = { onAppFocused(app.packageName) },
                                            onClick = { onLaunchApp(app) },
                                            onLongClick = { onOpenTileMenu(app) },
                                            onMoveDirection = onMoveDirection,
                                            onFinishMove = onFinishMove,
                                            modifier = Modifier.weight(1f),
                                        )
                                    } else {
                                        AppLibraryTile(
                                            accentColor = theme.accentColor,
                                            focusStyle = uiState.config.focusStyle,
                                            onClick = { onOpenOverlay(LauncherOverlay.APP_LIBRARY) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                repeat((effectiveGridColumns - rowItems.size).coerceAtLeast(0)) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 5: Bottom floating reorder bar for touch-based moving, Done, and Cancel actions
        AnimatedVisibility(
            visible = uiState.isReordering,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            ReorderFloatingBar(
                accentColor = theme.accentColor,
                onMoveDirection = onMoveDirection,
                onDone = onFinishMove,
                onCancel = onCancelMove,
            )
        }
    }
}

// Compact floating directional control strip shown only while reordering an app tile
@Composable
private fun ReorderFloatingBar(
    accentColor: Color,
    onMoveDirection: (Int, Int) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier.widthIn(max = 560.dp),
        shape = RoundedCornerShape(28.dp),
        color = Color(0xF0101824),
        border = BorderStroke(1.25.dp, accentColor.copy(alpha = 0.7f)),
        shadowElevation = 18.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = { onMoveDirection(-1, 0) },
                modifier = Modifier.testTag("reorder_left_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.label_move_left),
                    tint = TvTextPrimary,
                )
            }
            IconButton(
                onClick = { onMoveDirection(0, -1) },
                modifier = Modifier.testTag("reorder_up_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.label_move_up),
                    tint = TvTextPrimary,
                )
            }
            IconButton(
                onClick = { onMoveDirection(0, 1) },
                modifier = Modifier.testTag("reorder_down_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.label_move_down),
                    tint = TvTextPrimary,
                )
            }
            IconButton(
                onClick = { onMoveDirection(1, 0) },
                modifier = Modifier.testTag("reorder_right_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.label_move_right),
                    tint = TvTextPrimary,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            OutlinedButton(
                onClick = onCancel,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                modifier = Modifier.testTag("reorder_cancel_button"),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color.Black,
                ),
                modifier = Modifier.testTag("reorder_done_button"),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.label_done),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
