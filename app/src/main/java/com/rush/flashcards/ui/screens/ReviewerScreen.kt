package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shuffle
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
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.SchedulingOutcome
import com.rush.flashcards.domain.StudyCardPrompt
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RecallColorIndicatorBox
import com.rush.flashcards.ui.components.StudyTimerBar
import kotlinx.coroutines.delay
import java.io.File
import java.util.UUID

@Composable
fun ReviewerScreen(
    cards: List<CardEntity>,
    mode: StudyMode = StudyMode.RECALL,
    nextDueAtMs: Long? = null,
    onRefreshDue: () -> Unit = {},
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    previewProvider: (CardEntity) -> Map<ReviewRating, SchedulingOutcome>,
    timerEnabled: Boolean = false,
    timerDurationSec: Int = 20,
    onToggleTimer: (Boolean) -> Unit = {},
    onSelectTimerDuration: (Int) -> Unit = {},
    onRecordReview: (CardEntity, ReviewRating, String) -> Unit,
    onRecordCramPractice: (CardEntity) -> Unit = {},
    onToggleFavorite: (String, Boolean) -> Unit,
    onFinish: () -> Unit
) {
    val sessionId = remember { UUID.randomUUID().toString() }
    var activeQueue by remember(cards) { mutableStateOf(ClozeParser.expandCardsForStudy(cards)) }
    var index by remember(cards) { mutableIntStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }

    // When session finishes, check if any newly-due cards became ready, and auto-refresh when nextDueAtMs arrives
    LaunchedEffect(activeQueue.size, index, nextDueAtMs, mode) {
        if (mode == StudyMode.RECALL && (activeQueue.isEmpty() || index >= activeQueue.size)) {
            if (activeQueue.isNotEmpty() && index >= activeQueue.size) {
                onRefreshDue()
            }
            if (nextDueAtMs != null) {
                val waitMs = nextDueAtMs - System.currentTimeMillis()
                if (waitMs > 0L) {
                    delay(waitMs + 100L)
                }
                onRefreshDue()
            }
        }
    }

    if (activeQueue.isEmpty() || index >= activeQueue.size) {
        var remainingSeconds by remember(nextDueAtMs) {
            mutableLongStateOf(
                nextDueAtMs?.let { ((it - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L) } ?: 0L
            )
        }
        LaunchedEffect(nextDueAtMs) {
            while (nextDueAtMs != null) {
                val secs = ((nextDueAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                remainingSeconds = secs
                if (secs <= 0L) break
                delay(1000L)
            }
        }

        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            TextButton(
                onClick = onFinish,
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                Spacer(Modifier.width(4.dp))
                Text("BACK", fontWeight = FontWeight.SemiBold)
            }
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Text(
                    text = when {
                        mode == StudyMode.RECALL && nextDueAtMs != null -> "No cards due right now"
                        activeQueue.isEmpty() -> "No cards to study."
                        else -> "Session Complete!"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                if (mode == StudyMode.RECALL && nextDueAtMs != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Next card due in ${formatRemainingCountdown(remainingSeconds)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Cards are locked until their FSRS review interval expires.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        if (mode == StudyMode.RECALL) "RECALL FSRS-6 spaced repetition" else "CRAM exam preparation",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(14.dp))
                Button(onClick = onFinish) { Text("Done") }
            }
        }
        return
    }

    val prompt: StudyCardPrompt = activeQueue[index]
    val card = prompt.card
    val previews = remember(card.id, card.reviewCount, card.intervalDays, card.status) {
        previewProvider(card)
    }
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(
                        onClick = onFinish,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("BACK", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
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
                cardKey = "${prompt.promptKey}_$index",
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecallColorIndicatorBox(difficulty = card.cramDifficulty)
                    if (prompt.activeClozeIndex != null) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    "Cloze c${prompt.activeClozeIndex}" +
                                        if (prompt.totalClozeCount > 1) " (${prompt.totalClozeCount})" else "",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }

                val questionText = if (prompt.activeClozeIndex != null) {
                    if (showAnswer) {
                        ClozeParser.renderRevealed(card.front, prompt.activeClozeIndex)
                    } else {
                        ClozeParser.renderPrompt(card.front, prompt.activeClozeIndex)
                    }
                } else {
                    card.front
                }

                FormattedCardText(
                    text = questionText,
                    style = MaterialTheme.typography.titleLarge
                )
                if (frontFiles.isNotEmpty()) {
                    LocalCardImageRow(files = frontFiles)
                }
                if (showAnswer) {
                    HorizontalDivider()
                    if (prompt.activeClozeIndex != null) {
                        val targetAns = ClozeParser.extractTargetAnswers(card.front, prompt.activeClozeIndex)
                        if (targetAns.isNotBlank()) {
                            FormattedCardText(
                                text = targetAns,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (card.back.isNotBlank() && (prompt.activeClozeIndex == null || card.back != "Cloze deletion card")) {
                        FormattedCardText(
                            text = card.back,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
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
                            interval = previews[ReviewRating.HARD]?.previewLabel ?: "2m",
                            onClick = { onRecordReview(card, ReviewRating.HARD, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingTile(
                            label = "Good",
                            interval = previews[ReviewRating.GOOD]?.previewLabel ?: "10m",
                            onClick = { onRecordReview(card, ReviewRating.GOOD, sessionId); showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                        RatingTile(
                            label = "Easy",
                            interval = previews[ReviewRating.EASY]?.previewLabel ?: "8d",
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!showAnswer) {
                    OutlinedButton(
                        onClick = { showAnswer = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Show Answer")
                    }
                }
                Button(
                    onClick = {
                        onRecordCramPractice(card)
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

private fun formatRemainingCountdown(totalSec: Long): String {
    if (totalSec <= 0L) return "now..."
    val days = totalSec / 86400L
    val hours = (totalSec % 86400L) / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}
