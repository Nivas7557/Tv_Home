// ============================================================================
// File: TvAppTile.kt
// Why it exists: Renders individual app tiles inside the favorites dock and
//                main grid, plus the trailing App Library shortcut tile.
// What it does: Displays 16:9 Leanback banners (or centered app icons on an
//               ambient radial card), animates spring scale on D-pad focus,
//               supports GLASS vs RIM focus styles, handles tap/long-press/Menu
//               actions, and routes D-pad arrow keys during reorder mode.
// ============================================================================
package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.OpenWith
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.FocusHighlightStyle
import com.example.model.TvAppInfo
import com.example.ui.theme.TvFocusRimBright
import com.example.ui.theme.TvSurfaceElevated
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary

// Interactive 16:9 TV app tile supporting touch, TV remote D-pad focus, and live reordering
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvAppTile(
    app: TvAppInfo,
    focusStyle: FocusHighlightStyle,
    accentColor: Color,
    isMoving: Boolean,
    showLabelBelow: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoveDirection: (deltaCol: Int, deltaRow: Int) -> Unit,
    onFinishMove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val active = isFocused || isMoving

    // Gentle spring zoom elevates the focused or actively dragged tile above its neighbors
    val scale by animateFloatAsState(
        targetValue = when {
            isMoving -> 1.09f
            isFocused -> 1.055f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "tile_scale",
    )

    // Pick border color based on reorder state and selected GLASS vs RIM focus style
    val borderColor by animateColorAsState(
        targetValue = when {
            isMoving -> accentColor
            isFocused && focusStyle == FocusHighlightStyle.RIM -> TvFocusRimBright
            isFocused -> Color.White.copy(alpha = 0.78f)
            else -> Color.White.copy(alpha = 0.12f)
        },
        animationSpec = tween(150),
        label = "tile_border",
    )

    val cardShape = RoundedCornerShape(16.dp)
    val bannerBitmap = remember(app.bannerBitmap) { app.bannerBitmap?.asImageBitmap() }
    val iconBitmap = remember(app.iconBitmap) { app.iconBitmap?.asImageBitmap() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                // Add an ambient colored shadow only when the tile is focused or being moved
                .then(
                    if (active) {
                        Modifier.shadow(
                            elevation = 16.dp,
                            shape = cardShape,
                            ambientColor = app.ambientColor.copy(alpha = 0.55f),
                            spotColor = app.ambientColor.copy(alpha = 0.65f),
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(cardShape)
                .background(
                    if (bannerBitmap != null) {
                        Brush.verticalGradient(listOf(TvSurfaceElevated, Color.Black))
                    } else {
                        // Mobile/non-banner apps get a tinted dark radial glow matching their icon color
                        Brush.radialGradient(
                            colors = listOf(
                                app.ambientColor.copy(alpha = if (active) 0.42f else 0.24f),
                                TvSurfaceElevated.copy(alpha = 0.94f),
                                Color(0xFF0A0F17),
                            ),
                        )
                    },
                )
                .border(
                    width = when {
                        isMoving -> 2.5.dp
                        active && focusStyle == FocusHighlightStyle.RIM -> 2.5.dp
                        active -> 1.75.dp
                        else -> 1.dp
                    },
                    color = borderColor,
                    shape = cardShape,
                )
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                    if (focusState.isFocused) {
                        onFocused()
                    }
                }
                // Intercept D-pad arrows while moving so the remote slides the tile instead of changing focus
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        isMoving && keyEvent.key == Key.DirectionLeft -> {
                            onMoveDirection(-1, 0); true
                        }
                        isMoving && keyEvent.key == Key.DirectionRight -> {
                            onMoveDirection(1, 0); true
                        }
                        isMoving && keyEvent.key == Key.DirectionUp -> {
                            onMoveDirection(0, -1); true
                        }
                        isMoving && keyEvent.key == Key.DirectionDown -> {
                            onMoveDirection(0, 1); true
                        }
                        isMoving && (keyEvent.key == Key.Enter || keyEvent.key == Key.DirectionCenter || keyEvent.key == Key.Back) -> {
                            onFinishMove(); true
                        }
                        keyEvent.key == Key.Menu -> {
                            onLongClick(); true
                        }
                        else -> false
                    }
                }
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .testTag("app_tile_${app.packageName}"),
            contentAlignment = Alignment.Center,
        ) {
            if (bannerBitmap != null) {
                Image(
                    bitmap = bannerBitmap,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                // Text monogram fallback if a package provides neither banner nor icon
                Text(
                    text = app.label.take(2).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = TvTextPrimary,
                )
            }

            // Frosted-glass top sheen drawn over focused tiles in GLASS highlight mode
            if (active && focusStyle == FocusHighlightStyle.GLASS) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = 0.22f),
                                0.45f to Color.White.copy(alpha = 0.04f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                )
            }

            // Corner drag indicator badge visible while the tile is actively being moved
            if (isMoving) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenWith,
                        contentDescription = stringResource(R.string.label_move_app),
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (showLabelBelow) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = app.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) TvTextPrimary else TvTextSecondary.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// Trailing grid card opening the searchable App Library and hidden-app restore drawer
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppLibraryTile(
    accentColor: Color,
    focusStyle: FocusHighlightStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(cardShape)
                .onFocusChanged { isFocused = it.isFocused }
                .combinedClickable(onClick = onClick)
                .testTag("app_library_tile"),
            shape = cardShape,
            color = if (isFocused) accentColor.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f),
            border = BorderStroke(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) {
                    if (focusStyle == FocusHighlightStyle.RIM) Color.White else accentColor
                } else {
                    Color.White.copy(alpha = 0.16f)
                },
            ),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = stringResource(R.string.cd_app_library),
                    tint = TvTextPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.label_app_library),
            style = MaterialTheme.typography.labelMedium,
            color = if (isFocused) TvTextPrimary else TvTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
