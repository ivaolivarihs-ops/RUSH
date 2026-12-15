package com.rush.flashcards

import androidx.compose.ui.graphics.Color
import com.rush.flashcards.ui.theme.AlmostBlackPurple
import com.rush.flashcards.ui.theme.BurgundyLightPink
import com.rush.flashcards.ui.theme.BurgundyRose
import com.rush.flashcards.ui.theme.DarkPurple
import com.rush.flashcards.ui.theme.DarkWine
import com.rush.flashcards.ui.theme.DeepBurgundy
import com.rush.flashcards.ui.theme.DeepPurple
import com.rush.flashcards.ui.theme.MutedViolet
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.RushIconStyle
import com.rush.flashcards.ui.theme.colorSchemeFor
import com.rush.flashcards.ui.theme.tokensFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    @Test
    fun exactPaletteHexColorsForDeepBurgundyAndMutedViolet() {
        assertEquals(Color(0xFF3A0519), DeepBurgundy)
        assertEquals(Color(0xFF670D2F), DarkWine)
        assertEquals(Color(0xFFA53860), BurgundyRose)
        assertEquals(Color(0xFFEF88AD), BurgundyLightPink)

        assertEquals(Color(0xFF635985), MutedViolet)
        assertEquals(Color(0xFF443C68), DeepPurple)
        assertEquals(Color(0xFF393053), DarkPurple)
        assertEquals(Color(0xFF181228), AlmostBlackPurple)
    }

    @Test
    fun themeKeyResolutionAndFallbacks() {
        RushAppTheme.entries.forEach { theme ->
            assertEquals(theme, RushAppTheme.fromKey(theme.key, systemDark = false))
            assertEquals(theme, RushAppTheme.fromKey(theme.key, systemDark = true))
        }
        assertEquals(RushAppTheme.PLATINUM_SLATE, RushAppTheme.fromKey("light", systemDark = true))
        assertEquals(RushAppTheme.DARK_AMETHYST, RushAppTheme.fromKey("dark", systemDark = false))
        assertEquals(RushAppTheme.SOFT_APRICOT, RushAppTheme.fromKey("system", systemDark = false))
        assertEquals(RushAppTheme.DARK_GLASSY_GLOSS, RushAppTheme.fromKey("system", systemDark = true))
    }

    @Test
    fun glossyThemesMatchGlossyTokensAndIconsWithoutVioletAppIcon() {
        assertTrue(RushAppTheme.LIGHT_GLOSSY_PINK.isGlossy)
        assertFalse(RushAppTheme.LIGHT_GLOSSY_PINK.isDark)
        assertEquals(RushIconStyle.LIGHT_PINK_GLOSSY, RushAppTheme.LIGHT_GLOSSY_PINK.iconStyle)
        assertTrue(tokensFor(RushAppTheme.LIGHT_GLOSSY_PINK).isGlossy)

        assertTrue(RushAppTheme.DARK_GLASSY_GLOSS.isGlossy)
        assertTrue(RushAppTheme.DARK_GLASSY_GLOSS.isDark)
        assertEquals(RushIconStyle.DARK_GLASS_GLOSSY, RushAppTheme.DARK_GLASSY_GLOSS.iconStyle)
        assertTrue(tokensFor(RushAppTheme.DARK_GLASSY_GLOSS).isGlossy)

        assertFalse(RushAppTheme.SOFT_APRICOT.isGlossy)
        assertFalse(RushAppTheme.DEEP_BURGUNDY.isGlossy)
        assertFalse(RushAppTheme.MUTED_VIOLET.isGlossy)

        // All theme color schemes resolve cleanly
        RushAppTheme.entries.forEach { theme ->
            val scheme = colorSchemeFor(theme)
            val tokens = tokensFor(theme)
            assertEquals(theme.isGlossy, tokens.isGlossy)
            assertEquals(theme.isDark, tokens.isDark)
            assertTrue(tokens.backdropGradient.size >= 2)
            assertTrue(scheme.primary != Color.Unspecified)
        }
    }
}
