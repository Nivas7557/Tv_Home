// ============================================================================
// File: TopBarAndClock.kt
// Why it exists: Displays the header bar at the top of the TV Home screen.
// What it does: Renders the time-of-day greeting, thin Outfit clock, date, and
//               frosted-glass pill buttons for Inputs, live Wi-Fi/Ethernet,
//               VPN status, Clock Screensaver, and Settings (or compact gear menu).
// ============================================================================
package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ConnectionType
import com.example.model.LauncherConfig
import com.example.model.NetworkStatus
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TvGlassRim
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Main launcher header row containing the ambient clock on the left and status pills on the right
@Composable
fun TvTopBar(
    currentTimeMillis: Long,
    config: LauncherConfig,
    networkStatus: NetworkStatus,
    compactWidth: Boolean,
    accentColor: Color,
    onInputsClick: () -> Unit,
    onWifiClick: () -> Unit,
    onScreensaverClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onTopMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Format time, AM/PM indicator, date, and greeting string with remember to minimize recompositions
    val date = remember(currentTimeMillis) { Date(currentTimeMillis) }
    val timePattern = if (config.use24HourClock) "HH:mm" else "h:mm"
    val amPmPattern = "a"
    val timeStr = remember(currentTimeMillis / 10_000L, config.use24HourClock) {
        SimpleDateFormat(timePattern, Locale.getDefault()).format(date)
    }
    val amPmStr = remember(currentTimeMillis / 60_000L, config.use24HourClock) {
        if (config.use24HourClock) "" else SimpleDateFormat(amPmPattern, Locale.getDefault()).format(date)
    }
    val dateStr = remember(currentTimeMillis / 60_000L) {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(date)
    }
    val greetingRes = remember(currentTimeMillis / 60_000L) {
        val hour = Calendar.getInstance().apply { timeInMillis = currentTimeMillis }
            .get(Calendar.HOUR_OF_DAY)
        when {
            hour in 5..11 -> R.string.label_greeting_morning
            hour in 12..16 -> R.string.label_greeting_afternoon
            hour in 17..20 -> R.string.label_greeting_evening
            else -> R.string.label_greeting_night
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        // Left column: localized greeting, large thin Outfit clock, and current date
        Column {
            Text(
                text = stringResource(greetingRes),
                style = MaterialTheme.typography.labelMedium,
                color = TvTextSecondary.copy(alpha = 0.85f),
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = timeStr,
                    style = if (compactWidth) {
                        MaterialTheme.typography.displayMedium.copy(fontSize = 42.sp, lineHeight = 44.sp)
                    } else {
                        MaterialTheme.typography.displayLarge.copy(fontSize = 62.sp, lineHeight = 64.sp)
                    },
                    color = TvTextPrimary,
                )
                if (amPmStr.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = amPmStr,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                        color = TvTextSecondary,
                        modifier = Modifier.padding(bottom = if (compactWidth) 6.dp else 10.dp),
                    )
                }
            }
            Text(
                text = dateStr,
                style = MaterialTheme.typography.bodyMedium,
                color = TvTextSecondary,
            )
        }

        // Right controls: compact gear dropdown on phones or when topMenu=true; full pills on TV width
        val showCompactMenu = config.topMenu || compactWidth
        if (showCompactMenu) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val wifiTint = networkIconTint(networkStatus, config.wifiStatusColor)
                GlassPillButton(
                    icon = networkIcon(networkStatus),
                    label = null,
                    contentDescription = stringResource(R.string.cd_wifi),
                    iconTint = wifiTint,
                    accentColor = accentColor,
                    testTag = "wifi_pill_button",
                    onClick = onWifiClick,
                )
                if (config.vpnPill && networkStatus.isVpnActive) {
                    GlassPillButton(
                        icon = Icons.Rounded.Lock,
                        label = null,
                        contentDescription = stringResource(R.string.cd_vpn),
                        iconTint = StatusOnline,
                        accentColor = accentColor,
                        testTag = "vpn_pill_button",
                        onClick = onWifiClick,
                    )
                }
                GlassPillButton(
                    icon = Icons.Rounded.Settings,
                    label = null,
                    contentDescription = stringResource(R.string.cd_top_menu),
                    accentColor = accentColor,
                    testTag = "top_menu_button",
                    onClick = onTopMenuClick,
                    onLongClick = onSettingsClick,
                )
            }
        } else {
            // Full horizontal row of frosted-glass pills for wide TV displays
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassPillButton(
                    icon = Icons.Rounded.Input,
                    label = stringResource(R.string.label_inputs),
                    contentDescription = stringResource(R.string.cd_inputs),
                    accentColor = accentColor,
                    testTag = "inputs_pill_button",
                    onClick = onInputsClick,
                )

                val netLabel = when (networkStatus.connectionType) {
                    ConnectionType.ETHERNET -> stringResource(R.string.label_ethernet_connected)
                    ConnectionType.WIFI, ConnectionType.CELLULAR -> stringResource(R.string.label_wifi_connected)
                    ConnectionType.OFFLINE -> stringResource(R.string.label_offline)
                }
                GlassPillButton(
                    icon = networkIcon(networkStatus),
                    label = netLabel,
                    contentDescription = stringResource(R.string.cd_wifi),
                    iconTint = networkIconTint(networkStatus, config.wifiStatusColor),
                    accentColor = accentColor,
                    testTag = "wifi_pill_button",
                    onClick = onWifiClick,
                )

                if (config.vpnPill) {
                    val vpnActive = networkStatus.isVpnActive
                    GlassPillButton(
                        icon = if (vpnActive) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        label = stringResource(
                            if (vpnActive) R.string.label_vpn_on else R.string.label_vpn_off,
                        ),
                        contentDescription = stringResource(R.string.cd_vpn),
                        iconTint = if (vpnActive) StatusOnline else TvTextSecondary,
                        accentColor = accentColor,
                        testTag = "vpn_pill_button",
                        onClick = onWifiClick,
                    )
                }

                GlassPillButton(
                    icon = Icons.Rounded.Bedtime,
                    label = null,
                    contentDescription = stringResource(R.string.cd_screensaver),
                    accentColor = accentColor,
                    testTag = "screensaver_pill_button",
                    onClick = onScreensaverClick,
                )

                GlassPillButton(
                    icon = Icons.Rounded.Tune,
                    label = stringResource(R.string.label_settings),
                    contentDescription = stringResource(R.string.cd_settings),
                    accentColor = accentColor,
                    testTag = "settings_pill_button",
                    onClick = onSettingsClick,
                    onLongClick = onTopMenuClick,
                )
            }
        }
    }
}

// Reusable frosted-glass button honoring 48dp minimum touch targets and TV D-pad focus rings
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassPillButton(
    icon: ImageVector,
    label: String?,
    contentDescription: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = TvTextPrimary,
    onLongClick: (() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val bgColor by animateColorAsState(
        targetValue = if (isFocused) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.11f),
        animationSpec = tween(160),
        label = "pill_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) accentColor else TvGlassRim.copy(alpha = 0.24f),
        animationSpec = tween(160),
        label = "pill_border",
    )

    val shape = if (label == null) CircleShape else RoundedCornerShape(24.dp)

    Surface(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(shape)
            .onFocusChanged { isFocused = it.isFocused }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .testTag(testTag),
        shape = shape,
        color = bgColor,
        border = BorderStroke(if (isFocused) 1.5.dp else 1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (label == null) 12.dp else 16.dp,
                vertical = 12.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isFocused) TvTextPrimary else iconTint,
                modifier = Modifier.size(19.dp),
            )
            if (label != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = TvTextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

// Chooses the matching Material icon for Ethernet, Wi-Fi/Cellular, or Offline state
private fun networkIcon(status: NetworkStatus): ImageVector = when (status.connectionType) {
    ConnectionType.ETHERNET -> Icons.Rounded.SettingsEthernet
    ConnectionType.WIFI, ConnectionType.CELLULAR -> Icons.Rounded.Wifi
    ConnectionType.OFFLINE -> Icons.Rounded.WifiOff
}

// Returns semantic green (online), amber (no internet/captive portal), or red (offline) icon tint
private fun networkIconTint(status: NetworkStatus, colorize: Boolean): Color {
    if (!colorize) return TvTextPrimary
    return when {
        status.connectionType == ConnectionType.OFFLINE -> StatusOffline
        !status.isValidated -> StatusWarning
        else -> StatusOnline
    }
}

// Small circular indicator dot available for compact status displays
@Composable
fun StatusDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}
