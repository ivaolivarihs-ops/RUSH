package com.rush.flashcards.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rush.flashcards.R
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.RushIconStyle
import com.rush.flashcards.ui.theme.RushThemeTokens
import com.rush.flashcards.ui.theme.tokensFor

/**
 * Dynamically themed RUSH app icon. Uses each theme's dedicated bespoke artwork
 * (including matching glossy assets for Light Glossy Pink and Dark Glassy Gloss).
 */
@Composable
fun RushBrandIcon(
    themeOverride: RushAppTheme? = null,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val activeTokens = LocalRushThemeTokens.current
    val resolvedTheme = themeOverride ?: activeTokens.theme
    val resolvedStyle = resolvedTheme.iconStyle
    val iconRes = when (resolvedStyle) {
        RushIconStyle.SOFT_APRICOT -> R.drawable.ic_rush_icon_soft_apricot
        RushIconStyle.LIGHT_GLOSSY_PINK -> R.drawable.ic_rush_icon_light_glossy_pink
        RushIconStyle.PLATINUM_SLATE -> R.drawable.ic_rush_icon_platinum_slate
        RushIconStyle.DEEP_BURGUNDY -> R.drawable.ic_rush_icon_deep_burgundy
        RushIconStyle.MUTED_VIOLET -> R.drawable.ic_rush_icon_muted_violet
        RushIconStyle.DARK_AMETHYST -> R.drawable.ic_rush_icon_dark_amethyst
        RushIconStyle.DARK_GLASSY_GLOSS -> R.drawable.ic_rush_icon_dark_glassy_gloss
    }
    val shape = RoundedCornerShape((size.value * 0.22f).dp)

    Image(
        painter = painterResource(id = iconRes),
        contentDescription = "${resolvedTheme.displayName} app icon",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
    )
}

/**
 * Full-screen ambient backdrop honoring flat and glossy theme gradients.
 */
@Composable
fun RushAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(colors = tokens.backdropGradient)
            )
            .drawWithContent {
                drawContent()
                if (tokens.isGlossy) {
                    val glowColor = if (tokens.isDark) {
                        Color.White.copy(alpha = 0.055f)
                    } else {
                        Color(0xFFFFB6C8).copy(alpha = 0.16f)
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.12f),
                            radius = size.width * 0.85f
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.12f),
                        radius = size.width * 0.85f
                    )
                }
            },
        content = content
    )
}

/**
 * Theme-adaptive card surface: translucent layered glass with specular rim on glossy themes,
 * and refined elevated Material 3 surface with subtle border on flat themes.
 */
@Composable
fun RushModernCard(
    modifier: Modifier = Modifier,
    tokensOverride: RushThemeTokens? = null,
    shape: Shape = RoundedCornerShape(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = tokensOverride ?: LocalRushThemeTokens.current
    if (tokens.isGlossy) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(tokens.surfaceTop, tokens.surfaceBottom)
                    )
                )
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                tokens.sheenColor,
                                Color.Transparent,
                                Color.Transparent
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width * 0.7f, size.height * 0.55f)
                        )
                    )
                }
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(tokens.borderTop, tokens.borderBottom)
                    ),
                    shape = shape
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    } else {
        ElevatedCard(
            shape = shape,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
            modifier = modifier.border(
                BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                shape = shape
            )
        ) {
            content()
        }
    }
}

fun Modifier.rushGlassSurface(
    tokens: RushThemeTokens,
    shape: Shape = RoundedCornerShape(18.dp)
): Modifier = if (tokens.isGlossy) {
    this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(tokens.surfaceTop, tokens.surfaceBottom)
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(tokens.borderTop, tokens.borderBottom)
            ),
            shape = shape
        )
} else {
    this
}

fun previewTokensFor(theme: RushAppTheme): RushThemeTokens = tokensFor(theme)
