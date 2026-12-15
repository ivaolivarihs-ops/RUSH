package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.StudyContentType
import com.rush.flashcards.domain.StudyTypeOption

/**
 * Shown before every RECALL / CRAM session. Lists only the content types the deck actually contains
 * (Flashcards = Basic + Cloze, MCQ = Multiple Choice). All numbers describe only that type and equal
 * the number of cards the session will open with.
 *
 * [options] is null while loading.
 */
@Composable
fun StudyTypeSelectionScreen(
    deckTitle: String,
    mode: StudyMode,
    options: List<StudyTypeOption>?,
    onSelect: (StudyContentType) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            Spacer(Modifier.width(4.dp))
            Text("BACK", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "What do you want to study?",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "$deckTitle · ${if (mode == StudyMode.CRAM) "Cram" else "Recall"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))

        when {
            options == null -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    CircularProgressIndicator()
                }
            }
            options.isEmpty() -> {
                Text("This deck has no cards to study yet.", style = MaterialTheme.typography.bodyLarge)
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    options.forEach { option ->
                        StudyTypeCard(option = option, mode = mode, onClick = { onSelect(option.type) })
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyTypeCard(option: StudyTypeOption, mode: StudyMode, onClick: () -> Unit) {
    val headline = if (mode == StudyMode.CRAM) option.cramQueueSize else option.recallQueueSize
    val headlineLabel = if (mode == StudyMode.CRAM) "to cram" else "to study now"
    val detail = if (mode == StudyMode.CRAM) {
        "${option.totalCards} total"
    } else {
        "${option.recallDueCards} due · ${option.recallNewCards} new · ${option.totalCards} total"
    }
    Card(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(option.type.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$headline", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    headlineLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
