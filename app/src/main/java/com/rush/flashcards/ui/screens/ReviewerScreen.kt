package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.ReviewResult
import java.util.UUID

@Composable
fun ReviewerScreen(
    cards: List<CardEntity>,
    onRecordReview: (CardEntity, ReviewResult, String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onFinish: () -> Unit
) {
    val sessionId = remember { UUID.randomUUID().toString() }
    var index by remember { mutableIntStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }

    if (cards.isEmpty() || index >= cards.size) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().padding(24.dp)
        ) {
            Text(
                if (cards.isEmpty()) "No cards to study." else "Session Complete!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onFinish) { Text("Back") }
        }
        return
    }

    val card = cards[index]
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxSize().padding(16.dp)
    ) {
        Column {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Card ${index + 1} of ${cards.size}", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { onToggleFavorite(card.id, card.isFavorite) }) {
                    Icon(
                        if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Favorite Card",
                        tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            LinearProgressIndicator(
                progress = { (index + 1).toFloat() / cards.size.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )
        }

        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 20.dp)
                .clickable { showAnswer = !showAnswer }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().padding(24.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (showAnswer) "ANSWER" else "QUESTION",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = if (showAnswer) card.back else card.front,
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center
                    )
                    if (!showAnswer) {
                        Spacer(Modifier.height(24.dp))
                        Text("Tap card to reveal answer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = {
                    onRecordReview(card, ReviewResult.DIFFICULT, sessionId)
                    showAnswer = false
                    index++
                },
                modifier = Modifier.weight(1f)
            ) { Text("Difficult") }

            OutlinedButton(
                onClick = {
                    onRecordReview(card, ReviewResult.SKIPPED, sessionId)
                    showAnswer = false
                    index++
                },
                modifier = Modifier.weight(1f)
            ) { Text("Skip") }

            Button(
                onClick = {
                    onRecordReview(card, ReviewResult.KNOWN, sessionId)
                    showAnswer = false
                    index++
                },
                modifier = Modifier.weight(1f)
            ) { Text("Known") }
        }
    }
}
