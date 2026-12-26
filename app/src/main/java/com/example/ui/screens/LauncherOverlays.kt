// ============================================================================
// File: LauncherOverlays.kt
// Why it exists: Provides lightweight modal action menus floating above Home.
// What it does: Contains TopMenuOverlay (Google TV-style compact gear dropdown
//               with Inputs, Wi-Fi/VPN, Screensaver, Settings, and Default Home)
//               and TileActionOverlay (long-press / Menu-key dialog to Open,
//               Move/Reorder, Pin/Unpin to Dock, Hide, or open App Info).
// ============================================================================
package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Launch
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ConnectionType
import com.example.model.NetworkStatus
import com.example.model.TvAppInfo
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.TvGlassRim
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary

// Compact Google TV-style dropdown menu grouping Inputs, Network, Screensaver, and Settings
@Composable
fun TopMenuOverlay(
    networkStatus: NetworkStatus,
    accentColor: Color,
    onInputsClick: () -> Unit,
    onWifiClick: () -> Unit,
    onScreensaverClick: () -> Unit,
    onLauncherSettingsClick: () -> Unit,
    onHomeSettingsClick: () -> Unit,
    onSystemSettingsClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Allow TV remote Back button or Android gesture back to close the overlay cleanly
    BackHandler { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(onClick = onDismiss)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                // Consume inner clicks so tapping the menu panel doesn't dismiss it
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(28.dp),
            color = Color(0xF5101824),
            border = BorderStroke(1.dp, TvGlassRim.copy(alpha = 0.30f)),
            shadowElevation = 24.dp,
        ) {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.cd_top_menu),
                        style = MaterialTheme.typography.titleLarge,
                        color = TvTextPrimary,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("top_menu_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = TvTextSecondary,
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // Build a live connectivity label showing Wi-Fi/Ethernet/Offline plus VPN indicator
                val netSubtitle = buildString {
                    append(
                        when (networkStatus.connectionType) {
                            ConnectionType.ETHERNET -> stringResource(R.string.label_ethernet_connected)
                            ConnectionType.WIFI, ConnectionType.CELLULAR -> stringResource(R.string.label_wifi_connected)
                            ConnectionType.OFFLINE -> stringResource(R.string.label_offline)
                        },
                    )
                    if (networkStatus.isVpnActive) {
                        append(" • ")
                        append(stringResource(R.string.label_vpn_on))
                    }
                }

                MenuActionRow(
                    icon = Icons.Rounded.Input,
                    title = stringResource(R.string.label_inputs),
                    accentColor = accentColor,
                    testTag = "menu_inputs_row",
                    onClick = onInputsClick,
                )
                MenuActionRow(
                    icon = Icons.Rounded.Wifi,
                    title = netSubtitle,
                    iconTint = if (networkStatus.connectionType == ConnectionType.OFFLINE) StatusOffline else StatusOnline,
                    accentColor = accentColor,
                    testTag = "menu_wifi_row",
                    onClick = onWifiClick,
                )
                MenuActionRow(
                    icon = Icons.Rounded.Bedtime,
                    title = stringResource(R.string.label_screensaver),
                    accentColor = accentColor,
                    testTag = "menu_screensaver_row",
                    onClick = onScreensaverClick,
                )
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                MenuActionRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.label_launcher_settings),
                    accentColor = accentColor,
                    testTag = "menu_launcher_settings_row",
                    onClick = onLauncherSettingsClick,
                )
                MenuActionRow(
                    icon = Icons.Rounded.Home,
                    title = stringResource(R.string.label_set_default_home),
                    accentColor = accentColor,
                    testTag = "menu_default_home_row",
                    onClick = onHomeSettingsClick,
                )
                MenuActionRow(
                    icon = Icons.Rounded.Settings,
                    title = stringResource(R.string.label_tv_settings),
                    accentColor = accentColor,
                    testTag = "menu_system_settings_row",
                    onClick = onSystemSettingsClick,
                )
            }
        }
    }
}

// Long-press / Menu-key action sheet for any app tile on the Home screen
@Composable
fun TileActionOverlay(
    app: TvAppInfo,
    isPinnedInDock: Boolean,
    accentColor: Color,
    onOpen: () -> Unit,
    onMove: () -> Unit,
    onTogglePin: () -> Unit,
    onHide: () -> Unit,
    onAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }

    val iconBitmap = remember(app.iconBitmap) { app.iconBitmap?.asImageBitmap() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(onClick = onDismiss)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(28.dp),
            color = Color(0xF5101824),
            border = BorderStroke(1.dp, app.ambientColor.copy(alpha = 0.45f)),
            shadowElevation = 24.dp,
        ) {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                // Header displaying the app icon, label, and package name
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap,
                            contentDescription = app.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleLarge,
                            color = TvTextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = app.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = TvTextSecondary,
                            maxLines = 1,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("tile_menu_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = TvTextSecondary,
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Spacer(modifier = Modifier.height(4.dp))

                MenuActionRow(
                    icon = Icons.AutoMirrored.Rounded.Launch,
                    title = stringResource(R.string.label_open_app),
                    accentColor = accentColor,
                    testTag = "tile_action_open",
                    onClick = onOpen,
                )
                MenuActionRow(
                    icon = Icons.Rounded.OpenWith,
                    title = stringResource(R.string.label_move_app),
                    accentColor = accentColor,
                    testTag = "tile_action_move",
                    onClick = onMove,
                )
                MenuActionRow(
                    icon = Icons.Rounded.PushPin,
                    title = stringResource(
                        if (isPinnedInDock) R.string.label_unpin_from_dock else R.string.label_pin_to_dock,
                    ),
                    accentColor = accentColor,
                    testTag = "tile_action_pin",
                    onClick = onTogglePin,
                )
                MenuActionRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.label_hide_from_home),
                    accentColor = accentColor,
                    testTag = "tile_action_hide",
                    onClick = onHide,
                )
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                MenuActionRow(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.label_app_info),
                    accentColor = accentColor,
                    testTag = "tile_action_info",
                    onClick = onAppInfo,
                )
            }
        }
    }
}

// Shared tappable/focusable action row used by both TopMenuOverlay and TileActionOverlay
@Composable
private fun MenuActionRow(
    icon: ImageVector,
    title: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    iconTint: Color = TvTextPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint.takeIf { it != TvTextPrimary } ?: accentColor,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = TvTextPrimary,
        )
    }
}
