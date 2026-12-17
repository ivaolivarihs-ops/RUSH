package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.domain.SchedulingOutcome
import com.rush.flashcards.domain.StudyCardPrompt
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RecallColorIndicatorBox
import com.rush.flashcards.ui.components.RushIcons
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.StudyTimerBar
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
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
    onFinish: () -> Unit
) {
    val sessionId = remember(cards, mode) { UUID.randomUUID().toString() }
    var activeQueue by remember(cards) { mutableStateOf(ClozeParser.expandCardsForStudy(cards)) }
    var index by remember(cards) { mutableIntStateOf(0) }
    var showAnswer by remember(cards, activeQueue) { mutableStateOf(false) }
    var selectedChoiceLabel by remember(cards, activeQueue, index) { mutableStateOf<String?>(null) }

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
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(6.dp))
                if (mode == StudyMode.RECALL && nextDueAtMs != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Schedule,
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
                Button(
                    onClick = onFinish,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 46.dp)
                ) { Text("Done") }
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

    val tokens = LocalRushThemeTokens.current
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
                            Icons.AutoMirrored.Rounded.ArrowBack,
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
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                    Text(
                        "${index + 1} / ${activeQueue.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (mode == StudyMode.CRAM && activeQueue.size - index > 1) {
                    IconButton(
                        onClick = {
                            val remaining = activeQueue.subList(index, activeQueue.size).shuffled()
                            activeQueue = activeQueue.subList(0, index) + remaining
                            selectedChoiceLabel = null
                            showAnswer = false
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle Remaining",
                            tint = MaterialTheme.colorScheme.onBackground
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
                trackColor = if (tokens.isGlossy && tokens.isDark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }

        val mcqMetadata = remember(card.id, card.cardType, card.typeMetadataJson, card.front, card.back, card.notes) {
            resolveReviewerMcqMetadata(card)
        }
        val isMcqCard = mcqMetadata != null
        val correctChoiceLabel = remember(card.id, mcqMetadata, card.back) {
            if (mcqMetadata != null) {
                resolveCorrectChoiceLabel(mcqMetadata, card.back)
            } else {
                null
            }
        }

        RushModernCard(
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp)
                .then(
                    if (!isMcqCard) {
                        Modifier.clickable { if (!showAnswer) showAnswer = true }
                    } else {
                        Modifier
                    }
                )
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
                    RecallColorIndicatorBox(difficulty = card.cramDifficulty, modifier = Modifier.weight(1f))
                    if (isMcqCard) {
                        AssistChip(
                            onClick = {},
                            leadingIcon = {
                                Icon(
                                    imageVector = RushIcons.MultipleChoice,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    "Multiple Choice",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                leadingIconContentColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    } else if (prompt.activeClozeIndex != null) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    "Cloze c${prompt.activeClozeIndex}" +
                                        if (prompt.totalClozeCount > 1) " (${prompt.totalClozeCount})" else "",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                labelColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }

                if (isMcqCard && mcqMetadata != null) {
                    val stemText = mcqMetadata.question.ifBlank { card.front }
                    FormattedCardText(
                        text = stemText,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (frontFiles.isNotEmpty()) {
                        LocalCardImageRow(files = frontFiles)
                    }

                    val easyInk = if (tokens.isDark) Color(0xFF66E2A0) else CramColors.Easy
                    val diffInk = if (tokens.isDark) Color(0xFFFF8589) else CramColors.Difficult
                    val isAnswered = selectedChoiceLabel != null || showAnswer
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        mcqMetadata.choices.forEach { choice ->
                            val normalizedChoiceLabel = choice.label.trim().uppercase()
                            val isSelected = selectedChoiceLabel?.equals(normalizedChoiceLabel, ignoreCase = true) == true
                            val isCorrectChoice = correctChoiceLabel?.equals(normalizedChoiceLabel, ignoreCase = true) == true

                            val containerColor = when {
                                !isAnswered && tokens.isGlossy && tokens.isDark -> Color(0x1CFFFFFF)
                                !isAnswered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                isCorrectChoice -> CramColors.Easy.copy(alpha = if (tokens.isDark) 0.24f else 0.16f)
                                isSelected -> CramColors.Difficult.copy(alpha = if (tokens.isDark) 0.24f else 0.16f)
                                tokens.isGlossy && tokens.isDark -> Color(0x12FFFFFF)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                            }
                            val borderColor = when {
                                !isAnswered -> if (tokens.isGlossy) tokens.borderTop.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
                                isCorrectChoice -> easyInk
                                isSelected -> diffInk
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = containerColor,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(
                                    width = if (isAnswered && (isCorrectChoice || isSelected)) 2.dp else 1.dp,
                                    color = borderColor
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isAnswered) {
                                        selectedChoiceLabel = normalizedChoiceLabel
                                        showAnswer = true
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Text(
                                        text = "${normalizedChoiceLabel}.",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isAnswered && isCorrectChoice -> easyInk
                                            isAnswered && isSelected -> diffInk
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        FormattedCardText(
                                            text = choice.text,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (isAnswered && isCorrectChoice) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Correct answer",
                                            tint = easyInk,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else if (isAnswered && isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cancel,
                                            contentDescription = "Incorrect selection",
                                            tint = diffInk,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isAnswered) {
                        HorizontalDivider()
                        val selectedIsCorrect = selectedChoiceLabel != null &&
                            correctChoiceLabel != null &&
                            selectedChoiceLabel.equals(correctChoiceLabel, ignoreCase = true)

                        val correctDisplayText = buildCorrectAnswerDisplay(
                            mcq = mcqMetadata,
                            correctChoiceLabel = correctChoiceLabel,
                            fallbackBack = card.back
                        )

                        val revealSections = remember(card.id, card.back, card.notes, mcqMetadata, correctDisplayText) {
                            buildMcqBackRevealSections(card, mcqMetadata, correctDisplayText)
                        }
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = when {
                                        selectedChoiceLabel == null && tokens.isGlossy && tokens.isDark -> Color(0x20FFFFFF)
                                        selectedChoiceLabel == null -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                        selectedIsCorrect -> CramColors.Easy.copy(alpha = if (tokens.isDark) 0.24f else 0.14f)
                                        else -> CramColors.Difficult.copy(alpha = if (tokens.isDark) 0.24f else 0.14f)
                                    },
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            selectedChoiceLabel == null -> MaterialTheme.colorScheme.outlineVariant
                                            selectedIsCorrect -> easyInk.copy(alpha = 0.7f)
                                            else -> diffInk.copy(alpha = 0.7f)
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                selectedChoiceLabel == null -> "Answer Revealed"
                                                selectedIsCorrect -> "Correct!"
                                                else -> "Incorrect"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                selectedChoiceLabel == null -> MaterialTheme.colorScheme.primary
                                                selectedIsCorrect -> easyInk
                                                else -> diffInk
                                            }
                                        )
                                        if (correctDisplayText.isNotBlank()) {
                                            FormattedCardText(
                                                text = "Correct Answer: $correctDisplayText",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }

                                revealSections.forEach { (sectionTitle, sectionBody) ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = sectionTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        FormattedCardText(
                                            text = sectionBody,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        if (backFiles.isNotEmpty()) {
                            LocalCardImageRow(files = backFiles)
                        }
                    } else {
                        Text(
                            text = "Select an answer choice above",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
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
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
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
        }

        if (mode == StudyMode.RECALL) {
            if (showAnswer) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingTile(
                            label = "Again",
                            interval = previews[ReviewRating.AGAIN]?.previewLabel ?: "1m",
                            onClick = { onRecordReview(card, ReviewRating.AGAIN, sessionId); selectedChoiceLabel = null; showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                        RatingTile(
                            label = "Hard",
                            interval = previews[ReviewRating.HARD]?.previewLabel ?: "2m",
                            onClick = { onRecordReview(card, ReviewRating.HARD, sessionId); selectedChoiceLabel = null; showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingTile(
                            label = "Good",
                            interval = previews[ReviewRating.GOOD]?.previewLabel ?: "10m",
                            onClick = { onRecordReview(card, ReviewRating.GOOD, sessionId); selectedChoiceLabel = null; showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                        RatingTile(
                            label = "Easy",
                            interval = previews[ReviewRating.EASY]?.previewLabel ?: "8d",
                            onClick = { onRecordReview(card, ReviewRating.EASY, sessionId); selectedChoiceLabel = null; showAnswer = false; index++ },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Button(
                    onClick = { showAnswer = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Show Answer")
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!showAnswer) {
                    OutlinedButton(
                        onClick = { showAnswer = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                    ) {
                        Text("Show Answer")
                    }
                }
                Button(
                    onClick = {
                        onRecordCramPractice(card)
                        selectedChoiceLabel = null
                        showAnswer = false
                        index++
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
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
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        modifier = modifier
    ) {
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

internal fun resolveReviewerMcqMetadata(card: CardEntity): McqMetadata? {
    val effectiveType = CardTypeDetector.resolveEffectiveCardType(card)
    if (effectiveType != CardType.MULTIPLE_CHOICE) return null
    val parsed = CardTypeDetector.parseMcqMetadata(card.typeMetadataJson)
        ?: CardTypeDetector.detect(
            front = card.front,
            back = card.back,
            notes = card.notes,
            existingMetadataJson = card.typeMetadataJson,
            currentCardType = card.cardType
        ).mcqMetadata
    return parsed?.takeIf { it.choices.isNotEmpty() }
}

private fun resolveCorrectChoiceLabel(mcq: McqMetadata, fallbackBack: String): String? {
    val rawCandidates = listOfNotNull(
        mcq.correctAnswer?.trim()?.takeIf { it.isNotEmpty() },
        fallbackBack.trim().takeIf { it.isNotEmpty() }
    )
    for (raw in rawCandidates) {
        val cleaned = raw
            .removePrefix("Correct Answer:")
            .removePrefix("Answer:")
            .trim()
        val labelMatch = Regex("^([A-Ha-h])(?:[.):\\s]|$)").find(cleaned)
        if (labelMatch != null) {
            val candidateLabel = labelMatch.groupValues[1].uppercase()
            if (mcq.choices.any { it.label.trim().equals(candidateLabel, ignoreCase = true) }) {
                return candidateLabel
            }
        }
        val textMatch = mcq.choices.firstOrNull {
            it.text.trim().equals(cleaned, ignoreCase = true)
        }
        if (textMatch != null) {
            return textMatch.label.trim().uppercase()
        }
    }
    return null
}

private fun buildCorrectAnswerDisplay(
    mcq: McqMetadata,
    correctChoiceLabel: String?,
    fallbackBack: String
): String {
    if (correctChoiceLabel != null) {
        val matched = mcq.choices.firstOrNull {
            it.label.trim().equals(correctChoiceLabel, ignoreCase = true)
        }
        if (matched != null) {
            return "${matched.label.trim().uppercase()}. ${matched.text.trim()}"
        }
    }
    return mcq.correctAnswer?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackBack.trim()
}

internal fun buildMcqBackRevealSections(
    card: CardEntity,
    mcq: McqMetadata,
    correctDisplayText: String
): List<Pair<String, String>> {
    fun norm(value: String): String = value
        .trim()
        .removePrefix("Correct Answer:")
        .removePrefix("Answer:")
        .replace(Regex("\\s+"), " ")
        .trim()
        .lowercase()

    val sections = mutableListOf<Pair<String, String>>()
    val seenNormalized = mutableSetOf<String>()

    val normCorrectDisplay = norm(correctDisplayText)
    val normMatchedChoiceText = mcq.choices
        .firstOrNull {
            val l = it.label.trim()
            norm(correctDisplayText).startsWith("${l.lowercase()}.")
        }
        ?.text
        ?.let(::norm)

    val rawBack = card.back.trim()
    val isBareLabelOnly = rawBack.matches(Regex("^[A-Ha-h][.):]?$"))
    val normBack = norm(rawBack)
    val backRedundantWithCorrect = normBack.isEmpty() ||
        isBareLabelOnly ||
        normBack == normCorrectDisplay ||
        (normMatchedChoiceText != null && normBack == normMatchedChoiceText)

    if (!backRedundantWithCorrect) {
        sections += "Answer Details" to rawBack
        seenNormalized += normBack
    }

    val rationale = mcq.rationale?.trim().orEmpty()
    if (rationale.isNotBlank() && seenNormalized.add(norm(rationale))) {
        sections += "Rationale" to rationale
    }

    val notes = card.notes.trim()
    if (notes.isNotBlank() && seenNormalized.add(norm(notes))) {
        sections += "Notes" to notes
    }

    return sections
}
