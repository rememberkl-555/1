package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class DroidCtlExtendedColors(
    val liveGreen: Color,
    val liveGreenContainer: Color,
    val warningAmber: Color,
    val warningAmberContainer: Color,
    val infoCyan: Color,
    val infoCyanContainer: Color,
    val terminalSurface: Color,
    val terminalText: Color,
    val terminalMuted: Color,
    val subtleBorder: Color
)

private val DarkExtendedColors = DroidCtlExtendedColors(
    liveGreen = EmeraldPrimary,
    liveGreenContainer = EmeraldContainer,
    warningAmber = AmberTertiary,
    warningAmberContainer = AmberContainer,
    infoCyan = CyanSecondary,
    infoCyanContainer = CyanContainer,
    terminalSurface = Color(0xFF070A0E),
    terminalText = Color(0xFFD5E6F2),
    terminalMuted = Color(0xFF6B8199),
    subtleBorder = ObsidianOutlineSubtle
)

private val LightExtendedColors = DroidCtlExtendedColors(
    liveGreen = LightPrimary,
    liveGreenContainer = LightPrimaryContainer,
    warningAmber = LightAmber,
    warningAmberContainer = LightAmberContainer,
    infoCyan = LightSecondary,
    infoCyanContainer = LightSecondaryContainer,
    terminalSurface = LightTerminalBg,
    terminalText = Color(0xFFDCECF7),
    terminalMuted = Color(0xFF7A91A8),
    subtleBorder = LightOutline
)

val LocalDroidCtlColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = CyanSecondary,
    onSecondary = CyanOnSecondary,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanOnContainer,
    tertiary = AmberTertiary,
    onTertiary = AmberOnTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = CoralError,
    onError = CoralOnError,
    errorContainer = CoralContainer,
    onErrorContainer = CoralOnContainer,
    background = ObsidianBg,
    onBackground = InkLight,
    surface = ObsidianSurface,
    onSurface = InkLight,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightAmber,
    onTertiary = Color.White,
    tertiaryContainer = LightAmberContainer,
    onTertiaryContainer = AmberOnTertiary,
    error = LightError,
    onError = Color.White,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBg,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightInkMuted,
    outline = LightOutline,
    outlineVariant = LightSurfaceHigh
)

private val DroidCtlShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object DroidCtlThemeTokens {
    val extended: DroidCtlExtendedColors
        @Composable get() = LocalDroidCtlColors.current
}

@Composable
fun DroidCtlTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalDroidCtlColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = DroidCtlShapes,
            content = content
        )
    }
}
