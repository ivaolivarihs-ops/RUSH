package com.rush.flashcards.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class DeckSummary(
    val id: Long,
    val name: String,
    val parentDeckId: Long?
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckItemRow(
    deck: DeckSummary,
    isMoveModeActive: Boolean,
    isSelected: Boolean,
    onNavigateIntoDeck: (Long) -> Unit,
    onToggleSelect: (Long) -> Unit,
    dragModifier: Modifier // Attached ONLY to the visual reorder handle
) {
    val backgroundColor = if (isSelected) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .combinedClickable(
                onClick = {
                    // Normal navigation remains active even during Move Mode
                    onNavigateIntoDeck(deck.id)
                },
                onLongClick = {
                    onToggleSelect(deck.id)
                }
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isMoveModeActive) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect(deck.id) }
            )
        }

        Text(
            text = deck.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge
        )

        // Visual reorder handle: hidden in Move Mode, strictly scoped to sibling display_order
        if (!isMoveModeActive) {
            Icon(
                imageVector = Icons.Default.DragHandle,
                contentDescription = "Reorder visually",
                modifier = dragModifier.padding(start = 8.dp)
            )
        }
    }
}
