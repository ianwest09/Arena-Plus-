package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
    colorTheme: String = "arena_dark",
    content: @Composable () -> Unit
) {
    val customColorScheme = when (colorTheme) {
        "emerald" -> ArenaDarkColorScheme.copy(
            primary = Color(0xFF34D399),
            primaryContainer = Color(0xFF064E3B),
            onPrimary = Color(0xFF022C22)
        )
        "sunset" -> ArenaDarkColorScheme.copy(
            primary = Color(0xFFF472B6),
            primaryContainer = Color(0xFF581C87),
            onPrimary = Color(0xFF3B0764)
        )
        "ocean" -> ArenaDarkColorScheme.copy(
            primary = Color(0xFF38BDF8),
            primaryContainer = Color(0xFF0369A1),
            onPrimary = Color(0xFF0C4A6E)
        )
        else -> ArenaDarkColorScheme
    }

    MaterialTheme(
        colorScheme = customColorScheme,
        typography = ArenaTypography,
        shapes = ArenaShapes,
        content = content
    )
}
