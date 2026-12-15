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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
import com.rush.flashcards.ui.theme.BurgundyLightPink
import com.rush.flashcards.ui.theme.DarkWine
import com.rush.flashcards.ui.theme.DeepBurgundy
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.theme.Platinum
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.RushIconStyle
import com.rush.flashcards.ui.theme.RushThemeTokens
import com.rush.flashcards.ui.theme.tokensFor

/**
 * Dynamically themed RUSH app icon. Uses the light RUSH mark across standard themes
 * (never violet) and switches to matching glossy icon artwork for glossy themes.
 */
@Composable
fun RushBrandIcon(
    themeOverride: RushAppTheme? = null,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val activeTokens = LocalRushThemeTokens.current
    val resolvedStyle = themeOverride?.iconStyle ?: activeTokens.iconStyle
    val cornerRadius = (size.value * 0.24f).dp
    val shape = RoundedCornerShape(cornerRadius)

    when (resolvedStyle) {
        RushIconStyle.LIGHT_PINK_GLOSSY -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.90f),
                                Color(0xFFF4B2C2).copy(alpha = 0.60f)
                            )
                        ),
                        shape = shape
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rush_logo_glossy_pink),
                    contentDescription = "RUSH Glossy Pink Icon",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        RushIconStyle.DARK_GLASS_GLOSSY -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF28354D),
                                Color(0xFF131B2B),
                                Color(0xFF0A0F1A)
                            ),
                            start = Offset.Zero,
                            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                        )
                    )
                    .drawWithContent {
                        drawContent()
                        // Subtle top-left glass specular highlight
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.04f),
                                    Color.Transparent
                                ),
                                start = Offset.Zero,
                                end = Offset(this.size.width * 0.85f, this.size.height * 0.65f)
                            )
                        )
                    }
                    .border(
                        width = 1.2.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.48f),
                                Color(0xFF93C5FD).copy(alpha = 0.16f)
                            )
                        ),
                        shape = shape
                    )
                    .padding(size * 0.11f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rush_logo),
                    contentDescription = "RUSH Dark Glossy Icon",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        RushIconStyle.LIGHT_BURGUNDY -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(DarkWine, DeepBurgundy)
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = BurgundyLightPink.copy(alpha = 0.48f),
                        shape = shape
                    )
                    .padding(size * 0.11f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rush_logo),
                    contentDescription = "RUSH Icon",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        RushIconStyle.LIGHT_PLATINUM -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White, Platinum)
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = Color(0xFFCED4DA),
                        shape = shape
                    )
                    .padding(size * 0.11f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rush_logo),
                    contentDescription = "RUSH Icon",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        RushIconStyle.LIGHT_APRICOT,
        RushIconStyle.LIGHT_NEUTRAL -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White, Color(0xFFFFEDE0))
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = Color(0xFFF0C3B4),
                        shape = shape
                    )
                    .padding(size * 0.11f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rush_logo),
                    contentDescription = "RUSH Light Icon",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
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
                        Color(0xFF38BDF8).copy(alpha = 0.08f)
                    } else {
                        Color(0xFFFFB6C8).copy(alpha = 0.18f)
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
