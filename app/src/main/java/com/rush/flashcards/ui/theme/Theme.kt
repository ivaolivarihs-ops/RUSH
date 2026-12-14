package com.rush.flashcards.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class RushAppTheme(
    val key: String,
    val displayName: String,
    val subtitle: String,
    val isDark: Boolean,
    val paletteSwatches: List<Pair<String, Color>>
) {
    SOFT_APRICOT(
        key = "soft_apricot",
        displayName = "Soft Apricot",
        subtitle = "Warm, romantic soft pink aesthetic",
        isDark = false,
        paletteSwatches = listOf(
            "Soft Apricot" to SoftApricot,
            "Cotton Candy" to CottonCandy,
            "Blush Rose" to BlushRose,
            "Cherry Rose" to CherryRose,
            "Crimson Violet" to CrimsonViolet
        )
    ),
    PLATINUM_SLATE(
        key = "platinum_slate",
        displayName = "Platinum & Slate",
        subtitle = "Clean, neutral modern grey aesthetic",
        isDark = false,
        paletteSwatches = listOf(
            "Bright Snow" to BrightSnow,
            "Platinum" to Platinum,
            "Alabaster Grey" to AlabasterGrey,
            "Pale Slate" to PaleSlate,
            "Silver Slate" to SilverSlate,
            "Slate Grey" to SlateGrey,
            "Iron Grey" to IronGrey,
            "Gunmetal" to Gunmetal,
            "Shadow Grey" to ShadowGrey
        )
    ),
    DARK_AMETHYST(
        key = "dark_amethyst",
        displayName = "Dark Amethyst",
        subtitle = "Luxurious deep purple aesthetic",
        isDark = true,
        paletteSwatches = listOf(
            "Dark Amethyst" to DarkAmethyst,
            "Deep Amethyst" to DeepAmethyst,
            "Indigo Ink" to IndigoInk,
            "Indigo Velvet" to IndigoVelvet,
            "Royal Violet" to RoyalViolet,
            "Lavender Purple" to LavenderPurple,
            "Magic Lilac" to MagicLilac,
            "Mauve" to Mauve
        )
    );

    companion object {
        fun fromKey(key: String, systemDark: Boolean): RushAppTheme {
            return when (key) {
                SOFT_APRICOT.key -> SOFT_APRICOT
                PLATINUM_SLATE.key, "light" -> PLATINUM_SLATE
                DARK_AMETHYST.key, "dark" -> DARK_AMETHYST
                else -> if (systemDark) DARK_AMETHYST else PLATINUM_SLATE
            }
        }
    }
}

private val SoftApricotColorScheme = lightColorScheme(
    primary = CherryRose,
    onPrimary = Color.White,
    primaryContainer = CottonCandy,
    onPrimaryContainer = CrimsonViolet,
    secondary = BlushRose,
    onSecondary = Color.White,
    secondaryContainer = SoftApricot,
    onSecondaryContainer = CrimsonViolet,
    tertiary = CrimsonViolet,
    onTertiary = Color.White,
    background = SoftApricotBg,
    onBackground = CrimsonViolet,
    surface = SoftApricotSurface,
    onSurface = CrimsonViolet,
    surfaceVariant = SoftApricot,
    onSurfaceVariant = Color(0xFF6B1D3B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF8F4),
    surfaceContainer = Color(0xFFFCEADF),
    surfaceContainerHigh = SoftApricot,
    surfaceContainerHighest = Color(0xFFF7CEBC),
    outline = BlushRose,
    outlineVariant = Color(0xFFF0C3B4)
)

private val PlatinumSlateColorScheme = lightColorScheme(
    primary = Gunmetal,
    onPrimary = BrightSnow,
    primaryContainer = AlabasterGrey,
    onPrimaryContainer = ShadowGrey,
    secondary = IronGrey,
    onSecondary = BrightSnow,
    secondaryContainer = Platinum,
    onSecondaryContainer = ShadowGrey,
    tertiary = SlateGrey,
    onTertiary = Color.White,
    background = BrightSnow,
    onBackground = ShadowGrey,
    surface = Color.White,
    onSurface = ShadowGrey,
    surfaceVariant = Platinum,
    onSurfaceVariant = IronGrey,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = BrightSnow,
    surfaceContainer = Platinum,
    surfaceContainerHigh = AlabasterGrey,
    surfaceContainerHighest = PaleSlate,
    outline = SilverSlate,
    outlineVariant = PaleSlate
)

private val DarkAmethystColorScheme = darkColorScheme(
    primary = MagicLilac,
    onPrimary = DarkAmethyst,
    primaryContainer = IndigoVelvet,
    onPrimaryContainer = Mauve,
    secondary = LavenderPurple,
    onSecondary = DarkAmethyst,
    secondaryContainer = IndigoInk,
    onSecondaryContainer = Mauve,
    tertiary = RoyalViolet,
    onTertiary = Color.White,
    background = DarkAmethyst,
    onBackground = Color(0xFFF5EAFF),
    surface = DeepAmethyst,
    onSurface = Color(0xFFF5EAFF),
    surfaceVariant = IndigoInk,
    onSurfaceVariant = Mauve,
    surfaceContainerLowest = Color(0xFF0A001A),
    surfaceContainerLow = DarkAmethyst,
    surfaceContainer = DeepAmethyst,
    surfaceContainerHigh = IndigoInk,
    surfaceContainerHighest = IndigoVelvet,
    outline = RoyalViolet,
    outlineVariant = IndigoVelvet
)

fun colorSchemeFor(theme: RushAppTheme): ColorScheme {
    return when (theme) {
        RushAppTheme.SOFT_APRICOT -> SoftApricotColorScheme
        RushAppTheme.PLATINUM_SLATE -> PlatinumSlateColorScheme
        RushAppTheme.DARK_AMETHYST -> DarkAmethystColorScheme
    }
}

@Composable
fun RushTheme(
    themeMode: String = RushAppTheme.DARK_AMETHYST.key,
    textScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val resolvedTheme = RushAppTheme.fromKey(themeMode, systemDark)
    val colorScheme = colorSchemeFor(resolvedTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !resolvedTheme.isDark
            }
        }
    }

    val currentDensity = LocalDensity.current
    val clampedScale = textScale.coerceIn(0.80f, 1.40f)
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = currentDensity.density,
            fontScale = currentDensity.fontScale * clampedScale
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            content = content
        )
    }
}
