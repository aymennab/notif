package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.domain.ScheduleEngine
import com.example.data.local.AppSettingsState
import com.example.data.local.MonitoringSessionStateEntity
import com.example.data.local.MonitoringTrackingState
import com.example.data.local.SchedulePeriodEntity
import com.example.data.local.SelectedApplicationEntity
import com.example.data.local.SoundMode
import com.example.data.local.VibrationPreset
import com.example.data.repository.NeverBackRepository
import com.example.system.AudioAlertPlayer
import com.example.system.InstalledAppInfo
import com.example.system.PermissionHelper
import com.example.system.ProtectionHealthStatus
import com.example.system.ProtectionScheduler
import com.example.system.UsageMonitorEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class ProtectionUiState(
    val settings: AppSettingsState = AppSettingsState(),
    val periods: List<SchedulePeriodEntity> = emptyList(),
    val weeklyPreviewGrid: List<List<Boolean>> = List(7) { List(24) { false } },
    val isCurrentlyInActiveWindow: Boolean = false,
    val selectedApps: List<SelectedApplicationEntity> = emptyList(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val appSearchQuery: String = "",
    val appFilterSelectedOnly: Boolean = false,
    val monitoringSession: MonitoringSessionStateEntity? = null,
    val healthStatus: ProtectionHealthStatus? = null
)

class ProtectionViewModel(
    application: Application,
    private val repository: NeverBackRepository
) : AndroidViewModel(application) {

    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(false)
    private val appSearchFlow = MutableStateFlow("")
    private val appFilterSelectedFlow = MutableStateFlow(false)
    private val healthRefreshTick = MutableStateFlow(0L)

    init {
        loadInstalledApps()
    }

    val uiState: StateFlow<ProtectionUiState> = combine(
        repository.settingsFlow,
        repository.schedulePeriodsFlow,
        repository.selectedAppsFlow,
        repository.monitoringSessionFlow,
        combine(installedAppsFlow, isLoadingAppsFlow) { installed, loading -> installed to loading }
    ) { settings, periods, selected, monSession, installedAndLoading ->
        val (installed, loading) = installedAndLoading
        val grid = ScheduleEngine.buildWeeklyPreviewGrid(periods)
        val activeNow = ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.now(), settings.protectionEnabled)
        val ctx = getApplication<Application>()
        val health = PermissionHelper.buildProtectionHealthStatus(
            context = ctx,
            protectionMasterEnabled = settings.protectionEnabled,
            hasEnabledSchedulePeriods = periods.any { it.isEnabled },
            hasSelectedApps = selected.any { it.isSelected },
            isCurrentlyInActiveWindow = activeNow,
            lastMonitoringEventMillis = settings.lastMonitoringEventMillis,
            lastNotificationMillis = settings.lastNotificationDeliveredMillis,
            lastRebootRecoveryMillis = settings.lastRebootRecoveryMillis,
            trackingState = monSession?.trackingState ?: MonitoringTrackingState.UNKNOWN,
            lastMonitoringAttemptMillis = settings.lastMonitoringAttemptMillis,
            lastSuccessfulUsageQueryMillis = settings.lastSuccessfulUsageQueryMillis,
            lastSuccessfulEventProcessingMillis = settings.lastSuccessfulEventProcessingMillis,
            lastScheduleBoundaryMillis = settings.lastScheduleBoundaryMillis,
            lastHealthWorkerRunMillis = settings.lastHealthWorkerRunMillis,
            lastHealthWorkerSucceeded = settings.lastHealthWorkerSucceeded,
            repeatIntervalSeconds = settings.repeatIntervalSeconds,
            nowMillis = System.currentTimeMillis()
        )
        ProtectionUiState(
            settings = settings,
            periods = periods,
            weeklyPreviewGrid = grid,
            isCurrentlyInActiveWindow = activeNow,
            selectedApps = selected,
            installedApps = installed,
            isLoadingApps = loading,
            monitoringSession = monSession,
            healthStatus = health
        )
    }.combine(appSearchFlow) { state, query ->
        state.copy(appSearchQuery = query)
    }.combine(appFilterSelectedFlow) { state, filterOnly ->
        state.copy(appFilterSelectedOnly = filterOnly)
    }.combine(healthRefreshTick) { state, _ ->
        val ctx = getApplication<Application>()
        val activeNow = ScheduleEngine.isProtectionActiveAt(
            state.periods,
            ZonedDateTime.now(),
            state.settings.protectionEnabled
        )
        state.copy(
            isCurrentlyInActiveWindow = activeNow,
            healthStatus = PermissionHelper.buildProtectionHealthStatus(
                context = ctx,
                protectionMasterEnabled = state.settings.protectionEnabled,
                hasEnabledSchedulePeriods = state.periods.any { it.isEnabled },
                hasSelectedApps = state.selectedApps.any { it.isSelected },
                isCurrentlyInActiveWindow = activeNow,
                lastMonitoringEventMillis = state.settings.lastMonitoringEventMillis,
                lastNotificationMillis = state.settings.lastNotificationDeliveredMillis,
                lastRebootRecoveryMillis = state.settings.lastRebootRecoveryMillis,
                trackingState = state.monitoringSession?.trackingState ?: MonitoringTrackingState.UNKNOWN,
                lastMonitoringAttemptMillis = state.settings.lastMonitoringAttemptMillis,
                lastSuccessfulUsageQueryMillis = state.settings.lastSuccessfulUsageQueryMillis,
                lastSuccessfulEventProcessingMillis = state.settings.lastSuccessfulEventProcessingMillis,
                lastScheduleBoundaryMillis = state.settings.lastScheduleBoundaryMillis,
                lastHealthWorkerRunMillis = state.settings.lastHealthWorkerRunMillis,
                lastHealthWorkerSucceeded = state.settings.lastHealthWorkerSucceeded,
                repeatIntervalSeconds = state.settings.repeatIntervalSeconds,
                nowMillis = System.currentTimeMillis()
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProtectionUiState()
    )

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            isLoadingAppsFlow.value = true
            val list = PermissionHelper.listInstalledLaunchableApps(getApplication())
            installedAppsFlow.value = list
            isLoadingAppsFlow.value = false
        }
    }

    fun refreshHealth() {
        healthRefreshTick.value = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            UsageMonitorEngine.evaluateAndIntervene(getApplication(), repository)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun setSearchQuery(query: String) {
        appSearchFlow.value = query
    }

    fun setFilterSelectedOnly(selectedOnly: Boolean) {
        appFilterSelectedFlow.value = selectedOnly
    }

    fun toggleAppSelection(packageName: String, appLabel: String, selected: Boolean) {
        viewModelScope.launch {
            repository.toggleSelectedApp(packageName, appLabel, selected)
            UsageMonitorEngine.evaluateAndIntervene(getApplication(), repository)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun saveSchedulePeriod(period: SchedulePeriodEntity) {
        viewModelScope.launch {
            repository.savePeriod(period)
            UsageMonitorEngine.evaluateAndIntervene(getApplication(), repository)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun deleteSchedulePeriod(period: SchedulePeriodEntity) {
        viewModelScope.launch {
            repository.deletePeriod(period)
            UsageMonitorEngine.evaluateAndIntervene(getApplication(), repository)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun setProtectionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesManager.setProtectionEnabled(enabled)
            UsageMonitorEngine.evaluateAndIntervene(getApplication(), repository)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun setSoundSettings(mode: SoundMode, sameLevel: Int, finalAlertEnabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesManager.setSoundSettings(mode, sameLevel, finalAlertEnabled)
        }
    }

    fun setVibrationPreset(preset: VibrationPreset) {
        viewModelScope.launch {
            repository.preferencesManager.setVibrationPreset(preset)
        }
    }

    fun setRepeatIntervalSeconds(seconds: Int) {
        viewModelScope.launch {
            repository.preferencesManager.setRepeatIntervalSeconds(seconds)
            ProtectionScheduler.syncAllSchedules(getApplication())
        }
    }

    fun setNotificationPrivacy(hideContent: Boolean) {
        viewModelScope.launch {
            repository.preferencesManager.setNotificationPrivacy(hideContent)
        }
    }

    fun setCustomNotificationCopy(title: String, body: String) {
        viewModelScope.launch {
            repository.preferencesManager.setCustomNotificationCopy(title, body)
        }
    }

    fun setQuietHours(enabled: Boolean, startMinute: Int, endMinute: Int) {
        viewModelScope.launch {
            repository.preferencesManager.setQuietHours(enabled, startMinute, endMinute)
        }
    }

    fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            repository.preferencesManager.setDailyReminder(enabled, hour, minute)
            ProtectionScheduler.scheduleDailyReportAlarm(getApplication(), enabled, hour, minute)
        }
    }

    fun previewSoundLevel(level: Int) {
        AudioAlertPlayer.playSoundLevel(getApplication(), level, ignoreSilentCheckForExplicitPreview = true)
    }

    fun previewVibration(preset: VibrationPreset) {
        AudioAlertPlayer.triggerVibration(getApplication(), preset)
    }
}
