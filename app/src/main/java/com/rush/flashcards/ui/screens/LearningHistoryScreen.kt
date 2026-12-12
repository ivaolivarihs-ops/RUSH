package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.ui.components.StudyHeatmap
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.*

@Composable
fun LearningHistoryScreen(
    history: List<ReviewHistoryItem>,
    heatmapCounts: Map<LocalDate, Int>,
    totalCardsCount: Int,
    totalReviews: Int,
    knownReviews: Int
) {
    val formatter = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
    val accuracy = if (totalReviews > 0) (knownReviews * 100) / totalReviews else 0

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            StudyHeatmap(
                dailyCounts = heatmapCounts,
                totalCardsInCollection = totalCardsCount
            )
        }
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.padding(16.dp).fillMaxWidth()
                ) {
                    Column {
                        Text("$totalReviews", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Reviews", style = MaterialTheme.typography.bodySmall)
                    }
                    Column {
                        Text("$knownReviews", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Recalled", style = MaterialTheme.typography.bodySmall)
                    }
                    Column {
                        Text("$accuracy%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Success", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        items(history, key = { it.history.id }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(item.deckTitle, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(item.history.rating.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(item.cardFront, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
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
