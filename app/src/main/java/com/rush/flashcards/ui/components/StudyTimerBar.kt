package com.rush.flashcards.ui.components

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

val TIMER_DURATIONS = listOf(10, 15, 20, 30, 40)

@Composable
fun StudyTimerBar(
    cardKey: String,
    sessionKey: String,
    enabled: Boolean,
    durationSec: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectDuration: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var remainingSec by remember(cardKey, sessionKey, enabled, durationSec) {
        mutableIntStateOf(durationSec)
    }
    var showDurationMenu by remember { mutableStateOf(false) }

    LaunchedEffect(cardKey, sessionKey, enabled, durationSec) {
        remainingSec = durationSec
        if (!enabled) return@LaunchedEffect
        while (remainingSec > 0) {
            delay(1000L)
            remainingSec -= 1
        }
        // Subtle audio notification on expiration; never auto-flips, skips, or rates the card.
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        FilterChip(
            selected = enabled,
            onClick = { onToggleEnabled(!enabled) },
            leadingIcon = {
                Icon(
                    if (enabled) Icons.Filled.Timer else Icons.Outlined.TimerOff,
                    contentDescription = "Toggle Timer",
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    if (!enabled) "Timer Off"
                    else if (remainingSec == 0) "Time's up"
                    else "${remainingSec}s",
                    fontWeight = if (enabled && remainingSec <= 3) FontWeight.Bold else FontWeight.Medium
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = if (remainingSec == 0) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                selectedLabelColor = if (remainingSec == 0) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                selectedLeadingIconColor = if (remainingSec == 0) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                labelColor = MaterialTheme.colorScheme.onBackground,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )

        Box {
            RushGlassSubSurface(
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clickable { showDurationMenu = true }
            ) {
                Text(
                    "${durationSec}s",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            DropdownMenu(expanded = showDurationMenu, onDismissRequest = { showDurationMenu = false }) {
                TIMER_DURATIONS.forEach { sec ->
                    DropdownMenuItem(
                        text = { Text("$sec seconds") },
                        onClick = {
                            showDurationMenu = false
                            onSelectDuration(sec)
                        }
                    )
                }
            }
        }
    }
}
