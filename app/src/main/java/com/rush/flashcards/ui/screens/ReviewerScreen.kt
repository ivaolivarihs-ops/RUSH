package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.SchedulingOutcome
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.DifficultyIndicatorBar
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.StudyTimerBar
import java.io.File
import java.util.UUID

@Composable
fun ReviewerScreen(
    cards: List<CardEntity>,
    mode: StudyMode = StudyMode.RECALL,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    previewProvider: (CardEntity) -> Map<ReviewRating, SchedulingOutcome>,
    timerEnabled: Boolean = false,
    timerDurationSec: Int = 20,
    onToggleTimer: (Boolean) -> Unit = {},
    onSelectTimerDuration: (Int) -> Unit = {},
    onRecordReview: (CardEntity, ReviewRating, String) -> Unit,
    onUpdateCramDifficulty: (CardEntity, CramDifficulty) -> Unit = { _, _ -> },
    onToggleFavorite: (String, Boolean) -> Unit,
    onFinish: () -> Unit
) {
    val sessionId = remember { UUID.randomUUID().toString() }
    var activeQueue by remember(cards) { mutableStateOf(cards) }
    var index by remember(cards) { mutableIntStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }

    // Keep immediate local UI reflection for CRAM difficulty changes during the session
    val localDifficulties = remember(cards) {
        mutableStateMapOf<String, CramDifficulty>().apply {
            cards.forEach { put(it.id, it.cramDifficulty) }
        }
    }

    if (activeQueue.isEmpty() || index >= activeQueue.size) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().padding(24.dp)
        ) {
            Text(
                if (activeQueue.isEmpty()) "No cards to study." else "Session Complete!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (mode == StudyMode.RECALL) "RECALL spaced repetition" else "CRAM study session",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onFinish) { Text("Done") }
        }
        return
    }

    val card = activeQueue[index]
    val currentDifficulty = localDifficulties[card.id] ?: card.cramDifficulty
    val previews = remember(card.id, card.reviewCount) { previewProvider(card) }
    val cardImgs = imagesByCard[card.id].orEmpty()
    val frontFiles = cardImgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
    val backFiles = cardImgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxSize().padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                if (mode == StudyMode.RECALL) "RECALL" else "CRAM",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                    Text("${index + 1} / ${activeQueue.size}", style = MaterialTheme.typography.labelLarge)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mode == StudyMode.CRAM && activeQueue.size - index > 1) {
                        IconButton(
                            onClick = {
                                val remaining = activeQueue.subList(index, activeQueue.size).shuffled()
                                activeQueue = activeQueue.subList(0, index) + remaining
                                showAnswer = false
                            }
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = "Shuffle Remaining")
                        }
                    }
                    IconButton(onClick = { onToggleFavorite(card.id, card.isFavorite) }) {
                        Icon(
                            if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = "Favorite",
                            tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            StudyTimerBar(
                cardKey = "${card.id}_$index",
                sessionKey = sessionId,
                enabled = timerEnabled,
                durationSec = timerDurationSec,
                onToggleEnabled = onToggleTimer,
                onSelectDuration = onSelectTimerDuration
            )

            LinearProgressIndicator(
                progress = { (index + 1).toFloat() / activeQueue.size.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )
        }

        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp)
                .clickable { if (!showAnswer) showAnswer = true }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Compact Difficulty Indicator near top of every flashcard in both RECALL and CRAM
                DifficultyIndicatorBar(
                    difficulty = currentDifficulty,
                    interactive = (mode == StudyMode.CRAM),
                    onSelectDifficulty = { newDiff ->
                        localDifficulties[card.id] = newDiff
                        onUpdateCramDifficulty(card, newDiff)
                    }
                )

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
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Tap card to reveal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (mode == StudyMode.RECALL) {
            if (showAnswer) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingTile(
                            label = "Again",
                            interval = previews[ReviewRating.AGAIN]?.previewLabel ?: "1m",
                            onClick = { onRecordReview(card, ReviewRating.AGAIN, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                        RatingTile(
                            label = "Hard",
                            interval = previews[ReviewRating.HARD]?.previewLabel ?: "10m",
                            onClick = { onRecordReview(card, ReviewRating.HARD, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingTile(
                            label = "Good",
                            interval = previews[ReviewRating.GOOD]?.previewLabel ?: "1d",
                            onClick = { onRecordReview(card, ReviewRating.GOOD, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                        RatingTile(
                            label = "Easy",
                            interval = previews[ReviewRating.EASY]?.previewLabel ?: "4d",
                            onClick = { onRecordReview(card, ReviewRating.EASY, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Button(
                    onClick = { showAnswer = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Show Answer")
                }
            }
        } else {
            // CRAM Mode Controls — completely independent of RECALL scheduling
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    CramActionButton(
                        label = "Easy",
                        color = CramColors.Easy,
                        selected = currentDifficulty == CramDifficulty.EASY,
                        onClick = {
                            localDifficulties[card.id] = CramDifficulty.EASY
                            onUpdateCramDifficulty(card, CramDifficulty.EASY)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CramActionButton(
                        label = "Moderate",
                        color = CramColors.Moderate,
                        selected = currentDifficulty == CramDifficulty.MODERATE,
                        onClick = {
                            localDifficulties[card.id] = CramDifficulty.MODERATE
                            onUpdateCramDifficulty(card, CramDifficulty.MODERATE)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CramActionButton(
                        label = "Difficult",
                        color = CramColors.Difficult,
                        selected = currentDifficulty == CramDifficulty.DIFFICULT,
                        onClick = {
                            localDifficulties[card.id] = CramDifficulty.DIFFICULT
                            onUpdateCramDifficulty(card, CramDifficulty.DIFFICULT)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(
                    onClick = {
                        showAnswer = false
                        index++
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (index == activeQueue.lastIndex) "Finish Cram" else "Next Card")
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

@Composable
private fun CramActionButton(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) color else color.copy(alpha = 0.20f),
            contentColor = if (selected) Color.White else color
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
