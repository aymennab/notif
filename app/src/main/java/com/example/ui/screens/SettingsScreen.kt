package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.backup.BackupManager
import com.example.data.local.AppLanguage
import com.example.data.local.SoundMode
import com.example.data.local.VibrationPreset
import com.example.system.BiometricHelper
import com.example.ui.components.CalmCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.LibraryAndToolsUiState
import com.example.ui.viewmodel.ProtectionUiState
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    toolsState: LibraryAndToolsUiState,
    protectionState: ProtectionUiState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetHighContrast: (Boolean) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetProtectionEnabled: (Boolean) -> Unit,
    onSetSoundSettings: (SoundMode, Int, Boolean) -> Unit,
    onSetVibrationPreset: (VibrationPreset) -> Unit,
    onSetRepeatInterval: (Int) -> Unit,
    onSetNotificationPrivacy: (Boolean) -> Unit,
    onSetCustomNotificationCopy: (String, String) -> Unit,
    onSetQuietHours: (Boolean, Int, Int) -> Unit,
    onSetDailyReminder: (Boolean, Int, Int) -> Unit,
    onSetRandomRotation: (Boolean) -> Unit,
    onPreviewSound: (Int) -> Unit,
    onPreviewVibration: (VibrationPreset) -> Unit,
    onSetPin: (String) -> Unit,
    onRemovePin: () -> Unit,
    onSetBiometric: (Boolean) -> Unit,
    onSetEncryptBackupsDefault: (Boolean) -> Unit,
    onBuildJsonBackup: suspend () -> String,
    onBuildEncryptedBackup: suspend (String) -> String,
    onInspectBackup: (String, String?) -> Unit,
    onDismissBackupPreview: () -> Unit,
    onConfirmRestoreBackup: (Boolean) -> Unit,
    onImportError: (String) -> Unit = {},
    onClearAllData: () -> Unit,
    onNavigateToSchedule: () -> Unit,
    onNavigateToSelectedApps: () -> Unit,
    onNavigateToProtectionHealth: () -> Unit,
    onNavigateToCommitment: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onNavigateToTriggerJournal: () -> Unit,
    onNavigateToPauseExercise: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val semantic = LocalSemanticColors.current
    val settings = toolsState.settings

    var showPinDialog by remember { mutableStateOf(false) }
    var showEncryptExportPassDialog by remember { mutableStateOf(false) }
    var pendingEncryptedPass by remember { mutableStateOf("") }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showCustomNotifDialog by remember { mutableStateOf(false) }
    var showAboutLimitationsDialog by remember { mutableStateOf(false) }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val content = onBuildJsonBackup()
                runCatching {
                    context.contentResolver.openOutputStream(it)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val encryptedExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val pass = pendingEncryptedPass
        pendingEncryptedPass = ""
        if (uri != null && pass.isNotBlank()) {
            scope.launch {
                val content = onBuildEncryptedBackup(pass)
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val restoreImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val readResult = runCatching {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    BackupManager.readStreamBounded(stream)
                } ?: error("Unable to open selected file.")
            }
            readResult
                .onSuccess { raw -> onInspectBackup(raw, null) }
                .onFailure { err -> onImportError(err.message ?: "Could not read backup file.") }
        }
    }

    // Encrypted backup passphrase prompt on restore
    toolsState.pendingEncryptedBackupRaw?.let { raw ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissBackupPreview,
            title = { Text("Decrypt Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter the passphrase used when exporting this encrypted NeverBack backup.")
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { onInspectBackup(raw, pass) }, enabled = pass.isNotBlank()) {
                    Text("Unlock Backup")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissBackupPreview) { Text("Cancel") }
            }
        )
    }

    // Restore preview & confirmation dialog
    toolsState.backupPreview?.let { preview ->
        var replaceExisting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = onDismissBackupPreview,
            title = { Text("Preview Backup Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Reports: ${preview.payload.dailyReports.size} (${preview.duplicateReportsCount} duplicate dates)")
                    Text("Messages: ${preview.payload.messages.size} (${preview.duplicateMessagesCount} duplicates)")
                    Text("Schedule periods: ${preview.payload.schedulePeriods.size} (${preview.duplicatePeriodsCount} duplicates)")
                    Text("Journal entries: ${preview.payload.journalEntries.size}")
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                        Text(
                            "Replace existing records (unchecked = safely merge without overwriting)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmRestoreBackup(replaceExisting) }) {
                    Text(if (replaceExisting) "Replace & Restore" else "Merge Backup")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissBackupPreview) { Text("Cancel") }
            }
        )
    }

    if (showEncryptExportPassDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEncryptExportPassDialog = false },
            title = { Text("Encrypt Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a strong passphrase to protect this AES-256-GCM encrypted backup.")
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Passphrase (min 4 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pass.length >= 4,
                    onClick = {
                        pendingEncryptedPass = pass
                        showEncryptExportPassDialog = false
                        encryptedExportLauncher.launch("neverback_backup.nbk")
                    }
                ) { Text("Export Encrypted") }
            },
            dismissButton = {
                TextButton(onClick = { showEncryptExportPassDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(if (settings.isPinEnabled) "Update App PIN" else "Set App PIN") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                    label = { Text("4-8 digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = pin.length >= 4,
                    onClick = {
                        onSetPin(pin)
                        showPinDialog = false
                    }
                ) { Text("Save PIN") }
            },
            dismissButton = {
                Row {
                    if (settings.isPinEnabled) {
                        TextButton(onClick = {
                            onRemovePin()
                            showPinDialog = false
                        }) { Text("Remove PIN", color = semantic.critical) }
                    }
                    TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear All Local Data?") },
            text = {
                Text("This permanently removes your daily reports, streaks, journal entries, and custom messages from this device. Export a backup first if you want to keep a copy.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.critical),
                    onClick = {
                        onClearAllData()
                        showClearConfirmDialog = false
                    }
                ) { Text("Delete Everything") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showCustomNotifDialog) {
        var title by remember { mutableStateOf(settings.customNotificationTitle) }
        var body by remember { mutableStateOf(settings.customNotificationText) }
        AlertDialog(
            onDismissRequest = { showCustomNotifDialog = false },
            title = { Text("Custom Stage-1 Notification Text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Leave blank to use your rotating message library.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Custom Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Custom Text") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSetCustomNotificationCopy(title.trim(), body.trim())
                    showCustomNotifDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomNotifDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAboutLimitationsDialog) {
        AlertDialog(
            onDismissRequest = { showAboutLimitationsDialog = false },
            title = { Text("Privacy, Permissions & Limitations") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("• Offline-first: NeverBack declares zero network/internet permission, contains zero ads, and never sells or shares personal data.")
                    Text("• Usage Access: Used only to detect when selected apps open/close during active schedule windows. Usage duration is estimated from system events.")
                    Text("• Notification Delivery: Android Do Not Disturb, silent mode, battery optimization, and OEM background limits can delay or silence alerts. NeverBack never overrides DND or silent mode.")
                    Text("• No Restriction: NeverBack never blocks, hides, or locks apps.")
                }
            },
            confirmButton = {
                Button(onClick = { showAboutLimitationsDialog = false }) { Text("Understood") }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Appearance
        item {
            SectionHeader("Appearance", "Calm Discipline theme and Arabic/English RTL layout")
            CalmCard {
                Text("Theme Mode", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size),
                            modifier = Modifier.testTag("settings_theme_${mode.name}")
                        ) {
                            Text(mode.name.lowercase().replaceFirstChar { it.uppercase() })
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("High Contrast Accessibility", style = MaterialTheme.typography.bodyMedium)
                        Text("Strengthens borders and text contrast", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.highContrast,
                        onCheckedChange = onSetHighContrast,
                        modifier = Modifier.testTag("settings_high_contrast_switch")
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text("Language & RTL Layout", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    AppLanguage.entries.forEachIndexed { idx, lang ->
                        SegmentedButton(
                            selected = settings.language == lang,
                            onClick = { onSetLanguage(lang) },
                            shape = SegmentedButtonDefaults.itemShape(idx, AppLanguage.entries.size),
                            modifier = Modifier.testTag("settings_lang_${lang.code}")
                        ) {
                            Text(
                                when (lang) {
                                    AppLanguage.SYSTEM -> "System"
                                    AppLanguage.ENGLISH -> "English"
                                    AppLanguage.ARABIC -> "العربية"
                                }
                            )
                        }
                    }
                }
            }
        }

        // 2. Protection
        item {
            SectionHeader("Protection", "Schedule boundaries, selected apps, and real system health")
            CalmCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Protection Monitoring", style = MaterialTheme.typography.titleSmall)
                        Text("Monitors selected apps only inside active schedule periods", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.protectionEnabled,
                        onCheckedChange = onSetProtectionEnabled,
                        modifier = Modifier.testTag("settings_protection_switch")
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow("Schedule Management", "${protectionState.periods.count { it.isEnabled }} active period(s)", Icons.Rounded.Schedule, onNavigateToSchedule)
                SettingsNavRow("Selected Applications", "${protectionState.selectedApps.size} selected app(s)", Icons.Rounded.Apps, onNavigateToSelectedApps)
                SettingsNavRow("Protection Health Dashboard", "Permissions, battery & reboot recovery checks", Icons.Rounded.HealthAndSafety, onNavigateToProtectionHealth)
            }
        }

        // 3. Notifications & Audio
        item {
            SectionHeader("Notifications & Sound", "Progressive 3-level sound design and gentle repetition")
            CalmCard {
                Text("Sound Mode", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SoundMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = settings.soundMode == mode,
                            onClick = { onSetSoundSettings(mode, settings.sameSoundLevel, settings.finalStrongAlertEnabled) },
                            shape = SegmentedButtonDefaults.itemShape(idx, SoundMode.entries.size)
                        ) {
                            Text(
                                when (mode) {
                                    SoundMode.PROGRESSIVE -> "Progressive"
                                    SoundMode.SAME_SOUND -> "Same"
                                    SoundMode.SILENT -> "Silent"
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Preview Original Sound Levels", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPreviewSound(1) }, modifier = Modifier.weight(1f)) { Text("1 Gentle") }
                    OutlinedButton(onClick = { onPreviewSound(2) }, modifier = Modifier.weight(1f)) { Text("2 Firm") }
                    OutlinedButton(onClick = { onPreviewSound(3) }, modifier = Modifier.weight(1f)) { Text("3 Alert") }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable Final Strong Alert (Stage 5)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.finalStrongAlertEnabled,
                        onCheckedChange = { onSetSoundSettings(settings.soundMode, settings.sameSoundLevel, it) }
                    )
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text("Vibration Preset", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    VibrationPreset.entries.forEachIndexed { idx, preset ->
                        SegmentedButton(
                            selected = settings.vibrationPreset == preset,
                            onClick = {
                                onSetVibrationPreset(preset)
                                if (preset != VibrationPreset.OFF) onPreviewVibration(preset)
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, VibrationPreset.entries.size)
                        ) {
                            Text(preset.name.lowercase().replaceFirstChar { it.uppercase() })
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text("Repetition Interval: ${settings.repeatIntervalSeconds}s", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30 to "30s", 60 to "1m", 120 to "2m", 300 to "5m").forEach { (sec, label) ->
                        FilterChip(
                            selected = settings.repeatIntervalSeconds == sec,
                            onClick = { onSetRepeatInterval(sec) },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Notification Privacy", style = MaterialTheme.typography.bodyMedium)
                        Text("Hide personal commitment/message text from notifications", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = settings.notificationPrivacyHideContent, onCheckedChange = onSetNotificationPrivacy)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Quiet Hours (23:00–06:00)", style = MaterialTheme.typography.bodyMedium)
                        Text("Suppresses intervention alerts during sleep hours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.quietHoursEnabled,
                        onCheckedChange = { onSetQuietHours(it, settings.quietStartMinute, settings.quietEndMinute) }
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Daily Report Reminder (${"%02d:%02d".format(settings.dailyReportReminderHour, settings.dailyReportReminderMinute)})", style = MaterialTheme.typography.bodyMedium)
                        Text("Gentle evening prompt if report is pending", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.dailyReportReminderEnabled,
                        onCheckedChange = { onSetDailyReminder(it, settings.dailyReportReminderHour, settings.dailyReportReminderMinute) }
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Randomize eligible message rotation", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = settings.useRandomMessageRotation, onCheckedChange = onSetRandomRotation)
                }
                TextButton(onClick = { showCustomNotifDialog = true }) {
                    Text("Customize Stage-1 Notification Title & Text")
                }
            }
        }

        // 4. Personalization
        item {
            SectionHeader("Personalization", "Commitment, message library, pause actions, and journal")
            CalmCard {
                SettingsNavRow("Personal Commitment", "Why you started & what matters", Icons.Rounded.EditNote, onNavigateToCommitment)
                SettingsNavRow("Message Library", "Quran verses, reminders, imports", Icons.AutoMirrored.Rounded.MenuBook, onNavigateToLibrary)
                SettingsNavRow("Pause & Alternative Actions", "Urge timer & healthy alternatives", Icons.Rounded.SelfImprovement, onNavigateToPauseExercise)
                SettingsNavRow("Trigger Journal", "Private context reflections", Icons.Rounded.Book, onNavigateToTriggerJournal)
            }
        }

        // 5. Security
        item {
            SectionHeader("Security & Privacy", "Local-only protection with PIN and BiometricPrompt")
            CalmCard {
                SettingsNavRow(
                    title = if (settings.isPinEnabled) "PIN Protection (Enabled)" else "Set Optional PIN",
                    subtitle = "Protects app launch with salted PBKDF2 hash",
                    icon = Icons.Rounded.Pin,
                    onClick = { showPinDialog = true }
                )
                val biometricReady = remember { BiometricHelper.isBiometricAvailable(context) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Biometric Unlock", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (!settings.isPinEnabled) "Set a PIN first as fallback"
                            else if (!biometricReady) "No biometric hardware enrolled"
                            else "Use fingerprint or face unlock",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.biometricEnabled,
                        enabled = settings.isPinEnabled && biometricReady,
                        onCheckedChange = onSetBiometric
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Prefer encrypted backups", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Highlights encrypted .nbk export as the primary backup option",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.encryptBackupsByDefault, onCheckedChange = onSetEncryptBackupsDefault)
                }
            }
        }

        // 6. Data Backup & Restore
        item {
            SectionHeader("Backup & Restore", "Full JSON, encrypted .nbk backup, and duplicate-safe restore")
            CalmCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.encryptBackupsByDefault) {
                        OutlinedButton(
                            onClick = { jsonExportLauncher.launch("neverback_backup.json") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Export JSON") }
                        Button(
                            onClick = { showEncryptExportPassDialog = true },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Export Encrypted") }
                    } else {
                        Button(
                            onClick = { jsonExportLauncher.launch("neverback_backup.json") },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Export JSON") }
                        OutlinedButton(
                            onClick = { showEncryptExportPassDialog = true },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) { Text("Export Encrypted") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { restoreImportLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Restore Backup") }
                    OutlinedButton(
                        onClick = { showClearConfirmDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = semantic.critical),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) { Text("Clear All Data") }
                }
            }
        }

        // 7. About
        item {
            SectionHeader("About NeverBack")
            CalmCard {
                Text("NeverBack v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Self-Control, Not Restriction. 100% offline-first, zero ads, zero telemetry sharing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showAboutLimitationsDialog = true },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Privacy, Permissions & Android Limitations")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
