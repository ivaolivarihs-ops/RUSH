package com.rush.flashcards.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rush.flashcards.ui.state.MoveModeUiState

@Composable
fun MoveModeScreenOverlay(
    moveState: MoveModeUiState,
    isDestinationValid: Boolean,
    onCancel: () -> Unit,
    onMoveHere: () -> Unit,
    content: @Composable () -> Unit
) {
    val glowAlpha by animateFloatAsState(
        targetValue = if (moveState.isActive) 0.75f else 0f,
        label = "moveModeGlow"
    )
    val glowColor = Color(0xFFE53935)

    Box(modifier = Modifier.fillMaxSize()) {
        content()

        if (moveState.isActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(width = 3.dp, color = glowColor.copy(alpha = glowAlpha))
                    .drawWithContent {
                        drawContent()
                        val edgeWidth = 18.dp.toPx()
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(glowColor.copy(alpha = 0.22f), Color.Transparent),
                                startY = 0f,
                                endY = edgeWidth
                            )
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, glowColor.copy(alpha = 0.22f)),
                                startY = size.height - edgeWidth,
                                endY = size.height
                            )
                        )
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(glowColor.copy(alpha = 0.22f), Color.Transparent),
                                startX = 0f,
                                endX = edgeWidth
                            )
                        )
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, glowColor.copy(alpha = 0.22f)),
                                startX = size.width - edgeWidth,
                                endX = size.width
                            )
                        )
                    }
            )

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Cancel (${moveState.totalSelectedCount})")
                    }

                    Button(
                        onClick = onMoveHere,
                        enabled = isDestinationValid,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = glowColor,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Move Here",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}
