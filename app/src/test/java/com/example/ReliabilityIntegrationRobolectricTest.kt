package com.example

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.core.domain.UsageTransitionEvent
import com.example.core.domain.UsageTransitionType
import com.example.data.local.*
import com.example.data.repository.NeverBackRepository
import com.example.system.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReliabilityIntegrationRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: NeverBackDatabase
    private lateinit var prefsManager: PreferencesManager
    private lateinit var repo: NeverBackRepository

    private val activeUtcZone = ZoneId.of("UTC")
    // 2026-11-02 20:00:00 UTC (inside default 19:00-02:00 period)
    private val activeWindowStartMs = ZonedDateTime.of(2026, 11, 2, 20, 0, 0, 0, activeUtcZone)
        .toInstant().toEpochMilli()

    @Before
    fun setup(): Unit = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NeverBackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsManager = PreferencesManager(context)
        prefsManager.resetAll()
        repo = NeverBackRepository(db, prefsManager)
        NeverBackDatabase.seedDefaults(db)
        repo.toggleSelectedApp("com.social.app", "SocialApp", true)
        grantUsageAndNotificationPermissions(usageGranted = true, notifGranted = true)
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) {
            db.close()
        }
    }

    private fun grantUsageAndNotificationPermissions(usageGranted: Boolean, notifGranted: Boolean) {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        Shadows.shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            if (usageGranted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED
        )
        val app = context.applicationContext as android.app.Application
        if (notifGranted) {
            Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationsEnabled(notifGranted)
    }

    @Test
    fun `notification lifecycle escalates 1 to 5 across empty polls, cancels on exit, and starts fresh on return`(): Unit = runBlocking {
        val t0 = activeWindowStartMs

        // Entry into selected app -> Stage 1 fires once
        val r1 = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                )
            },
            nowMillis = t0 + 1_000L,
            zoneId = activeUtcZone
        )
        val firstSessionId = r1.nextState.sessionId
        assertNotNull(firstSessionId)
        assertEquals(1, r1.nextState.currentStage)
        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, r1.nextState.trackingState)

        // Subsequent empty queries every 60s advance Stage 2, 3, 4, 5 and cap at 5
        for (expectedStage in 2..5) {
            val res = UsageMonitorEngine.evaluateWithEvents(
                context = context,
                repository = repo,
                eventsProvider = { _, _ -> true to emptyList() },
                nowMillis = t0 + 1_000L + (expectedStage - 1) * 61_000L,
                zoneId = activeUtcZone
            )
            assertEquals(MonitoringTrackingState.ACTIVE_LAST_KNOWN, res.nextState.trackingState)
            assertEquals(firstSessionId, res.nextState.sessionId)
            assertEquals(expectedStage, res.nextState.currentStage)
        }

        // Next 60s poll stays capped at Stage 5
        val rCap = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ -> true to emptyList() },
            nowMillis = t0 + 1_000L + 5 * 61_000L,
            zoneId = activeUtcZone
        )
        assertEquals(5, rCap.nextState.currentStage)

        val notifsBeforeExit = repo.allNotificationsFlow.first()
        assertEquals(listOf(1, 2, 3, 4, 5, 5), notifsBeforeExit.sortedBy { it.deliveredAtMillis }.map { it.stage })
        assertTrue(notifsBeforeExit.all { it.sessionId == firstSessionId })

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertTrue(Shadows.shadowOf(alarmManager).scheduledAlarms.isNotEmpty())

        // User exits to launcher -> notification cleared & pulse alarm cancelled
        val exitRes = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.android.launcher", "Launcher", UsageTransitionType.FOREGROUND_RESUMED, t0 + 350_000L)
                )
            },
            nowMillis = t0 + 351_000L,
            zoneId = activeUtcZone
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, exitRes.nextState.trackingState)
        assertNull(exitRes.nextState.sessionId)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNull(Shadows.shadowOf(nm).getNotification(NotificationHelper.INTERVENTION_NOTIFICATION_ID))

        // Return to app -> new sessionId starting at Stage 1
        val returnRes = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0 + 380_000L)
                )
            },
            nowMillis = t0 + 381_000L,
            zoneId = activeUtcZone
        )
        assertNotEquals(firstSessionId, returnRes.nextState.sessionId)
        assertEquals(1, returnRes.nextState.currentStage)

        // Stale action referencing firstSessionId must NOT close the new active session
        val staleNotifId = notifsBeforeExit.first().id
        repo.markNotificationAction(staleNotifId, "LEFT_APP", sessionId = firstSessionId)
        val afterStaleAction = repo.getMonitoringSessionState()
        assertEquals(returnRes.nextState.sessionId, afterStaleAction.sessionId)
        assertEquals("com.social.app", afterStaleAction.activePackageName)
    }

    @Test
    fun `concurrent monitoring evaluations do not create duplicate sessions or stage 1 notifications`(): Unit = runBlocking {
        val t0 = activeWindowStartMs
        val jobs = (1..4).map {
            async {
                UsageMonitorEngine.evaluateWithEvents(
                    context = context,
                    repository = repo,
                    eventsProvider = { _, _ ->
                        true to listOf(
                            UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                        )
                    },
                    nowMillis = t0 + 1_000L,
                    zoneId = activeUtcZone
                )
            }
        }
        jobs.awaitAll()

        val usageEvents = repo.allUsageEventsFlow.first()
        val notifs = repo.allNotificationsFlow.first()
        assertEquals(1, usageEvents.size)
        assertEquals(1, notifs.size)
        assertEquals(1, notifs.first().stage)
    }

    @Test
    fun `persisted monitoring session state survives repository recreation and restores stage`(): Unit = runBlocking {
        val t0 = activeWindowStartMs
        val r1 = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                )
            },
            nowMillis = t0 + 1_000L,
            zoneId = activeUtcZone
        )
        val sessionId = r1.nextState.sessionId

        // Recreate repository on same Room database (simulating process restart)
        val recreatedRepo = NeverBackRepository(db, prefsManager)
        val restored = recreatedRepo.getMonitoringSessionState()
        assertEquals(sessionId, restored.sessionId)
        assertEquals(1, restored.currentStage)

        // Next poll after 60s continues to Stage 2
        val r2 = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = recreatedRepo,
            eventsProvider = { _, _ -> true to emptyList() },
            nowMillis = t0 + 62_000L,
            zoneId = activeUtcZone
        )
        assertEquals(sessionId, r2.nextState.sessionId)
        assertEquals(2, r2.nextState.currentStage)
    }

    @Test
    fun `disabled notification permission suppresses notification record and updates health accurately`(): Unit = runBlocking {
        grantUsageAndNotificationPermissions(usageGranted = true, notifGranted = false)
        val t0 = activeWindowStartMs

        val r1 = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                )
            },
            nowMillis = t0 + 1_000L,
            zoneId = activeUtcZone
        )
        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, r1.nextState.trackingState)
        assertEquals(0, repo.allNotificationsFlow.first().size)

        val settings = prefsManager.getSnapshot()
        val health = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = true,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = true,
            lastMonitoringEventMillis = settings.lastMonitoringEventMillis,
            lastNotificationMillis = settings.lastNotificationDeliveredMillis,
            lastRebootRecoveryMillis = settings.lastRebootRecoveryMillis,
            trackingState = r1.nextState.trackingState,
            lastMonitoringAttemptMillis = settings.lastMonitoringAttemptMillis,
            lastSuccessfulUsageQueryMillis = settings.lastSuccessfulUsageQueryMillis,
            lastSuccessfulEventProcessingMillis = settings.lastSuccessfulEventProcessingMillis,
            nowMillis = t0 + 2_000L
        )
        assertEquals(HealthCheckState.PERMISSION_MISSING, health.notificationState)
        assertEquals(HealthCheckState.PERMISSION_MISSING, health.overallSummaryState)
    }

    @Test
    fun `protection health detects stale monitoring vs healthy monitoring vs disabled`() {
        val now = 10_000_000L
        // 1. Permissions granted, never monitored yet -> NOT WORKING / NOT active
        val neverRun = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = true,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = true,
            lastMonitoringEventMillis = 0L,
            lastNotificationMillis = 0L,
            lastRebootRecoveryMillis = 0L,
            trackingState = MonitoringTrackingState.UNKNOWN,
            nowMillis = now
        )
        assertFalse(neverRun.isProtectionCurrentlyActive)
        assertEquals(HealthCheckState.UNKNOWN, neverRun.monitoringServiceState)

        // 2. Stale query (10 min old) during active window -> MONITORING_DELAYED
        val stale = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = true,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = true,
            lastMonitoringEventMillis = 0L,
            lastNotificationMillis = 0L,
            lastRebootRecoveryMillis = 0L,
            trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
            lastMonitoringAttemptMillis = now - 600_000L,
            lastSuccessfulUsageQueryMillis = now - 600_000L,
            lastSuccessfulEventProcessingMillis = now - 600_000L,
            nowMillis = now
        )
        assertFalse(stale.isProtectionCurrentlyActive)
        assertEquals(HealthCheckState.MONITORING_DELAYED, stale.monitoringServiceState)

        // 3. Recent successful query -> WORKING and active verified
        val healthy = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = true,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = true,
            lastMonitoringEventMillis = now - 15_000L,
            lastNotificationMillis = 0L,
            lastRebootRecoveryMillis = now - 300_000L,
            trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
            lastMonitoringAttemptMillis = now - 15_000L,
            lastSuccessfulUsageQueryMillis = now - 15_000L,
            lastSuccessfulEventProcessingMillis = now - 15_000L,
            lastHealthWorkerRunMillis = now - 60_000L,
            lastHealthWorkerSucceeded = true,
            nowMillis = now
        )
        assertTrue(healthy.isProtectionCurrentlyActive)
        assertEquals(HealthCheckState.WORKING, healthy.monitoringServiceState)
        assertEquals(HealthCheckState.WORKING, healthy.workerState)

        // 4. Master disabled -> DISABLED
        val disabled = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = false,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = false,
            lastMonitoringEventMillis = 0L,
            lastNotificationMillis = 0L,
            lastRebootRecoveryMillis = 0L,
            nowMillis = now
        )
        assertFalse(disabled.isProtectionCurrentlyActive)
        assertEquals(HealthCheckState.DISABLED, disabled.scheduleState)
        assertEquals(HealthCheckState.DISABLED, disabled.monitoringServiceState)
    }

    @Test
    fun `disabling schedule during active session closes session cleanly`(): Unit = runBlocking {
        val t0 = activeWindowStartMs
        UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                )
            },
            nowMillis = t0 + 1_000L,
            zoneId = activeUtcZone
        )
        // Disable master protection while session is active
        prefsManager.setProtectionEnabled(false)
        val afterDisable = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ -> true to emptyList() },
            nowMillis = t0 + 5_000L,
            zoneId = activeUtcZone
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, afterDisable.nextState.trackingState)
        assertNull(afterDisable.nextState.activePackageName)
        assertTrue(afterDisable.shouldCancelNotification)
        assertTrue(afterDisable.shouldCancelMonitorPulse)
        val usage = repo.allUsageEventsFlow.first()
        assertNotNull(usage.first().exitedAtMillis)
    }

    @Test
    fun `exact alarm fallback and health worker and usage event mapping work cleanly`(): Unit = runBlocking {
        // Exact alarm denied -> syncAllSchedules falls back to inexact without throwing
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        try {
            assertFalse(PermissionHelper.canScheduleExactAlarms(context))
            ProtectionScheduler.syncAllSchedules(context, nowMillis = activeWindowStartMs, zoneId = activeUtcZone)
            assertTrue(Shadows.shadowOf(alarmManager).scheduledAlarms.isNotEmpty())
        } finally {
            org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        }

        // HealthWorker execution updates health worker run telemetry
        val worker = TestListenableWorkerBuilder<ProtectionHealthWorker>(context).build()
        val workResult = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), workResult)
        val settings = prefsManager.getSnapshot()
        assertTrue(settings.lastHealthWorkerSucceeded)
        assertTrue(settings.lastHealthWorkerRunMillis > 0L)

        // UsageEvents mapping covers foreground, pause, stop, and screen off/on
        assertEquals(UsageTransitionType.FOREGROUND_RESUMED, UsageMonitorEngine.mapUsageEventType(UsageEvents.Event.ACTIVITY_RESUMED))
        assertEquals(UsageTransitionType.BACKGROUND_PAUSED, UsageMonitorEngine.mapUsageEventType(UsageEvents.Event.ACTIVITY_PAUSED))
        assertEquals(UsageTransitionType.BACKGROUND_PAUSED, UsageMonitorEngine.mapUsageEventType(UsageEvents.Event.ACTIVITY_STOPPED))
        assertEquals(UsageTransitionType.SCREEN_OFF_OR_LOCKED, UsageMonitorEngine.mapUsageEventType(16))
        assertEquals(UsageTransitionType.SCREEN_OFF_OR_LOCKED, UsageMonitorEngine.mapUsageEventType(17))
    }

    @Test
    fun `boot receiver and schedule boundary receiver update recovery and boundary telemetry`(): Unit = runBlocking {
        val bootReceiver = BootAndTimeChangeReceiver()
        bootReceiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        val boundaryReceiver = ScheduleBoundaryReceiver()
        boundaryReceiver.onReceive(context, Intent(ScheduleBoundaryReceiver.ACTION_BOUNDARY))
        val app = context.applicationContext as NeverBackApplication
        var snap = app.preferencesManager.getSnapshot()
        withTimeout(5_000L) {
            while (snap.lastRebootRecoveryMillis == 0L || snap.lastScheduleBoundaryMillis == 0L) {
                delay(50L)
                snap = app.preferencesManager.getSnapshot()
            }
        }
        assertTrue(snap.lastRebootRecoveryMillis > 0L)
        assertTrue(snap.lastScheduleBoundaryMillis > 0L)

        // Verify timezone & time changes trigger re-sync without crashing
        bootReceiver.onReceive(context, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        bootReceiver.onReceive(context, Intent(Intent.ACTION_TIME_SET))

        // Spoofed/unlisted action must be ignored and never overwrite reboot telemetry
        val recordedBefore = snap.lastRebootRecoveryMillis
        bootReceiver.onReceive(context, Intent("com.evil.SPOOFED_ACTION"))
        delay(100L)
        assertEquals(recordedBefore, app.preferencesManager.getSnapshot().lastRebootRecoveryMillis)
    }

    @Test
    fun `quiet hours suppress stage 1 notification while active session persists and InterventionActionReceiver checks sessionId`(): Unit = runBlocking {
        val t0 = activeWindowStartMs
        prefsManager.setQuietHours(enabled = true, startMinute = 19 * 60, endMinute = 22 * 60)
        val quietRes = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ ->
                true to listOf(
                    UsageTransitionEvent("com.social.app", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0)
                )
            },
            nowMillis = t0 + 1_000L,
            zoneId = activeUtcZone
        )
        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, quietRes.nextState.trackingState)
        assertNull(quietRes.notificationStageToRequest)
        assertTrue(repo.allNotificationsFlow.first().isEmpty())

        prefsManager.setQuietHours(enabled = false, startMinute = 23 * 60, endMinute = 6 * 60)
        val activeRes = UsageMonitorEngine.evaluateWithEvents(
            context = context,
            repository = repo,
            eventsProvider = { _, _ -> true to emptyList() },
            nowMillis = t0 + 5_000L,
            zoneId = activeUtcZone
        )
        assertEquals(1, activeRes.nextState.currentStage)
        val notif = repo.allNotificationsFlow.first().single()

        val app = context.applicationContext as NeverBackApplication
        NeverBackDatabase.seedDefaults(app.database)
        val sessionId = activeRes.nextState.sessionId!!
        val appNotifId = app.repository.recordNotificationRequested(
            event = notif.copy(id = 0L),
            sessionId = sessionId,
            nextStage = 1,
            requestedAtMillis = t0 + 5_000L,
            activeUsageEventId = null
        )
        val receiver = InterventionActionReceiver()
        receiver.onReceive(
            context,
            Intent(InterventionActionReceiver.ACTION_LEFT_APP).apply {
                putExtra(InterventionActionReceiver.EXTRA_EVENT_ID, appNotifId)
                putExtra(InterventionActionReceiver.EXTRA_SESSION_ID, sessionId)
            }
        )
        withTimeout(5_000L) {
            while (app.repository.allNotificationsFlow.first().firstOrNull { it.id == appNotifId }?.userAction != "LEFT_APP") {
                delay(50L)
            }
        }
        assertEquals("LEFT_APP", app.repository.allNotificationsFlow.first().first { it.id == appNotifId }.userAction)
    }

    @Test
    fun `room MIGRATION_1_2 upgrades existing v1 database without losing any user data`(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_migration_v1_v2.db")
        if (dbFile.exists()) dbFile.delete()

        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // Create minimal v1 tables matching v1 schema
                    db.execSQL("CREATE TABLE IF NOT EXISTS `user_preferences` (`id` INTEGER NOT NULL, `confirmedDayPoints` INTEGER NOT NULL, `amberDayBonusPoints` INTEGER NOT NULL, `lapseDayPoints` INTEGER NOT NULL, `unreportedDayPoints` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `protection_schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `schedule_periods` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `scheduleId` INTEGER NOT NULL, `label` TEXT NOT NULL, `startMinuteOfDay` INTEGER NOT NULL, `endMinuteOfDay` INTEGER NOT NULL, `daysOfWeekMask` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, FOREIGN KEY(`scheduleId`) REFERENCES `protection_schedules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_schedule_periods_scheduleId` ON `schedule_periods` (`scheduleId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `selected_applications` (`packageName` TEXT NOT NULL, `appLabel` TEXT NOT NULL, `isSelected` INTEGER NOT NULL, `addedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_selected_applications_packageName` ON `selected_applications` (`packageName`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_usage_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `appLabel` TEXT NOT NULL, `localDate` TEXT NOT NULL, `openedAtMillis` INTEGER NOT NULL, `exitedAtMillis` INTEGER, `estimatedDurationSeconds` INTEGER NOT NULL, `isEstimated` INTEGER NOT NULL, `reminderDisplayed` INTEGER NOT NULL, `reminderStage` INTEGER NOT NULL, `leftAfterReminder` INTEGER, `returnedToApp` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_app_usage_events_packageName` ON `app_usage_events` (`packageName`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_app_usage_events_localDate` ON `app_usage_events` (`localDate`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_app_usage_events_openedAtMillis` ON `app_usage_events` (`openedAtMillis`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `notification_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `appLabel` TEXT NOT NULL, `localDate` TEXT NOT NULL, `deliveredAtMillis` INTEGER NOT NULL, `stage` INTEGER NOT NULL, `soundLevel` INTEGER NOT NULL, `messageId` INTEGER, `messageTitle` TEXT NOT NULL, `messageBody` TEXT NOT NULL, `userAction` TEXT)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_events_localDate` ON `notification_events` (`localDate`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_events_deliveredAtMillis` ON `notification_events` (`deliveredAtMillis`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_events_packageName` ON `notification_events` (`packageName`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `message_categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `nameAr` TEXT NOT NULL, `type` TEXT NOT NULL, `isSystem` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `personal_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `categoryId` INTEGER NOT NULL, `stage` INTEGER NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `translation` TEXT, `surahName` TEXT, `ayahNumber` INTEGER, `verifiedSource` TEXT, `priority` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `isPrivate` INTEGER NOT NULL, `lastShownAtMillis` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, FOREIGN KEY(`categoryId`) REFERENCES `message_categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_personal_messages_categoryId` ON `personal_messages` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_personal_messages_stage` ON `personal_messages` (`stage`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `personal_commitments` (`id` INTEGER NOT NULL, `whyStarted` TEXT NOT NULL, `whatToImprove` TEXT NOT NULL, `commitmentMeaning` TEXT NOT NULL, `rememberInHardMoments` TEXT NOT NULL, `keepPrivate` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_reports` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localDate` TEXT NOT NULL, `status` TEXT NOT NULL, `hadSelectedAppActivity` INTEGER NOT NULL, `note` TEXT NOT NULL, `timeZoneId` TEXT NOT NULL, `isLateReport` INTEGER NOT NULL, `isEdited` INTEGER NOT NULL, `reportedAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_reports_localDate` ON `daily_reports` (`localDate`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_report_audits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localDate` TEXT NOT NULL, `previousStatus` TEXT, `newStatus` TEXT NOT NULL, `previousNote` TEXT, `newNote` TEXT NOT NULL, `changedAtMillis` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_daily_report_audits_localDate` ON `daily_report_audits` (`localDate`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `streak_records` (`id` INTEGER NOT NULL, `currentStreak` INTEGER NOT NULL, `bestStreak` INTEGER NOT NULL, `totalConfirmedDays` INTEGER NOT NULL, `totalAmberDays` INTEGER NOT NULL, `totalLapseDays` INTEGER NOT NULL, `totalUnreportedDays` INTEGER NOT NULL, `totalPoints` INTEGER NOT NULL, `lastEvaluatedDate` TEXT, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `achievements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `titleAr` TEXT NOT NULL, `description` TEXT NOT NULL, `descriptionAr` TEXT NOT NULL, `milestoneDays` INTEGER NOT NULL, `isUnlocked` INTEGER NOT NULL, `unlockedAtMillis` INTEGER, `isCustomFutureMilestone` INTEGER NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_achievements_milestoneDays` ON `achievements` (`milestoneDays`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `points_transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localDate` TEXT NOT NULL, `delta` INTEGER NOT NULL, `reason` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_points_transactions_localDate` ON `points_transactions` (`localDate`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `trigger_journal_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localDate` TEXT NOT NULL, `triggerCategory` TEXT NOT NULL, `note` TEXT NOT NULL, `madeConsciousPause` INTEGER NOT NULL, `confidenceRating` INTEGER, `createdAtMillis` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_trigger_journal_entries_localDate` ON `trigger_journal_entries` (`localDate`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_trigger_journal_entries_createdAtMillis` ON `trigger_journal_entries` (`createdAtMillis`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `alternative_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `titleAr` TEXT NOT NULL, `category` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `independence_metrics` (`id` INTEGER NOT NULL, `currentStage` TEXT NOT NULL, `reducedFrequencyOptIn` INTEGER NOT NULL, `customReminderIntervalSeconds` INTEGER NOT NULL, `decisionsBeforeReminderCount` INTEGER NOT NULL, `decisionsAfterReminderCount` INTEGER NOT NULL, `unpromptedPauseCount` INTEGER NOT NULL, `latestConfidenceRating` INTEGER, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `backup_metadata` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `backupType` TEXT NOT NULL, `recordCount` INTEGER NOT NULL, `isEncrypted` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)")

                    // Seed user data into v1 before upgrade
                    db.execSQL("INSERT INTO `daily_reports` VALUES (1, '2026-10-15', 'MAINTAINED', 0, 'Preserved note', 'UTC', 0, 0, 1000, 1000)")
                    db.execSQL("INSERT INTO `streak_records` VALUES (1, 12, 18, 12, 0, 0, 0, 120, '2026-10-15', 1000)")
                    db.execSQL("INSERT INTO `notification_events` VALUES (1, 'com.social.app', 'Social', '2026-10-15', 1000, 1, 1, NULL, 'Pause', 'Remember', 'LEFT_APP')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v1Db = helperFactory.create(config).writableDatabase
        v1Db.close()

        val migratedRoom = Room.databaseBuilder(context, NeverBackDatabase::class.java, dbFile.absolutePath)
            .addMigrations(NeverBackDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        val report = migratedRoom.commitmentAndReportDao().getReportForDate("2026-10-15")
        assertNotNull(report)
        assertEquals("Preserved note", report!!.note)
        assertEquals(CommitmentReportStatus.MAINTAINED, report.status)

        val streak = migratedRoom.streakAndAchievementDao().getStreakRecord()
        assertEquals(18, streak?.bestStreak)

        val oldNotif = migratedRoom.usageAndNotificationDao().getNotificationEventById(1L)
        assertNotNull(oldNotif)
        assertNull(oldNotif?.sessionId)

        migratedRoom.monitoringSessionDao().upsertState(
            MonitoringSessionStateEntity(trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED)
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, migratedRoom.monitoringSessionDao().getState()?.trackingState)

        migratedRoom.close()
        dbFile.delete()
        Unit
    }
}
