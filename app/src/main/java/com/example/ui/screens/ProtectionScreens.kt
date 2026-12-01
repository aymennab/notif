package com.example.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.domain.ScheduleEngine
import com.example.data.local.SchedulePeriodEntity
import com.example.system.HealthCheckState
import com.example.system.InstalledAppInfo
import com.example.system.PermissionHelper
import com.example.ui.components.CalmCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.ProtectionUiState
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectionScheduleScreen(
    uiState: ProtectionUiState,
    onSavePeriod: (SchedulePeriodEntity) -> Unit,
    onDeletePeriod: (SchedulePeriodEntity) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var editingPeriod by remember { mutableStateOf<SchedulePeriodEntity?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    if (isCreating || editingPeriod != null) {
        PeriodEditorDialog(
            initial = editingPeriod,
            onDismiss = {
                isCreating = false
                editingPeriod = null
            },
            onSave = { period ->
                onSavePeriod(period)
                isCreating = false
                editingPeriod = null
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Protection Schedule") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { isCreating = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = "Add period") },
                text = { Text("Add Period") },
                modifier = Modifier.testTag("schedule_add_period_fab")
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                CalmCard {
                    Text("Overnight & Multi-Period Protection", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Periods ending after midnight (e.g., 19:00–02:00) belong seamlessly to the starting day's evening and early morning. Outside active periods, monitoring pauses automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(uiState.periods, key = { it.id }) { period ->
                CalmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(period.label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = ScheduleEngine.formatPeriodRange(period),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Switch(
                            checked = period.isEnabled,
                            onCheckedChange = { onSavePeriod(period.copy(isEnabled = it)) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.entries.forEach { dow ->
                            val active = ScheduleEngine.isDayEnabled(period.daysOfWeekMask, dow)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Text(
                                    text = dow.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editingPeriod = period }) { Text("Edit") }
                        TextButton(onClick = { onDeletePeriod(period) }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Weekly 7x24 Preview Grid
            item {
                CalmCard {
                    Text("Weekly Schedule Preview (Mon–Sun, 00:00–23:00)", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.entries.forEachIndexed { dayIdx, dow ->
                            val rowHours = uiState.weeklyPreviewGrid.getOrNull(dayIdx) ?: List(24) { false }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = dow.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(34.dp)
                                )
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    rowHours.forEach { active ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(
                                                    if (active) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodEditorDialog(
    initial: SchedulePeriodEntity?,
    onDismiss: () -> Unit,
    onSave: (SchedulePeriodEntity) -> Unit
) {
    var label by remember(initial) { mutableStateOf(initial?.label ?: "Protection Window") }
    var startHour by remember(initial) { mutableIntStateOf((initial?.startMinuteOfDay ?: (19 * 60)) / 60) }
    var startMin by remember(initial) { mutableIntStateOf((initial?.startMinuteOfDay ?: 0) % 60) }
    var endHour by remember(initial) { mutableIntStateOf((initial?.endMinuteOfDay ?: (2 * 60)) / 60) }
    var endMin by remember(initial) { mutableIntStateOf((initial?.endMinuteOfDay ?: 0) % 60) }
    var daysMask by remember(initial) { mutableIntStateOf(initial?.daysOfWeekMask ?: 0b1111111) }

    val startTotal = startHour * 60 + startMin
    val endTotal = endHour * 60 + endMin
    val isOvernight = endTotal <= startTotal && startTotal != endTotal

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Protection Period" else "Edit Period") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Period Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Start Time: ${"%02d:%02d".format(startHour, startMin)}", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Slider(value = startHour.toFloat(), onValueChange = { startHour = it.toInt() }, valueRange = 0f..23f, modifier = Modifier.weight(2f))
                    FilterChip(selected = startMin == 0, onClick = { startMin = if (startMin == 0) 30 else 0 }, label = { Text(":${"%02d".format(startMin)}") })
                }
                Text("End Time: ${"%02d:%02d".format(endHour, endMin)}", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Slider(value = endHour.toFloat(), onValueChange = { endHour = it.toInt() }, valueRange = 0f..23f, modifier = Modifier.weight(2f))
                    FilterChip(selected = endMin == 0, onClick = { endMin = if (endMin == 0) 30 else 0 }, label = { Text(":${"%02d".format(endMin)}") })
                }
                if (isOvernight) {
                    Text(
                        "Crosses midnight: active until ${"%02d:%02d".format(endHour, endMin)} the next day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text("Active Days", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayOfWeek.entries.forEach { dow ->
                        val active = ScheduleEngine.isDayEnabled(daysMask, dow)
                        FilterChip(
                            selected = active,
                            onClick = { daysMask = ScheduleEngine.toggleDay(daysMask, dow) },
                            label = { Text(dow.getDisplayName(TextStyle.NARROW, Locale.getDefault())) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val base = initial ?: SchedulePeriodEntity(label = label, startMinuteOfDay = startTotal, endMinuteOfDay = endTotal)
                onSave(
                    base.copy(
                        label = label.ifBlank { "Protection Window" },
                        startMinuteOfDay = startTotal,
                        endMinuteOfDay = endTotal,
                        daysOfWeekMask = daysMask
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectedAppsScreen(
    uiState: ProtectionUiState,
    onSearchChange: (String) -> Unit,
    onFilterSelectedChange: (Boolean) -> Unit,
    onToggleApp: (String, String, Boolean) -> Unit,
    onRefreshApps: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val selectedPkgSet = remember(uiState.selectedApps) {
        uiState.selectedApps.filter { it.isSelected }.map { it.packageName }.toSet()
    }
    val filteredApps = remember(uiState.installedApps, selectedPkgSet, uiState.appSearchQuery, uiState.appFilterSelectedOnly) {
        uiState.installedApps.filter { app ->
            val q = uiState.appSearchQuery.trim().lowercase()
            val matchQuery = q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q)
            val matchSelected = !uiState.appFilterSelectedOnly || selectedPkgSet.contains(app.packageName)
            matchQuery && matchSelected
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Selected Applications") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = onRefreshApps) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh installed apps")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            CalmCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Text(
                    "Selected apps remain 100% accessible and visible. NeverBack only delivers gentle awareness reminders during active schedule periods.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = uiState.appSearchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                label = { Text("Search installed apps") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !uiState.appFilterSelectedOnly,
                    onClick = { onFilterSelectedChange(false) },
                    label = { Text("All (${uiState.installedApps.size})") }
                )
                FilterChip(
                    selected = uiState.appFilterSelectedOnly,
                    onClick = { onFilterSelectedChange(true) },
                    label = { Text("Selected (${selectedPkgSet.size})") }
                )
            }
            Spacer(Modifier.height(8.dp))

            if (uiState.isLoadingApps) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isSelected = selectedPkgSet.contains(app.packageName)
                        AppRowCard(
                            app = app,
                            isSelected = isSelected,
                            isMonitoringReady = uiState.healthStatus?.usageAccessState == HealthCheckState.WORKING,
                            onToggle = { onToggleApp(app.packageName, app.label, it) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRowCard(
    app: InstalledAppInfo,
    isSelected: Boolean,
    isMonitoringReady: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val iconBitmap = remember(app.packageName) {
        app.icon?.let { d ->
            runCatching {
                val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                d.setBounds(0, 0, canvas.width, canvas.height)
                d.draw(canvas)
                bmp.asImageBitmap()
            }.getOrNull()
        }
    }

    CalmCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.label,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                )
            } else {
                Icon(Icons.Rounded.Apps, contentDescription = app.label, modifier = Modifier.size(40.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (isSelected) {
                        if (isMonitoringReady) "Selected • Monitoring ready" else "Selected • Usage Access needed"
                    } else app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = isSelected,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("app_select_switch_${app.packageName}")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectionHealthScreen(
    uiState: ProtectionUiState,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val health = uiState.healthStatus
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        onRefresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Protection Health") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh diagnostics")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val summaryState = health?.overallSummaryState ?: HealthCheckState.UNKNOWN
                CalmCard {
                    SectionHeader(
                        title = "System Diagnostic Status",
                        subtitle = when {
                            health?.isProtectionCurrentlyActive == true ->
                                "Protection window is active and recent usage monitoring succeeded."
                            summaryState == HealthCheckState.DISABLED ->
                                "Protection is currently turned off in Settings."
                            summaryState == HealthCheckState.PERMISSION_MISSING ->
                                "Required permissions are missing. Monitoring cannot operate until granted."
                            summaryState == HealthCheckState.MONITORING_UNAVAILABLE ->
                                "Monitoring is unavailable because Usage Access is missing or revoked."
                            summaryState == HealthCheckState.MONITORING_DELAYED ->
                                "Monitoring has not run recently during this scheduled window. Background execution may be delayed."
                            summaryState == HealthCheckState.NEEDS_ATTENTION ->
                                "Check schedule, selected apps, exact alarm, or battery optimization settings."
                            summaryState == HealthCheckState.UNKNOWN ->
                                "Monitoring has not completed its initial verification cycle yet."
                            else ->
                                "Monitoring is configured and waiting for the next scheduled period."
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Last updated: ${formatTimestampOrNone(health?.lastUpdatedMillis ?: 0L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                DiagnosticCheckCard(
                    title = "Usage Access Permission",
                    explanation = "Required by Android's UsageStatsManager to detect when selected apps open during scheduled hours.",
                    state = health?.usageAccessState ?: HealthCheckState.UNKNOWN,
                    actionLabel = "Grant Usage Access",
                    onAction = { PermissionHelper.openUsageAccessSettings(context) }
                )
            }

            item {
                DiagnosticCheckCard(
                    title = "Notification Permission",
                    explanation = "Required to deliver gentle and firm intervention reminders.",
                    state = health?.notificationState ?: HealthCheckState.UNKNOWN,
                    actionLabel = "Enable Notifications",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionHelper.openNotificationSettings(context)
                        }
                    }
                )
            }

            item {
                DiagnosticCheckCard(
                    title = "Exact Alarm Permission",
                    explanation = "Helps trigger protection schedule start/end boundaries precisely.",
                    state = health?.exactAlarmState ?: HealthCheckState.UNKNOWN,
                    actionLabel = "Allow Exact Alarms",
                    onAction = { PermissionHelper.openExactAlarmSettings(context) }
                )
            }

            item {
                DiagnosticCheckCard(
                    title = "Battery Optimization",
                    explanation = "Unrestricted battery prevents aggressive OEM background killing during scheduled windows.",
                    state = health?.batteryOptimizationState ?: HealthCheckState.UNKNOWN,
                    actionLabel = "Battery Settings",
                    onAction = { PermissionHelper.openBatteryOptimizationSettings(context) }
                )
            }

            item {
                CalmCard {
                    Text("Telemetry & Recovery Log", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text("Schedule state: ${health?.scheduleState ?: HealthCheckState.UNKNOWN}", style = MaterialTheme.typography.bodySmall)
                    Text("Monitoring state: ${health?.monitoringServiceState ?: HealthCheckState.UNKNOWN}", style = MaterialTheme.typography.bodySmall)
                    Text("Tracking state: ${health?.trackingState ?: com.example.data.local.MonitoringTrackingState.UNKNOWN}", style = MaterialTheme.typography.bodySmall)
                    Text("Background worker state: ${health?.workerState ?: HealthCheckState.UNKNOWN}", style = MaterialTheme.typography.bodySmall)
                    Text("Do Not Disturb active: ${if (health?.isDoNotDisturbActive == true) "Yes (alerts may be silenced)" else "No"}", style = MaterialTheme.typography.bodySmall)
                    Text("Last monitoring attempt: ${formatTimestampOrNone(health?.lastMonitoringAttemptMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                    Text("Last successful UsageStats query: ${formatTimestampOrNone(health?.lastSuccessfulUsageQueryMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                    Text("Last event processing cycle: ${formatTimestampOrNone(health?.lastSuccessfulEventProcessingMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                    Text("Last schedule boundary execution: ${formatTimestampOrNone(health?.lastScheduleBoundaryMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                    Text("Last health worker run: ${formatTimestampOrNone(health?.lastHealthWorkerRunMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                    Text("Last notification requested: ${formatTimestampOrNone(health?.lastNotificationMillis ?: 0L)} (OS/DND controls final delivery)", style = MaterialTheme.typography.bodySmall)
                    Text("Last reboot/update recovery: ${formatTimestampOrNone(health?.lastRebootRecoveryMillis ?: 0L)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCheckCard(
    title: String,
    explanation: String,
    state: HealthCheckState,
    actionLabel: String,
    onAction: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val (color, icon, label) = when (state) {
        HealthCheckState.WORKING -> Triple(semantic.success, Icons.Rounded.CheckCircle, "Working")
        HealthCheckState.NEEDS_ATTENTION -> Triple(semantic.warning, Icons.Rounded.Warning, "Needs attention")
        HealthCheckState.PERMISSION_MISSING -> Triple(semantic.critical, Icons.Rounded.ErrorOutline, "Permission missing")
        HealthCheckState.MONITORING_DELAYED -> Triple(semantic.warning, Icons.Rounded.Schedule, "Delayed")
        HealthCheckState.MONITORING_UNAVAILABLE -> Triple(semantic.critical, Icons.Rounded.Cancel, "Unavailable")
        HealthCheckState.DISABLED -> Triple(semantic.neutral, Icons.Rounded.PauseCircle, "Disabled")
        HealthCheckState.UNKNOWN -> Triple(semantic.info, Icons.AutoMirrored.Rounded.HelpOutline, "Unknown")
    }
    CalmCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            StatusPill(label, icon, color.copy(alpha = 0.14f), color)
        }
        Spacer(Modifier.height(6.dp))
        Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state != HealthCheckState.WORKING) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

private fun formatTimestampOrNone(millis: Long): String {
    if (millis <= 0L) return "None recorded yet"
    return Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MMM d, HH:mm:ss"))
}
