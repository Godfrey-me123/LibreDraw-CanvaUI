package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Single restrained colour token applied uniformly across all LibreDraw Home
 * service items, tool tiles, template badges, and cards (no gradients, no
 * per-service rainbow backgrounds).
 */
@Immutable
data class LibreDrawServiceColors(
    val iconTint: Color,
    val iconContainerBackground: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val activeCardBackground: Color,
    val activeCardBorder: Color,
    val titleText: Color,
    val subtitleText: Color,
    val badgeBackground: Color,
    val badgeText: Color
) {
    companion object {
        fun fromColorScheme(colorScheme: ColorScheme): LibreDrawServiceColors {
            return LibreDrawServiceColors(
                iconTint = colorScheme.primary,
                iconContainerBackground = colorScheme.primaryContainer.copy(alpha = 0.55f),
                cardBackground = colorScheme.surface,
                cardBorder = colorScheme.outlineVariant,
                activeCardBackground = colorScheme.primaryContainer.copy(alpha = 0.35f),
                activeCardBorder = colorScheme.primary,
                titleText = colorScheme.onSurface,
                subtitleText = colorScheme.onSurfaceVariant,
                badgeBackground = colorScheme.surfaceVariant,
                badgeText = colorScheme.onSurfaceVariant
            )
        }
    }
}

val LocalServiceColors = staticCompositionLocalOf {
    LibreDrawServiceColors.fromColorScheme(LightColorScheme)
}

object LibreDrawServiceTheme {
    val colors: LibreDrawServiceColors
        @Composable
        get() = LocalServiceColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Blue400,
    onPrimary = Color.Black,
    primaryContainer = Slate800,
    onPrimaryContainer = Blue100,
    secondary = Emerald500,
    onSecondary = Color.Black,
    tertiary = Amber500,
    onTertiary = Color.Black,
    background = Slate900,
    onBackground = Slate100,
    surface = Slate800,
    onSurface = Slate100,
    surfaceVariant = Slate700,
    onSurfaceVariant = Slate200,
    outline = Slate600,
    outlineVariant = Slate700,
    error = Red500,
    onError = Color.Black
)

private val LightColorScheme = lightColorScheme(
    primary = Blue600,
    onPrimary = Color.White,
    primaryContainer = Blue100,
    onPrimaryContainer = Blue600,
    secondary = Emerald500,
    onSecondary = Color.White,
    tertiary = Amber500,
    onTertiary = Color.Black,
    background = Slate50,
    onBackground = Slate900,
    surface = Color.White,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate600,
    outline = Slate600.copy(alpha = 0.35f),
    outlineVariant = Slate200,
    error = Red500,
    onError = Color.White
)

@Composable
fun LibreDrawTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val serviceColors = remember(colorScheme) {
        LibreDrawServiceColors.fromColorScheme(colorScheme)
    }
    CompositionLocalProvider(LocalServiceColors provides serviceColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
