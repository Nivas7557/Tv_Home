// ============================================================================
// File: Color.kt
// Why it exists: Centralizes all color tokens used across the TV Home launcher.
// What it does: Defines dark OLED backgrounds, frosted-glass tints, focus rims,
//               theme accents, status indicators, and dynamic sky-phase colors
//               so no UI composable hardcodes raw hex values.
// ============================================================================
package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Base dark surfaces designed for living-room TV displays and OLED panels
val TvVoidBlack = Color(0xFF04070B)
val TvMidnightNavy = Color(0xFF080E16)
val TvSurfaceElevated = Color(0xFF101824)
val TvSurfaceHigh = Color(0xFF172233)

// Translucent glass and focus border colors for TV D-pad visibility
val TvGlassTint = Color(0x28FFFFFF)
val TvGlassRim = Color(0x45FFFFFF)
val TvFocusRimBright = Color(0xE6FFFFFF)
val TvFocusRimTeal = Color(0xCC38BDF8)

// Theme preset accent colors
val AuroraTeal = Color(0xFF2DD4BF)
val AuroraViolet = Color(0xFF818CF8)
val AuroraSky = Color(0xFF38BDF8)
val RetroAmber = Color(0xFFF59E0B)
val RetroCopper = Color(0xFFD97746)

// Live network and VPN status colors used in the top bar pills
val StatusOnline = Color(0xFF34D399)
val StatusWarning = Color(0xFFFBBF24)
val StatusOffline = Color(0xFFF87171)

// High-contrast foreground text hierarchy on dark backdrops
val TvTextPrimary = Color(0xFFF4F7FB)
val TvTextSecondary = Color(0xFFAAB7C8)
val TvTextMuted = Color(0xFF748499)

// Day/night sky phase tints blended based on the current hour of day
val SkyNightTop = Color(0xFF060B14)
val SkyNightBottom = Color(0xFF0B1628)
val SkyDawnHorizon = Color(0xFF3B2C4A)
val SkyDayHorizon = Color(0xFF183654)
val SkyDuskHorizon = Color(0xFF4A2E25)
