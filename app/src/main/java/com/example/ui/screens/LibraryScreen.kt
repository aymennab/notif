package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.backup.BackupManager
import com.example.data.local.MessageCategoryEntity
import com.example.data.local.PersonalMessageEntity
import com.example.ui.components.CalmCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.viewmodel.LibraryAndToolsUiState

@Composable
fun LibraryScreen(
    uiState: LibraryAndToolsUiState,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (Long?) -> Unit,
    onSelectStage: (Int?) -> Unit,
    onAddCategory: (String, String) -> Unit,
    onSaveMessage: (PersonalMessageEntity) -> Unit,
    onUpdateMessage: (PersonalMessageEntity) -> Unit,
    onDeleteMessage: (PersonalMessageEntity) -> Unit,
    onMoveOrder: (PersonalMessageEntity, Boolean) -> Unit,
    onPreviewSound: (Int) -> Unit,
    onPrepareTxtPreview: (String) -> Unit,
    onClearTxtPreview: () -> Unit,
    onConfirmTxtImport: (Long, Int, Boolean) -> Unit,
    onExportTxtContent: () -> String,
    onImportError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantic = LocalSemanticColors.current

    var showMessageEditor by remember { mutableStateOf<PersonalMessageEntity?>(null) }
    var isAddingNewMessage by remember { mutableStateOf(false) }
    var showBulkPasteDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var previewDialogMsg by remember { mutableStateOf<PersonalMessageEntity?>(null) }

    val txtImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val readResult = runCatching {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    BackupManager.readStreamBounded(stream)
                } ?: error("Unable to open selected file.")
            }
            readResult
                .onSuccess { text -> onPrepareTxtPreview(text) }
                .onFailure { err -> onImportError(err.message ?: "Could not read text file.") }
        }
    }

    val txtExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        uri?.let {
            runCatching {
                context.contentResolver.openOutputStream(it)?.use { out ->
                    out.write(onExportTxtContent().toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    if (isAddingNewMessage || showMessageEditor != null) {
        MessageEditorDialog(
            initial = showMessageEditor,
            categories = uiState.categories,
            onDismiss = {
                isAddingNewMessage = false
                showMessageEditor = null
            },
            onSave = { msg ->
                if (msg.id == 0L) onSaveMessage(msg) else onUpdateMessage(msg)
                isAddingNewMessage = false
                showMessageEditor = null
            }
        )
    }

    if (showBulkPasteDialog) {
        var bulkText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBulkPasteDialog = false },
            title = { Text("Bulk Paste Messages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste one message per line. Empty lines are ignored and Arabic UTF-8 text is fully supported.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = bulkText,
                        onValueChange = { bulkText = it },
                        label = { Text("Messages (one per line)") },
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onPrepareTxtPreview(bulkText)
                    showBulkPasteDialog = false
                }) {
                    Text("Preview Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkPasteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (uiState.txtPreviewLines.isNotEmpty()) {
        val defaultCat = uiState.selectedCategoryId ?: uiState.categories.firstOrNull()?.id ?: 1L
        var chosenCatId by remember(uiState.categories) { mutableLongStateOf(defaultCat) }
        var chosenStage by remember { mutableIntStateOf(2) }
        var skipDuplicates by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = onClearTxtPreview,
            title = { Text("Preview Import (${uiState.txtPreviewLines.size} lines)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dupCount = uiState.txtPreviewLines.count { it.isDuplicate }
                    if (dupCount > 0) {
                        Text(
                            "$dupCount duplicate line(s) detected against existing content.",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.warning
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = skipDuplicates, onCheckedChange = { skipDuplicates = it })
                        Text("Skip duplicates (never overwrite existing)", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Assign to category:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(uiState.categories) { cat ->
                            FilterChip(
                                selected = chosenCatId == cat.id,
                                onClick = { chosenCatId = cat.id },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                    Text("Stage: $chosenStage", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = chosenStage.toFloat(),
                        onValueChange = { chosenStage = it.toInt().coerceIn(1, 5) },
                        valueRange = 1f..5f,
                        steps = 3
                    )
                    Column(modifier = Modifier.heightIn(max = 160.dp)) {
                        uiState.txtPreviewLines.take(6).forEach { line ->
                            Text(
                                text = (if (line.isDuplicate) "[Dup] " else "• ") + line.lineText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmTxtImport(chosenCatId, chosenStage, skipDuplicates) }) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = onClearTxtPreview) { Text("Cancel") }
            }
        )
    }

    if (showAddCategoryDialog) {
        var catEn by remember { mutableStateOf("") }
        var catAr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCategoryDialog = false },
            title = { Text("New Custom Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = catEn, onValueChange = { catEn = it }, label = { Text("Category Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = catAr, onValueChange = { catAr = it }, label = { Text("Arabic Name (optional)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (catEn.isNotBlank()) onAddCategory(catEn, catAr)
                    showAddCategoryDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showAddCategoryDialog = false }) { Text("Cancel") }
            }
        )
    }

    previewDialogMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { previewDialogMsg = null },
            title = { Text("Notification Preview (Stage ${msg.stage})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(msg.title, style = MaterialTheme.typography.titleMedium)
                    Text(msg.content, style = MaterialTheme.typography.bodyLarge)
                    msg.translation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    msg.verifiedSource?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = semantic.gold) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val soundLevel = when (msg.stage) { 1, 2 -> 1; 3, 4 -> 2; else -> 3 }
                    onPreviewSound(soundLevel)
                }) { Text("Test Sound") }
            },
            dismissButton = {
                TextButton(onClick = { previewDialogMsg = null }) { Text("Close") }
            }
        )
    }

    val filteredMessages = remember(uiState.messages, uiState.searchQuery, uiState.selectedCategoryId, uiState.selectedStageFilter) {
        uiState.messages.filter { msg ->
            val matchCat = uiState.selectedCategoryId == null || msg.categoryId == uiState.selectedCategoryId
            val matchStage = uiState.selectedStageFilter == null || msg.stage == uiState.selectedStageFilter
            val q = uiState.searchQuery.trim().lowercase()
            val matchQuery = q.isEmpty() || msg.title.lowercase().contains(q) ||
                msg.content.lowercase().contains(q) || (msg.translation?.lowercase()?.contains(q) == true)
            matchCat && matchStage && matchQuery
        }
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { isAddingNewMessage = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = "Add message") },
                text = { Text("Add Message") },
                modifier = Modifier.testTag("library_add_message_fab")
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionHeader(
                    title = "Message & Content Library",
                    subtitle = "Quran verses, commitments, reminders, motivation, and firm nudges"
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text("Search messages or Surah") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_search_input")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { txtImportLauncher.launch(arrayOf("text/plain", "text/*")) },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import TXT")
                    }
                    OutlinedButton(
                        onClick = { showBulkPasteDialog = true },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Bulk Paste")
                    }
                    OutlinedButton(
                        onClick = { txtExportLauncher.launch("neverback_messages.txt") },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export")
                    }
                }
            }

            // Category filter chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.selectedCategoryId == null,
                            onClick = { onSelectCategory(null) },
                            label = { Text("All (${uiState.messages.size})") }
                        )
                    }
                    items(uiState.categories) { cat ->
                        FilterChip(
                            selected = uiState.selectedCategoryId == cat.id,
                            onClick = { onSelectCategory(if (uiState.selectedCategoryId == cat.id) null else cat.id) },
                            label = { Text(cat.name) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { showAddCategoryDialog = true },
                            label = { Text("+ Category") }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.selectedStageFilter == null,
                            onClick = { onSelectStage(null) },
                            label = { Text("All Stages") }
                        )
                    }
                    items((1..5).toList()) { st ->
                        FilterChip(
                            selected = uiState.selectedStageFilter == st,
                            onClick = { onSelectStage(if (uiState.selectedStageFilter == st) null else st) },
                            label = { Text("Stage $st") }
                        )
                    }
                }
            }

            if (filteredMessages.isEmpty()) {
                item {
                    CalmCard {
                        Text("No messages match this filter.", style = MaterialTheme.typography.titleSmall)
                        Text("Try clearing your search or adding a personal reminder.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(filteredMessages, key = { it.id }) { msg ->
                    CalmCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${msg.title} • Stage ${msg.stage} • Priority ${msg.priority}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Switch(
                                checked = msg.isEnabled,
                                onCheckedChange = { enabled -> onUpdateMessage(msg.copy(isEnabled = enabled)) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = msg.content,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (!msg.translation.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = msg.translation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!msg.verifiedSource.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = msg.verifiedSource,
                                style = MaterialTheme.typography.labelSmall,
                                color = semantic.gold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            IconButton(onClick = { onMoveOrder(msg, true) }) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                            }
                            IconButton(onClick = { onMoveOrder(msg, false) }) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                            }
                            IconButton(onClick = { previewDialogMsg = msg }) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = "Preview notification")
                            }
                            IconButton(onClick = { showMessageEditor = msg }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit message")
                            }
                            IconButton(onClick = { onDeleteMessage(msg) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete message")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageEditorDialog(
    initial: PersonalMessageEntity?,
    categories: List<MessageCategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (PersonalMessageEntity) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title ?: "") }
    var content by remember(initial) { mutableStateOf(initial?.content ?: "") }
    var stage by remember(initial) { mutableIntStateOf(initial?.stage ?: 1) }
    var priority by remember(initial) { mutableIntStateOf(initial?.priority ?: 2) }
    var categoryId by remember(initial, categories) {
        mutableLongStateOf(initial?.categoryId ?: categories.firstOrNull()?.id ?: 1L)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Message" else "Edit Message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Message Content (Arabic or English)") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Escalation Stage: $stage (1 Gentle → 5 Firm)", style = MaterialTheme.typography.labelMedium)
                Slider(value = stage.toFloat(), onValueChange = { stage = it.toInt().coerceIn(1, 5) }, valueRange = 1f..5f, steps = 3)
                Text("Priority: $priority", style = MaterialTheme.typography.labelMedium)
                Slider(value = priority.toFloat(), onValueChange = { priority = it.toInt().coerceIn(1, 5) }, valueRange = 1f..5f, steps = 3)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = categoryId == cat.id,
                            onClick = { categoryId = cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = content.isNotBlank(),
                onClick = {
                    val base = initial ?: PersonalMessageEntity(categoryId = categoryId, title = "", content = "")
                    onSave(
                        base.copy(
                            categoryId = categoryId,
                            title = title.ifBlank { "Personal Reminder" },
                            content = content.trim(),
                            stage = stage,
                            priority = priority
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
