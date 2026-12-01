package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.backup.BackupManager
import com.example.data.backup.BackupPreviewSummary
import com.example.data.backup.TxtImportLinePreview
import com.example.data.local.*
import com.example.data.repository.NeverBackRepository
import com.example.data.security.CryptoManager
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class LibraryAndToolsUiState(
    val isSettingsLoaded: Boolean = false,
    val settings: AppSettingsState = AppSettingsState(),
    val categories: List<MessageCategoryEntity> = emptyList(),
    val messages: List<PersonalMessageEntity> = emptyList(),
    val commitment: PersonalCommitmentEntity = PersonalCommitmentEntity(),
    val journalEntries: List<TriggerJournalEntryEntity> = emptyList(),
    val alternativeActions: List<AlternativeActionEntity> = emptyList(),
    val searchQuery: String = "",
    val selectedCategoryId: Long? = null,
    val selectedStageFilter: Int? = null,
    val txtPreviewLines: List<TxtImportLinePreview> = emptyList(),
    val backupPreview: BackupPreviewSummary? = null,
    val pendingEncryptedBackupRaw: String? = null,
    val statusBannerMessage: String? = null
)

class LibraryAndToolsViewModel(
    application: Application,
    private val repository: NeverBackRepository
) : AndroidViewModel(application) {

    private val searchFlow = MutableStateFlow("")
    private val categoryFilterFlow = MutableStateFlow<Long?>(null)
    private val stageFilterFlow = MutableStateFlow<Int?>(null)
    private val txtPreviewFlow = MutableStateFlow<List<TxtImportLinePreview>>(emptyList())
    private val backupPreviewFlow = MutableStateFlow<BackupPreviewSummary?>(null)
    private val pendingEncryptedRawFlow = MutableStateFlow<String?>(null)
    private val statusBannerFlow = MutableStateFlow<String?>(null)
    private val sessionUnlockedFlow = MutableStateFlow(false)
    val isSessionUnlocked: StateFlow<Boolean> = sessionUnlockedFlow.asStateFlow()

    private val baseFlow = combine(
        repository.settingsFlow,
        repository.categoriesFlow,
        repository.allMessagesFlow,
        repository.commitmentFlow,
        repository.journalEntriesFlow
    ) { settings, categories, messages, commitment, journal ->
        BaseBundle(settings, categories, messages, commitment ?: PersonalCommitmentEntity(), journal)
    }

    val uiState: StateFlow<LibraryAndToolsUiState> = combine(
        baseFlow,
        repository.alternativeActionsFlow,
        searchFlow,
        categoryFilterFlow,
        stageFilterFlow
    ) { base, actions, search, catId, stage ->
        LibraryAndToolsUiState(
            isSettingsLoaded = true,
            settings = base.settings,
            categories = base.categories,
            messages = base.messages,
            commitment = base.commitment,
            journalEntries = base.journal,
            alternativeActions = actions,
            searchQuery = search,
            selectedCategoryId = catId,
            selectedStageFilter = stage
        )
    }.combine(txtPreviewFlow) { state, txt ->
        state.copy(txtPreviewLines = txt)
    }.combine(backupPreviewFlow) { state, preview ->
        state.copy(backupPreview = preview)
    }.combine(pendingEncryptedRawFlow) { state, encRaw ->
        state.copy(pendingEncryptedBackupRaw = encRaw)
    }.combine(statusBannerFlow) { state, banner ->
        state.copy(statusBannerMessage = banner)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryAndToolsUiState()
    )

    fun clearStatusBanner() {
        statusBannerFlow.value = null
    }

    fun reportStatusError(message: String) {
        statusBannerFlow.value = message
    }

    fun markSessionUnlocked() {
        sessionUnlockedFlow.value = true
    }

    fun setSearchQuery(q: String) {
        searchFlow.value = q
    }

    fun setCategoryFilter(catId: Long?) {
        categoryFilterFlow.value = catId
    }

    fun setStageFilter(stage: Int?) {
        stageFilterFlow.value = stage
    }

    fun addCategory(name: String, nameAr: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.addCategory(name, nameAr)
        }
    }

    fun saveMessage(message: PersonalMessageEntity) {
        viewModelScope.launch {
            repository.saveMessage(message)
        }
    }

    fun updateMessage(message: PersonalMessageEntity) {
        viewModelScope.launch {
            repository.updateMessage(message)
        }
    }

    fun deleteMessage(message: PersonalMessageEntity) {
        viewModelScope.launch {
            repository.deleteMessage(message)
        }
    }

    fun moveMessageOrder(message: PersonalMessageEntity, up: Boolean) {
        viewModelScope.launch {
            val all = uiState.value.messages.filter { it.categoryId == message.categoryId }
                .sortedBy { it.sortOrder }
            val index = all.indexOfFirst { it.id == message.id }
            if (index == -1) return@launch
            val swapIdx = if (up) index - 1 else index + 1
            if (swapIdx !in all.indices) return@launch
            val other = all[swapIdx]
            repository.updateMessage(message.copy(sortOrder = other.sortOrder))
            repository.updateMessage(other.copy(sortOrder = message.sortOrder))
        }
    }

    fun prepareTxtImportPreview(rawText: String) {
        val currentMsgs = uiState.value.messages
        txtPreviewFlow.value = BackupManager.parseTxtLibrary(rawText, currentMsgs)
    }

    fun clearTxtImportPreview() {
        txtPreviewFlow.value = emptyList()
    }

    fun confirmTxtImport(categoryId: Long, stage: Int, skipDuplicates: Boolean) {
        val lines = txtPreviewFlow.value.map { it.lineText }
        if (lines.isEmpty()) return
        viewModelScope.launch {
            val added = repository.importTxtMessages(lines, categoryId, stage, skipDuplicates)
            txtPreviewFlow.value = emptyList()
            statusBannerFlow.value = "Imported $added messages into library."
        }
    }

    fun saveCommitment(commitment: PersonalCommitmentEntity) {
        viewModelScope.launch {
            repository.saveCommitment(commitment)
            statusBannerFlow.value = "Personal commitment saved privately."
        }
    }

    fun saveJournalEntry(
        triggerCategory: String,
        note: String,
        madeConsciousPause: Boolean,
        confidenceRating: Int?
    ) {
        viewModelScope.launch {
            repository.saveJournalEntry(triggerCategory, note, madeConsciousPause, confidenceRating)
            statusBannerFlow.value = "Entry saved."
        }
    }

    fun deleteJournalEntry(entry: TriggerJournalEntryEntity) {
        viewModelScope.launch {
            repository.deleteJournalEntry(entry)
        }
    }

    fun saveAlternativeAction(action: AlternativeActionEntity) {
        viewModelScope.launch {
            repository.saveAlternativeAction(action)
        }
    }

    fun deleteAlternativeAction(action: AlternativeActionEntity) {
        viewModelScope.launch {
            repository.deleteAlternativeAction(action)
        }
    }

    // Appearance & Security Settings
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.preferencesManager.setThemeMode(mode) }
    }

    fun setHighContrast(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesManager.setHighContrast(enabled) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.preferencesManager.setLanguage(language) }
    }

    fun setRandomRotation(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesManager.setRandomRotation(enabled) }
    }

    fun setPin(pin: String) {
        viewModelScope.launch {
            val salt = CryptoManager.generateSaltBase64()
            val hash = CryptoManager.hashPin(pin, salt)
            repository.preferencesManager.setPinCredential(hash, salt)
            sessionUnlockedFlow.value = true
            statusBannerFlow.value = "App PIN enabled."
        }
    }

    fun verifyPin(pin: String): Boolean {
        val s = uiState.value.settings
        return CryptoManager.verifyPin(pin, s.pinSalt, s.pinHash)
    }

    fun removePin() {
        viewModelScope.launch {
            repository.preferencesManager.clearPinCredential()
            sessionUnlockedFlow.value = false
            statusBannerFlow.value = "App PIN removed."
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesManager.setBiometricEnabled(enabled) }
    }

    fun setEncryptBackupsByDefault(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesManager.setEncryptBackupsByDefault(enabled) }
    }

    // Backup & Restore
    suspend fun buildJsonBackupString(): String {
        val payload = repository.buildBackupPayload()
        repository.recordBackupMetadata("JSON", payload.dailyReports.size + payload.messages.size, false)
        return BackupManager.serializePayload(payload)
    }

    suspend fun buildEncryptedBackupString(passphrase: String): String {
        val payload = repository.buildBackupPayload()
        repository.recordBackupMetadata("ENCRYPTED_NBK", payload.dailyReports.size + payload.messages.size, true)
        return BackupManager.serializeEncrypted(payload, passphrase)
    }

    fun buildMessagesTxtExport(): String =
        BackupManager.exportMessagesToTxt(uiState.value.messages)

    fun inspectBackupContent(rawContent: String, passphrase: String? = null) {
        viewModelScope.launch {
            try {
                if (CryptoManager.isEncryptedBackup(rawContent) && passphrase.isNullOrBlank()) {
                    pendingEncryptedRawFlow.value = rawContent
                    return@launch
                }
                val preview = repository.previewBackup(rawContent, passphrase)
                pendingEncryptedRawFlow.value = null
                backupPreviewFlow.value = preview
            } catch (e: Exception) {
                statusBannerFlow.value = "Could not open backup: ${e.message ?: "Invalid file or passphrase"}"
            }
        }
    }

    fun dismissBackupPreview() {
        backupPreviewFlow.value = null
        pendingEncryptedRawFlow.value = null
    }

    fun confirmRestoreBackup(replaceExisting: Boolean) {
        val preview = backupPreviewFlow.value ?: return
        viewModelScope.launch {
            repository.restoreBackup(preview.payload, replaceExisting)
            backupPreviewFlow.value = null
            statusBannerFlow.value = if (replaceExisting) {
                "Backup restored (replaced existing records)."
            } else {
                "Backup merged cleanly without overwriting existing records."
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            repository.clearAllUserData()
            statusBannerFlow.value = "All personal data cleared cleanly."
        }
    }

    private data class BaseBundle(
        val settings: AppSettingsState,
        val categories: List<MessageCategoryEntity>,
        val messages: List<PersonalMessageEntity>,
        val commitment: PersonalCommitmentEntity,
        val journal: List<TriggerJournalEntryEntity>
    )
}
