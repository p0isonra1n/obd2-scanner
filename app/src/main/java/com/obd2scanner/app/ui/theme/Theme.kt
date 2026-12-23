package com.obd2scanner.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ObdColors {
    val Background = Color(0xFF0D1117)
    val Surface = Color(0xFF161B22)
    val SurfaceElevated = Color(0xFF1F2733)
    val Border = Color(0xFF2D3748)
    val Primary = Color(0xFF2DD4BF)      // Teal accent
    val Secondary = Color(0xFF38BDF8)    // Sky cyan
    val Success = Color(0xFF34D399)      // Emerald healthy
    val Warning = Color(0xFFFBBF24)      // Amber pending / warning
    val Danger = Color(0xFFF87171)       // Crimson fault / danger
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
}

private val AutomotiveDarkScheme = darkColorScheme(
    primary = ObdColors.Primary,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = ObdColors.Secondary,
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = ObdColors.Warning,
    background = ObdColors.Background,
    onBackground = ObdColors.TextPrimary,
    surface = ObdColors.Surface,
    onSurface = ObdColors.TextPrimary,
    surfaceVariant = ObdColors.SurfaceElevated,
    onSurfaceVariant = ObdColors.TextSecondary,
    outline = ObdColors.Border,
    error = ObdColors.Danger,
    onError = Color(0xFF450A0A)
)

@Composable
fun Obd2ScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AutomotiveDarkScheme,
        content = content
    )
}
