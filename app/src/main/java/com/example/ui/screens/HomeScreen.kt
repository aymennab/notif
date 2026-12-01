package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CommitmentReportStatus
import com.example.system.HealthCheckState
import com.example.ui.components.*
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.TodayStatusType
import java.time.LocalDate

@Composable
fun HomeScreen(
    uiState: DashboardUiState,
    onSubmitDailyReport: (LocalDate, CommitmentReportStatus, String) -> Unit,
    onNavigateToCommitment: () -> Unit,
    onNavigateToPauseExercise: () -> Unit,
    onNavigateToSchedule: () -> Unit,
    onNavigateToStatistics: () -> Unit,
    onNavigateToProtectionHealth: () -> Unit,
    onNavigateToIndependence: () -> Unit,
    onNavigateToAchievements: () -> Unit,
    onNavigateToTriggerJournal: () -> Unit,
    onNavigateToCalendar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalSemanticColors.current
    var showReportDialog by remember { mutableStateOf(false) }

    if (showReportDialog) {
        DailyReportDialog(
            targetDate = uiState.today,
            existingReport = uiState.todayReport,
            onDismiss = { showReportDialog = false },
            onSubmit = { status, note ->
                onSubmitDailyReport(uiState.today, status, note)
                showReportDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Atmospheric Calm Discipline Header Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_calm_horizon),
                    contentDescription = "Calm discipline horizon",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x6618332F),
                                    Color(0xCC18332F)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.tagline),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFDCE9E6)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x33FFFFFF)
                        ) {
                            Text(
                                text = "${uiState.streakRecord.totalPoints} pts",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFF5E6CA),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.home_greeting),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFE6F0ED)
                    )
                }
            }
        }

        // 5.1 Current Streak Card
        item {
            CalmCard(
                containerColor = MaterialTheme.colorScheme.surface,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.current_streak),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${uiState.streakRecord.currentStreak}",
                                style = MaterialTheme.typography.displayLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("home_current_streak_value")
                            )
                            Text(
                                text = if (uiState.streakRecord.currentStreak == 1)
                                    stringResource(R.string.day_unit)
                                else stringResource(R.string.days_unit),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onNavigateToAchievements,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("home_achievements_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = "Achievements",
                            tint = semantic.gold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("${stringResource(R.string.best_streak)}: ${uiState.streakRecord.bestStreak}")
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = stringResource(R.string.confirmed_days),
                        value = "${uiState.streakRecord.totalConfirmedDays}",
                        accentColor = semantic.success,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.lapse_days),
                        value = "${uiState.streakRecord.totalLapseDays}",
                        accentColor = semantic.critical,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.unreported_days),
                        value = "${uiState.streakRecord.totalUnreportedDays}",
                        accentColor = semantic.neutral,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5.2 Today's Status Card
        item {
            val (statusLabel, statusIcon, containerColor, contentColor) = when (uiState.todayStatus) {
                TodayStatusType.AWAITING_REPORT -> HomeStatusVisual(
                    stringResource(R.string.status_awaiting_report),
                    Icons.Rounded.Schedule,
                    semantic.infoContainer,
                    semantic.info
                )
                TodayStatusType.COMMITMENT_CONFIRMED -> {
                    val isAmber = uiState.todayReport?.hadSelectedAppActivity == true
                    if (isAmber) {
                        HomeStatusVisual(
                            "Commitment confirmed (app activity noted)",
                            Icons.Rounded.CheckCircle,
                            semantic.warningContainer,
                            semantic.warning
                        )
                    } else {
                        HomeStatusVisual(
                            stringResource(R.string.status_commitment_confirmed),
                            Icons.Rounded.CheckCircle,
                            semantic.successContainer,
                            semantic.success
                        )
                    }
                }
                TodayStatusType.COMMITMENT_NOT_MAINTAINED -> HomeStatusVisual(
                    stringResource(R.string.status_commitment_not_maintained),
                    Icons.Rounded.Refresh,
                    semantic.criticalContainer,
                    semantic.critical
                )
                TodayStatusType.DAY_ALREADY_REPORTED_UNSURE -> HomeStatusVisual(
                    stringResource(R.string.status_day_reported),
                    Icons.AutoMirrored.Rounded.HelpOutline,
                    semantic.neutralContainer,
                    semantic.neutral
                )
            }

            CalmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.todays_status),
                        style = MaterialTheme.typography.titleMedium
                    )
                    StatusPill(
                        label = statusLabel,
                        icon = statusIcon,
                        containerColor = containerColor,
                        contentColor = contentColor,
                        modifier = Modifier.testTag("today_status_pill")
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = when (uiState.todayStatus) {
                        TodayStatusType.AWAITING_REPORT ->
                            "Take a calm moment when ready to confirm your commitment for today."
                        TodayStatusType.COMMITMENT_CONFIRMED ->
                            "Your commitment for today is confirmed. Keep moving with quiet steadiness."
                        TodayStatusType.COMMITMENT_NOT_MAINTAINED ->
                            "Thank you for being honest with yourself. Your history and earned achievements remain intact."
                        TodayStatusType.DAY_ALREADY_REPORTED_UNSURE ->
                            "Recorded as unsure/unreported. You may update it anytime."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = { showReportDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("home_submit_report_button")
                ) {
                    Icon(
                        imageVector = if (uiState.todayReport == null) Icons.AutoMirrored.Rounded.FactCheck else Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (uiState.todayReport == null) stringResource(R.string.action_submit_report)
                        else stringResource(R.string.action_edit_report)
                    )
                }
            }
        }

        // 5.3 Today's App Activity Card
        item {
            CalmCard {
                SectionHeader(
                    title = stringResource(R.string.todays_app_activity),
                    subtitle = stringResource(R.string.activity_disclaimer),
                    actionLabel = "Details",
                    onActionClick = onNavigateToCalendar
                )
                Spacer(Modifier.height(8.dp))

                val estMinutes = uiState.todayActivity.estimatedDurationSeconds / 60
                val estRemSec = uiState.todayActivity.estimatedDurationSeconds % 60
                val estFormatted = if (uiState.todayActivity.estimatedDurationSeconds == 0L) {
                    "0m (est.)"
                } else if (estMinutes > 0) {
                    "~${estMinutes}m ${estRemSec}s"
                } else {
                    "~${estRemSec}s"
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = stringResource(R.string.detected_openings),
                        value = "${uiState.todayActivity.detectedOpenings}",
                        accentColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.estimated_duration),
                        value = estFormatted,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile(
                        label = stringResource(R.string.reminders_delivered),
                        value = "${uiState.todayActivity.remindersDelivered}",
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = stringResource(R.string.left_after_reminder),
                        value = "${uiState.todayActivity.leftAfterReminderCount}",
                        accentColor = semantic.success,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5.4 Daily Progress / System Readiness
        item {
            val health = uiState.healthStatus
            CalmCard(onClick = onNavigateToProtectionHealth) {
                SectionHeader(
                    title = stringResource(R.string.daily_progress),
                    subtitle = "Tap to open Protection Health diagnostics",
                    actionLabel = "Diagnose",
                    onActionClick = onNavigateToProtectionHealth
                )
                Spacer(Modifier.height(8.dp))
                SystemStatusRow(
                    label = stringResource(R.string.protection_schedule_label),
                    state = health?.scheduleState ?: HealthCheckState.UNKNOWN,
                    detail = when {
                        health?.isProtectionCurrentlyActive == true -> "Active window & monitoring verified"
                        health?.isCurrentlyInScheduledWindow == true -> "In scheduled window (awaiting monitoring check)"
                        else -> "Standby"
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SystemStatusRow(
                    label = stringResource(R.string.monitoring_status_label),
                    state = health?.monitoringServiceState ?: HealthCheckState.UNKNOWN,
                    detail = when (health?.monitoringServiceState) {
                        HealthCheckState.WORKING -> "Recent query verified"
                        HealthCheckState.PERMISSION_MISSING,
                        HealthCheckState.MONITORING_UNAVAILABLE -> "Usage Access required"
                        HealthCheckState.MONITORING_DELAYED -> "Monitoring delayed or stale"
                        HealthCheckState.DISABLED -> "Protection disabled"
                        else -> "Awaiting first monitoring check"
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SystemStatusRow(
                    label = stringResource(R.string.notification_status_label),
                    state = health?.notificationState ?: HealthCheckState.UNKNOWN,
                    detail = if (health?.notificationState == HealthCheckState.WORKING) "Enabled" else "Permission needed"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SystemStatusRow(
                    label = stringResource(R.string.report_status_label),
                    state = if (uiState.todayReport != null) HealthCheckState.WORKING else HealthCheckState.UNKNOWN,
                    detail = if (uiState.todayReport != null) "Submitted" else "Pending"
                )
            }
        }

        // 5.5 Quick Actions Grid
        item {
            SectionHeader(
                title = stringResource(R.string.quick_actions),
                subtitle = "Tools for calm reflection and self-regulation"
            )
            Spacer(Modifier.height(6.dp))
            val actions = listOf(
                QuickActionItem(stringResource(R.string.action_pause_exercise), Icons.Rounded.SelfImprovement, "qa_pause", onNavigateToPauseExercise),
                QuickActionItem(stringResource(R.string.action_personal_commitment), Icons.Rounded.EditNote, "qa_commitment", onNavigateToCommitment),
                QuickActionItem(stringResource(R.string.action_edit_schedule), Icons.Rounded.Schedule, "qa_schedule", onNavigateToSchedule),
                QuickActionItem(stringResource(R.string.action_weekly_insights), Icons.Rounded.Insights, "qa_insights", onNavigateToStatistics),
                QuickActionItem(stringResource(R.string.action_independence), Icons.Rounded.Explore, "qa_independence", onNavigateToIndependence),
                QuickActionItem(stringResource(R.string.action_trigger_journal), Icons.Rounded.Book, "qa_journal", onNavigateToTriggerJournal)
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                actions.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { item ->
                            Surface(
                                onClick = item.onClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 64.dp)
                                    .testTag(item.testTag),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = item.label,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SystemStatusRow(
    label: String,
    state: HealthCheckState,
    detail: String
) {
    val semantic = LocalSemanticColors.current
    val (color, icon, badgeText) = when (state) {
        HealthCheckState.WORKING -> Triple(semantic.success, Icons.Rounded.CheckCircle, "Working")
        HealthCheckState.NEEDS_ATTENTION -> Triple(semantic.warning, Icons.Rounded.Warning, "Needs attention")
        HealthCheckState.PERMISSION_MISSING -> Triple(semantic.critical, Icons.Rounded.ErrorOutline, "Permission missing")
        HealthCheckState.MONITORING_DELAYED -> Triple(semantic.warning, Icons.Rounded.Schedule, "Delayed")
        HealthCheckState.MONITORING_UNAVAILABLE -> Triple(semantic.critical, Icons.Rounded.Cancel, "Unavailable")
        HealthCheckState.DISABLED -> Triple(semantic.neutral, Icons.Rounded.PauseCircle, "Disabled")
        HealthCheckState.UNKNOWN -> Triple(semantic.info, Icons.AutoMirrored.Rounded.HelpOutline, "Pending")
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StatusPill(
            label = badgeText,
            icon = icon,
            containerColor = color.copy(alpha = 0.14f),
            contentColor = color
        )
    }
}

private data class QuickActionItem(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val onClick: () -> Unit
)

private data class HomeStatusVisual<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
