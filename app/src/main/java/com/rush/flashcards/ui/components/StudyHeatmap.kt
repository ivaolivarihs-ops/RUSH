package com.rush.flashcards.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

@Composable
fun StudyHeatmap(
    dailyCounts: Map<LocalDate, Int>,
    modifier: Modifier = Modifier,
    weeksToShow: Int = 16
) {
    val today = remember { LocalDate.now() }
    var weekOffset by remember { mutableIntStateOf(0) }
    var selectedDate by remember { mutableStateOf(today) }

    val endWeekStart = remember(today, weekOffset) {
        today.minusWeeks(weekOffset.toLong())
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
    val startWeekStart = remember(endWeekStart, weeksToShow) {
        endWeekStart.minusWeeks((weeksToShow - 1).toLong())
    }
    val rangeEnd = remember(endWeekStart) { endWeekStart.plusDays(6) }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
    val monthFormatter = remember { DateTimeFormatter.ofPattern("MMM yyyy") }

    val selectedCount = dailyCounts[selectedDate] ?: 0
    val periodTotal = remember(dailyCounts, startWeekStart, rangeEnd) {
        var sum = 0
        var d = startWeekStart
        while (!d.isAfter(rangeEnd)) {
            sum += dailyCounts[d] ?: 0
            d = d.plusDays(1)
        }
        sum
    }

    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text("Study Activity", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${startWeekStart.format(monthFormatter)} – ${rangeEnd.format(monthFormatter)} • $periodTotal reviews",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { weekOffset += 4 },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Earlier")
                    }
                    IconButton(
                        onClick = { if (weekOffset > 0) weekOffset = (weekOffset - 4).coerceAtLeast(0) },
                        enabled = weekOffset > 0,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Later")
                    }
                }
            }

            // Calendar Grid: 7 rows (Mon-Sun) x weeksToShow columns
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                for (w in 0 until weeksToShow) {
                    val weekMonday = startWeekStart.plusWeeks(w.toLong())
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        for (d in 0 until 7) {
                            val cellDate = weekMonday.plusDays(d.toLong())
                            val isFuture = cellDate.isAfter(today)
                            val count = if (isFuture) 0 else (dailyCounts[cellDate] ?: 0)
                            val isSelected = cellDate == selectedDate

                            val bgColor = when {
                                isFuture -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                count == 0 -> MaterialTheme.colorScheme.surfaceVariant
                                count <= 4 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                count <= 14 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
                                count <= 29 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.76f)
                                else -> MaterialTheme.colorScheme.primary
                            }

                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(bgColor)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                1.5.dp,
                                                MaterialTheme.colorScheme.onSurface,
                                                RoundedCornerShape(3.dp)
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable(enabled = !isFuture) { selectedDate = cellDate }
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "${selectedDate.format(dateFormatter)}: $selectedCount card${if (selectedCount == 1) "" else "s"} reviewed",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(0f, 0.28f, 0.52f, 0.76f, 1f).forEach { alpha ->
                        val c = if (alpha == 0f) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary.copy(alpha = alpha)
                        Box(modifier = Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c))
                    }
                    Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
