// ============================================================================
// File: AtmosphericBackdrop.kt
// Why it exists: Renders the layered cinematic background behind the entire
//                TV Home launcher so tiles float cleanly over rich atmosphere.
// What it does: Combines (1) crossfading theme wallpaper loaded via Coil,
//               (2) a clock-synced dynamic sky gradient shifting by hour of day,
//               (3) a smooth radial ambient glow tinted by the focused app, and
//               (4) a dark readability vignette beneath the clock and dock.
// ============================================================================
package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import com.example.R
import com.example.model.LauncherThemePreset
import com.example.ui.theme.SkyDawnHorizon
import com.example.ui.theme.SkyDayHorizon
import com.example.ui.theme.SkyDuskHorizon
import com.example.ui.theme.SkyNightBottom
import com.example.ui.theme.SkyNightTop
import java.util.Calendar

// Draws all four atmospheric background layers behind the Home screen content
@Composable
fun AtmosphericBackdrop(
    theme: LauncherThemePreset,
    skyIntensity: Int,
    ambientGlowEnabled: Boolean,
    ambientColor: Color,
    currentTimeMillis: Long,
    modifier: Modifier = Modifier,
) {
    // Smoothly transition the ambient glow color when focus moves between apps
    val animatedAmbient by animateColorAsState(
        targetValue = ambientColor,
        animationSpec = tween(durationMillis = 550),
        label = "ambient_glow_color",
    )

    // Convert current clock time into a fractional hour (0.0 .. 23.99) for sky transitions
    val cal = Calendar.getInstance().apply { timeInMillis = currentTimeMillis }
    val hourFraction = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
    val skyAlpha = (skyIntensity / 100f).coerceIn(0f, 1f)

    val (skyTop, skyHorizon, sunXFraction) = computeSkyColors(hourFraction)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(theme.baseColor),
    ) {
        // Layer 1: Optional theme wallpaper with smooth crossfade between presets
        Crossfade(
            targetState = theme.wallpaperRes,
            animationSpec = tween(durationMillis = 600),
            label = "wallpaper_crossfade",
        ) { resId ->
            if (resId != null) {
                // Only use synchronous painterResource in Compose Preview mode
                val previewPainter = if (LocalInspectionMode.current) {
                    painterResource(resId)
                } else {
                    null
                }
                AsyncImage(
                    model = resId,
                    contentDescription = stringResource(R.string.cd_wallpaper),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    alpha = 0.88f,
                )
            }
        }

        // Layer 2: Optional clock-synced sky gradient (mirrors CleanYourTV sky_intensity)
        if (skyAlpha > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            skyTop.copy(alpha = 0.72f * skyAlpha),
                            skyHorizon.copy(alpha = 0.42f * skyAlpha),
                            Color.Black.copy(alpha = 0.82f),
                        ),
                    ),
                )
                // Soft drifting horizon glow mimicking the sun's horizontal arc across the day
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            skyHorizon.copy(alpha = 0.55f * skyAlpha),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * sunXFraction, size.height * 0.34f),
                        radius = size.maxDimension * 0.65f,
                    ),
                    center = Offset(size.width * sunXFraction, size.height * 0.34f),
                    radius = size.maxDimension * 0.65f,
                )
            }
        }

        // Layer 3: Signature radial ambient bloom tinted by the focused app's dominant color
        if (ambientGlowEnabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val glowCenter = Offset(size.width * 0.50f, size.height * 0.48f)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedAmbient.copy(alpha = 0.30f),
                            animatedAmbient.copy(alpha = 0.11f),
                            Color.Transparent,
                        ),
                        center = glowCenter,
                        radius = size.maxDimension * 0.62f,
                    ),
                )
            }
        }

        // Layer 4: Dark edge vignette keeping white clock text and glass pills legible
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.42f),
                    0.35f to Color.Black.copy(alpha = 0.10f),
                    0.68f to Color.Black.copy(alpha = 0.58f),
                    1.0f to Color.Black.copy(alpha = 0.86f),
                ),
            )
        }
    }
}

// Calculates top sky color, horizon tint, and horizontal sun position from fractional hour
private fun computeSkyColors(hourFraction: Float): Triple<Color, Color, Float> {
    val sunX = ((hourFraction - 5f) / 14f).coerceIn(0.12f, 0.88f)
    return when {
        // Late night / pre-dawn
        hourFraction < 5.5f || hourFraction >= 21f -> Triple(SkyNightTop, SkyNightBottom, 0.25f)
        // Sunrise transition into soft daylight
        hourFraction < 8.5f -> {
            val t = ((hourFraction - 5.5f) / 3f).coerceIn(0f, 1f)
            Triple(
                lerp(SkyNightTop, SkyDayHorizon, t * 0.45f),
                lerp(SkyNightBottom, SkyDawnHorizon, 1f - kotlin.math.abs(t - 0.5f) * 1.4f),
                sunX,
            )
        }
        // Daytime cool blue horizon
        hourFraction < 17f -> {
            Triple(SkyNightTop, SkyDayHorizon, sunX)
        }
        // Warm dusk fading gradually back to midnight navy
        else -> {
            val t = ((hourFraction - 17f) / 4f).coerceIn(0f, 1f)
            Triple(
                lerp(SkyDayHorizon, SkyNightTop, t),
                lerp(SkyDuskHorizon, SkyNightBottom, t),
                sunX,
            )
        }
    }
}
