package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.domain.CalendarDayState
import com.example.data.local.CommitmentReportStatus
import com.example.ui.components.CalmCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.DashboardUiState
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun StatisticsScreen(
    uiState: DashboardUiState,
    onNavigateToIndependence: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticColors.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Daily, 1=Weekly, 2=Monthly

    val today = uiState.today
    val last7Dates = remember(today) { (6 downTo 0).map { today.minusDays(it.toLong()) } }
    val last30Dates = remember(today) { (29 downTo 0).map { today.minusDays(it.toLong()) } }

    // Weekly counts
    val weeklyClean = last7Dates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.CONFIRMED_CLEAN }
    val weeklyAmber = last7Dates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.CONFIRMED_WITH_USAGE }
    val weeklyLapse = last7Dates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.REPORTED_LAPSE }
    val weeklyUnreported = 7 - (weeklyClean + weeklyAmber + weeklyLapse)

    // Monthly overview
    val currentMonth = YearMonth.from(today)
    val monthDates = remember(currentMonth) { (1..currentMonth.lengthOfMonth()).map { currentMonth.atDay(it) } }
    val monthlyConfirmed = monthDates.count {
        val st = uiState.dayStatesByDate[it.toString()]
        st == CalendarDayState.CONFIRMED_CLEAN || st == CalendarDayState.CONFIRMED_WITH_USAGE
    }
    val monthUsageSeconds = uiState.allUsageEvents
        .filter { it.localDate.startsWith(currentMonth.toString()) }
        .sumOf { it.estimatedDurationSeconds }
    val avgUsageMinutes = if (monthDates.isEmpty()) 0L else (monthUsageSeconds / 60L) / monthDates.size

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Statistics & Insights",
                subtitle = "Measured telemetry, user-reported commitments, and estimated usage are separated honestly."
            )
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Daily", "Weekly", "Monthly").forEachIndexed { idx, title ->
                    SegmentedButton(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                        modifier = Modifier.testTag("stats_tab_$title")
                    ) {
                        Text(title)
                    }
                }
            }
        }

        // Top summary card based on tab
        item {
            when (selectedTab) {
                0 -> CalmCard {
                    Text("Daily Snapshot (${today})", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Status", uiState.todayStatus.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        MetricTile("Openings", "${uiState.todayActivity.detectedOpenings}", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Reminders", "${uiState.todayActivity.remindersDelivered}", semantic.info, Modifier.weight(1f))
                        MetricTile("Est. Usage", "~${uiState.todayActivity.estimatedDurationSeconds / 60}m", semantic.warning, Modifier.weight(1f))
                    }
                }
                1 -> CalmCard {
                    Text("Last 7 Days Summary", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Clean", "$weeklyClean", semantic.success, Modifier.weight(1f))
                        MetricTile("Amber", "$weeklyAmber", semantic.warning, Modifier.weight(1f))
                        MetricTile("Lapses", "$weeklyLapse", semantic.critical, Modifier.weight(1f))
                        MetricTile("Unreported", "$weeklyUnreported", semantic.neutral, Modifier.weight(1f))
                    }
                }
                else -> CalmCard {
                    Text("Monthly Summary (${currentMonth})", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Confirmed", "$monthlyConfirmed", semantic.success, Modifier.weight(1f))
                        MetricTile("Best Streak", "${uiState.streakRecord.bestStreak}d", semantic.gold, Modifier.weight(1f))
                        MetricTile("Avg Usage", "~${avgUsageMinutes}m/d", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    }
                }
            }
        }

        // Chart 1: Weekly Bar Chart
        item {
            CalmCard {
                Text("1. Weekly Commitment Distribution", style = MaterialTheme.typography.titleSmall)
                Text(
                    "User-reported outcomes across the last 7 days. Green and Amber both strengthen your Streak.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                val barItems = listOf(
                    "Clean" to (weeklyClean to semantic.success),
                    "Amber" to (weeklyAmber to semantic.warning),
                    "Lapse" to (weeklyLapse to semantic.critical),
                    "Unrep." to (weeklyUnreported to semantic.neutral)
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    val maxVal = (barItems.maxOf { it.second.first }).coerceAtLeast(1)
                    val barW = size.width / (barItems.size * 2f)
                    barItems.forEachIndexed { idx, (_, pair) ->
                        val count = pair.first
                        val color = pair.second
                        val x = barW * (idx * 2f + 0.5f)
                        val barH = (count.toFloat() / maxVal.toFloat()) * (size.height - 20f)
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH.coerceAtLeast(6f)),
                            cornerRadius = CornerRadius(12f, 12f)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    barItems.forEach { (label, pair) ->
                        Text(
                            text = "$label (${pair.first})",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Chart 2: Monthly Trend Chart
        item {
            val cumulativeRates = remember(uiState.allReports, last30Dates) {
                var hits = 0
                last30Dates.mapIndexed { idx, d ->
                    val rep = uiState.reportsByDate[d.toString()]
                    if (rep?.status == CommitmentReportStatus.MAINTAINED) hits++
                    hits.toFloat() / (idx + 1).toFloat()
                }
            }
            CalmCard {
                Text("2. 30-Day Consistency Trend", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Shows the rolling proportion of confirmed days (user-reported) over the past 30 days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                val lineColor = MaterialTheme.colorScheme.primary
                val gridColor = MaterialTheme.colorScheme.outlineVariant
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                ) {
                    drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 2f)
                    if (cumulativeRates.size > 1) {
                        val path = Path()
                        cumulativeRates.forEachIndexed { idx, ratio ->
                            val x = (idx.toFloat() / (cumulativeRates.size - 1)) * size.width
                            val y = size.height - (ratio * (size.height - 16f)) - 8f
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = lineColor, style = Stroke(width = 6f, cap = StrokeCap.Round))
                    }
                }
            }
        }

        // Chart 3: Streak History Chart
        item {
            val streakPoints = remember(uiState.allReports, last30Dates) {
                var running = 0
                last30Dates.map { d ->
                    when (uiState.reportsByDate[d.toString()]?.status) {
                        CommitmentReportStatus.MAINTAINED -> running += 1
                        CommitmentReportStatus.NOT_MAINTAINED -> running = 0
                        else -> Unit
                    }
                    running
                }
            }
            CalmCard {
                Text("3. Streak Trajectory (30 Days)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Visualizes consecutive confirmed days and clean resets after user-reported lapses.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                val barColor = semantic.gold
                val maxStreak = streakPoints.maxOrNull()?.coerceAtLeast(1) ?: 1
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                ) {
                    val slotW = size.width / streakPoints.size.coerceAtLeast(1)
                    streakPoints.forEachIndexed { idx, valInt ->
                        val h = (valInt.toFloat() / maxStreak.toFloat()) * (size.height - 10f)
                        drawRoundRect(
                            color = if (valInt > 0) barColor else barColor.copy(alpha = 0.18f),
                            topLeft = Offset(idx * slotW + 2f, size.height - h.coerceAtLeast(4f)),
                            size = Size((slotW - 4f).coerceAtLeast(3f), h.coerceAtLeast(4f)),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }
                }
            }
        }

        // Chart 4: Activity Heatmap (30 days of selected-app openings)
        item {
            CalmCard {
                Text("4. Selected-App Activity Heatmap (30 Days)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Measured app-opening frequency per day. Darker calm blue indicates more detected openings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                val countsByDate = remember(uiState.allUsageEvents) {
                    uiState.allUsageEvents.groupingBy { it.localDate }.eachCount()
                }
                val rows = last30Dates.chunked(10)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { rowDates ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowDates.forEach { d ->
                                val count = countsByDate[d.toString()] ?: 0
                                val alpha = when {
                                    count == 0 -> 0.08f
                                    count <= 2 -> 0.35f
                                    count <= 5 -> 0.65f
                                    else -> 0.95f
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = alpha)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${d.dayOfMonth}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (alpha > 0.5f) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chart 5: Reminder Response Chart
        item {
            val leftOrPaused = uiState.allNotifications.count { it.userAction == "LEFT_APP" || it.userAction == "PAUSED" }
            val dismissed = uiState.allNotifications.count { it.userAction == "DISMISSED" }
            val unrecorded = (uiState.allNotifications.size - leftOrPaused - dismissed).coerceAtLeast(0)
            val total = uiState.allNotifications.size.coerceAtLeast(1)

            CalmCard {
                Text("5. Reminder Response Breakdown", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Distinguishes measured exits/pauses after reminders from dismissed or unobserved alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(999.dp))
                ) {
                    if (uiState.allNotifications.isEmpty()) {
                        Box(Modifier.fillMaxSize().background(semantic.neutralContainer))
                    } else {
                        if (leftOrPaused > 0) Box(Modifier.weight(leftOrPaused.toFloat()).fillMaxHeight().background(semantic.success))
                        if (dismissed > 0) Box(Modifier.weight(dismissed.toFloat()).fillMaxHeight().background(semantic.warning))
                        if (unrecorded > 0) Box(Modifier.weight(unrecorded.toFloat()).fillMaxHeight().background(semantic.neutral))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Paused/Left: $leftOrPaused • Dismissed: $dismissed • Unmeasured: $unrecorded (Total: ${uiState.allNotifications.size})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Chart 6: Independence Progress Chart
        item {
            val ind = uiState.independenceSummary
            CalmCard(onClick = onNavigateToIndependence) {
                SectionHeader(
                    title = "6. Independence Progress",
                    subtitle = "Reflects Stage ${ind?.currentStage?.stageNumber ?: 1} (${ind?.currentStage?.name ?: "AWARENESS"}) & self-initiated decisions.",
                    actionLabel = "Open",
                    onActionClick = onNavigateToIndependence
                )
                Spacer(Modifier.height(8.dp))
                val before = ind?.userReportedDecisionsBeforeReminder ?: 0
                val after = ind?.consciousDecisionsAfterReminder ?: 0
                val without = ind?.decisionsWithoutIntervention ?: 0
                val maxVal = maxOf(before, after, without, 1)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalProgressRow("Decisions before reminder (user-reported)", before, maxVal, semantic.gold)
                    HorizontalProgressRow("Decisions after reminder (telemetry/action)", after, maxVal, semantic.info)
                    HorizontalProgressRow("Clean days & unprompted pauses", without, maxVal, semantic.success)
                }
            }
        }

        // Honest measurement note
        item {
            CalmCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text(
                        text = "Honesty Principle: App usage duration is estimated from Android UsageStats events. Only your personal daily report determines commitment streaks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun HorizontalProgressRow(label: String, value: Int, maxVal: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("$value", style = MaterialTheme.typography.labelMedium, color = color)
        }
        LinearProgressIndicator(
            progress = { (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = color,
            trackColor = color.copy(alpha = 0.15f)
        )
    }
}
