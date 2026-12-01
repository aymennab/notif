package com.example.core.domain

import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupManager
import com.example.data.local.*
import com.example.data.repository.NeverBackRepository
import com.example.system.NotificationHelper
import com.example.system.UsageMonitorEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IndependenceAndMonitoringTest {

    private lateinit var context: Context
    private lateinit var db: NeverBackDatabase
    private lateinit var repo: NeverBackRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NeverBackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val app = context.applicationContext as com.example.NeverBackApplication
        repo = NeverBackRepository(db, app.preferencesManager)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `independence engine separates user-reported vs telemetry and never treats missing permissions as success`() {
        val reports = (1..15).map { idx ->
            DailyReportEntity(
                localDate = "2026-11-${"%02d".format(idx)}",
                status = CommitmentReportStatus.MAINTAINED,
                hadSelectedAppActivity = false
            )
        }
        val metric = IndependenceMetricEntity(
            currentStage = IndependenceStage.AWARENESS,
            decisionsBeforeReminderCount = 8,
            decisionsAfterReminderCount = 2,
            unpromptedPauseCount = 3,
            latestConfidenceRating = 4
        )

        val noPermSummary = IndependenceEngine.computeSummary(
            metric = metric,
            reports = reports,
            notifications = emptyList(),
            permissionsAvailable = false
        )
        // Must stay at user-controlled stage and not advance eligibility while permissions are missing
        assertEquals(IndependenceStage.AWARENESS, noPermSummary.currentStage)

        val permSummary = IndependenceEngine.computeSummary(
            metric = metric,
            reports = reports,
            notifications = emptyList(),
            permissionsAvailable = true
        )
        assertEquals(IndependenceStage.INDEPENDENCE, permSummary.suggestedEligibleStage)
        assertTrue(permSummary.canOfferStage3Reduction)
        assertEquals(8, permSummary.userReportedDecisionsBeforeReminder)
        assertEquals(18, permSummary.decisionsWithoutIntervention) // 15 clean days + 3 pauses
        // Current stage remains AWARENESS until user explicitly switches it
        assertEquals(IndependenceStage.AWARENESS, permSummary.currentStage)
    }

    @Test
    fun `backup merge restore preserves existing records and best streak`() = runTest {
        NeverBackDatabase.seedDefaults(db)
        repo.submitDailyReport("2026-11-01", CommitmentReportStatus.MAINTAINED, "Original", "2026-11-10")
        repo.submitDailyReport("2026-11-02", CommitmentReportStatus.MAINTAINED, "Day 2", "2026-11-10")

        val payload = repo.buildBackupPayload()
        val json = BackupManager.serializePayload(payload)

        // Add a third local report after backup was taken
        repo.submitDailyReport("2026-11-03", CommitmentReportStatus.MAINTAINED, "Day 3", "2026-11-10")

        val preview = repo.previewBackup(json, null)
        assertEquals(2, preview.duplicateReportsCount)

        // Merge restore should keep Day 3 intact
        repo.restoreBackup(preview.payload, replaceExisting = false)
        val reports = repo.allReportsFlow.first()
        assertEquals(3, reports.size)
        assertEquals(3, repo.streakRecordFlow.first()?.bestStreak)
    }

    @Test
    fun `notification channels are registered and monitor respects disabled protection`() = runTest {
        NotificationHelper.ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_GENTLE))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_FIRM))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_FINAL_ALERT))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_SILENT))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_DAILY_REPORT))

        NeverBackDatabase.seedDefaults(db)
        repo.preferencesManager.setProtectionEnabled(false)
        UsageMonitorEngine.evaluateAndIntervene(context, repo)
        assertTrue(repo.allUsageEventsFlow.first().isEmpty())
    }

    @Test
    fun `backup restore sanitizes malformed dates and out-of-range schedule or stage fields`() = runTest {
        NeverBackDatabase.seedDefaults(db)
        val payload = com.example.data.backup.NeverBackBackupPayload(
            pointsConfig = com.example.data.backup.BackupPointsConfigDto(confirmedDayPoints = -5, amberDayBonusPoints = 99999, lapseDayPoints = 0, unreportedDayPoints = 0),
            schedulePeriods = listOf(
                com.example.data.backup.BackupSchedulePeriodDto("Invalid", startMinuteOfDay = -10, endMinuteOfDay = 2000, daysOfWeekMask = 127, isEnabled = true),
                com.example.data.backup.BackupSchedulePeriodDto("Valid", startMinuteOfDay = 60, endMinuteOfDay = 120, daysOfWeekMask = 0xFFFF, isEnabled = true)
            ),
            selectedApps = emptyList(),
            categories = emptyList(),
            messages = listOf(
                com.example.data.backup.BackupMessageDto("Personal Reminders", stage = 99, title = "Hi", content = "Stay steady"),
                com.example.data.backup.BackupMessageDto("Personal Reminders", stage = 1, title = "Blank", content = "   ")
            ),
            commitment = null,
            dailyReports = listOf(
                com.example.data.backup.BackupDailyReportDto("not-a-date", "MAINTAINED", false, "", "UTC", false, false, 1L, 1L),
                com.example.data.backup.BackupDailyReportDto("2026-11-10", "MAINTAINED", false, "Clean", "UTC", false, false, 1L, 1L)
            ),
            achievements = emptyList(),
            journalEntries = listOf(
                com.example.data.backup.BackupJournalDto("bad-date", "Stress", "Skipped", true, 5, 1L),
                com.example.data.backup.BackupJournalDto("2026-11-10", "Stress", "Paused", true, 99, 1L)
            ),
            alternativeActions = emptyList(),
            bestStreak = -3
        )

        repo.restoreBackup(payload, replaceExisting = true)
        val reports = repo.allReportsFlow.first()
        assertEquals(1, reports.size)
        assertEquals("2026-11-10", reports.first().localDate)

        val msgs = repo.allMessagesFlow.first()
        assertEquals(1, msgs.size)
        assertEquals(5, msgs.first().stage)

        val periods = repo.getAllPeriods()
        assertEquals(1, periods.size)
        assertEquals(0b1111111, periods.first().daysOfWeekMask)

        val journals = repo.journalEntriesFlow.first()
        assertEquals(1, journals.size)
        assertEquals(5, journals.first().confidenceRating)
    }
}
