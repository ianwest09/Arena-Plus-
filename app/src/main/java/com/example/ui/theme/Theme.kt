package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ArenaDarkColorScheme = darkColorScheme(
    primary = ArenaAccent,
    onPrimary = ArenaOnAccent,
    primaryContainer = ArenaAccentContainer,
    onPrimaryContainer = ArenaTextPrimary,
    secondary = ArenaInfo,
    onSecondary = ArenaOnAccent,
    secondaryContainer = ArenaSecondarySurface,
    onSecondaryContainer = ArenaTextPrimary,
    tertiary = ArenaPurple,
    onTertiary = ArenaOnAccent,
    tertiaryContainer = ArenaPurpleContainer,
    onTertiaryContainer = ArenaTextPrimary,
    background = ArenaBackground,
    onBackground = ArenaTextPrimary,
    surface = ArenaPrimarySurface,
    onSurface = ArenaTextPrimary,
    surfaceVariant = ArenaSecondarySurface,
    onSurfaceVariant = ArenaTextSecondary,
    surfaceContainerLowest = ArenaBackground,
    surfaceContainerLow = ArenaPrimarySurface,
    surfaceContainer = ArenaPrimarySurface,
    surfaceContainerHigh = ArenaSecondarySurface,
    surfaceContainerHighest = ArenaElevatedSurface,
    outline = ArenaBorder,
    outlineVariant = ArenaBorder.copy(alpha = 0.65f),
    error = ArenaError,
    onError = ArenaOnAccent,
    errorContainer = ArenaErrorContainer,
    onErrorContainer = ArenaError
)

private val ArenaShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun ArenaStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ArenaDarkColorScheme,
        typography = ArenaTypography,
        shapes = ArenaShapes,
        content = content
    )
}
