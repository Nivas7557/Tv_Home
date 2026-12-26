// ============================================================================
// File: Theme.kt
// Why it exists: Wraps the entire Jetpack Compose UI in a consistent dark
//                Material 3 theme tailored for TV Home.
// What it does: Combines our color scheme, rounded TV shapes, and custom
//               typography, and dynamically swaps the accent color whenever
//               the user changes theme presets in Settings.
// ============================================================================
package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Base dark color scheme shared across every launcher theme preset
private val CleanTvColorScheme = darkColorScheme(
    primary = AuroraTeal,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF0F3D3E),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = AuroraSky,
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF102C42),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = AuroraViolet,
    onTertiary = Color(0xFF1E1B4B),
    background = TvVoidBlack,
    onBackground = TvTextPrimary,
    surface = TvMidnightNavy,
    onSurface = TvTextPrimary,
    surfaceVariant = TvSurfaceElevated,
    onSurfaceVariant = TvTextSecondary,
    surfaceContainerLowest = TvVoidBlack,
    surfaceContainerLow = Color(0xFF0A111B),
    surfaceContainer = TvSurfaceElevated,
    surfaceContainerHigh = TvSurfaceHigh,
    surfaceContainerHighest = Color(0xFF1F2D42),
    outline = Color(0xFF334358),
    outlineVariant = Color(0xFF1E293B),
    error = StatusOffline,
)

// Soft rounded corners matching modern Apple TV / Google TV cards and glass panels
private val CleanTvShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

// Root theme composable that applies the active preset's accent color across Material 3 components
@Composable
fun CleanYourTvTheme(
    accentColor: Color = AuroraTeal,
    content: @Composable () -> Unit,
) {
    // Copy the base dark palette with the active theme's primary/secondary accent
    val scheme = CleanTvColorScheme.copy(
        primary = accentColor,
        secondary = accentColor,
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = TvTypography,
        shapes = CleanTvShapes,
        content = content,
    )
}
