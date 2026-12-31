package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val KolistefreDarkScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = CyanOnPrimary,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanOnContainer,
    secondary = EmeraldSecondary,
    onSecondary = EmeraldOnSecondary,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = EmeraldOnContainer,
    tertiary = AmberTertiary,
    onTertiary = AmberOnTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = ObsidianBg,
    onBackground = ObsidianInk,
    surface = ObsidianSurface,
    onSurface = ObsidianInk,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = ObsidianMuted,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorder.copy(alpha = 0.6f)
)

private val KolistefreLightScheme = lightColorScheme(
    primary = CobaltCyanPrimary,
    onPrimary = CobaltCyanOnPrimary,
    primaryContainer = CobaltCyanContainer,
    onPrimaryContainer = CobaltCyanOnContainer,
    secondary = EmeraldLight,
    onSecondary = CobaltCyanOnPrimary,
    secondaryContainer = EmeraldLightContainer,
    onSecondaryContainer = EmeraldLightOnContainer,
    tertiary = AmberLight,
    onTertiary = CobaltCyanOnPrimary,
    tertiaryContainer = AmberLightContainer,
    onTertiaryContainer = AmberLightOnContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = PorcelainBg,
    onBackground = PorcelainInk,
    surface = PorcelainSurface,
    onSurface = PorcelainInk,
    surfaceVariant = PorcelainSurfaceHigh,
    onSurfaceVariant = PorcelainMuted,
    surfaceContainerLowest = PorcelainSurface,
    surfaceContainerLow = PorcelainBg,
    surfaceContainer = PorcelainSurfaceHigh,
    surfaceContainerHigh = PorcelainSurfaceHighest,
    surfaceContainerHighest = PorcelainSurfaceHighest,
    outline = PorcelainBorder,
    outlineVariant = PorcelainBorder.copy(alpha = 0.7f)
)

val KolistefreShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun KolistefreTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) KolistefreDarkScheme else KolistefreLightScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KolistefreTypography,
        shapes = KolistefreShapes,
        content = content
    )
}
