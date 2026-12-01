package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.ui.components.CalmCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.LibraryAndToolsUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalCommitmentScreen(
    commitment: PersonalCommitmentEntity,
    onSave: (PersonalCommitmentEntity) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var whyStarted by remember(commitment) { mutableStateOf(commitment.whyStarted) }
    var whatToImprove by remember(commitment) { mutableStateOf(commitment.whatToImprove) }
    var meaning by remember(commitment) { mutableStateOf(commitment.commitmentMeaning) }
    var hardMoments by remember(commitment) { mutableStateOf(commitment.rememberInHardMoments) }
    var keepPrivate by remember(commitment) { mutableStateOf(commitment.keepPrivate) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Personal Commitment") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } }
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
                CalmCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Text(
                        "Write only what feels helpful and safe. Nothing here is forced, and you can keep your commitment strictly private or allow Stage-3 reminders to surface it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                CalmCard {
                    OutlinedTextField(
                        value = whyStarted,
                        onValueChange = { whyStarted = it },
                        label = { Text("Why I started") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = whatToImprove,
                        onValueChange = { whatToImprove = it },
                        label = { Text("What I want to improve") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = meaning,
                        onValueChange = { meaning = it },
                        label = { Text("What this commitment means to me") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = hardMoments,
                        onValueChange = { hardMoments = it },
                        label = { Text("What to remember during difficult moments") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Keep commitment private", style = MaterialTheme.typography.bodyMedium)
                            Text("When on, Stage-3 alerts show generic reminders instead of your written text", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = keepPrivate, onCheckedChange = { keepPrivate = it })
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            onSave(
                                commitment.copy(
                                    whyStarted = whyStarted.trim(),
                                    whatToImprove = whatToImprove.trim(),
                                    commitmentMeaning = meaning.trim(),
                                    rememberInHardMoments = hardMoments.trim(),
                                    keepPrivate = keepPrivate
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Save Commitment")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PauseExerciseScreen(
    uiState: LibraryAndToolsUiState,
    onSaveAlternativeAction: (AlternativeActionEntity) -> Unit,
    onDeleteAlternativeAction: (AlternativeActionEntity) -> Unit,
    onLogPauseCompleted: (String, String, Int?) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val semantic = LocalSemanticColors.current

    var selectedDuration by remember { mutableIntStateOf(60) }
    var remainingSeconds by remember { mutableIntStateOf(60) }
    var isRunning by remember { mutableStateOf(false) }
    var decisionResponse by remember { mutableStateOf<String?>(null) }
    var showAddAlternativeDialog by remember { mutableStateOf(false) }
    var quickTrigger by remember { mutableStateOf("Habitual phone use") }
    var quickNote by remember { mutableStateOf("") }

    LaunchedEffect(isRunning, remainingSeconds) {
        if (isRunning && remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds -= 1
            if (remainingSeconds == 0) {
                isRunning = false
            }
        }
    }

    val breathPhase = (remainingSeconds % 8) < 4
    val scale by animateFloatAsState(
        targetValue = if (isRunning && breathPhase) 1.14f else 0.94f,
        animationSpec = tween(durationMillis = 1200),
        label = "breath_scale"
    )

    if (showAddAlternativeDialog) {
        var actionTitle by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddAlternativeDialog = false },
            title = { Text("Add Alternative Action") },
            text = {
                OutlinedTextField(
                    value = actionTitle,
                    onValueChange = { actionTitle = it },
                    label = { Text("Action (e.g., Drink water, Stretch)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = actionTitle.isNotBlank(),
                    onClick = {
                        onSaveAlternativeAction(AlternativeActionEntity(title = actionTitle.trim()))
                        showAddAlternativeDialog = false
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddAlternativeDialog = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pause_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 14.1 & 14.2 Calm Urge Timer
            item {
                CalmCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedDuration == 60,
                                onClick = {
                                    selectedDuration = 60
                                    remainingSeconds = 60
                                    isRunning = false
                                },
                                label = { Text("60s Pause") }
                            )
                            FilterChip(
                                selected = selectedDuration == 90,
                                onClick = {
                                    selectedDuration = 90
                                    remainingSeconds = 90
                                    isRunning = false
                                },
                                label = { Text("90s Pause") }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(152.dp)
                                .scale(scale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${remainingSeconds}s",
                                    style = MaterialTheme.typography.displayMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (!isRunning) "Ready" else if (breathPhase) "Breathe in…" else "Breathe out…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { isRunning = !isRunning },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(if (isRunning) "Pause Timer" else if (remainingSeconds == 0) "Restart" else "Start Breathing")
                            }
                            OutlinedButton(
                                onClick = onBack,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(stringResource(R.string.skip_immediately))
                            }
                        }
                    }
                }
            }

            // 14.3 Decision Check
            item {
                CalmCard {
                    Text(
                        text = stringResource(R.string.decision_check_question),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                decisionResponse = "Stepping away consciously"
                                onLogPauseCompleted(quickTrigger, quickNote, null)
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Step Away")
                        }
                        OutlinedButton(
                            onClick = { decisionResponse = "Proceeding deliberately" },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Proceed Mindfully")
                        }
                    }
                    decisionResponse?.let {
                        Spacer(Modifier.height(8.dp))
                        StatusPill(
                            label = it,
                            icon = Icons.Rounded.CheckCircle,
                            containerColor = semantic.successContainer,
                            contentColor = semantic.success
                        )
                    }
                }
            }

            // 14.4 User-defined Alternative Actions
            item {
                SectionHeader(
                    title = "Alternative Actions",
                    subtitle = "Choose or customize actions that suit you",
                    actionLabel = "+ Add",
                    onActionClick = { showAddAlternativeDialog = true }
                )
            }
            items(uiState.alternativeActions, key = { it.id }) { action ->
                CalmCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(action.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteAlternativeAction(action) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove action")
                        }
                    }
                }
            }

            // 14.5 Quick optional trigger reflection
            item {
                CalmCard {
                    Text("Optional Trigger Note", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    val triggers = listOf("Boredom", "Stress", "Loneliness", "Late-night", "Habitual phone use")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(triggers) { t ->
                            FilterChip(selected = quickTrigger == t, onClick = { quickTrigger = t }, label = { Text(t) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = quickNote,
                        onValueChange = { quickNote = it },
                        label = { Text("Private reflection (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            onLogPauseCompleted(quickTrigger, quickNote, null)
                            quickNote = ""
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Save Reflection")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TriggerJournalScreen(
    uiState: LibraryAndToolsUiState,
    onSaveEntry: (String, String, Boolean, Int?) -> Unit,
    onDeleteEntry: (TriggerJournalEntryEntity) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val triggers = listOf("Boredom", "Stress", "Loneliness", "Late-night phone use", "Habitual phone use", "Other")
    var selectedTrigger by remember { mutableStateOf(triggers.first()) }
    var customTrigger by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var pausedConsciously by remember { mutableStateOf(true) }
    var confidence by remember { mutableIntStateOf(3) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trigger Journal") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } }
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
                CalmCard {
                    Text("Log a Moment (Optional & Private)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(triggers) { t ->
                            FilterChip(selected = selectedTrigger == t, onClick = { selectedTrigger = t }, label = { Text(t) })
                        }
                    }
                    if (selectedTrigger == "Other") {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = customTrigger,
                            onValueChange = { customTrigger = it },
                            label = { Text("Custom trigger") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Private thoughts (optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("I made a conscious pause", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = pausedConsciously, onCheckedChange = { pausedConsciously = it })
                    }
                    Text("Confidence right now: $confidence / 5", style = MaterialTheme.typography.labelMedium)
                    Slider(value = confidence.toFloat(), onValueChange = { confidence = it.toInt() }, valueRange = 1f..5f, steps = 3)
                    Button(
                        onClick = {
                            val cat = if (selectedTrigger == "Other" && customTrigger.isNotBlank()) customTrigger.trim() else selectedTrigger
                            onSaveEntry(cat, note, pausedConsciously, confidence)
                            note = ""
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Save Journal Entry")
                    }
                }
            }

            items(uiState.journalEntries, key = { it.id }) { entry ->
                CalmCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${entry.triggerCategory} • ${entry.localDate}", style = MaterialTheme.typography.titleSmall)
                            if (entry.note.isNotBlank()) {
                                Text(entry.note, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                text = (if (entry.madeConsciousPause) "Conscious pause • " else "") +
                                    (entry.confidenceRating?.let { "Confidence $it/5" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteEntry(entry) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete journal entry")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IndependenceScreen(
    uiState: DashboardUiState,
    onLogDecisionBeforeReminder: () -> Unit,
    onUpdateConfidence: (Int) -> Unit,
    onSetStage: (IndependenceStage, Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val semantic = LocalSemanticColors.current
    val summary = uiState.independenceSummary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Independence Engine") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } }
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
                CalmCard {
                    Text(
                        text = "Current Stage: ${summary?.currentStage?.stageNumber ?: 1} — ${summary?.currentStage?.name ?: "AWARENESS"}",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "You are always in full control of every stage transition. NeverBack never lowers protection automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Before Reminder", "${summary?.userReportedDecisionsBeforeReminder ?: 0}", semantic.gold, Modifier.weight(1f))
                        MetricTile("After Reminder", "${summary?.consciousDecisionsAfterReminder ?: 0}", semantic.info, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Without Alerts", "${summary?.decisionsWithoutIntervention ?: 0}", semantic.success, Modifier.weight(1f))
                        MetricTile("30d Consistency", "${summary?.consistencyPercent ?: 0}%", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    }
                }
            }

            item {
                CalmCard {
                    Text("Log Self-Initiated Decision", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Paused or closed a tempting app before any reminder appeared?",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onLogDecisionBeforeReminder,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("I Decided Before Any Reminder (+1)")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Self-reported confidence: ${summary?.latestConfidenceRating ?: 3}/5",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { level ->
                            FilterChip(
                                selected = summary?.latestConfidenceRating == level,
                                onClick = { onUpdateConfidence(level) },
                                label = { Text("$level") }
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader("Independence Stages (User-Controlled)")
                val stageDescriptions = listOf(
                    IndependenceStage.AWARENESS to "Stage 1 — Awareness: Standard reminders, optional pause tools, calm reflection.",
                    IndependenceStage.LEARNING to "Stage 2 — Learning: Encourages decisions before reminders and tracks trends.",
                    IndependenceStage.INDEPENDENCE to "Stage 3 — Independence: Offers optional reduced reminder frequency while keeping schedules active.",
                    IndependenceStage.MAINTENANCE to "Stage 4 — Maintenance: Fewer reminders by choice, weekly review, instant restore anytime."
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stageDescriptions.forEach { (stage, desc) ->
                        val isCurrent = summary?.currentStage == stage
                        CalmCard(
                            onClick = {
                                val reduce = stage.stageNumber >= 3 && (summary?.reducedFrequencyOptIn == true)
                                onSetStage(stage, reduce)
                            },
                            borderColor = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(desc, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (isCurrent) {
                                    StatusPill("Active", Icons.Rounded.CheckCircle, semantic.successContainer, semantic.success)
                                }
                            }
                        }
                    }
                }
            }

            item {
                val stage = summary?.currentStage ?: IndependenceStage.AWARENESS
                val reduced = summary?.reducedFrequencyOptIn ?: false
                CalmCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Optional Reduced Intervention Frequency", style = MaterialTheme.typography.titleSmall)
                            Text("Only changes if you explicitly turn it on. You can restore standard reminders anytime.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = reduced,
                            onCheckedChange = { onSetStage(stage, it) }
                        )
                    }
                    if (reduced) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onSetStage(IndependenceStage.AWARENESS, false) },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Restore Previous Standard Intervention Settings")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AchievementsScreen(
    uiState: DashboardUiState,
    onUpdatePointsConfig: (Int, Int, Int, Int) -> Unit,
    onAddMilestone: (Int, String, String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val semantic = LocalSemanticColors.current
    var showPointsConfig by remember { mutableStateOf(false) }
    var showAddMilestone by remember { mutableStateOf(false) }

    if (showPointsConfig) {
        var cleanPts by remember { mutableStateOf("${uiState.pointsConfig.confirmedDayPoints}") }
        var amberPts by remember { mutableStateOf("${uiState.pointsConfig.amberDayBonusPoints}") }
        AlertDialog(
            onDismissRequest = { showPointsConfig = false },
            title = { Text("Configure Points Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cleanPts, onValueChange = { cleanPts = it.filter(Char::isDigit) }, label = { Text("Clean Confirmed Day Points") })
                    OutlinedTextField(value = amberPts, onValueChange = { amberPts = it.filter(Char::isDigit) }, label = { Text("Amber Day Partial Bonus Points") })
                    Text("Lapse and Unreported days always award 0 points.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdatePointsConfig(
                        cleanPts.toIntOrNull() ?: 10,
                        amberPts.toIntOrNull() ?: 3,
                        0,
                        0
                    )
                    showPointsConfig = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showPointsConfig = false }) { Text("Cancel") } }
        )
    }

    if (showAddMilestone) {
        var daysStr by remember { mutableStateOf("500") }
        var titleStr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddMilestone = false },
            title = { Text("Add Future Milestone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = daysStr, onValueChange = { daysStr = it.filter(Char::isDigit) }, label = { Text("Streak Days Threshold") })
                    OutlinedTextField(value = titleStr, onValueChange = { titleStr = it }, label = { Text("Milestone Title") })
                }
            },
            confirmButton = {
                Button(
                    enabled = (daysStr.toIntOrNull() ?: 0) > 0 && titleStr.isNotBlank(),
                    onClick = {
                        onAddMilestone(daysStr.toInt(), titleStr, "")
                        showAddMilestone = false
                    }
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddMilestone = false }) { Text("Cancel") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Achievements & Points") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { showPointsConfig = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Configure points")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddMilestone = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = "Add milestone") },
                text = { Text("Future Milestone") }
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Current Streak", "${uiState.streakRecord.currentStreak}d", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        MetricTile("Best Streak", "${uiState.streakRecord.bestStreak}d", semantic.gold, Modifier.weight(1f))
                        MetricTile("Total Points", "${uiState.streakRecord.totalPoints}", semantic.success, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Unlocked achievements and cumulative points are permanently preserved, even if the current streak resets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(uiState.achievements, key = { it.milestoneDays }) { ach ->
                CalmCard(
                    borderColor = if (ach.isUnlocked) semantic.gold else MaterialTheme.colorScheme.outlineVariant
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${ach.title} (${ach.milestoneDays} days)", style = MaterialTheme.typography.titleSmall)
                            Text(ach.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ach.isUnlocked) {
                            StatusPill("Unlocked", Icons.Rounded.EmojiEvents, semantic.goldContainer, semantic.gold)
                        } else {
                            StatusPill("${ach.milestoneDays}d", Icons.Rounded.LockOpen, semantic.neutralContainer, semantic.neutral)
                        }
                    }
                }
            }
        }
    }
}
