package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.SchedulingOutcome
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import java.io.File
import java.util.UUID

@Composable
fun ReviewerScreen(
    cards: List<CardEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    previewProvider: (CardEntity) -> Map<ReviewRating, SchedulingOutcome>,
    onRecordReview: (CardEntity, ReviewRating, String) -> Unit,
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
            Button(onClick = onFinish) { Text("Done") }
        }
        return
    }

    val card = cards[index]
    val previews = remember(card.id, card.reviewCount) { previewProvider(card) }
    val cardImgs = imagesByCard[card.id].orEmpty()
    val frontFiles = cardImgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
    val backFiles = cardImgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }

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
                Text("${index + 1} / ${cards.size}", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { onToggleFavorite(card.id, card.isFavorite) }) {
                    Icon(
                        if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Favorite",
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
                .padding(vertical = 16.dp)
                .clickable { if (!showAnswer) showAnswer = true }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FormattedCardText(
                    text = card.front,
                    style = MaterialTheme.typography.titleLarge
                )
                if (frontFiles.isNotEmpty()) {
                    LocalCardImageRow(files = frontFiles)
                }
                if (showAnswer) {
                    HorizontalDivider()
                    FormattedCardText(
                        text = card.back,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (backFiles.isNotEmpty()) {
                        LocalCardImageRow(files = backFiles)
                    }
                    if (card.notes.isNotBlank()) {
                        Text(
                            card.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Spacer(Modifier.height(16.dp))
                    Text("Tap card to reveal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (showAnswer) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    RatingTile(
                        label = "I don't know.",
                        interval = previews[ReviewRating.AGAIN]?.previewLabel ?: "1m",
                        onClick = { onRecordReview(card, ReviewRating.AGAIN, sessionId); showAnswer = false; index++ },
                        modifier = Modifier.weight(1f)
                    )
                    RatingTile(
                        label = "Slightly know.",
                        interval = previews[ReviewRating.HARD]?.previewLabel ?: "10m",
                        onClick = { onRecordReview(card, ReviewRating.HARD, sessionId); showAnswer = false; index++ },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    RatingTile(
                        label = "Moderately know.",
                        interval = previews[ReviewRating.GOOD]?.previewLabel ?: "1d",
                        onClick = { onRecordReview(card, ReviewRating.GOOD, sessionId); showAnswer = false; index++ },
                        modifier = Modifier.weight(1f)
                    )
                    RatingTile(
                        label = "I KNOW IT!",
                        interval = previews[ReviewRating.EASY]?.previewLabel ?: "4d",
                        onClick = { onRecordReview(card, ReviewRating.EASY, sessionId); showAnswer = false; index++ },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RatingTile(
    label: String,
    interval: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(onClick = onClick, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(interval, style = MaterialTheme.typography.labelSmall)
        }
    }
}
