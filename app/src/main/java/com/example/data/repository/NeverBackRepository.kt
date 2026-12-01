package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.domain.CalendarDayState
import com.example.core.domain.IndependenceEngine
import com.example.core.domain.IndependenceSummary
import com.example.core.domain.MessageRotationEngine
import com.example.core.domain.ScheduleEngine
import com.example.core.domain.SelectedInterventionMessage
import com.example.core.domain.StreakEngine
import com.example.core.domain.UsageProcessingResult
import com.example.data.backup.*
import com.example.data.local.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class NeverBackRepository(
    private val db: NeverBackDatabase,
    val preferencesManager: PreferencesManager
) {
    private val prefsDao = db.userPreferencesDao()
    private val scheduleDao = db.scheduleDao()
    private val selectedAppDao = db.selectedAppDao()
    private val usageNotifDao = db.usageAndNotificationDao()
    private val messageDao = db.messageLibraryDao()
    private val commitReportDao = db.commitmentAndReportDao()
    private val streakDao = db.streakAndAchievementDao()
    private val toolsDao = db.selfControlToolsDao()
    private val monitoringSessionDao = db.monitoringSessionDao()

    val settingsFlow: Flow<AppSettingsState> = preferencesManager.settingsFlow
    val userPointsConfigFlow: Flow<UserPreferencesEntity> =
        prefsDao.observePreferences().combine(settingsFlow) { entity, _ ->
            entity ?: UserPreferencesEntity()
        }

    val schedulePeriodsFlow: Flow<List<SchedulePeriodEntity>> = scheduleDao.observePeriods()
    val selectedAppsFlow: Flow<List<SelectedApplicationEntity>> = selectedAppDao.observeAll()
    val allReportsFlow: Flow<List<DailyReportEntity>> = commitReportDao.observeAllReports()
    val allUsageEventsFlow: Flow<List<AppUsageEventEntity>> = usageNotifDao.observeAllUsageEvents()
    val allNotificationsFlow: Flow<List<NotificationEventEntity>> = usageNotifDao.observeAllNotifications()
    val commitmentFlow: Flow<PersonalCommitmentEntity?> = commitReportDao.observeCommitment()
    val streakRecordFlow: Flow<StreakRecordEntity?> = streakDao.observeStreakRecord()
    val achievementsFlow: Flow<List<AchievementEntity>> = streakDao.observeAchievements()
    val pointsTransactionsFlow: Flow<List<PointsTransactionEntity>> = streakDao.observePointsTransactions()
    val categoriesFlow: Flow<List<MessageCategoryEntity>> = messageDao.observeCategories()
    val allMessagesFlow: Flow<List<PersonalMessageEntity>> = messageDao.observeAllMessages()
    val journalEntriesFlow: Flow<List<TriggerJournalEntryEntity>> = toolsDao.observeJournalEntries()
    val alternativeActionsFlow: Flow<List<AlternativeActionEntity>> = toolsDao.observeAlternativeActions()
    val independenceMetricFlow: Flow<IndependenceMetricEntity?> = toolsDao.observeIndependenceMetric()
    val monitoringSessionFlow: Flow<MonitoringSessionStateEntity?> = monitoringSessionDao.observeState()

    fun observeReportForDate(localDate: String): Flow<DailyReportEntity?> =
        commitReportDao.observeReportForDate(localDate)

    suspend fun getReportForDate(localDate: String): DailyReportEntity? =
        commitReportDao.getReportForDate(localDate)

    fun observeUsageForDate(localDate: String): Flow<List<AppUsageEventEntity>> =
        usageNotifDao.observeUsageForDate(localDate)

    fun observeNotificationsForDate(localDate: String): Flow<List<NotificationEventEntity>> =
        usageNotifDao.observeNotificationsForDate(localDate)

    fun observeAuditsForDate(localDate: String): Flow<List<DailyReportAuditEntity>> =
        commitReportDao.observeAuditsForDate(localDate)

    /**
     * Submits or updates a daily report for [localDate] (`yyyy-MM-dd`).
     * Automatically logs an audit entry when editing an existing report and recalculates streaks/points/achievements.
     */
    suspend fun submitDailyReport(
        localDate: String,
        status: CommitmentReportStatus,
        note: String,
        todayDate: String = LocalDate.now().toString()
    ) {
        db.withTransaction {
            val existing = commitReportDao.getReportForDate(localDate)
            val hasUsage = usageNotifDao.hasUsageOnDate(localDate)
            val now = System.currentTimeMillis()
            val zoneId = ZoneId.systemDefault().id

            if (existing != null) {
                commitReportDao.insertAudit(
                    DailyReportAuditEntity(
                        localDate = localDate,
                        previousStatus = existing.status,
                        newStatus = status,
                        previousNote = existing.note,
                        newNote = note,
                        changedAtMillis = now
                    )
                )
                commitReportDao.upsertReport(
                    existing.copy(
                        status = status,
                        hadSelectedAppActivity = existing.hadSelectedAppActivity || hasUsage,
                        note = note,
                        timeZoneId = zoneId,
                        isEdited = true,
                        updatedAtMillis = now
                    )
                )
            } else {
                val isLate = localDate < todayDate
                commitReportDao.upsertReport(
                    DailyReportEntity(
                        localDate = localDate,
                        status = status,
                        hadSelectedAppActivity = hasUsage,
                        note = note,
                        timeZoneId = zoneId,
                        isLateReport = isLate,
                        isEdited = false,
                        reportedAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            }

            recalculateStreaksAndAchievementsInternal()
        }
    }

    suspend fun recalculateStreaksAndAchievements() {
        db.withTransaction {
            recalculateStreaksAndAchievementsInternal()
        }
    }

    private suspend fun recalculateStreaksAndAchievementsInternal() {
        val reports = commitReportDao.getAllReports()
        val usageDates = usageNotifDao.getAllUsageEvents().map { it.localDate }.toSet()
        val pointsPrefs = prefsDao.getPreferences() ?: UserPreferencesEntity()
        val achievements = streakDao.getAchievements()
        val existingRecord = streakDao.getStreakRecord()

        val result = StreakEngine.evaluate(
            reports = reports,
            datesWithSelectedAppUsage = usageDates,
            preferences = pointsPrefs,
            existingAchievements = achievements
        )

        // Ensure historical bestStreak is never reduced when recalculating
        val preservedBest = maxOf(result.streakRecord.bestStreak, existingRecord?.bestStreak ?: 0)
        streakDao.upsertStreakRecord(result.streakRecord.copy(bestStreak = preservedBest))

        streakDao.clearPointsTransactions()
        result.transactions.forEach { streakDao.insertPointsTransaction(it) }

        val now = System.currentTimeMillis()
        achievements.forEach { ach ->
            if (!ach.isUnlocked && preservedBest >= ach.milestoneDays) {
                streakDao.upsertAchievement(ach.copy(isUnlocked = true, unlockedAtMillis = now))
            }
        }
    }

    suspend fun updatePointsConfiguration(
        confirmedDayPoints: Int,
        amberBonusPoints: Int,
        lapseDayPoints: Int,
        unreportedDayPoints: Int
    ) {
        db.withTransaction {
            prefsDao.upsert(
                UserPreferencesEntity(
                    id = 1,
                    confirmedDayPoints = confirmedDayPoints.coerceAtLeast(0),
                    amberDayBonusPoints = amberBonusPoints.coerceAtLeast(0),
                    lapseDayPoints = lapseDayPoints.coerceAtLeast(0),
                    unreportedDayPoints = unreportedDayPoints.coerceAtLeast(0),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            recalculateStreaksAndAchievementsInternal()
        }
    }

    suspend fun addFutureMilestone(days: Int, title: String, description: String) {
        if (days <= 0 || title.isBlank()) return
        val existing = streakDao.getAchievements().any { it.milestoneDays == days }
        if (existing) return
        val currentBest = streakDao.getStreakRecord()?.bestStreak ?: 0
        val unlocked = currentBest >= days
        streakDao.upsertAchievement(
            AchievementEntity(
                title = title.trim(),
                titleAr = title.trim(),
                description = description.ifBlank { "Reach $days confirmed commitment days." },
                descriptionAr = description.ifBlank { "الوصول إلى $days يوماً مؤكداً من الالتزام." },
                milestoneDays = days,
                isUnlocked = unlocked,
                unlockedAtMillis = if (unlocked) System.currentTimeMillis() else null,
                isCustomFutureMilestone = true
            )
        )
    }

    // Schedule management
    suspend fun savePeriod(period: SchedulePeriodEntity) {
        if (period.id == 0L) {
            scheduleDao.insertPeriod(period.copy(scheduleId = 1L))
        } else {
            scheduleDao.updatePeriod(period)
        }
    }

    suspend fun deletePeriod(period: SchedulePeriodEntity) {
        scheduleDao.deletePeriod(period)
    }

    suspend fun getAllPeriods(): List<SchedulePeriodEntity> = scheduleDao.getAllPeriods()

    suspend fun isProtectionActiveNow(now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val settings = preferencesManager.getSnapshot()
        val periods = scheduleDao.getAllPeriods()
        return ScheduleEngine.isProtectionActiveAt(periods, now, settings.protectionEnabled)
    }

    // Selected apps
    suspend fun toggleSelectedApp(packageName: String, appLabel: String, selected: Boolean) {
        if (selected) {
            selectedAppDao.upsert(SelectedApplicationEntity(packageName = packageName, appLabel = appLabel, isSelected = true))
        } else {
            selectedAppDao.deleteByPackage(packageName)
        }
    }

    suspend fun getSelectedApps(): List<SelectedApplicationEntity> = selectedAppDao.getSelectedApps()

    // Monitoring state & usage/notification telemetry
    suspend fun getMonitoringSessionState(): MonitoringSessionStateEntity =
        monitoringSessionDao.getState() ?: MonitoringSessionStateEntity()

    suspend fun applyMonitoringResult(
        result: UsageProcessingResult,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        var resolvedActiveUsageId: Long? = result.activeSession?.existingUsageEventId
        var newMonitoringTimestamp: Long? = null

        db.withTransaction {
            var shouldRecalculate = false

            for (closed in result.closedSessions) {
                val existing = closed.usageEventId?.let { usageNotifDao.getUsageEventById(it) }
                    ?: usageNotifDao.findByPkgAndTime(closed.packageName, closed.openedAtMillis)
                if (existing != null) {
                    usageNotifDao.updateUsageEvent(
                        existing.copy(
                            exitedAtMillis = closed.exitedAtMillis,
                            estimatedDurationSeconds = closed.estimatedDurationSeconds,
                            isEstimated = true,
                            leftAfterReminder = closed.leftAfterReminder || (existing.leftAfterReminder == true),
                            reminderDisplayed = closed.reminderDisplayed || existing.reminderDisplayed,
                            reminderStage = maxOf(existing.reminderStage, closed.reminderStage)
                        )
                    )
                } else {
                    val closedLocalDate = Instant.ofEpochMilli(closed.openedAtMillis)
                        .atZone(zoneId).toLocalDate().toString()
                    usageNotifDao.insertUsageEvent(
                        AppUsageEventEntity(
                            packageName = closed.packageName,
                            appLabel = closed.appLabel,
                            localDate = closedLocalDate,
                            openedAtMillis = closed.openedAtMillis,
                            exitedAtMillis = closed.exitedAtMillis,
                            estimatedDurationSeconds = closed.estimatedDurationSeconds,
                            isEstimated = true,
                            reminderDisplayed = closed.reminderDisplayed,
                            reminderStage = closed.reminderStage,
                            leftAfterReminder = closed.leftAfterReminder,
                            returnedToApp = closed.returnedToApp
                        )
                    )
                    val report = commitReportDao.getReportForDate(closedLocalDate)
                    if (report != null && !report.hadSelectedAppActivity) {
                        commitReportDao.upsertReport(report.copy(hadSelectedAppActivity = true))
                        shouldRecalculate = true
                    }
                    newMonitoringTimestamp = maxOf(newMonitoringTimestamp ?: 0L, closed.openedAtMillis)
                }
            }

            val active = result.activeSession
            if (active != null) {
                val existing = active.existingUsageEventId?.let { usageNotifDao.getUsageEventById(it) }
                    ?: usageNotifDao.findByPkgAndTime(active.packageName, active.openedAtMillis)
                if (existing == null) {
                    val activeLocalDate = Instant.ofEpochMilli(active.openedAtMillis)
                        .atZone(zoneId).toLocalDate().toString()
                    resolvedActiveUsageId = usageNotifDao.insertUsageEvent(
                        AppUsageEventEntity(
                            packageName = active.packageName,
                            appLabel = active.appLabel,
                            localDate = activeLocalDate,
                            openedAtMillis = active.openedAtMillis,
                            estimatedDurationSeconds = active.estimatedDurationSeconds,
                            isEstimated = true,
                            reminderDisplayed = false,
                            reminderStage = 0,
                            returnedToApp = active.returnedToApp
                        )
                    )
                    val report = commitReportDao.getReportForDate(activeLocalDate)
                    if (report != null && !report.hadSelectedAppActivity) {
                        commitReportDao.upsertReport(report.copy(hadSelectedAppActivity = true))
                        shouldRecalculate = true
                    }
                    newMonitoringTimestamp = maxOf(newMonitoringTimestamp ?: 0L, active.openedAtMillis)
                } else {
                    resolvedActiveUsageId = existing.id
                    usageNotifDao.updateUsageEvent(
                        existing.copy(
                            estimatedDurationSeconds = active.estimatedDurationSeconds
                        )
                    )
                }
            }

            if (shouldRecalculate) {
                recalculateStreaksAndAchievementsInternal()
            }

            monitoringSessionDao.upsertState(
                result.nextState.copy(activeUsageEventId = resolvedActiveUsageId)
            )
        }

        newMonitoringTimestamp?.let { preferencesManager.recordMonitoringEvent(it) }
        return resolvedActiveUsageId
    }

    suspend fun recordNotificationRequested(
        event: NotificationEventEntity,
        sessionId: String,
        nextStage: Int,
        requestedAtMillis: Long,
        activeUsageEventId: Long?
    ): Long {
        val notifId = db.withTransaction {
            val id = usageNotifDao.insertNotificationEvent(event.copy(sessionId = sessionId))
            if (activeUsageEventId != null) {
                usageNotifDao.getUsageEventById(activeUsageEventId)?.let { usage ->
                    usageNotifDao.updateUsageEvent(
                        usage.copy(
                            reminderDisplayed = true,
                            reminderStage = maxOf(usage.reminderStage, nextStage)
                        )
                    )
                }
            }
            val currentState = monitoringSessionDao.getState()
            if (currentState != null && currentState.sessionId == sessionId) {
                monitoringSessionDao.upsertState(
                    currentState.copy(
                        currentStage = nextStage,
                        lastReminderMillis = requestedAtMillis,
                        updatedAtMillis = requestedAtMillis
                    )
                )
            }
            id
        }
        preferencesManager.recordNotificationDelivered(requestedAtMillis)
        return notifId
    }

    suspend fun recordAppUsageEvent(event: AppUsageEventEntity): Long {
        val id = db.withTransaction {
            val insertedId = usageNotifDao.insertUsageEvent(event)
            // Telemetry flag updates Amber visual state only; never changes user commitment status
            val report = commitReportDao.getReportForDate(event.localDate)
            if (report != null && !report.hadSelectedAppActivity) {
                commitReportDao.upsertReport(report.copy(hadSelectedAppActivity = true))
                recalculateStreaksAndAchievementsInternal()
            }
            insertedId
        }
        preferencesManager.recordMonitoringEvent(event.openedAtMillis)
        return id
    }

    suspend fun updateAppUsageEvent(event: AppUsageEventEntity) {
        usageNotifDao.updateUsageEvent(event)
    }

    suspend fun findUsageEvent(packageName: String, openedAtMillis: Long): AppUsageEventEntity? =
        usageNotifDao.findByPkgAndTime(packageName, openedAtMillis)

    suspend fun recordNotificationEvent(event: NotificationEventEntity): Long {
        val id = usageNotifDao.insertNotificationEvent(event)
        preferencesManager.recordNotificationDelivered(event.deliveredAtMillis)
        return id
    }

    suspend fun markNotificationAction(
        notificationId: Long,
        action: String,
        sessionId: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        db.withTransaction {
            val existingNotif = usageNotifDao.getNotificationEventById(notificationId) ?: return@withTransaction
            val wasUnacted = existingNotif.userAction == null
            usageNotifDao.updateNotificationAction(notificationId, action)

            if (wasUnacted && (action == "LEFT_APP" || action == "PAUSED")) {
                val currentMetric = toolsDao.getIndependenceMetric() ?: IndependenceMetricEntity()
                toolsDao.upsertIndependenceMetric(
                    currentMetric.copy(
                        decisionsAfterReminderCount = currentMetric.decisionsAfterReminderCount + 1,
                        updatedAtMillis = nowMillis
                    )
                )
            }

            if (action == "LEFT_APP") {
                val state = monitoringSessionDao.getState()
                val matchesActiveSession = state != null &&
                    state.sessionId != null &&
                    (sessionId == null || state.sessionId == sessionId)
                if (matchesActiveSession && state != null) {
                    val activeUsage = state.activeUsageEventId?.let { usageNotifDao.getUsageEventById(it) }
                    if (activeUsage != null) {
                        val exitTs = maxOf(activeUsage.openedAtMillis + 1000L, nowMillis)
                        val estSec = ((exitTs - activeUsage.openedAtMillis) / 1000L).coerceAtLeast(1L)
                        usageNotifDao.updateUsageEvent(
                            activeUsage.copy(
                                exitedAtMillis = exitTs,
                                estimatedDurationSeconds = estSec,
                                isEstimated = true,
                                leftAfterReminder = true
                            )
                        )
                    }
                    monitoringSessionDao.upsertState(
                        state.copy(
                            trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
                            activePackageName = null,
                            activeAppLabel = null,
                            activeClassName = null,
                            sessionId = null,
                            sessionStartMillis = 0L,
                            activeUsageEventId = null,
                            currentStage = 0,
                            lastReminderMillis = 0L,
                            lastExitedPackageName = state.activePackageName,
                            lastExitedAtMillis = nowMillis,
                            updatedAtMillis = nowMillis
                        )
                    )
                }
            }
        }
    }

    suspend fun selectInterventionMessage(stage: Int): SelectedInterventionMessage {
        val settings = preferencesManager.getSnapshot()
        val messages = messageDao.getEnabledMessages()
        val commitment = commitReportDao.getCommitment()
        val selected = MessageRotationEngine.selectMessage(
            stage = stage,
            allEnabledMessages = messages,
            commitment = commitment,
            useRandomSelection = settings.useRandomMessageRotation,
            customTitleOverride = settings.customNotificationTitle,
            customBodyOverride = settings.customNotificationText,
            hideSensitiveContent = settings.notificationPrivacyHideContent,
            finalStrongAlertEnabled = settings.finalStrongAlertEnabled
        )
        selected.messageId?.let { id ->
            messageDao.markShown(id, System.currentTimeMillis())
        }
        return selected
    }

    // Commitment
    suspend fun saveCommitment(commitment: PersonalCommitmentEntity) {
        commitReportDao.upsertCommitment(commitment.copy(id = 1, updatedAtMillis = System.currentTimeMillis()))
    }

    // Message library
    suspend fun addCategory(name: String, nameAr: String): Long =
        messageDao.insertCategory(
            MessageCategoryEntity(
                name = name.trim(),
                nameAr = nameAr.ifBlank { name.trim() },
                type = MessageCategoryType.CUSTOM,
                isSystem = false,
                sortOrder = 99
            )
        )

    suspend fun saveMessage(message: PersonalMessageEntity): Long =
        messageDao.insertMessage(message)

    suspend fun updateMessage(message: PersonalMessageEntity) =
        messageDao.updateMessage(message)

    suspend fun deleteMessage(message: PersonalMessageEntity) =
        messageDao.deleteMessage(message)

    suspend fun importTxtMessages(lines: List<String>, categoryId: Long, stage: Int, skipDuplicates: Boolean): Int {
        val existing = messageDao.getAllMessages().map { it.content.trim().lowercase() }.toMutableSet()
        var added = 0
        lines.forEachIndexed { idx, line ->
            val clean = line.trim()
            if (clean.isNotEmpty()) {
                val key = clean.lowercase()
                if (!skipDuplicates || existing.add(key)) {
                    messageDao.insertMessage(
                        PersonalMessageEntity(
                            categoryId = categoryId,
                            stage = stage.coerceIn(1, 5),
                            title = "Imported Note",
                            content = clean,
                            priority = 2,
                            sortOrder = idx + 10
                        )
                    )
                    added++
                }
            }
        }
        return added
    }

    // Self-control tools
    suspend fun saveJournalEntry(
        triggerCategory: String,
        note: String,
        madeConsciousPause: Boolean,
        confidenceRating: Int?
    ) {
        val today = LocalDate.now().toString()
        toolsDao.insertJournalEntry(
            TriggerJournalEntryEntity(
                localDate = today,
                triggerCategory = triggerCategory,
                note = note.trim(),
                madeConsciousPause = madeConsciousPause,
                confidenceRating = confidenceRating
            )
        )
        if (madeConsciousPause) {
            val metric = toolsDao.getIndependenceMetric() ?: IndependenceMetricEntity()
            toolsDao.upsertIndependenceMetric(
                metric.copy(
                    unpromptedPauseCount = metric.unpromptedPauseCount + 1,
                    latestConfidenceRating = confidenceRating ?: metric.latestConfidenceRating,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun deleteJournalEntry(entry: TriggerJournalEntryEntity) =
        toolsDao.deleteJournalEntry(entry)

    suspend fun saveAlternativeAction(action: AlternativeActionEntity) {
        if (action.id == 0L) {
            toolsDao.insertAlternativeAction(action)
        } else {
            toolsDao.updateAlternativeAction(action)
        }
    }

    suspend fun deleteAlternativeAction(action: AlternativeActionEntity) =
        toolsDao.deleteAlternativeAction(action)

    // Independence Engine
    suspend fun logDecisionBeforeReminder() {
        val metric = toolsDao.getIndependenceMetric() ?: IndependenceMetricEntity()
        toolsDao.upsertIndependenceMetric(
            metric.copy(
                decisionsBeforeReminderCount = metric.decisionsBeforeReminderCount + 1,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateConfidenceRating(rating: Int) {
        val metric = toolsDao.getIndependenceMetric() ?: IndependenceMetricEntity()
        toolsDao.upsertIndependenceMetric(
            metric.copy(
                latestConfidenceRating = rating.coerceIn(1, 5),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun setIndependenceStage(stage: IndependenceStage, reducedFrequencyOptIn: Boolean) {
        val metric = toolsDao.getIndependenceMetric() ?: IndependenceMetricEntity()
        toolsDao.upsertIndependenceMetric(
            metric.copy(
                currentStage = stage,
                reducedFrequencyOptIn = reducedFrequencyOptIn,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        if (!reducedFrequencyOptIn) {
            // Restore standard 1-minute intervention cadence if user turns off reduction
            preferencesManager.setRepeatIntervalSeconds(60)
        }
    }

    fun computeIndependenceSummary(
        metric: IndependenceMetricEntity?,
        reports: List<DailyReportEntity>,
        notifications: List<NotificationEventEntity>,
        permissionsAvailable: Boolean
    ): IndependenceSummary = IndependenceEngine.computeSummary(
        metric = metric ?: IndependenceMetricEntity(),
        reports = reports,
        notifications = notifications,
        permissionsAvailable = permissionsAvailable
    )

    // Backup & Restore
    suspend fun buildBackupPayload(): NeverBackBackupPayload {
        val prefs = prefsDao.getPreferences() ?: UserPreferencesEntity()
        val periods = scheduleDao.getAllPeriods()
        val apps = selectedAppDao.getSelectedApps()
        val cats = messageDao.getCategories()
        val catById = cats.associateBy { it.id }
        val msgs = messageDao.getAllMessages()
        val commitment = commitReportDao.getCommitment()
        val reports = commitReportDao.getAllReports()
        val achs = streakDao.getAchievements()
        val journal = toolsDao.getAllJournalEntries()
        val actions = toolsDao.getAllAlternativeActions()
        val bestStreak = streakDao.getStreakRecord()?.bestStreak ?: 0

        return NeverBackBackupPayload(
            pointsConfig = BackupPointsConfigDto(
                confirmedDayPoints = prefs.confirmedDayPoints,
                amberDayBonusPoints = prefs.amberDayBonusPoints,
                lapseDayPoints = prefs.lapseDayPoints,
                unreportedDayPoints = prefs.unreportedDayPoints
            ),
            schedulePeriods = periods.map {
                BackupSchedulePeriodDto(it.label, it.startMinuteOfDay, it.endMinuteOfDay, it.daysOfWeekMask, it.isEnabled)
            },
            selectedApps = apps.map { BackupSelectedAppDto(it.packageName, it.appLabel, it.isSelected) },
            categories = cats.map { BackupCategoryDto(it.name, it.nameAr, it.type.name, it.isSystem, it.sortOrder) },
            messages = msgs.map {
                BackupMessageDto(
                    categoryName = catById[it.categoryId]?.name ?: "Personal Reminders",
                    stage = it.stage,
                    title = it.title,
                    content = it.content,
                    translation = it.translation,
                    surahName = it.surahName,
                    ayahNumber = it.ayahNumber,
                    verifiedSource = it.verifiedSource,
                    priority = it.priority,
                    sortOrder = it.sortOrder,
                    isEnabled = it.isEnabled,
                    isPrivate = it.isPrivate
                )
            },
            commitment = commitment?.let {
                BackupCommitmentDto(it.whyStarted, it.whatToImprove, it.commitmentMeaning, it.rememberInHardMoments, it.keepPrivate)
            },
            dailyReports = reports.map {
                BackupDailyReportDto(
                    it.localDate, it.status.name, it.hadSelectedAppActivity, it.note,
                    it.timeZoneId, it.isLateReport, it.isEdited, it.reportedAtMillis, it.updatedAtMillis
                )
            },
            achievements = achs.map {
                BackupAchievementDto(it.title, it.titleAr, it.description, it.descriptionAr, it.milestoneDays, it.isUnlocked, it.unlockedAtMillis, it.isCustomFutureMilestone)
            },
            journalEntries = journal.map {
                BackupJournalDto(it.localDate, it.triggerCategory, it.note, it.madeConsciousPause, it.confidenceRating, it.createdAtMillis)
            },
            alternativeActions = actions.map {
                BackupAlternativeActionDto(it.title, it.titleAr, it.category, it.isEnabled, it.sortOrder)
            },
            bestStreak = bestStreak
        )
    }

    suspend fun previewBackup(rawContent: String, passphrase: String?): BackupPreviewSummary {
        val (payload, isEncrypted) = BackupManager.parsePayload(rawContent, passphrase)
        val existingDates = commitReportDao.getAllReports().map { it.localDate }.toSet()
        val existingMsgs = messageDao.getAllMessages().map { it.content.trim().lowercase() }.toSet()
        val existingPeriods = scheduleDao.getAllPeriods().map { "${it.startMinuteOfDay}-${it.endMinuteOfDay}-${it.daysOfWeekMask}" }.toSet()

        return BackupPreviewSummary(
            payload = payload,
            isEncrypted = isEncrypted,
            duplicateReportsCount = payload.dailyReports.count { existingDates.contains(it.localDate) },
            duplicateMessagesCount = payload.messages.count { existingMsgs.contains(it.content.trim().lowercase()) },
            duplicatePeriodsCount = payload.schedulePeriods.count { existingPeriods.contains("${it.startMinuteOfDay}-${it.endMinuteOfDay}-${it.daysOfWeekMask}") }
        )
    }

    suspend fun restoreBackup(payload: NeverBackBackupPayload, replaceExisting: Boolean) {
        db.withTransaction {
            if (replaceExisting) {
                scheduleDao.clearPeriods()
                selectedAppDao.clearAll()
                messageDao.clearMessages()
                commitReportDao.clearReports()
                commitReportDao.clearAudits()
                streakDao.clearPointsTransactions()
                streakDao.clearAchievements()
                toolsDao.clearJournalEntries()
                toolsDao.clearAlternativeActions()
            }

            prefsDao.upsert(
                UserPreferencesEntity(
                    id = 1,
                    confirmedDayPoints = payload.pointsConfig.confirmedDayPoints.coerceIn(0, 1000),
                    amberDayBonusPoints = payload.pointsConfig.amberDayBonusPoints.coerceIn(0, 1000),
                    lapseDayPoints = payload.pointsConfig.lapseDayPoints.coerceIn(0, 1000),
                    unreportedDayPoints = payload.pointsConfig.unreportedDayPoints.coerceIn(0, 1000)
                )
            )

            // Ensure schedule parent exists
            scheduleDao.insertSchedule(ProtectionScheduleEntity(id = 1L, name = "Default Protection", isEnabled = true))
            val existingPeriodKeys = scheduleDao.getAllPeriods().map { "${it.startMinuteOfDay}-${it.endMinuteOfDay}-${it.daysOfWeekMask}" }.toMutableSet()
            payload.schedulePeriods
                .filter { it.startMinuteOfDay in 0..1439 && it.endMinuteOfDay in 0..1439 }
                .forEach { p ->
                    val safeMask = p.daysOfWeekMask and 0b1111111
                    val key = "${p.startMinuteOfDay}-${p.endMinuteOfDay}-$safeMask"
                    if (replaceExisting || existingPeriodKeys.add(key)) {
                        scheduleDao.insertPeriod(
                            SchedulePeriodEntity(
                                scheduleId = 1L,
                                label = p.label.trim().take(80).ifEmpty { "Protection Period" },
                                startMinuteOfDay = p.startMinuteOfDay,
                                endMinuteOfDay = p.endMinuteOfDay,
                                daysOfWeekMask = safeMask,
                                isEnabled = p.isEnabled
                            )
                        )
                    }
                }

            payload.selectedApps
                .filter { it.packageName.isNotBlank() }
                .forEach {
                    selectedAppDao.upsert(
                        SelectedApplicationEntity(
                            packageName = it.packageName.trim(),
                            appLabel = it.appLabel.trim().ifEmpty { it.packageName.trim() },
                            isSelected = it.isSelected
                        )
                    )
                }

            // Categories
            val existingCats = messageDao.getCategories().associateBy { it.name }.toMutableMap()
            payload.categories
                .filter { it.name.isNotBlank() }
                .forEach { c ->
                    val safeName = c.name.trim()
                    if (!existingCats.containsKey(safeName)) {
                        val type = MessageCategoryType.entries.firstOrNull { it.name == c.type } ?: MessageCategoryType.CUSTOM
                        val id = messageDao.insertCategory(
                            MessageCategoryEntity(
                                name = safeName,
                                nameAr = c.nameAr.ifBlank { safeName },
                                type = type,
                                isSystem = c.isSystem,
                                sortOrder = c.sortOrder.coerceAtLeast(0)
                            )
                        )
                        existingCats[safeName] = MessageCategoryEntity(
                            id = id,
                            name = safeName,
                            nameAr = c.nameAr.ifBlank { safeName },
                            type = type,
                            isSystem = c.isSystem,
                            sortOrder = c.sortOrder.coerceAtLeast(0)
                        )
                    }
                }
            val fallbackCatId = existingCats.values.firstOrNull()?.id ?: messageDao.insertCategory(
                MessageCategoryEntity(name = "Personal Reminders", nameAr = "تذكيرات شخصية", type = MessageCategoryType.PERSONAL_REMINDERS)
            )
            val existingMsgs = messageDao.getAllMessages().map { it.content.trim().lowercase() }.toMutableSet()
            payload.messages
                .filter { it.content.isNotBlank() }
                .forEach { m ->
                    if (replaceExisting || existingMsgs.add(m.content.trim().lowercase())) {
                        val catId = existingCats[m.categoryName.trim()]?.id ?: fallbackCatId
                        messageDao.insertMessage(
                            PersonalMessageEntity(
                                categoryId = catId,
                                stage = m.stage.coerceIn(1, 5),
                                title = m.title.trim().ifEmpty { "Reminder" },
                                content = m.content.trim(),
                                translation = m.translation,
                                surahName = m.surahName,
                                ayahNumber = m.ayahNumber,
                                verifiedSource = m.verifiedSource,
                                priority = m.priority.coerceIn(1, 10),
                                sortOrder = m.sortOrder.coerceAtLeast(0),
                                isEnabled = m.isEnabled,
                                isPrivate = m.isPrivate
                            )
                        )
                    }
                }

            payload.commitment?.let { c ->
                commitReportDao.upsertCommitment(
                    PersonalCommitmentEntity(
                        id = 1,
                        whyStarted = c.whyStarted,
                        whatToImprove = c.whatToImprove,
                        commitmentMeaning = c.commitmentMeaning,
                        rememberInHardMoments = c.rememberInHardMoments,
                        keepPrivate = c.keepPrivate
                    )
                )
            }

            val existingDates = commitReportDao.getAllReports().map { it.localDate }.toMutableSet()
            payload.dailyReports
                .filter { runCatching { LocalDate.parse(it.localDate) }.isSuccess }
                .forEach { r ->
                    if (replaceExisting || existingDates.add(r.localDate)) {
                        val status = CommitmentReportStatus.entries.firstOrNull { it.name == r.status } ?: CommitmentReportStatus.UNSURE_OR_SKIPPED
                        commitReportDao.upsertReport(
                            DailyReportEntity(
                                localDate = r.localDate,
                                status = status,
                                hadSelectedAppActivity = r.hadSelectedAppActivity,
                                note = r.note,
                                timeZoneId = r.timeZoneId.ifBlank { ZoneId.systemDefault().id },
                                isLateReport = r.isLateReport,
                                isEdited = r.isEdited,
                                reportedAtMillis = r.reportedAtMillis.coerceAtLeast(0L),
                                updatedAtMillis = r.updatedAtMillis.coerceAtLeast(0L)
                            )
                        )
                    }
                }

            payload.achievements
                .filter { it.milestoneDays > 0 && it.title.isNotBlank() }
                .forEach { a ->
                    streakDao.upsertAchievement(
                        AchievementEntity(
                            title = a.title.trim(),
                            titleAr = a.titleAr.ifBlank { a.title.trim() },
                            description = a.description,
                            descriptionAr = a.descriptionAr,
                            milestoneDays = a.milestoneDays,
                            isUnlocked = a.isUnlocked,
                            unlockedAtMillis = a.unlockedAtMillis,
                            isCustomFutureMilestone = a.isCustomFutureMilestone
                        )
                    )
                }

            payload.journalEntries
                .filter { runCatching { LocalDate.parse(it.localDate) }.isSuccess }
                .forEach { j ->
                    toolsDao.insertJournalEntry(
                        TriggerJournalEntryEntity(
                            localDate = j.localDate,
                            triggerCategory = j.triggerCategory.ifBlank { "General" },
                            note = j.note,
                            madeConsciousPause = j.madeConsciousPause,
                            confidenceRating = j.confidenceRating?.coerceIn(1, 5),
                            createdAtMillis = j.createdAtMillis.coerceAtLeast(0L)
                        )
                    )
                }

            val existingActions = toolsDao.getAllAlternativeActions().map { it.title.trim().lowercase() }.toMutableSet()
            payload.alternativeActions
                .filter { it.title.isNotBlank() }
                .forEach { a ->
                    if (replaceExisting || existingActions.add(a.title.trim().lowercase())) {
                        toolsDao.insertAlternativeAction(
                            AlternativeActionEntity(
                                title = a.title.trim(),
                                titleAr = a.titleAr.ifBlank { a.title.trim() },
                                category = a.category.ifBlank { "Mindfulness" },
                                isEnabled = a.isEnabled,
                                sortOrder = a.sortOrder.coerceAtLeast(0)
                            )
                        )
                    }
                }

            val existingRecord = streakDao.getStreakRecord() ?: StreakRecordEntity()
            streakDao.upsertStreakRecord(existingRecord.copy(bestStreak = maxOf(existingRecord.bestStreak, payload.bestStreak.coerceAtLeast(0))))
            recalculateStreaksAndAchievementsInternal()
            toolsDao.insertBackupMetadata(
                BackupMetadataEntity(
                    backupType = "RESTORE",
                    recordCount = payload.dailyReports.size + payload.messages.size,
                    isEncrypted = false
                )
            )
        }
    }

    suspend fun recordBackupMetadata(type: String, count: Int, encrypted: Boolean) {
        toolsDao.insertBackupMetadata(
            BackupMetadataEntity(backupType = type, recordCount = count, isEncrypted = encrypted)
        )
    }

    suspend fun clearAllUserData() {
        db.withTransaction {
            scheduleDao.clearPeriods()
            selectedAppDao.clearAll()
            usageNotifDao.clearUsageEvents()
            usageNotifDao.clearNotificationEvents()
            messageDao.clearMessages()
            commitReportDao.clearReports()
            commitReportDao.clearAudits()
            commitReportDao.upsertCommitment(PersonalCommitmentEntity())
            streakDao.clearPointsTransactions()
            streakDao.clearAchievements()
            streakDao.upsertStreakRecord(StreakRecordEntity())
            toolsDao.clearJournalEntries()
            toolsDao.clearAlternativeActions()
            toolsDao.upsertIndependenceMetric(IndependenceMetricEntity())
            monitoringSessionDao.clear()
            NeverBackDatabase.seedDefaults(db)
        }
        preferencesManager.resetAll()
    }
}
