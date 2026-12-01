package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserPreferencesDao {
    @Query("SELECT * FROM user_preferences WHERE id = 1")
    fun observePreferences(): Flow<UserPreferencesEntity?>

    @Query("SELECT * FROM user_preferences WHERE id = 1")
    suspend fun getPreferences(): UserPreferencesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(prefs: UserPreferencesEntity)
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM protection_schedules ORDER BY id ASC")
    fun observeSchedules(): Flow<List<ProtectionScheduleEntity>>

    @Query("SELECT * FROM schedule_periods ORDER BY startMinuteOfDay ASC")
    fun observePeriods(): Flow<List<SchedulePeriodEntity>>

    @Query("SELECT * FROM schedule_periods ORDER BY startMinuteOfDay ASC")
    suspend fun getAllPeriods(): List<SchedulePeriodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(schedule: ProtectionScheduleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeriod(period: SchedulePeriodEntity): Long

    @Update
    suspend fun updatePeriod(period: SchedulePeriodEntity)

    @Delete
    suspend fun deletePeriod(period: SchedulePeriodEntity)

    @Query("DELETE FROM schedule_periods")
    suspend fun clearPeriods()
}

@Dao
interface SelectedAppDao {
    @Query("SELECT * FROM selected_applications ORDER BY appLabel ASC")
    fun observeAll(): Flow<List<SelectedApplicationEntity>>

    @Query("SELECT * FROM selected_applications WHERE isSelected = 1 ORDER BY appLabel ASC")
    fun observeSelected(): Flow<List<SelectedApplicationEntity>>

    @Query("SELECT * FROM selected_applications WHERE isSelected = 1")
    suspend fun getSelectedApps(): List<SelectedApplicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: SelectedApplicationEntity)

    @Query("DELETE FROM selected_applications WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)

    @Query("DELETE FROM selected_applications")
    suspend fun clearAll()
}

@Dao
interface UsageAndNotificationDao {
    @Query("SELECT * FROM app_usage_events WHERE localDate = :localDate ORDER BY openedAtMillis DESC")
    fun observeUsageForDate(localDate: String): Flow<List<AppUsageEventEntity>>

    @Query("SELECT * FROM app_usage_events ORDER BY openedAtMillis DESC")
    fun observeAllUsageEvents(): Flow<List<AppUsageEventEntity>>

    @Query("SELECT * FROM app_usage_events ORDER BY openedAtMillis DESC")
    suspend fun getAllUsageEvents(): List<AppUsageEventEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM app_usage_events WHERE localDate = :localDate)")
    suspend fun hasUsageOnDate(localDate: String): Boolean

    @Query("SELECT * FROM app_usage_events WHERE packageName = :pkg AND openedAtMillis = :openedAt LIMIT 1")
    suspend fun findByPkgAndTime(pkg: String, openedAt: Long): AppUsageEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsageEvent(event: AppUsageEventEntity): Long

    @Update
    suspend fun updateUsageEvent(event: AppUsageEventEntity)

    @Query("SELECT * FROM notification_events WHERE localDate = :localDate ORDER BY deliveredAtMillis DESC")
    fun observeNotificationsForDate(localDate: String): Flow<List<NotificationEventEntity>>

    @Query("SELECT * FROM notification_events ORDER BY deliveredAtMillis DESC")
    fun observeAllNotifications(): Flow<List<NotificationEventEntity>>

    @Query("SELECT * FROM notification_events ORDER BY deliveredAtMillis DESC")
    suspend fun getAllNotifications(): List<NotificationEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotificationEvent(event: NotificationEventEntity): Long

    @Query("SELECT * FROM app_usage_events WHERE id = :id LIMIT 1")
    suspend fun getUsageEventById(id: Long): AppUsageEventEntity?

    @Query("SELECT * FROM notification_events WHERE id = :id LIMIT 1")
    suspend fun getNotificationEventById(id: Long): NotificationEventEntity?

    @Query("UPDATE notification_events SET userAction = :action WHERE id = :id")
    suspend fun updateNotificationAction(id: Long, action: String)

    @Query("DELETE FROM app_usage_events")
    suspend fun clearUsageEvents()

    @Query("DELETE FROM notification_events")
    suspend fun clearNotificationEvents()
}

@Dao
interface MessageLibraryDao {
    @Query("SELECT * FROM message_categories ORDER BY sortOrder ASC, id ASC")
    fun observeCategories(): Flow<List<MessageCategoryEntity>>

    @Query("SELECT * FROM message_categories ORDER BY sortOrder ASC, id ASC")
    suspend fun getCategories(): List<MessageCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: MessageCategoryEntity): Long

    @Query("SELECT * FROM personal_messages ORDER BY priority DESC, sortOrder ASC, id ASC")
    fun observeAllMessages(): Flow<List<PersonalMessageEntity>>

    @Query("SELECT * FROM personal_messages WHERE isEnabled = 1 ORDER BY priority DESC, sortOrder ASC, id ASC")
    suspend fun getEnabledMessages(): List<PersonalMessageEntity>

    @Query("SELECT * FROM personal_messages ORDER BY id ASC")
    suspend fun getAllMessages(): List<PersonalMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: PersonalMessageEntity): Long

    @Update
    suspend fun updateMessage(message: PersonalMessageEntity)

    @Delete
    suspend fun deleteMessage(message: PersonalMessageEntity)

    @Query("UPDATE personal_messages SET lastShownAtMillis = :timestamp WHERE id = :id")
    suspend fun markShown(id: Long, timestamp: Long)

    @Query("DELETE FROM personal_messages")
    suspend fun clearMessages()
}

@Dao
interface CommitmentAndReportDao {
    @Query("SELECT * FROM personal_commitments WHERE id = 1")
    fun observeCommitment(): Flow<PersonalCommitmentEntity?>

    @Query("SELECT * FROM personal_commitments WHERE id = 1")
    suspend fun getCommitment(): PersonalCommitmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommitment(commitment: PersonalCommitmentEntity)

    @Query("SELECT * FROM daily_reports ORDER BY localDate ASC")
    fun observeAllReports(): Flow<List<DailyReportEntity>>

    @Query("SELECT * FROM daily_reports ORDER BY localDate ASC")
    suspend fun getAllReports(): List<DailyReportEntity>

    @Query("SELECT * FROM daily_reports WHERE localDate = :localDate LIMIT 1")
    fun observeReportForDate(localDate: String): Flow<DailyReportEntity?>

    @Query("SELECT * FROM daily_reports WHERE localDate = :localDate LIMIT 1")
    suspend fun getReportForDate(localDate: String): DailyReportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: DailyReportEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAudit(audit: DailyReportAuditEntity)

    @Query("SELECT * FROM daily_report_audits WHERE localDate = :localDate ORDER BY changedAtMillis DESC")
    fun observeAuditsForDate(localDate: String): Flow<List<DailyReportAuditEntity>>

    @Query("SELECT * FROM daily_report_audits ORDER BY changedAtMillis DESC")
    suspend fun getAllAudits(): List<DailyReportAuditEntity>

    @Query("DELETE FROM daily_reports")
    suspend fun clearReports()

    @Query("DELETE FROM daily_report_audits")
    suspend fun clearAudits()
}

@Dao
interface StreakAndAchievementDao {
    @Query("SELECT * FROM streak_records WHERE id = 1")
    fun observeStreakRecord(): Flow<StreakRecordEntity?>

    @Query("SELECT * FROM streak_records WHERE id = 1")
    suspend fun getStreakRecord(): StreakRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStreakRecord(record: StreakRecordEntity)

    @Query("SELECT * FROM achievements ORDER BY milestoneDays ASC")
    fun observeAchievements(): Flow<List<AchievementEntity>>

    @Query("SELECT * FROM achievements ORDER BY milestoneDays ASC")
    suspend fun getAchievements(): List<AchievementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAchievement(achievement: AchievementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPointsTransaction(tx: PointsTransactionEntity)

    @Query("SELECT * FROM points_transactions ORDER BY createdAtMillis DESC")
    fun observePointsTransactions(): Flow<List<PointsTransactionEntity>>

    @Query("SELECT * FROM points_transactions ORDER BY createdAtMillis DESC")
    suspend fun getAllPointsTransactions(): List<PointsTransactionEntity>

    @Query("DELETE FROM points_transactions")
    suspend fun clearPointsTransactions()

    @Query("DELETE FROM achievements")
    suspend fun clearAchievements()
}

@Dao
interface SelfControlToolsDao {
    @Query("SELECT * FROM trigger_journal_entries ORDER BY createdAtMillis DESC")
    fun observeJournalEntries(): Flow<List<TriggerJournalEntryEntity>>

    @Query("SELECT * FROM trigger_journal_entries ORDER BY createdAtMillis DESC")
    suspend fun getAllJournalEntries(): List<TriggerJournalEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJournalEntry(entry: TriggerJournalEntryEntity): Long

    @Delete
    suspend fun deleteJournalEntry(entry: TriggerJournalEntryEntity)

    @Query("SELECT * FROM alternative_actions ORDER BY sortOrder ASC, id ASC")
    fun observeAlternativeActions(): Flow<List<AlternativeActionEntity>>

    @Query("SELECT * FROM alternative_actions ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllAlternativeActions(): List<AlternativeActionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlternativeAction(action: AlternativeActionEntity): Long

    @Update
    suspend fun updateAlternativeAction(action: AlternativeActionEntity)

    @Delete
    suspend fun deleteAlternativeAction(action: AlternativeActionEntity)

    @Query("SELECT * FROM independence_metrics WHERE id = 1")
    fun observeIndependenceMetric(): Flow<IndependenceMetricEntity?>

    @Query("SELECT * FROM independence_metrics WHERE id = 1")
    suspend fun getIndependenceMetric(): IndependenceMetricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndependenceMetric(metric: IndependenceMetricEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupMetadata(meta: BackupMetadataEntity)

    @Query("SELECT * FROM backup_metadata ORDER BY createdAtMillis DESC")
    fun observeBackupMetadata(): Flow<List<BackupMetadataEntity>>

    @Query("DELETE FROM trigger_journal_entries")
    suspend fun clearJournalEntries()

    @Query("DELETE FROM alternative_actions")
    suspend fun clearAlternativeActions()
}

@Dao
interface MonitoringSessionDao {
    @Query("SELECT * FROM monitoring_session_state WHERE id = 1")
    fun observeState(): Flow<MonitoringSessionStateEntity?>

    @Query("SELECT * FROM monitoring_session_state WHERE id = 1")
    suspend fun getState(): MonitoringSessionStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertState(state: MonitoringSessionStateEntity)

    @Query("DELETE FROM monitoring_session_state")
    suspend fun clear()
}
