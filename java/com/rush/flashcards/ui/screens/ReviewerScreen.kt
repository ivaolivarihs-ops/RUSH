package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramEvaluation
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.CramSessionStatus
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.CramScoreSummary
import com.rush.flashcards.domain.CramSessionEngine
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.domain.SchedulingOutcome
import com.rush.flashcards.domain.StudyCardPrompt
import com.rush.flashcards.ui.ActiveMcqCramUiState
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RecallColorIndicatorBox
import com.rush.flashcards.ui.components.RushGlassSubSurface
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
    cramSessionState: ActiveMcqCramUiState? = null,
    onSelectCramChoice: (sessionId: String, cardId: String, orderIndex: Int, choiceLabel: String) -> Unit = { _, _, _, _ -> },
    onRevealCramRationale: (sessionId: String, cardId: String, orderIndex: Int) -> Unit = { _, _, _ -> },
    onEvaluateCramQuestion: (sessionId: String, cardId: String, orderIndex: Int, evaluation: CramEvaluation) -> Unit = { _, _, _, _ -> },
    onChangeCramIndex: (sessionId: String, nextIndex: Int) -> Unit = { _, _ -> },
    onShuffleCramQueue: (sessionId: String, fromIndex: Int) -> Unit = { _, _ -> },
    onCompleteCramSession: (sessionId: String) -> Unit = {},
    onRestartCramSession: () -> Unit = {},
    onFinish: () -> Unit
) {
    val activeCramSession = cramSessionState?.session
    if (mode == StudyMode.CRAM && cramSessionState != null && activeCramSession != null) {
        PersistentMcqCramReviewer(
            session = activeCramSession,
            orderedCards = cramSessionState.orderedCards,
            questionStatesByCardId = cramSessionState.questionStatesByCardId,
            imagesByCard = cramSessionState.imagesByCard.ifEmpty { imagesByCard },
            imageFileProvider = imageFileProvider,
            timerEnabled = timerEnabled,
            timerDurationSec = timerDurationSec,
            onToggleTimer = onToggleTimer,
            onSelectTimerDuration = onSelectTimerDuration,
            onRecordCramPractice = onRecordCramPractice,
            onSelectChoice = onSelectCramChoice,
            onRevealRationale = onRevealCramRationale,
            onEvaluateQuestion = onEvaluateCramQuestion,
            onChangeIndex = onChangeCramIndex,
            onShuffleQueue = onShuffleCramQueue,
            onCompleteSession = onCompleteCramSession,
            onRestartSession = onRestartCramSession,
            onFinish = onFinish
        )
        return
    }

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
private fun PersistentMcqCramReviewer(
    session: CramSessionEntity,
    orderedCards: List<CardEntity>,
    questionStatesByCardId: Map<String, CramQuestionStateEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    timerEnabled: Boolean,
    timerDurationSec: Int,
    onToggleTimer: (Boolean) -> Unit,
    onSelectTimerDuration: (Int) -> Unit,
    onRecordCramPractice: (CardEntity) -> Unit,
    onSelectChoice: (sessionId: String, cardId: String, orderIndex: Int, choiceLabel: String) -> Unit,
    onRevealRationale: (sessionId: String, cardId: String, orderIndex: Int) -> Unit,
    onEvaluateQuestion: (sessionId: String, cardId: String, orderIndex: Int, evaluation: CramEvaluation) -> Unit,
    onChangeIndex: (sessionId: String, nextIndex: Int) -> Unit,
    onShuffleQueue: (sessionId: String, fromIndex: Int) -> Unit,
    onCompleteSession: (sessionId: String) -> Unit,
    onRestartSession: () -> Unit,
    onFinish: () -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    if (orderedCards.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.TopStart)) {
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
                    "No Multiple Choice cards to study.",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onFinish, shape = RoundedCornerShape(14.dp)) {
                    Text("BACK TO DECK")
                }
            }
        }
        return
    }

    val scoreSummary = remember(orderedCards.size, questionStatesByCardId) {
        CramSessionEngine.computeScoreSummary(orderedCards.size, questionStatesByCardId.values)
    }

    if (session.status == CramSessionStatus.COMPLETED) {
        CramResultsScreen(
            session = session,
            summary = scoreSummary,
            orderedCards = orderedCards,
            questionStatesByCardId = questionStatesByCardId,
            onChangeEvaluation = { cardId, orderIdx, eval ->
                onEvaluateQuestion(session.id, cardId, orderIdx, eval)
            },
            onRestart = onRestartSession,
            onBackToDeck = onFinish
        )
        return
    }

    val index = session.currentIndex.coerceIn(0, orderedCards.lastIndex)
    val card = orderedCards[index]
    val qState = questionStatesByCardId[card.id]
    val selectedChoiceLabel = qState?.selectedChoiceLabel
    val isRationaleRevealed = qState?.isRationaleRevealed == true
    val currentEvaluation = qState?.evaluation

    val cardImgs = imagesByCard[card.id].orEmpty()
    val frontFiles = cardImgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
    val backFiles = cardImgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }

    val mcqMetadata = remember(card.id, card.cardType, card.typeMetadataJson, card.front, card.back, card.notes) {
        resolveReviewerMcqMetadata(card)
    }
    val correctChoiceLabel = remember(card.id, mcqMetadata, card.back) {
        mcqMetadata?.let { resolveCorrectChoiceLabel(it, card.back) }
    }

    val easyInk = if (tokens.isDark) Color(0xFF66E2A0) else CramColors.Easy
    val diffInk = if (tokens.isDark) Color(0xFFFF8589) else CramColors.Difficult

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
                        label = { Text("CRAM", fontWeight = FontWeight.Bold) },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                    Text(
                        "${index + 1} / ${orderedCards.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (scoreSummary.evaluatedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (tokens.isDark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = "${scoreSummary.correctCount}R • ${scoreSummary.wrongCount}W • ${scoreSummary.scoreOutOf100}/100",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (orderedCards.size - index > 1) {
                        IconButton(onClick = { onShuffleQueue(session.id, index) }) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle Remaining",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }

            StudyTimerBar(
                cardKey = "${card.id}_$index",
                sessionKey = session.id,
                enabled = timerEnabled,
                durationSec = timerDurationSec,
                onToggleEnabled = onToggleTimer,
                onSelectDuration = onSelectTimerDuration
            )

            LinearProgressIndicator(
                progress = { (index + 1).toFloat() / orderedCards.size.toFloat() },
                trackColor = if (tokens.isGlossy && tokens.isDark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }

        RushModernCard(
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 10.dp)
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
                            Text("Multiple Choice", style = MaterialTheme.typography.labelSmall)
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            leadingIconContentColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                if (mcqMetadata != null) {
                    val stemText = mcqMetadata.question.ifBlank { card.front }
                    FormattedCardText(
                        text = stemText,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (frontFiles.isNotEmpty()) {
                        LocalCardImageRow(files = frontFiles)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        mcqMetadata.choices.forEach { choice ->
                            val normalizedChoiceLabel = choice.label.trim().uppercase()
                            val isSelected = selectedChoiceLabel?.equals(normalizedChoiceLabel, ignoreCase = true) == true

                            // Requirement 1: Never auto-highlight green/red on selection or rationale reveal.
                            // Use white glow/outline for selected answer; apply red/green ONLY after manual evaluation.
                            val evaluatedRight = isSelected && currentEvaluation == CramEvaluation.RIGHT
                            val evaluatedWrong = isSelected && currentEvaluation == CramEvaluation.WRONG

                            val containerColor = when {
                                evaluatedRight -> CramColors.Easy.copy(alpha = if (tokens.isDark) 0.24f else 0.16f)
                                evaluatedWrong -> CramColors.Difficult.copy(alpha = if (tokens.isDark) 0.24f else 0.16f)
                                isSelected && tokens.isDark -> Color.White.copy(alpha = 0.16f)
                                isSelected -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
                                tokens.isGlossy && tokens.isDark -> Color(0x18FFFFFF)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            }
                            val borderColor = when {
                                evaluatedRight -> easyInk
                                evaluatedWrong -> diffInk
                                isSelected -> Color.White
                                tokens.isGlossy -> tokens.borderTop.copy(alpha = 0.55f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                            val borderWidth = when {
                                isSelected -> 2.5.dp
                                else -> 1.dp
                            }
                            val glowModifier = if (isSelected && currentEvaluation == null) {
                                Modifier.shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(12.dp),
                                    ambientColor = Color.White,
                                    spotColor = Color.White
                                )
                            } else {
                                Modifier
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = containerColor,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(width = borderWidth, color = borderColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(glowModifier)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isRationaleRevealed) {
                                        onSelectChoice(session.id, card.id, index, normalizedChoiceLabel)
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
                                            evaluatedRight -> easyInk
                                            evaluatedWrong -> diffInk
                                            isSelected && tokens.isDark -> Color.White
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
                                    if (evaluatedRight) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Marked right",
                                            tint = easyInk,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else if (evaluatedWrong) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cancel,
                                            contentDescription = "Marked wrong",
                                            tint = diffInk,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isRationaleRevealed) {
                        HorizontalDivider()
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
                                val revealContainer = when (currentEvaluation) {
                                    CramEvaluation.RIGHT -> CramColors.Easy.copy(alpha = if (tokens.isDark) 0.20f else 0.12f)
                                    CramEvaluation.WRONG -> CramColors.Difficult.copy(alpha = if (tokens.isDark) 0.20f else 0.12f)
                                    null -> if (tokens.isGlossy && tokens.isDark) Color(0x1EFFFFFF) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                }
                                val revealBorder = when (currentEvaluation) {
                                    CramEvaluation.RIGHT -> easyInk.copy(alpha = 0.75f)
                                    CramEvaluation.WRONG -> diffInk.copy(alpha = 0.75f)
                                    null -> MaterialTheme.colorScheme.outlineVariant
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = revealContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, revealBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = when (currentEvaluation) {
                                                CramEvaluation.RIGHT -> "Marked Right"
                                                CramEvaluation.WRONG -> "Marked Wrong"
                                                null -> "Answer & Rationale"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = when (currentEvaluation) {
                                                CramEvaluation.RIGHT -> easyInk
                                                CramEvaluation.WRONG -> diffInk
                                                null -> MaterialTheme.colorScheme.primary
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
                            text = if (selectedChoiceLabel == null) {
                                "Select an answer choice above, then reveal the rationale"
                            } else {
                                "Selected $selectedChoiceLabel — tap Show Rationale when ready"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    FormattedCardText(
                        text = card.front,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isRationaleRevealed && card.back.isNotBlank()) {
                        HorizontalDivider()
                        FormattedCardText(
                            text = card.back,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isRationaleRevealed) {
                OutlinedButton(
                    onClick = { onRevealRationale(session.id, card.id, index) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Text("Show Rationale", fontWeight = FontWeight.SemiBold)
                }
            } else {
                // Requirement 1: Manual evaluation buttons: WRONG (left, red) and RIGHT (right, green)
                ManualEvaluationButtonRow(
                    currentEvaluation = currentEvaluation,
                    onSelectWrong = { onEvaluateQuestion(session.id, card.id, index, CramEvaluation.WRONG) },
                    onSelectRight = { onEvaluateQuestion(session.id, card.id, index, CramEvaluation.RIGHT) }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (index > 0) {
                    OutlinedButton(
                        onClick = { onChangeIndex(session.id, index - 1) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Previous")
                    }
                }
                Button(
                    onClick = {
                        onRecordCramPractice(card)
                        if (index == orderedCards.lastIndex) {
                            onCompleteSession(session.id)
                        } else {
                            onChangeIndex(session.id, index + 1)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Text(if (index == orderedCards.lastIndex) "Finish Cram" else "Next Question")
                }
            }
        }
    }
}

@Composable
private fun ManualEvaluationButtonRow(
    currentEvaluation: CramEvaluation?,
    onSelectWrong: () -> Unit,
    onSelectRight: () -> Unit
) {
    val isWrongSelected = currentEvaluation == CramEvaluation.WRONG
    val isRightSelected = currentEvaluation == CramEvaluation.RIGHT
    val wrongContainer = when {
        isWrongSelected -> CramColors.Difficult
        currentEvaluation == null -> CramColors.Difficult.copy(alpha = 0.85f)
        else -> CramColors.Difficult.copy(alpha = 0.25f)
    }
    val rightContainer = when {
        isRightSelected -> CramColors.Easy
        currentEvaluation == null -> CramColors.Easy.copy(alpha = 0.85f)
        else -> CramColors.Easy.copy(alpha = 0.25f)
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Button(
            onClick = onSelectWrong,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = wrongContainer,
                contentColor = Color.White
            ),
            border = if (isWrongSelected) BorderStroke(2.dp, Color.White) else null,
            modifier = Modifier.weight(1f).heightIn(min = 46.dp)
        ) {
            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("WRONG", fontWeight = FontWeight.Bold)
        }

        Button(
            onClick = onSelectRight,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = rightContainer,
                contentColor = Color.White
            ),
            border = if (isRightSelected) BorderStroke(2.dp, Color.White) else null,
            modifier = Modifier.weight(1f).heightIn(min = 46.dp)
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("RIGHT", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CramResultsScreen(
    session: CramSessionEntity,
    summary: CramScoreSummary,
    orderedCards: List<CardEntity>,
    questionStatesByCardId: Map<String, CramQuestionStateEntity>,
    onChangeEvaluation: (cardId: String, orderIndex: Int, evaluation: CramEvaluation) -> Unit,
    onRestart: () -> Unit,
    onBackToDeck: () -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    val easyInk = if (tokens.isDark) Color(0xFF66E2A0) else CramColors.Easy
    val diffInk = if (tokens.isDark) Color(0xFFFF8589) else CramColors.Difficult
    var isReviewingAnswers by remember(session.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(onClick = onBackToDeck) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Deck")
                Spacer(Modifier.width(4.dp))
                Text("BACK TO DECK", fontWeight = FontWeight.Bold)
            }
            if (isReviewingAnswers) {
                TextButton(onClick = { isReviewingAnswers = false }) {
                    Text("Summary", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (!isReviewingAnswers) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                RushModernCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FactCheck,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Cram Results",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${summary.scoreOutOf100}/100",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Accuracy: ${summary.accuracyPercent}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    CramStatTile(
                        label = "Total Questions",
                        value = "${summary.totalQuestions}",
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    CramStatTile(
                        label = "Correct Answers",
                        value = "${summary.correctCount}",
                        valueColor = easyInk,
                        modifier = Modifier.weight(1f)
                    )
                    CramStatTile(
                        label = "Wrong Answers",
                        value = "${summary.wrongCount}",
                        valueColor = diffInk,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (summary.unevaluatedCount > 0) {
                    RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${summary.unevaluatedCount} question(s) were skipped without manual evaluation and are excluded from the score (${summary.evaluatedCount} evaluated).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                itemsIndexed(orderedCards, key = { _, c -> c.id }) { idx, card ->
                    val state = questionStatesByCardId[card.id]
                    val mcq = remember(card.id) { resolveReviewerMcqMetadata(card) }
                    val correctLabel = remember(card.id, mcq) {
                        mcq?.let { resolveCorrectChoiceLabel(it, card.back) }
                    }
                    val correctText = remember(card.id, mcq, correctLabel) {
                        if (mcq != null) buildCorrectAnswerDisplay(mcq, correctLabel, card.back) else card.back
                    }
                    val eval = state?.evaluation

                    RushModernCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Question ${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val badgeColor = when (eval) {
                                    CramEvaluation.RIGHT -> easyInk
                                    CramEvaluation.WRONG -> diffInk
                                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                val badgeText = when (eval) {
                                    CramEvaluation.RIGHT -> "RIGHT"
                                    CramEvaluation.WRONG -> "WRONG"
                                    null -> "Not Evaluated"
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }

                            FormattedCardText(
                                text = mcq?.question?.ifBlank { card.front } ?: card.front,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            val selLabel = state?.selectedChoiceLabel
                            val selChoiceText = selLabel?.let { label ->
                                mcq?.choices?.firstOrNull { it.label.equals(label, ignoreCase = true) }?.text
                            }
                            Text(
                                text = if (selLabel != null) {
                                    "Your Answer: $selLabel" + if (!selChoiceText.isNullOrBlank()) ". $selChoiceText" else ""
                                } else {
                                    "Your Answer: None selected"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (correctText.isNotBlank()) {
                                Text(
                                    text = "Correct Answer: $correctText",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (mcq != null && !mcq.rationale.isNullOrBlank()) {
                                Text(
                                    text = "Rationale: ${mcq.rationale.trim()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            ManualEvaluationButtonRow(
                                currentEvaluation = eval,
                                onSelectWrong = { onChangeEvaluation(card.id, idx, CramEvaluation.WRONG) },
                                onSelectRight = { onChangeEvaluation(card.id, idx, CramEvaluation.RIGHT) }
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { isReviewingAnswers = !isReviewingAnswers },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
            ) {
                Icon(Icons.Rounded.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isReviewingAnswers) "HIDE ANSWERS" else "REVIEW ANSWERS",
                    fontWeight = FontWeight.Bold
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onRestart,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("RESTART", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onBackToDeck,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Text("BACK TO DECK", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CramStatTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    RushGlassSubSurface(shape = RoundedCornerShape(14.dp), modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
