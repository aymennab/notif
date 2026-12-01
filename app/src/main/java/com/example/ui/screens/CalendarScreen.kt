package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.domain.CalendarDayState
import com.example.data.local.CommitmentReportStatus
import com.example.data.local.DailyReportAuditEntity
import com.example.ui.components.CalmCard
import com.example.ui.components.DailyReportDialog
import com.example.ui.components.MetricTile
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.DayDetailSnapshot
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    uiState: DashboardUiState,
    audits: List<DailyReportAuditEntity>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onCurrentMonth: () -> Unit,
    onSelectDate: (LocalDate?) -> Unit,
    onSubmitReportForDate: (LocalDate, CommitmentReportStatus, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticColors.current
    var reportDialogDate by remember { mutableStateOf<LocalDate?>(null) }

    reportDialogDate?.let { targetDate ->
        DailyReportDialog(
            targetDate = targetDate,
            existingReport = uiState.reportsByDate[targetDate.toString()],
            onDismiss = { reportDialogDate = null },
            onSubmit = { status, note ->
                onSubmitReportForDate(targetDate, status, note)
                reportDialogDate = null
            }
        )
    }

    uiState.selectedDayDetail?.let { detail ->
        ModalBottomSheet(
            onDismissRequest = { onSelectDate(null) }
        ) {
            DayDetailSheetContent(
                detail = detail,
                audits = audits,
                onReportOrEdit = {
                    reportDialogDate = detail.date
                },
                onClose = { onSelectDate(null) }
            )
        }
    }

    val month = uiState.selectedMonth
    val monthDates = remember(month) {
        (1..month.lengthOfMonth()).map { month.atDay(it) }
    }
    val monthlyGreen = monthDates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.CONFIRMED_CLEAN }
    val monthlyAmber = monthDates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.CONFIRMED_WITH_USAGE }
    val monthlyRed = monthDates.count { uiState.dayStatesByDate[it.toString()] == CalendarDayState.REPORTED_LAPSE }
    val monthlyGrey = monthDates.size - (monthlyGreen + monthlyAmber + monthlyRed)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            // Month navigation header
            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onPreviousMonth,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("calendar_prev_month")
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous month")
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onCurrentMonth)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        AnimatedContent(targetState = month, label = "month_header") { m ->
                            Text(
                                text = m.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (month != YearMonth.now()) {
                            Text(
                                text = "Tap for current month",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    IconButton(
                        onClick = onNextMonth,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("calendar_next_month")
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next month")
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Weekday headers (Mon..Sun)
                Row(modifier = Modifier.fillMaxWidth()) {
                    val daysOfWeek = java.time.DayOfWeek.entries
                    daysOfWeek.forEach { dow ->
                        Text(
                            text = dow.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                val firstDayOffset = month.atDay(1).dayOfWeek.value - 1 // Mon=0 .. Sun=6
                val cells = List(firstDayOffset) { null } + monthDates
                val rows = cells.chunked(7)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (i in 0 until 7) {
                                val date = week.getOrNull(i)
                                if (date == null) {
                                    Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                                } else {
                                    val state = uiState.dayStatesByDate[date.toString()] ?: CalendarDayState.UNREPORTED
                                    val isToday = date == uiState.today
                                    CalendarDayCell(
                                        date = date,
                                        state = state,
                                        isToday = isToday,
                                        onClick = { onSelectDate(date) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact Color + Icon Legend
        item {
            CalmCard {
                Text(
                    text = "Consistency Legend",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LegendItem(
                        icon = Icons.Rounded.Check,
                        color = semantic.success,
                        label = stringResource(R.string.legend_confirmed),
                        modifier = Modifier.weight(1f)
                    )
                    LegendItem(
                        icon = Icons.Rounded.Check,
                        color = semantic.warning,
                        label = stringResource(R.string.legend_amber),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LegendItem(
                        icon = Icons.Rounded.Close,
                        color = semantic.critical,
                        label = stringResource(R.string.legend_lapse),
                        modifier = Modifier.weight(1f)
                    )
                    LegendItem(
                        icon = Icons.Rounded.FiberManualRecord,
                        color = semantic.neutral,
                        label = stringResource(R.string.legend_unreported),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Both Green and Amber days count toward your Streak. Amber simply notes selected-app activity was recorded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Monthly Totals
        item {
            CalmCard {
                Text(
                    text = "Monthly Summary",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile("Clean", "$monthlyGreen", semantic.success, Modifier.weight(1f))
                    MetricTile("Amber", "$monthlyAmber", semantic.warning, Modifier.weight(1f))
                    MetricTile("Lapse", "$monthlyRed", semantic.critical, Modifier.weight(1f))
                    MetricTile("Unreported", "$monthlyGrey", semantic.neutral, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    state: CalendarDayState,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticColors.current
    val (bg, fg, icon) = when (state) {
        CalendarDayState.CONFIRMED_CLEAN -> Triple(semantic.successContainer, semantic.success, Icons.Rounded.Check)
        CalendarDayState.CONFIRMED_WITH_USAGE -> Triple(semantic.warningContainer, semantic.warning, Icons.Rounded.Check)
        CalendarDayState.REPORTED_LAPSE -> Triple(semantic.criticalContainer, semantic.critical, Icons.Rounded.Close)
        CalendarDayState.UNREPORTED -> Triple(semantic.neutralContainer, semantic.neutral, Icons.Rounded.FiberManualRecord)
    }

    Surface(
        onClick = onClick,
        modifier = modifier
            .aspectRatio(0.92f)
            .defaultMinSize(minWidth = 42.dp, minHeight = 44.dp)
            .testTag("calendar_day_${date}"),
        shape = MaterialTheme.shapes.small,
        color = bg,
        border = if (isToday) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${date.dayOfMonth}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Icon(
                imageVector = icon,
                contentDescription = "${date} $state",
                tint = fg,
                modifier = Modifier.size(if (state == CalendarDayState.UNREPORTED) 8.dp else 14.dp)
            )
        }
    }
}

@Composable
private fun LegendItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = color,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DayDetailSheetContent(
    detail: DayDetailSnapshot,
    audits: List<DailyReportAuditEntity>,
    onReportOrEdit: () -> Unit,
    onClose: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val (label, icon, bg, fg) = when (detail.state) {
        CalendarDayState.CONFIRMED_CLEAN -> CalendarStatusVisual("Confirmed Commitment", Icons.Rounded.CheckCircle, semantic.successContainer, semantic.success)
        CalendarDayState.CONFIRMED_WITH_USAGE -> CalendarStatusVisual("Success (Not Clean)", Icons.Rounded.CheckCircle, semantic.warningContainer, semantic.warning)
        CalendarDayState.REPORTED_LAPSE -> CalendarStatusVisual("User-Reported Lapse", Icons.Rounded.Close, semantic.criticalContainer, semantic.critical)
        CalendarDayState.UNREPORTED -> CalendarStatusVisual("Not Reported", Icons.AutoMirrored.Rounded.HelpOutline, semantic.neutralContainer, semantic.neutral)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = detail.date.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")),
                style = MaterialTheme.typography.titleLarge
            )
            StatusPill(label = label, icon = icon, containerColor = bg, contentColor = fg)
        }

        if (detail.report?.isEdited == true) {
            Text(
                text = "Edited report • ${audits.size} audit record(s) saved",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (detail.report?.isLateReport == true) {
            Text(
                text = "Submitted as a late report",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val totalSec = detail.usageEvents.sumOf { it.estimatedDurationSeconds }
        CalmCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Text("App Usage & Reminders", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Detected openings: ${detail.usageEvents.size} • Est. duration: ~${totalSec / 60}m ${totalSec % 60}s",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Reminders requested: ${detail.notifications.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val reportNote = detail.report?.note
        if (!reportNote.isNullOrBlank()) {
            CalmCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Text("Personal Note", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(reportNote, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (audits.isNotEmpty()) {
            Text(
                text = "Latest edit: ${audits.first().previousStatus} → ${audits.first().newStatus}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.close))
            }
            Button(
                onClick = onReportOrEdit,
                enabled = !detail.date.isAfter(LocalDate.now()),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("day_detail_report_button")
            ) {
                Text(if (detail.report == null) "Submit Report" else "Edit Report")
            }
        }
    }
}

private data class CalendarStatusVisual<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
