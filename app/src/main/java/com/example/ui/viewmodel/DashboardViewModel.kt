package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.domain.CalendarDayState
import com.example.core.domain.IndependenceSummary
import com.example.core.domain.ScheduleEngine
import com.example.core.domain.StreakEngine
import com.example.data.local.*
import com.example.data.repository.NeverBackRepository
import com.example.system.PermissionHelper
import com.example.system.ProtectionHealthStatus
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime

enum class TodayStatusType {
    AWAITING_REPORT,
    COMMITMENT_CONFIRMED,
    COMMITMENT_NOT_MAINTAINED,
    DAY_ALREADY_REPORTED_UNSURE
}

data class TodayActivityMetrics(
    val detectedOpenings: Int = 0,
    val estimatedDurationSeconds: Long = 0L,
    val remindersDelivered: Int = 0,
    val leftAfterReminderCount: Int = 0
)

data class DayDetailSnapshot(
    val date: LocalDate,
    val report: DailyReportEntity?,
    val state: CalendarDayState,
    val usageEvents: List<AppUsageEventEntity>,
    val notifications: List<NotificationEventEntity>,
    val audits: List<DailyReportAuditEntity>
)

data class DashboardUiState(
    val today: LocalDate = LocalDate.now(),
    val streakRecord: StreakRecordEntity = StreakRecordEntity(),
    val todayStatus: TodayStatusType = TodayStatusType.AWAITING_REPORT,
    val todayReport: DailyReportEntity? = null,
    val todayActivity: TodayActivityMetrics = TodayActivityMetrics(),
    val healthStatus: ProtectionHealthStatus? = null,
    val reportsByDate: Map<String, DailyReportEntity> = emptyMap(),
    val dayStatesByDate: Map<String, CalendarDayState> = emptyMap(),
    val allReports: List<DailyReportEntity> = emptyList(),
    val allUsageEvents: List<AppUsageEventEntity> = emptyList(),
    val allNotifications: List<NotificationEventEntity> = emptyList(),
    val achievements: List<AchievementEntity> = emptyList(),
    val pointsTransactions: List<PointsTransactionEntity> = emptyList(),
    val pointsConfig: UserPreferencesEntity = UserPreferencesEntity(),
    val independenceSummary: IndependenceSummary? = null,
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedDayDetail: DayDetailSnapshot? = null
)

class DashboardViewModel(
    application: Application,
    private val repository: NeverBackRepository
) : AndroidViewModel(application) {

    private val selectedMonthFlow = MutableStateFlow(YearMonth.now())
    private val selectedDateFlow = MutableStateFlow<LocalDate?>(null)
    private val refreshTickFlow = MutableStateFlow(0L)

    private val coreDataFlow = combine(
        repository.streakRecordFlow,
        repository.allReportsFlow,
        repository.allUsageEventsFlow,
        repository.allNotificationsFlow,
        repository.achievementsFlow
    ) { streak, reports, usage, notifs, achievements ->
        CoreBundle(streak, reports, usage, notifs, achievements)
    }

    private val configAndToolsFlow = combine(
        repository.settingsFlow,
        repository.schedulePeriodsFlow,
        repository.selectedAppsFlow,
        repository.userPointsConfigFlow,
        combine(repository.independenceMetricFlow, repository.monitoringSessionFlow) { indMetric, monSession ->
            indMetric to monSession
        }
    ) { settings, periods, apps, pointsConfig, indAndSession ->
        ConfigBundle(settings, periods, apps, pointsConfig, indAndSession.first, indAndSession.second)
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        coreDataFlow,
        configAndToolsFlow,
        repository.pointsTransactionsFlow,
        selectedMonthFlow,
        refreshTickFlow
    ) { core, cfg, transactions, month, _ ->
        val today = LocalDate.now()
        val todayStr = today.toString()
        val reportsMap = core.reports.associateBy { it.localDate }
        val todayReport = reportsMap[todayStr]

        val todayStatus = when (todayReport?.status) {
            null -> TodayStatusType.AWAITING_REPORT
            CommitmentReportStatus.MAINTAINED -> TodayStatusType.COMMITMENT_CONFIRMED
            CommitmentReportStatus.NOT_MAINTAINED -> TodayStatusType.COMMITMENT_NOT_MAINTAINED
            CommitmentReportStatus.UNSURE_OR_SKIPPED -> TodayStatusType.DAY_ALREADY_REPORTED_UNSURE
        }

        val todayUsage = core.usage.filter { it.localDate == todayStr }
        val todayNotifs = core.notifs.filter { it.localDate == todayStr }
        val todayActivity = TodayActivityMetrics(
            detectedOpenings = todayUsage.size,
            estimatedDurationSeconds = todayUsage.sumOf { it.estimatedDurationSeconds },
            remindersDelivered = todayNotifs.size,
            leftAfterReminderCount = todayUsage.count { it.leftAfterReminder == true } +
                todayNotifs.count { it.userAction == "LEFT_APP" || it.userAction == "PAUSED" }
        )

        val usageDates = core.usage.map { it.localDate }.toSet()
        val dayStates = reportsMap.mapValues { (dateStr, rep) ->
            StreakEngine.resolveDayState(rep, usageDates.contains(dateStr))
        }

        val ctx = getApplication<Application>()
        val isActiveNow = ScheduleEngine.isProtectionActiveAt(
            cfg.periods,
            ZonedDateTime.now(),
            cfg.settings.protectionEnabled
        )
        val nowMillis = System.currentTimeMillis()
        val health = PermissionHelper.buildProtectionHealthStatus(
            context = ctx,
            protectionMasterEnabled = cfg.settings.protectionEnabled,
            hasEnabledSchedulePeriods = cfg.periods.any { it.isEnabled },
            hasSelectedApps = cfg.apps.any { it.isSelected },
            isCurrentlyInActiveWindow = isActiveNow,
            lastMonitoringEventMillis = cfg.settings.lastMonitoringEventMillis,
            lastNotificationMillis = cfg.settings.lastNotificationDeliveredMillis,
            lastRebootRecoveryMillis = cfg.settings.lastRebootRecoveryMillis,
            trackingState = cfg.monitoringSession?.trackingState ?: MonitoringTrackingState.UNKNOWN,
            lastMonitoringAttemptMillis = cfg.settings.lastMonitoringAttemptMillis,
            lastSuccessfulUsageQueryMillis = cfg.settings.lastSuccessfulUsageQueryMillis,
            lastSuccessfulEventProcessingMillis = cfg.settings.lastSuccessfulEventProcessingMillis,
            lastScheduleBoundaryMillis = cfg.settings.lastScheduleBoundaryMillis,
            lastHealthWorkerRunMillis = cfg.settings.lastHealthWorkerRunMillis,
            lastHealthWorkerSucceeded = cfg.settings.lastHealthWorkerSucceeded,
            repeatIntervalSeconds = cfg.settings.repeatIntervalSeconds,
            nowMillis = nowMillis
        )

        val indSummary = repository.computeIndependenceSummary(
            metric = cfg.indMetric,
            reports = core.reports,
            notifications = core.notifs,
            permissionsAvailable = health.usageAccessState == com.example.system.HealthCheckState.WORKING &&
                health.notificationState == com.example.system.HealthCheckState.WORKING
        )

        DashboardUiState(
            today = today,
            streakRecord = core.streak ?: StreakRecordEntity(),
            todayStatus = todayStatus,
            todayReport = todayReport,
            todayActivity = todayActivity,
            healthStatus = health,
            reportsByDate = reportsMap,
            dayStatesByDate = dayStates,
            allReports = core.reports,
            allUsageEvents = core.usage,
            allNotifications = core.notifs,
            achievements = core.achievements,
            pointsTransactions = transactions,
            pointsConfig = cfg.pointsConfig,
            independenceSummary = indSummary,
            selectedMonth = month,
            selectedDayDetail = null
        )
    }.combine(selectedDateFlow) { state, selectedDate ->
        if (selectedDate == null) state
        else {
            val dateStr = selectedDate.toString()
            val rep = state.reportsByDate[dateStr]
            val dayUsage = state.allUsageEvents.filter { it.localDate == dateStr }
            val dayNotifs = state.allNotifications.filter { it.localDate == dateStr }
            val dayState = StreakEngine.resolveDayState(rep, dayUsage.isNotEmpty())
            state.copy(
                selectedDayDetail = DayDetailSnapshot(
                    date = selectedDate,
                    report = rep,
                    state = dayState,
                    usageEvents = dayUsage,
                    notifications = dayNotifs,
                    audits = emptyList()
                )
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState()
    )

    val selectedDayAudits: StateFlow<List<DailyReportAuditEntity>> = selectedDateFlow
        .flatMapLatest { date ->
            if (date == null) flowOf(emptyList())
            else repository.observeAuditsForDate(date.toString())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun refreshSystemStatus() {
        refreshTickFlow.value = System.currentTimeMillis()
    }

    fun selectMonth(month: YearMonth) {
        selectedMonthFlow.value = month
    }

    fun previousMonth() {
        selectedMonthFlow.value = selectedMonthFlow.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonthFlow.value = selectedMonthFlow.value.plusMonths(1)
    }

    fun resetToCurrentMonth() {
        selectedMonthFlow.value = YearMonth.now()
    }

    fun openDayDetail(date: LocalDate?) {
        selectedDateFlow.value = date
    }

    fun submitDailyReport(date: LocalDate, status: CommitmentReportStatus, note: String) {
        viewModelScope.launch {
            repository.submitDailyReport(
                localDate = date.toString(),
                status = status,
                note = note.trim()
            )
        }
    }

    fun updatePointsConfiguration(
        confirmedDayPoints: Int,
        amberBonusPoints: Int,
        lapseDayPoints: Int,
        unreportedDayPoints: Int
    ) {
        viewModelScope.launch {
            repository.updatePointsConfiguration(
                confirmedDayPoints = confirmedDayPoints,
                amberBonusPoints = amberBonusPoints,
                lapseDayPoints = lapseDayPoints,
                unreportedDayPoints = unreportedDayPoints
            )
        }
    }

    fun addFutureMilestone(days: Int, title: String, description: String) {
        viewModelScope.launch {
            repository.addFutureMilestone(days, title, description)
        }
    }

    fun logDecisionBeforeReminder() {
        viewModelScope.launch {
            repository.logDecisionBeforeReminder()
        }
    }

    fun updateConfidenceRating(rating: Int) {
        viewModelScope.launch {
            repository.updateConfidenceRating(rating)
        }
    }

    fun setIndependenceStage(stage: IndependenceStage, reducedFrequencyOptIn: Boolean) {
        viewModelScope.launch {
            repository.setIndependenceStage(stage, reducedFrequencyOptIn)
        }
    }

    private data class CoreBundle(
        val streak: StreakRecordEntity?,
        val reports: List<DailyReportEntity>,
        val usage: List<AppUsageEventEntity>,
        val notifs: List<NotificationEventEntity>,
        val achievements: List<AchievementEntity>
    )

    private data class ConfigBundle(
        val settings: AppSettingsState,
        val periods: List<SchedulePeriodEntity>,
        val apps: List<SelectedApplicationEntity>,
        val pointsConfig: UserPreferencesEntity,
        val indMetric: IndependenceMetricEntity?,
        val monitoringSession: MonitoringSessionStateEntity?
    )
}
