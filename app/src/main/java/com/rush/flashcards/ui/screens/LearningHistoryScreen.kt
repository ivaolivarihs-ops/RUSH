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
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun LearningHistoryScreen(
    history: List<ReviewHistoryItem>,
    totalReviews: Int,
    knownReviews: Int
) {
    val formatter = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
    val accuracy = if (totalReviews > 0) (knownReviews * 100) / totalReviews else 0

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.padding(16.dp).fillMaxWidth()
                ) {
                    Column {
                        Text("$totalReviews", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Total Reviews", style = MaterialTheme.typography.bodySmall)
                    }
                    Column {
                        Text("$knownReviews", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Marked Known", style = MaterialTheme.typography.bodySmall)
                    }
                    Column {
                        Text("$accuracy%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Known Rate", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        items(history, key = { it.history.id }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(item.deckTitle, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(item.history.result.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(item.cardFront, style = MaterialTheme.typography.bodyMedium)
                    Text(formatter.format(Date(item.history.reviewedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
