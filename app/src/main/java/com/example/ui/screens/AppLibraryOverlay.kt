// ============================================================================
// File: AppLibraryOverlay.kt
// Why it exists: Acts as the complete searchable app catalog and restore hub.
// What it does: Lists every installed TV/mobile app on the device, highlights
//               apps currently hidden from Home so users can restore them with
//               one tap, and lets users launch or pin/unpin apps to the dock.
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.TvAppInfo
import com.example.ui.theme.TvGlassRim
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary

// Searchable App Library modal showing Hidden Apps and All Installed Apps
@Composable
fun AppLibraryOverlay(
    allApps: List<TvAppInfo>,
    hiddenPackages: Set<String>,
    dockPackages: Set<String>,
    searchQuery: String,
    accentColor: Color,
    onSearchChange: (String) -> Unit,
    onLaunchApp: (TvAppInfo) -> Unit,
    onRestoreToHome: (TvAppInfo) -> Unit,
    onTogglePinDock: (TvAppInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }

    // Filter apps by display label or package name whenever the search query changes
    val filtered = remember(allApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allApps else allApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }
    val hiddenList = remember(filtered, hiddenPackages) {
        filtered.filter { it.packageName in hiddenPackages }
    }
    val homeList = remember(filtered, hiddenPackages) {
        filtered.filter { it.packageName !in hiddenPackages }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(28.dp),
            color = Color(0xF50E1621),
            border = BorderStroke(1.dp, TvGlassRim.copy(alpha = 0.25f)),
            shadowElevation = 24.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 10.dp, top = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.label_app_library),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TvTextPrimary,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("library_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = TvTextPrimary,
                        )
                    }
                }

                // Live filter search field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text(stringResource(R.string.label_search_apps), color = TvTextSecondary) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TvTextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TvTextPrimary,
                        unfocusedTextColor = TvTextPrimary,
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedContainerColor = Color.White.copy(alpha = 0.06f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("library_search_input"),
                )
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Display hidden apps at the top so users can quickly restore them to Home
                    if (hiddenList.isNotEmpty()) {
                        item(key = "hidden_hdr") {
                            Text(
                                text = stringResource(R.string.label_hidden_apps).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        items(hiddenList, key = { "hidden_${it.packageName}" }) { app ->
                            LibraryAppRow(
                                app = app,
                                isHidden = true,
                                isPinned = false,
                                accentColor = accentColor,
                                onPrimaryClick = { onRestoreToHome(app) },
                                onSecondaryAction = { onRestoreToHome(app) },
                            )
                        }
                        item(key = "all_hdr") {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.label_all_apps).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = TvTextSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }

                    // All remaining visible apps with quick launch and dock pin toggles
                    items(homeList, key = { "lib_${it.packageName}" }) { app ->
                        LibraryAppRow(
                            app = app,
                            isHidden = false,
                            isPinned = app.packageName in dockPackages,
                            accentColor = accentColor,
                            onPrimaryClick = {
                                onDismiss()
                                onLaunchApp(app)
                            },
                            onSecondaryAction = { onTogglePinDock(app) },
                        )
                    }
                }
            }
        }
    }
}

// Single row item displaying icon, label, package name, and Restore or Pin button
@Composable
private fun LibraryAppRow(
    app: TvAppInfo,
    isHidden: Boolean,
    isPinned: Boolean,
    accentColor: Color,
    onPrimaryClick: () -> Unit,
    onSecondaryAction: () -> Unit,
) {
    val iconBitmap = remember(app.iconBitmap) { app.iconBitmap?.asImageBitmap() }
    Surface(
        onClick = onPrimaryClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_row_${app.packageName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(app.ambientColor.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(app.label.take(2).uppercase(), color = TvTextPrimary)
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TvTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = TvTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isHidden) {
                TextButton(
                    onClick = onSecondaryAction,
                    modifier = Modifier.testTag("restore_app_${app.packageName}"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.label_add_to_home), color = accentColor)
                }
            } else {
                IconButton(
                    onClick = onSecondaryAction,
                    modifier = Modifier.testTag("library_pin_${app.packageName}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = stringResource(
                            if (isPinned) R.string.label_unpin_from_dock else R.string.label_pin_to_dock,
                        ),
                        tint = if (isPinned) accentColor else TvTextSecondary,
                    )
                }
            }
        }
    }
}
