package com.lanaudit.app.ui.theme

import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * App-wide CompositionLocals wired directly from [AccessibilityPreferences] (C5 fix).
 * - [LocalReducedMotion]: disables non-essential spinning/indeterminate animations across screens.
 * - [LocalLargeTargets]: raises Material 3 [LocalMinimumInteractiveComponentSize] from 48.dp to 56.dp.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }
val LocalLargeTargets = staticCompositionLocalOf { false }

object AccessibilityDefaults {
    val StandardTouchTarget: Dp = 48.dp
    val LargeTouchTarget: Dp = 56.dp

    fun resolvedMinTouchTarget(largeTargetsEnabled: Boolean): Dp =
        if (largeTargetsEnabled) LargeTouchTarget else StandardTouchTarget
}

object AuditColors {
    val Background = Color(0xFF0B1018)
    val Surface = Color(0xFF121A26)
    val SurfaceElevated = Color(0xFF182232)
    val Border = Color(0xFF243247)
    val TextPrimary = Color(0xFFE6EEF8)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val Cyan = Color(0xFF38BDF8)
    val CyanMuted = Color(0xFF132D42)
    val Emerald = Color(0xFF34D399)
    val EmeraldMuted = Color(0xFF10332A)
    val Amber = Color(0xFFFBBF24)
    val AmberMuted = Color(0xFF382A12)
    val Coral = Color(0xFFFB7185)
    val CoralMuted = Color(0xFF3B1520)
    val Purple = Color(0xFFA78BFA)
    val PurpleMuted = Color(0xFF281E42)
}

private val LanAuditDarkScheme = darkColorScheme(
    primary = AuditColors.Cyan,
    onPrimary = Color(0xFF041420),
    primaryContainer = AuditColors.CyanMuted,
    onPrimaryContainer = AuditColors.Cyan,
    secondary = AuditColors.Emerald,
    onSecondary = Color(0xFF041A13),
    secondaryContainer = AuditColors.EmeraldMuted,
    onSecondaryContainer = AuditColors.Emerald,
    tertiary = AuditColors.Purple,
    onTertiary = Color(0xFF170B33),
    tertiaryContainer = AuditColors.PurpleMuted,
    onTertiaryContainer = AuditColors.Purple,
    background = AuditColors.Background,
    onBackground = AuditColors.TextPrimary,
    surface = AuditColors.Surface,
    onSurface = AuditColors.TextPrimary,
    surfaceVariant = AuditColors.SurfaceElevated,
    onSurfaceVariant = AuditColors.TextSecondary,
    outline = AuditColors.Border,
    error = AuditColors.Coral,
    onError = Color(0xFF29060E),
    errorContainer = AuditColors.CoralMuted,
    onErrorContainer = AuditColors.Coral
)

private val LanAuditTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val LanAuditHighContrastDarkScheme = darkColorScheme(
    primary = Color(0xFF67E8F9),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF0E3A4D),
    onPrimaryContainer = Color(0xFFE0F7FA),
    secondary = Color(0xFF6EE7B7),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF064E3B),
    onSecondaryContainer = Color(0xFFECFDF5),
    tertiary = Color(0xFFD8B4FE),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF3B1D63),
    onTertiaryContainer = Color(0xFFF3E8FF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0A0E14),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF141C28),
    onSurfaceVariant = Color(0xFFE2E8F0),
    outline = Color(0xFF94A3B8),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF4C0D1D),
    onErrorContainer = Color(0xFFFFE4E6)
)

@Composable
fun LanAuditTheme(
    highContrast: Boolean = false,
    reducedMotion: Boolean = false,
    largeTargets: Boolean = false,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides AccessibilityDefaults.resolvedMinTouchTarget(largeTargets),
        LocalReducedMotion provides reducedMotion,
        LocalLargeTargets provides largeTargets
    ) {
        MaterialTheme(
            colorScheme = if (highContrast) LanAuditHighContrastDarkScheme else LanAuditDarkScheme,
            typography = LanAuditTypography,
            content = content
        )
    }
}
