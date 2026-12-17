package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.CategoryLearningProgress
import com.rush.flashcards.domain.DailyReviewTrend
import com.rush.flashcards.domain.DeckAnalyticsSummary
import com.rush.flashcards.domain.DeckDetailAnalytics
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.StudyAnalyticsDashboard
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.StudyHeatmap
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.*

@Composable
fun LearningHistoryScreen(
    history: List<ReviewHistoryItem>,
    dashboard: StudyAnalyticsDashboard?,
    selectedDetail: DeckDetailAnalytics?,
    onRequestRefreshDashboard: () -> Unit = {},
    onSelectDeckForDetail: (String?) -> Unit = {},
    heatmapCounts: Map<LocalDate, Int>,
    totalCardsCount: Int,
    totalReviews: Int,
    knownReviews: Int,
    onOpenDeck: (String) -> Unit = {}
) {
    LaunchedEffect(Unit) {
        onRequestRefreshDashboard()
    }
    var selectedDeckId by remember { mutableStateOf<String?>(null) }
    var selectedCategoryProgress by remember { mutableStateOf<CategoryLearningProgress?>(null) }
    var showRawLog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedDeckId) {
        onSelectDeckForDetail(selectedDeckId)
    }

    if (dashboard == null) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator()
                Text("Calculating statistics...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            StudyHeatmap(
                dailyCounts = heatmapCounts,
                totalCardsInCollection = totalCardsCount
            )
        }

        // Collection-wide Learned Progress Overview
        item {
            val ov = dashboard.collectionOverview
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CramColors.Easy)
                            Text(
                                "Learning Progress",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            "${ov.overallLearningPercent}%",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = CramColors.Easy
                        )
                    }

                    val elig = ov.eligibleCards.coerceAtLeast(1)
                    val lPct = if (ov.eligibleCards > 0) ((ov.learnedCards * 100f) / elig).toInt() else 0
                    val dPct = if (ov.eligibleCards > 0) ((ov.difficultCards * 100f) / elig).toInt() else 0
                    val nPct = (100 - lPct - dPct).coerceAtLeast(0)
                    if (ov.eligibleCards > 0) {
                        SegmentedCategoryProgressBar(
                            learnedPercent = lPct,
                            difficultPercent = dPct,
                            needsReviewPercent = nPct
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatMetricBox(
                            label = "Learned",
                            value = "${ov.learnedCards}",
                            sub = "of ${ov.eligibleCards} reviewed",
                            valueColor = CramColors.Easy,
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricBox(
                            label = "Difficult",
                            value = "${ov.difficultCards}",
                            sub = "Again / lapses",
                            valueColor = CramColors.Difficult,
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricBox(
                            label = "Needs Review",
                            value = "${ov.needsReviewCards}",
                            sub = "${ov.newCards} new",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        "Total unique cards: ${ov.totalCards} • Formula: (Learned / Eligible) × 100 (new cards excluded)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Personalized Review Recommendations with Dual Concentric Circular Progress Rings
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "Recommended to Review",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (dashboard.recommendations.isEmpty()) {
                        Text(
                            "You're caught up — no decks need urgent review right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        dashboard.recommendations.forEach { rec ->
                            RushGlassSubSurface(
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    DualConcentricProgressRing(
                                        learnedPercent = rec.learnedPercent,
                                        difficultPercent = rec.difficultPercent,
                                        modifier = Modifier.size(54.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            rec.pathLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            LegendDotLabel(color = CramColors.Easy, text = "Learned ${rec.learnedPercent}%")
                                            LegendDotLabel(color = CramColors.Difficult, text = "Difficult ${rec.difficultPercent}%")
                                        }
                                        Text(
                                            rec.reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenDeck(rec.deck.id) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Open Deck", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Categorical Learning Progress
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Category, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "Categorical Learning Progress",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (dashboard.categoryProgress.isEmpty()) {
                        Text(
                            "No categories with flashcards yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        dashboard.categoryProgress.forEach { cat ->
                            RushGlassSubSurface(
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedCategoryProgress = cat }
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = cat.categoryName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${cat.deckCount} deck${if (cat.deckCount == 1) "" else "s"} • ${cat.totalCards} card${if (cat.totalCards == 1) "" else "s"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    SegmentedCategoryProgressBar(
                                        learnedPercent = cat.learnedPercent,
                                        difficultPercent = cat.difficultPercent,
                                        needsReviewPercent = cat.needsReviewPercent
                                    )

                                    Text(
                                        text = "Learned: ${cat.learnedPercent}% • Difficult: ${cat.difficultPercent}% • Needs more review: ${cat.needsReviewPercent}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Study Improvement & Performance
        item {
            val trend = dashboard.performanceTrend
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "Study Improvement & Performance",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StatMetricBox(
                            label = "Reviews",
                            value = "${trend.totalReviews}",
                            sub = "${trend.correctCount} pass • ${trend.againCount} again",
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricBox(
                            label = "Accuracy",
                            value = "${trend.accuracyPercent}%",
                            sub = if (trend.totalReviews >= 2) {
                                val sign = if (trend.accuracyDeltaPercent >= 0) "+" else ""
                                "${trend.earlyAccuracyPercent}% → ${trend.recentAccuracyPercent}% ($sign${trend.accuracyDeltaPercent}%)"
                            } else "Need 2+ reviews",
                            valueColor = if (trend.accuracyDeltaPercent >= 0) CramColors.Easy else CramColors.Difficult,
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricBox(
                            label = "Avg Difficulty",
                            value = String.format("%.1f", trend.recentAvgDifficulty),
                            sub = if (trend.totalReviews >= 2) {
                                val sign = if (trend.difficultyDelta > 0) "+" else ""
                                "${String.format("%.1f", trend.earlyAvgDifficulty)} → ${String.format("%.1f", trend.recentAvgDifficulty)} ($sign${String.format("%.1f", trend.difficultyDelta)})"
                            } else "FSRS scale 1–10",
                            valueColor = if (trend.difficultyDelta <= 0.0) CramColors.Easy else CramColors.Moderate,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        "Last 14 Days (Recalled vs Again)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    DailyTrendBarChart(trends = dashboard.dailyTrends)

                    if (dashboard.attentionDecks.isNotEmpty() || dashboard.strongDecks.isNotEmpty() || dashboard.insufficientDataDecks.isNotEmpty()) {
                        HorizontalDivider()

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Needs More Attention",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CramColors.Difficult
                            )
                            if (dashboard.attentionDecks.isEmpty()) {
                                Text(
                                    text = "No decks with sufficient Recall attempts (≥ ${AnalyticsEngine.MIN_REVIEWS_FOR_PERFORMANCE} reviews) need attention right now.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                BatteryHealthDeckGrid(
                                    items = dashboard.attentionDecks.take(6),
                                    percentSelector = { it.accuracyPercent },
                                    colorSelector = { CramColors.Difficult },
                                    onOpenDeck = onOpenDeck
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Performing Well",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CramColors.Easy
                            )
                            if (dashboard.strongDecks.isEmpty()) {
                                Text(
                                    text = "No decks have reached ≥ ${AnalyticsEngine.MIN_REVIEWS_FOR_PERFORMANCE} Recall reviews with solid accuracy yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                BatteryHealthDeckGrid(
                                    items = dashboard.strongDecks.take(6),
                                    percentSelector = { it.accuracyPercent },
                                    colorSelector = { CramColors.Easy },
                                    onOpenDeck = onOpenDeck
                                )
                            }
                        }

                        if (dashboard.insufficientDataDecks.isNotEmpty()) {
                            Text(
                                text = "${dashboard.insufficientDataDecks.size} deck${if (dashboard.insufficientDataDecks.size == 1) "" else "s"} unstudied or under ${AnalyticsEngine.MIN_REVIEWS_FOR_PERFORMANCE} Recall reviews (insufficient data — excluded above).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            BatteryHealthSectionCard(
                title = "Least Reviewed Major Decks",
                subtitle = "Study coverage (% of cards studied)",
                items = dashboard.leastReviewedMajorDecks,
                emptyText = "No major decks created yet.",
                percentSelector = { it.coveragePercent },
                colorSelector = { pct -> coverageHealthColor(pct) },
                onOpenDeck = onOpenDeck
            )
        }

        item {
            BatteryHealthSectionCard(
                title = "Least Reviewed Subdecks",
                subtitle = "Study coverage (% of cards studied)",
                items = dashboard.leastReviewedSubdecks,
                emptyText = "No subdecks created yet.",
                percentSelector = { it.coveragePercent },
                colorSelector = { pct -> coverageHealthColor(pct) },
                onOpenDeck = onOpenDeck
            )
        }

        item {
            BatteryHealthSectionCard(
                title = "Most Repeated Major Decks",
                subtitle = "Study frequency (% of peak deck activity)",
                items = dashboard.mostRepeatedMajorDecks,
                emptyText = "No major deck study activity recorded yet.",
                percentSelector = { it.activityPercent },
                colorSelector = { MaterialTheme.colorScheme.primary },
                onOpenDeck = onOpenDeck
            )
        }

        item {
            BatteryHealthSectionCard(
                title = "Most Repeated Subdecks",
                subtitle = "Study frequency (% of peak subdeck activity)",
                items = dashboard.mostRepeatedSubdecks,
                emptyText = "No subdeck study activity recorded yet.",
                percentSelector = { it.activityPercent },
                colorSelector = { MaterialTheme.colorScheme.primary },
                onOpenDeck = onOpenDeck
            )
        }

        item {
            TextButton(onClick = { showRawLog = !showRawLog }) {
                Text(if (showRawLog) "Hide Recent Review Log" else "Show Recent Review Log (${history.size})")
            }
        }

        if (showRawLog) {
            val formatter = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
            items(history.take(30), key = { it.history.id }) { item ->
                RushModernCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                item.deckTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(item.history.rating.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            item.cardFront,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2
                        )
                        Text(
                            "${FsrsScheduler.formatInterval(item.history.previousIntervalDays)} → ${FsrsScheduler.formatInterval(item.history.newIntervalDays)} • ${formatter.format(Date(item.history.reviewedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    selectedCategoryProgress?.let { cat ->
        val matchingDecks = remember(cat.categoryId, dashboard) {
            (dashboard.majorDecks + dashboard.subdecks)
                .distinctBy { it.deck.id }
                .filter { it.deck.categoryId == cat.categoryId }
        }
        AlertDialog(
            onDismissRequest = { selectedCategoryProgress = null },
            title = { Text(cat.categoryName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Learned: ${cat.learnedCards}/${cat.totalCards} (${cat.learnedPercent}%) • " +
                            "Difficult: ${cat.difficultCards} (${cat.difficultPercent}%) • " +
                            "Needs review: ${cat.needsReviewCards} (${cat.needsReviewPercent}%)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    HorizontalDivider()
                    if (matchingDecks.isEmpty()) {
                        Text("No decks in this category.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        matchingDecks.forEach { d ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "${d.deck.title} (${d.cardCount})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(
                                    onClick = {
                                        selectedCategoryProgress = null
                                        onOpenDeck(d.deck.id)
                                    }
                                ) { Text("Open") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedCategoryProgress = null }) { Text("Close") }
            }
        )
    }

    selectedDetail?.let { detail ->
        AlertDialog(
            onDismissRequest = { selectedDeckId = null },
            title = { Text(detail.summary.pathLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${detail.summary.totalReviews} reviews • ${detail.summary.failedAttempts} failed • ${detail.summary.accuracyPercent}% accuracy",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "FSRS Difficulty: ${String.format("%.2f", detail.summary.avgFsrsDifficulty)} / 10 • Avg Stability: ${String.format("%.1f", detail.avgStabilityDays)}d",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Cards (${detail.summary.cardCount}): New ${detail.newCount} • Learning ${detail.learningCount} • Review ${detail.reviewCount} • Relearning ${detail.relearningCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detail.challengingCards.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Most Challenging Cards", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        detail.challengingCards.forEach { ch ->
                            Text(
                                "• ${ch.card.front} (${ch.failedCount} fails, Diff ${String.format("%.1f", ch.fsrsDifficulty)})",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedDeckId = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun DualConcentricProgressRing(
    learnedPercent: Int,
    difficultPercent: Int,
    modifier: Modifier = Modifier
) {
    val tokens = LocalRushThemeTokens.current
    val trackColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val outerSweep = (learnedPercent.coerceIn(0, 100) / 100f) * 360f
    val innerSweep = (difficultPercent.coerceIn(0, 100) / 100f) * 360f

    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outerStroke = 5.dp.toPx()
            val innerStroke = 5.dp.toPx()
            val outerInset = outerStroke / 2f
            val innerInset = outerStroke + 4.dp.toPx() + innerStroke / 2f

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(outerInset, outerInset),
                size = Size(size.width - outerInset * 2f, size.height - outerInset * 2f),
                style = Stroke(width = outerStroke, cap = StrokeCap.Round)
            )
            if (outerSweep > 0f) {
                drawArc(
                    color = CramColors.Easy,
                    startAngle = -90f,
                    sweepAngle = outerSweep,
                    useCenter = false,
                    topLeft = Offset(outerInset, outerInset),
                    size = Size(size.width - outerInset * 2f, size.height - outerInset * 2f),
                    style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                )
            }

            if (size.width > innerInset * 2f) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(innerInset, innerInset),
                    size = Size(size.width - innerInset * 2f, size.height - innerInset * 2f),
                    style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                )
                if (innerSweep > 0f) {
                    drawArc(
                        color = CramColors.Difficult,
                        startAngle = -90f,
                        sweepAngle = innerSweep,
                        useCenter = false,
                        topLeft = Offset(innerInset, innerInset),
                        size = Size(size.width - innerInset * 2f, size.height - innerInset * 2f),
                        style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDotLabel(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SegmentedCategoryProgressBar(
    learnedPercent: Int,
    difficultPercent: Int,
    needsReviewPercent: Int
) {
    val tokens = LocalRushThemeTokens.current
    val track = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(track)
    ) {
        if (learnedPercent > 0) {
            Box(
                modifier = Modifier
                    .weight(learnedPercent.toFloat())
                    .fillMaxHeight()
                    .background(CramColors.Easy)
            )
        }
        if (difficultPercent > 0) {
            Box(
                modifier = Modifier
                    .weight(difficultPercent.toFloat())
                    .fillMaxHeight()
                    .background(CramColors.Difficult)
            )
        }
        if (needsReviewPercent > 0) {
            Box(
                modifier = Modifier
                    .weight(needsReviewPercent.toFloat())
                    .fillMaxHeight()
                    .background(track)
            )
        }
    }
}

@Composable
private fun StatMetricBox(
    label: String,
    value: String,
    sub: String,
    valueColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    RushGlassSubSurface(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DailyTrendBarChart(trends: List<DailyReviewTrend>) {
    val maxDay = (trends.maxOfOrNull { it.totalCount } ?: 1).coerceAtLeast(1)
    val tokens = LocalRushThemeTokens.current
    val emptyBarColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth().height(76.dp)
        ) {
            trends.forEach { day ->
                val totalFrac = day.totalCount.toFloat() / maxDay.toFloat()
                val correctFrac = if (day.totalCount > 0) day.correctCount.toFloat() / day.totalCount.toFloat() else 1f
                Column(
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    if (day.totalCount == 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(emptyBarColor)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(totalFrac.coerceIn(0.10f, 1f))
                                .clip(RoundedCornerShape(3.dp))
                        ) {
                            if (day.againCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight((1f - correctFrac).coerceAtLeast(0.08f))
                                        .background(CramColors.Difficult)
                                )
                            }
                            if (day.correctCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(correctFrac.coerceAtLeast(0.08f))
                                        .background(CramColors.Easy)
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("14d ago", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("■ Recalled", style = MaterialTheme.typography.labelSmall, color = CramColors.Easy)
                Text("■ Again", style = MaterialTheme.typography.labelSmall, color = CramColors.Difficult)
            }
            Text("Today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun coverageHealthColor(coveragePercent: Int): Color = when {
    coveragePercent < 25 -> CramColors.Difficult
    coveragePercent < 70 -> CramColors.Moderate
    else -> CramColors.Easy
}

@Composable
private fun BatteryHealthSectionCard(
    title: String,
    subtitle: String,
    items: List<DeckAnalyticsSummary>,
    emptyText: String,
    percentSelector: (DeckAnalyticsSummary) -> Int,
    colorSelector: @Composable (Int) -> Color,
    onOpenDeck: (String) -> Unit
) {
    var expanded by remember(items.size) { mutableStateOf(false) }
    val visibleItems = if (expanded || items.size <= 8) items else items.take(8)

    RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (items.size > 8) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (expanded) "Show less" else "Show all (${items.size})",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                Text(emptyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                BatteryHealthDeckGrid(
                    items = visibleItems,
                    percentSelector = percentSelector,
                    colorSelector = colorSelector,
                    onOpenDeck = onOpenDeck
                )
            }
        }
    }
}

@Composable
private fun BatteryHealthDeckGrid(
    items: List<DeckAnalyticsSummary>,
    percentSelector: (DeckAnalyticsSummary) -> Int,
    colorSelector: @Composable (Int) -> Color,
    onOpenDeck: (String) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 780.dp -> 4
            maxWidth >= 520.dp -> 3
            else -> 2
        }
        val rows = items.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            rows.forEach { rowItems ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowItems.forEach { item ->
                        val percent = percentSelector(item).coerceIn(0, 100)
                        val fillColor = colorSelector(percent)
                        BatteryHealthDeckCard(
                            title = item.deck.title,
                            percent = percent,
                            fillColor = fillColor,
                            onClick = { onOpenDeck(item.deck.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryHealthDeckCard(
    title: String,
    percent: Int,
    fillColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clampedPercent = percent.coerceIn(0, 100)
    val shape = RoundedCornerShape(14.dp)
    val tokens = LocalRushThemeTokens.current
    val trackColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    RushGlassSubSurface(
        shape = shape,
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${clampedPercent}%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = fillColor
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(trackColor)
            ) {
                if (clampedPercent > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clampedPercent / 100f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(fillColor)
                    )
                }
            }
        }
    }
}
