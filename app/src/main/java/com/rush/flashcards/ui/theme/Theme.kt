package com.rush.flashcards.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = RushPurpleLight,
    onPrimary = Color.White,
    secondary = RushPurplePrimary,
    background = RushMidnight,
    surface = RushMidnightSurface,
    surfaceVariant = Color(0xFF231942),
    onBackground = Color(0xFFF3F0FF),
    onSurface = Color(0xFFF3F0FF)
)

private val LightColorScheme = lightColorScheme(
    primary = RushPurplePrimary,
    onPrimary = Color.White,
    secondary = RushPurpleLight,
    background = RushLightBg,
    surface = RushLightSurface,
    surfaceVariant = Color(0xFFEDE9FE),
    onBackground = Color(0xFF140D26),
    onSurface = Color(0xFF140D26)
)

@Composable
fun RushTheme(
    themeMode: String = "system",
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography(),
        content = content
    )
}
