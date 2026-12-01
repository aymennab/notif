package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class CommitmentReportStatus {
    MAINTAINED,
    NOT_MAINTAINED,
    UNSURE_OR_SKIPPED
}

enum class SoundMode {
    PROGRESSIVE,
    SAME_SOUND,
    SILENT
}

enum class VibrationPreset {
    OFF,
    LIGHT,
    MEDIUM,
    STRONG
}

enum class IndependenceStage(val stageNumber: Int) {
    AWARENESS(1),
    LEARNING(2),
    INDEPENDENCE(3),
    MAINTENANCE(4)
}

enum class MessageCategoryType {
    QURAN_VERSES,
    PERSONAL_COMMITMENTS,
    PERSONAL_REMINDERS,
    MOTIVATION,
    FIRM_REMINDERS,
    CUSTOM
}

enum class MonitoringTrackingState {
    ACTIVE_CONFIRMED,
    ACTIVE_LAST_KNOWN,
    INACTIVE_CONFIRMED,
    UNKNOWN,
    MONITORING_UNAVAILABLE
}

@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey val id: Int = 1,
    val confirmedDayPoints: Int = 10,
    val amberDayBonusPoints: Int = 3,
    val lapseDayPoints: Int = 0,
    val unreportedDayPoints: Int = 0,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "protection_schedules")
data class ProtectionScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "schedule_periods",
    foreignKeys = [
        ForeignKey(
            entity = ProtectionScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("scheduleId")]
)
data class SchedulePeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long = 1L,
    val label: String,
    /** Minutes from 00:00 (0..1439) */
    val startMinuteOfDay: Int,
    /** Minutes from 00:00 (0..1439). If end <= start, period crosses midnight into next day. */
    val endMinuteOfDay: Int,
    /** Bitmask of java.time.DayOfWeek (bit 0 = Monday .. bit 6 = Sunday). 127 = every day. */
    val daysOfWeekMask: Int = 0b1111111,
    val isEnabled: Boolean = true
)

@Entity(
    tableName = "selected_applications",
    indices = [Index(value = ["packageName"], unique = true)]
)
data class SelectedApplicationEntity(
    @PrimaryKey val packageName: String,
    val appLabel: String,
    val isSelected: Boolean = true,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "app_usage_events",
    indices = [Index("packageName"), Index("localDate"), Index("openedAtMillis")]
)
data class AppUsageEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val localDate: String, // yyyy-MM-dd
    val openedAtMillis: Long,
    val exitedAtMillis: Long? = null,
    val estimatedDurationSeconds: Long = 0L,
    val isEstimated: Boolean = true,
    val reminderDisplayed: Boolean = false,
    val reminderStage: Int = 0,
    val leftAfterReminder: Boolean? = null,
    val returnedToApp: Boolean = false
)

@Entity(
    tableName = "notification_events",
    indices = [Index("localDate"), Index("deliveredAtMillis"), Index("packageName")]
)
data class NotificationEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val localDate: String,
    val deliveredAtMillis: Long,
    val stage: Int,
    val soundLevel: Int,
    val messageId: Long? = null,
    val messageTitle: String,
    val messageBody: String,
    val userAction: String? = null, // e.g., PAUSED, LEFT_APP, DISMISSED
    val sessionId: String? = null
)

@Entity(tableName = "message_categories")
data class MessageCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val nameAr: String,
    val type: MessageCategoryType,
    val isSystem: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "personal_messages",
    foreignKeys = [
        ForeignKey(
            entity = MessageCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId"), Index("stage")]
)
data class PersonalMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val stage: Int = 1, // 1..5
    val title: String,
    val content: String,
    val translation: String? = null,
    val surahName: String? = null,
    val ayahNumber: Int? = null,
    val verifiedSource: String? = null,
    val priority: Int = 1, // 1..5
    val sortOrder: Int = 0,
    val isEnabled: Boolean = true,
    val isPrivate: Boolean = false,
    val lastShownAtMillis: Long = 0L,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "personal_commitments")
data class PersonalCommitmentEntity(
    @PrimaryKey val id: Int = 1,
    val whyStarted: String = "",
    val whatToImprove: String = "",
    val commitmentMeaning: String = "",
    val rememberInHardMoments: String = "",
    val keepPrivate: Boolean = true,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "daily_reports",
    indices = [Index(value = ["localDate"], unique = true)]
)
data class DailyReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localDate: String, // yyyy-MM-dd in user's local calendar
    val status: CommitmentReportStatus,
    val hadSelectedAppActivity: Boolean = false,
    val note: String = "",
    val timeZoneId: String = "",
    val isLateReport: Boolean = false,
    val isEdited: Boolean = false,
    val reportedAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "daily_report_audits",
    indices = [Index("localDate")]
)
data class DailyReportAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localDate: String,
    val previousStatus: CommitmentReportStatus?,
    val newStatus: CommitmentReportStatus,
    val previousNote: String?,
    val newNote: String,
    val changedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "streak_records")
data class StreakRecordEntity(
    @PrimaryKey val id: Int = 1,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val totalConfirmedDays: Int = 0,
    val totalAmberDays: Int = 0,
    val totalLapseDays: Int = 0,
    val totalUnreportedDays: Int = 0,
    val totalPoints: Int = 0,
    val lastEvaluatedDate: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "achievements",
    indices = [Index(value = ["milestoneDays"], unique = true)]
)
data class AchievementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val titleAr: String,
    val description: String,
    val descriptionAr: String,
    val milestoneDays: Int,
    val isUnlocked: Boolean = false,
    val unlockedAtMillis: Long? = null,
    val isCustomFutureMilestone: Boolean = false
)

@Entity(
    tableName = "points_transactions",
    indices = [Index("localDate")]
)
data class PointsTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localDate: String,
    val delta: Int,
    val reason: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "trigger_journal_entries",
    indices = [Index("localDate"), Index("createdAtMillis")]
)
data class TriggerJournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localDate: String,
    val triggerCategory: String, // Boredom, Stress, Loneliness, Late-night, Habitual, Custom
    val note: String = "",
    val madeConsciousPause: Boolean = false,
    val confidenceRating: Int? = null, // 1..5 optional
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "alternative_actions")
data class AlternativeActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val titleAr: String = "",
    val category: String = "General",
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(tableName = "independence_metrics")
data class IndependenceMetricEntity(
    @PrimaryKey val id: Int = 1,
    val currentStage: IndependenceStage = IndependenceStage.AWARENESS,
    val reducedFrequencyOptIn: Boolean = false,
    val customReminderIntervalSeconds: Int = 60,
    val decisionsBeforeReminderCount: Int = 0,
    val decisionsAfterReminderCount: Int = 0,
    val unpromptedPauseCount: Int = 0,
    val latestConfidenceRating: Int? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "backup_metadata")
data class BackupMetadataEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val backupType: String, // JSON, ENCRYPTED_NBK, TXT_LIBRARY
    val recordCount: Int,
    val isEncrypted: Boolean,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "monitoring_session_state")
data class MonitoringSessionStateEntity(
    @PrimaryKey val id: Int = 1,
    val trackingState: MonitoringTrackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
    val activePackageName: String? = null,
    val activeAppLabel: String? = null,
    val activeClassName: String? = null,
    val sessionId: String? = null,
    val sessionStartMillis: Long = 0L,
    val activeUsageEventId: Long? = null,
    val lastSuccessfulMonitoringMillis: Long = 0L,
    val lastObservedTransitionMillis: Long = 0L,
    val lastObservedEventTimestampMillis: Long = 0L,
    val lastPolledEndMillis: Long = 0L,
    val protectionActiveWindow: Boolean = false,
    val currentStage: Int = 0,
    val lastReminderMillis: Long = 0L,
    val lastExitedPackageName: String? = null,
    val lastExitedAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)
