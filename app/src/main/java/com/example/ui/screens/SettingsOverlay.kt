// ============================================================================
// File: SettingsOverlay.kt
// Why it exists: Gives users a sleek, TV-friendly Quick Settings Panel right
//                inside the launcher to customize every visual tweak live.
// What it does: Displays a 2-column grid of instant Quick Toggle tiles (Glass
//               Dock, Ambient Glow, Compact Menu, 24h Clock, VPN Pill, Clock
//               Screensaver), horizontal Theme Preset swatches, focus highlight
//               mode switcher, sky intensity slider, grid/dock steppers, and
//               shortcuts for Default Home, System Settings, and Reset.
// ============================================================================
package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.FocusHighlightStyle
import com.example.model.LauncherConfig
import com.example.model.LauncherThemePreset
import com.example.ui.theme.TvGlassRim
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary

// Side-anchored Quick Settings Panel for live TV Home customization
@Composable
fun SettingsOverlay(
    config: LauncherConfig,
    onSelectTheme: (LauncherThemePreset) -> Unit,
    onDockBandChange: (Boolean) -> Unit,
    onDockGlassChange: (Boolean) -> Unit,
    onAmbientGlowChange: (Boolean) -> Unit,
    onTopMenuChange: (Boolean) -> Unit,
    onVpnPillChange: (Boolean) -> Unit,
    onWifiColorChange: (Boolean) -> Unit,
    on24HourClockChange: (Boolean) -> Unit,
    onShowLibraryTileChange: (Boolean) -> Unit,
    onSkyIntensityChange: (Int) -> Unit,
    onColumnsChange: (Int) -> Unit,
    onDockSlotsChange: (Int) -> Unit,
    onFocusStyleChange: (FocusHighlightStyle) -> Unit,
    onPreviewScreensaver: () -> Unit,
    onOpenHomeSettings: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Handle remote Back / Android back gesture to dismiss the Quick Settings panel
    BackHandler { onDismiss() }

    val accent = config.activeTheme.accentColor

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
                // Swallow taps inside the panel so they don't bubble to the scrim
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(30.dp),
            color = Color(0xF50E1621),
            border = BorderStroke(1.dp, TvGlassRim.copy(alpha = 0.25f)),
            shadowElevation = 24.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Panel header with title, subtitle, and close button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 10.dp, top = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.label_quick_settings),
                            style = MaterialTheme.typography.headlineSmall,
                            color = TvTextPrimary,
                        )
                        Text(
                            text = "${stringResource(R.string.app_name)} • ${config.activeTheme.displayName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("settings_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = TvTextPrimary,
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // Scrollable Quick Settings body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Section 1: Android TV Quick Settings 2-column instant toggle tiles
                    SectionHeader(stringResource(R.string.label_quick_toggles))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickToggleTile(
                                icon = Icons.Rounded.BlurOn,
                                title = stringResource(R.string.label_qs_glass),
                                subtitle = if (config.dockGlass) stringResource(R.string.label_on) else stringResource(R.string.label_off),
                                active = config.dockGlass,
                                accentColor = accent,
                                testTag = "qs_glass_dock",
                                onClick = { onDockGlassChange(!config.dockGlass) },
                                modifier = Modifier.weight(1f),
                            )
                            QuickToggleTile(
                                icon = Icons.Rounded.AutoAwesome,
                                title = stringResource(R.string.label_qs_glow),
                                subtitle = if (config.ambientGlow) stringResource(R.string.label_on) else stringResource(R.string.label_off),
                                active = config.ambientGlow,
                                accentColor = accent,
                                testTag = "qs_ambient_glow",
                                onClick = { onAmbientGlowChange(!config.ambientGlow) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickToggleTile(
                                icon = Icons.Rounded.Tune,
                                title = stringResource(R.string.label_qs_menu),
                                subtitle = if (config.topMenu) stringResource(R.string.label_on) else stringResource(R.string.label_off),
                                active = config.topMenu,
                                accentColor = accent,
                                testTag = "qs_top_menu",
                                onClick = { onTopMenuChange(!config.topMenu) },
                                modifier = Modifier.weight(1f),
                            )
                            QuickToggleTile(
                                icon = Icons.Rounded.Schedule,
                                title = stringResource(R.string.label_qs_24h),
                                subtitle = if (config.use24HourClock) "24H" else "12H",
                                active = config.use24HourClock,
                                accentColor = accent,
                                testTag = "qs_24h_clock",
                                onClick = { on24HourClockChange(!config.use24HourClock) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickToggleTile(
                                icon = Icons.Rounded.Lock,
                                title = stringResource(R.string.label_qs_vpn),
                                subtitle = if (config.vpnPill) stringResource(R.string.label_on) else stringResource(R.string.label_off),
                                active = config.vpnPill,
                                accentColor = accent,
                                testTag = "qs_vpn_pill",
                                onClick = { onVpnPillChange(!config.vpnPill) },
                                modifier = Modifier.weight(1f),
                            )
                            QuickToggleTile(
                                icon = Icons.Rounded.Bedtime,
                                title = stringResource(R.string.label_screensaver),
                                subtitle = stringResource(R.string.label_qs_preview),
                                active = false,
                                accentColor = accent,
                                testTag = "qs_screensaver",
                                onClick = onPreviewScreensaver,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    // Section 2: Horizontal Theme Preset swatches
                    SectionHeader(stringResource(R.string.label_theme_section))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LauncherThemePreset.entries.forEach { preset ->
                            ThemePresetCard(
                                preset = preset,
                                selected = config.themeId == preset.id,
                                onClick = { onSelectTheme(preset) },
                            )
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    // Section 3: Fine-grained Dock, Grid, and Focus customization tweaks
                    SectionHeader(stringResource(R.string.label_layout_section))
                    SettingsToggleRow(
                        title = stringResource(R.string.label_dock_band),
                        checked = config.dockBand,
                        accentColor = accent,
                        testTag = "toggle_dock_band",
                        onCheckedChange = onDockBandChange,
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.label_show_library_pill),
                        checked = config.showAppLibraryTile,
                        accentColor = accent,
                        testTag = "toggle_library_tile",
                        onCheckedChange = onShowLibraryTileChange,
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.label_wifi_color),
                        checked = config.wifiStatusColor,
                        accentColor = accent,
                        testTag = "toggle_wifi_color",
                        onCheckedChange = onWifiColorChange,
                    )

                    // Focus highlight pill selector (Frosted Glass vs Sharp OLED Rim)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.label_focus_style),
                            style = MaterialTheme.typography.bodyLarge,
                            color = TvTextPrimary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FocusHighlightStyle.entries.forEach { style ->
                                val selected = config.focusStyle == style
                                Surface(
                                    onClick = { onFocusStyleChange(style) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) accent else Color.White.copy(alpha = 0.08f),
                                    modifier = Modifier.testTag("focus_style_${style.id}"),
                                ) {
                                    Text(
                                        text = style.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Color.Black else TvTextPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Stepper controls for row density and favorites dock slot count
                    SettingsStepperRow(
                        title = stringResource(R.string.label_columns),
                        value = config.columns,
                        range = 2..7,
                        testTagPrefix = "columns",
                        onValueChange = onColumnsChange,
                    )
                    SettingsStepperRow(
                        title = stringResource(R.string.label_dock_slots),
                        value = config.dockSlots,
                        range = 3..7,
                        testTagPrefix = "dock_slots",
                        onValueChange = onDockSlotsChange,
                    )

                    // Dynamic sky gradient intensity slider (0% .. 100%)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.label_sky_intensity),
                                style = MaterialTheme.typography.bodyLarge,
                                color = TvTextPrimary,
                            )
                            Text(
                                text = "${config.skyIntensity}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = accent,
                            )
                        }
                        Slider(
                            value = config.skyIntensity.toFloat(),
                            onValueChange = { onSkyIntensityChange(it.toInt()) },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                            ),
                            modifier = Modifier.testTag("sky_intensity_slider"),
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    // Section 4: System quick shortcuts (Default Home, System Settings, Reset)
                    Button(
                        onClick = onOpenHomeSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("set_default_home_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = Color.Black,
                        ),
                    ) {
                        Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.label_set_default_home),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenSystemSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_system_settings_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = TvTextPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.label_tv_settings), color = TvTextPrimary)
                    }

                    OutlinedButton(
                        onClick = onResetDefaults,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_defaults_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = TvTextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.label_reset_layout), color = TvTextSecondary)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

// Capsule-shaped Quick Settings tile modeled after Android TV / Google TV quick toggles
@Composable
private fun QuickToggleTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (active) accentColor.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(180),
        label = "qs_tile_bg",
    )
    val contentTint = if (active) Color.Black else TvTextPrimary
    val subTint = if (active) Color.Black.copy(alpha = 0.72f) else TvTextSecondary

    Surface(
        onClick = onClick,
        modifier = modifier
            .height(66.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) accentColor else Color.White.copy(alpha = 0.14f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (active) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = contentTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = subTint,
                    maxLines = 1,
                )
            }
        }
    }
}

// Small uppercase header separating logical sections inside the Quick Settings panel
@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = TvTextSecondary,
    )
}

// Visual swatch card representing one built-in CleanYourTV theme preset
@Composable
private fun ThemePresetCard(
    preset: LauncherThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .width(126.dp)
            .testTag("theme_card_${preset.id}"),
        shape = RoundedCornerShape(16.dp),
        color = preset.baseColor,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) preset.accentColor else Color.White.copy(alpha = 0.18f),
        ),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .background(preset.baseColor),
            ) {
                if (preset.wallpaperRes != null) {
                    Image(
                        painter = painterResource(preset.wallpaperRes),
                        contentDescription = preset.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(preset.accentColor.copy(alpha = 0.18f)),
                    )
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(preset.accentColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            Text(
                text = preset.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = TvTextPrimary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

// Standard labeled boolean switch row inside the panel
@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    accentColor: Color,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = TvTextPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = accentColor,
                uncheckedThumbColor = TvTextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
            ),
        )
    }
}

// Minus / Value / Plus stepper row for integer grid and dock limits
@Composable
private fun SettingsStepperRow(
    title: String,
    value: Int,
    range: IntRange,
    testTagPrefix: String,
    onValueChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = TvTextPrimary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = { if (value > range.first) onValueChange(value - 1) },
                enabled = value > range.first,
                modifier = Modifier.testTag("${testTagPrefix}_minus"),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease", tint = TvTextPrimary)
            }
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = TvTextPrimary,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            IconButton(
                onClick = { if (value < range.last) onValueChange(value + 1) },
                enabled = value < range.last,
                modifier = Modifier.testTag("${testTagPrefix}_plus"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase", tint = TvTextPrimary)
            }
        }
    }
}
