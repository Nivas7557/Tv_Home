// ============================================================================
// File: ClockScreensaverScreen.kt
// Why it exists: Provides an ambient OLED-safe clock screensaver mode inside
//                the launcher (inspired by CleanYourTV's ClockDream feature).
// What it does: Renders an ultra-thin Outfit clock, date, and faint colored
//               aura over pure black, drifting slowly along X and Y axes to
//               prevent screen burn-in on OLED/LED living-room TV panels.
// ============================================================================
package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.TvTextPrimary
import com.example.ui.theme.TvTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Full-screen burn-in-safe drifting clock screensaver; tap anywhere or press Back to exit
@Composable
fun ClockScreensaverScreen(
    currentTimeMillis: Long,
    use24HourClock: Boolean,
    accentColor: Color,
    onWake: () -> Unit,
) {
    BackHandler { onWake() }

    // Use coprime durations (28s vs 39s) so the clock follows a non-repeating Lissajous drift path
    val transition = rememberInfiniteTransition(label = "screensaver_drift")
    val driftX by transition.animateFloat(
        initialValue = -36f,
        targetValue = 36f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift_x",
    )
    val driftY by transition.animateFloat(
        initialValue = -28f,
        targetValue = 28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 39_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift_y",
    )

    // Format current time and full date respecting the user's 12h/24h setting
    val date = remember(currentTimeMillis) { Date(currentTimeMillis) }
    val timeText = remember(currentTimeMillis / 10_000L, use24HourClock) {
        SimpleDateFormat(if (use24HourClock) "HH:mm" else "h:mm", Locale.getDefault()).format(date)
    }
    val dateText = remember(currentTimeMillis / 60_000L) {
        SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(date)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onWake,
            )
            .testTag("screensaver_root"),
        contentAlignment = Alignment.Center,
    ) {
        // Subtle moving ambient halo behind the clock digits
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f + driftX * 2f, size.height * 0.5f + driftY * 2f),
                    radius = size.maxDimension * 0.42f,
                ),
            )
        }

        // Drifting clock and date stack
        Column(
            modifier = Modifier.offset {
                IntOffset(driftX.roundToInt(), driftY.roundToInt())
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 104.sp,
                    lineHeight = 108.sp,
                    fontWeight = FontWeight.Thin,
                    letterSpacing = (-3).sp,
                ),
                color = TvTextPrimary.copy(alpha = 0.90f),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Light),
                color = TvTextSecondary.copy(alpha = 0.72f),
            )
        }

        // Low-opacity wake hint near the bottom edge
        Text(
            text = stringResource(R.string.label_screensaver_hint),
            style = MaterialTheme.typography.labelMedium,
            color = TvTextSecondary.copy(alpha = 0.35f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
        )
    }
}
