package com.example.core.domain

import com.example.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class UsageStateProcessorTest {

    private val selected = mapOf(
        "com.social.a" to "Social A",
        "com.video.b" to "Video B"
    )

    private fun nextIdGen(): () -> String {
        var counter = 0
        return { "session-${++counter}" }
    }

    @Test
    fun `empty query preserves ACTIVE_LAST_KNOWN and continues escalation without false exit`() {
        val idGen = nextIdGen()
        val t0 = 1_000_000L

        // Poll 1: App A opens -> ACTIVE_CONFIRMED, requests stage 1
        val r1 = UsageStateProcessor.process(
            previousState = MonitoringSessionStateEntity(),
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "MainActivity", UsageTransitionType.FOREGROUND_RESUMED, t0)
            ),
            selectedApps = selected,
            nowMillis = t0 + 1_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, r1.nextState.trackingState)
        assertEquals("session-1", r1.nextState.sessionId)
        assertEquals(1, r1.notificationStageToRequest)

        // Simulate Stage 1 notification requested
        val stateAfterStage1 = r1.nextState.copy(
            currentStage = 1,
            lastReminderMillis = t0 + 1_000L,
            activeUsageEventId = 10L
        )

        // Poll 2 at +30s with EMPTY UsageEvents -> stays ACTIVE_LAST_KNOWN, no new stage yet
        val r2 = UsageStateProcessor.process(
            previousState = stateAfterStage1,
            rawEvents = emptyList(),
            selectedApps = selected,
            nowMillis = t0 + 31_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.ACTIVE_LAST_KNOWN, r2.nextState.trackingState)
        assertEquals("com.social.a", r2.nextState.activePackageName)
        assertEquals("session-1", r2.nextState.sessionId)
        assertTrue(r2.closedSessions.isEmpty())
        assertFalse(r2.shouldCancelNotification)
        assertNull(r2.notificationStageToRequest)

        // Poll 3 at +61s with EMPTY UsageEvents -> stays ACTIVE_LAST_KNOWN and escalates to Stage 2
        val r3 = UsageStateProcessor.process(
            previousState = r2.nextState,
            rawEvents = emptyList(),
            selectedApps = selected,
            nowMillis = t0 + 61_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.ACTIVE_LAST_KNOWN, r3.nextState.trackingState)
        assertEquals("session-1", r3.nextState.sessionId)
        assertEquals(2, r3.notificationStageToRequest)
        assertTrue(r3.closedSessions.isEmpty())
    }

    @Test
    fun `multi-activity transition inside same package preserves active session and stage`() {
        val idGen = nextIdGen()
        val t0 = 2_000_000L

        val initialState = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            activeAppLabel = "Social A",
            activeClassName = "FeedActivity",
            sessionId = "session-1",
            sessionStartMillis = t0,
            activeUsageEventId = 42L,
            lastSuccessfulMonitoringMillis = t0 + 5_000L,
            lastObservedTransitionMillis = t0,
            lastObservedEventTimestampMillis = t0,
            lastPolledEndMillis = t0 + 5_000L,
            protectionActiveWindow = true,
            currentStage = 2,
            lastReminderMillis = t0 + 60_000L
        )

        // FeedActivity pauses and ReelsActivity resumes 200ms later inside the same package
        val r = UsageStateProcessor.process(
            previousState = initialState,
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "FeedActivity", UsageTransitionType.BACKGROUND_PAUSED, t0 + 65_000L),
                UsageTransitionEvent("com.social.a", "ReelsActivity", UsageTransitionType.FOREGROUND_RESUMED, t0 + 65_200L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 66_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )

        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, r.nextState.trackingState)
        assertEquals("com.social.a", r.nextState.activePackageName)
        assertEquals("ReelsActivity", r.nextState.activeClassName)
        assertEquals("session-1", r.nextState.sessionId)
        assertEquals(2, r.nextState.currentStage)
        assertTrue(r.closedSessions.isEmpty())
        assertFalse(r.shouldCancelNotification)
    }

    @Test
    fun `rapid switching between selected app A and selected app B closes A and starts B at stage 1`() {
        val idGen = nextIdGen()
        val t0 = 3_000_000L
        val stateA = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            activeAppLabel = "Social A",
            sessionId = "session-0",
            sessionStartMillis = t0,
            activeUsageEventId = 100L,
            lastSuccessfulMonitoringMillis = t0 + 10_000L,
            lastObservedTransitionMillis = t0,
            lastObservedEventTimestampMillis = t0,
            lastPolledEndMillis = t0 + 10_000L,
            protectionActiveWindow = true,
            currentStage = 3,
            lastReminderMillis = t0 + 120_000L
        )

        val r = UsageStateProcessor.process(
            previousState = stateA,
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.BACKGROUND_PAUSED, t0 + 130_000L),
                UsageTransitionEvent("com.video.b", "Player", UsageTransitionType.FOREGROUND_RESUMED, t0 + 130_300L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 131_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )

        assertEquals(1, r.closedSessions.size)
        assertEquals("com.social.a", r.closedSessions.first().packageName)
        assertEquals(3, r.closedSessions.first().reminderStage)
        assertEquals("com.video.b", r.nextState.activePackageName)
        assertEquals("session-1", r.nextState.sessionId)
        assertNotEquals(stateA.sessionId, r.nextState.sessionId)
        assertEquals(1, r.notificationStageToRequest)
    }

    @Test
    fun `switching from selected app to non-selected launcher ends session and returning starts fresh stage 1`() {
        val idGen = nextIdGen()
        val t0 = 4_000_000L
        val stateA = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            activeAppLabel = "Social A",
            sessionId = "session-0",
            sessionStartMillis = t0,
            activeUsageEventId = 101L,
            lastSuccessfulMonitoringMillis = t0 + 5_000L,
            lastObservedTransitionMillis = t0,
            lastObservedEventTimestampMillis = t0,
            lastPolledEndMillis = t0 + 5_000L,
            protectionActiveWindow = true,
            currentStage = 4,
            lastReminderMillis = t0 + 180_000L
        )

        val exitRes = UsageStateProcessor.process(
            previousState = stateA,
            rawEvents = listOf(
                UsageTransitionEvent("com.android.launcher3", "Launcher", UsageTransitionType.FOREGROUND_RESUMED, t0 + 190_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 191_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )

        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, exitRes.nextState.trackingState)
        assertNull(exitRes.nextState.activePackageName)
        assertNull(exitRes.nextState.sessionId)
        assertTrue(exitRes.shouldCancelNotification)
        assertEquals(1, exitRes.closedSessions.size)

        // User re-opens Social A
        val returnRes = UsageStateProcessor.process(
            previousState = exitRes.nextState,
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0 + 220_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 221_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.ACTIVE_CONFIRMED, returnRes.nextState.trackingState)
        assertEquals("session-1", returnRes.nextState.sessionId)
        assertNotEquals(stateA.sessionId, returnRes.nextState.sessionId)
        assertEquals(1, returnRes.notificationStageToRequest)
        assertTrue(returnRes.activeSession!!.returnedToApp)
    }

    @Test
    fun `out of order and duplicate events resolve deterministically`() {
        val idGen = nextIdGen()
        val t0 = 5_000_000L
        val r = UsageStateProcessor.process(
            previousState = MonitoringSessionStateEntity(),
            rawEvents = listOf(
                // Out-of-order: exit listed before earlier resume, plus duplicate resume
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.BACKGROUND_PAUSED, t0 + 5_000L),
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0 + 1_000L),
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0 + 1_000L),
                UsageTransitionEvent("com.video.b", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0 + 6_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 7_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )

        assertEquals(1, r.closedSessions.size)
        assertEquals("com.social.a", r.closedSessions.first().packageName)
        assertEquals("com.video.b", r.nextState.activePackageName)
        assertEquals(1, r.notificationStageToRequest)
    }

    @Test
    fun `screen off closes active session and missing exit exceeds staleness limit into UNKNOWN`() {
        val idGen = nextIdGen()
        val t0 = 6_000_000L
        val activeState = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            activeAppLabel = "Social A",
            sessionId = "session-1",
            sessionStartMillis = t0,
            lastSuccessfulMonitoringMillis = t0 + 1_000L,
            lastObservedTransitionMillis = t0,
            lastPolledEndMillis = t0 + 1_000L,
            protectionActiveWindow = true,
            currentStage = 2,
            lastReminderMillis = t0 + 60_000L
        )

        val screenOffRes = UsageStateProcessor.process(
            previousState = activeState,
            rawEvents = listOf(
                UsageTransitionEvent("android", null, UsageTransitionType.SCREEN_OFF_OR_LOCKED, t0 + 70_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 71_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, screenOffRes.nextState.trackingState)
        assertTrue(screenOffRes.shouldCancelNotification)
        assertEquals(1, screenOffRes.closedSessions.size)

        // Missing exit event beyond maxUnconfirmedActiveMs -> UNKNOWN, does not repeat forever
        val staleRes = UsageStateProcessor.process(
            previousState = activeState,
            rawEvents = emptyList(),
            selectedApps = selected,
            nowMillis = t0 + 20 * 60_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            maxPollGapMs = 30 * 60_000L,
            maxUnconfirmedActiveMs = 15 * 60_000L,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.UNKNOWN, staleRes.nextState.trackingState)
        assertNull(staleRes.nextState.activePackageName)
        assertNull(staleRes.notificationStageToRequest)
        assertTrue(staleRes.shouldCancelNotification)
    }

    @Test
    fun `permission revocation transitions to MONITORING_UNAVAILABLE and cancels pulses`() {
        val t0 = 7_000_000L
        val activeState = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            sessionId = "session-1",
            sessionStartMillis = t0,
            currentStage = 2
        )
        val revokedRes = UsageStateProcessor.process(
            previousState = activeState,
            rawEvents = emptyList(),
            selectedApps = selected,
            nowMillis = t0 + 10_000L,
            querySucceeded = false,
            hasUsageAccess = false,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false
        )
        assertEquals(MonitoringTrackingState.MONITORING_UNAVAILABLE, revokedRes.nextState.trackingState)
        assertNull(revokedRes.nextState.activePackageName)
        assertTrue(revokedRes.shouldCancelNotification)
        assertTrue(revokedRes.shouldCancelMonitorPulse)
    }

    @Test
    fun `schedule boundaries handle 19_00-02_00 overnight 12_00-16_00 adjacent disabled and DST`() {
        val periods = listOf(
            SchedulePeriodEntity(1, 1, "Overnight", 19 * 60, 2 * 60, 0b1111111, true),
            SchedulePeriodEntity(2, 1, "Midday", 12 * 60, 16 * 60, 0b1111111, true),
            SchedulePeriodEntity(3, 1, "Adjacent", 16 * 60, 17 * 60, 0b1111111, true),
            SchedulePeriodEntity(4, 1, "Disabled", 9 * 60, 11 * 60, 0b1111111, false)
        )
        val utc = ZoneId.of("UTC")
        assertFalse(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 10, 0, 0, 0, utc)))
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 12, 0, 0, 0, utc)))
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 16, 0, 0, 0, utc)))
        assertFalse(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 17, 0, 0, 0, utc)))
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 19, 0, 0, 0, utc)))
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 2, 23, 59, 0, 0, utc)))
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 3, 0, 0, 0, 0, utc)))
        assertFalse(ScheduleEngine.isProtectionActiveAt(periods, ZonedDateTime.of(2026, 11, 3, 2, 0, 0, 0, utc)))

        // DST transition in America/New_York (2026-11-01 fall back at 02:00)
        val ny = ZoneId.of("America/New_York")
        val dstEarlyMorning = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, ny)
        assertTrue(ScheduleEngine.isProtectionActiveAt(periods, dstEarlyMorning))
        val nextAfterDst = ScheduleEngine.nextBoundaryAfter(periods, dstEarlyMorning)
        assertNotNull(nextAfterDst)
        assertEquals(2, nextAfterDst!!.hour)
    }

    @Test
    fun `streak and calendar isolate telemetry from commitment status and handle year boundaries`() {
        val prefs = UserPreferencesEntity()
        val reports = listOf(
            DailyReportEntity(localDate = "2026-12-30", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-12-31", status = CommitmentReportStatus.MAINTAINED),
            // Duplicate date entry should keep latest updatedAtMillis without double-counting
            DailyReportEntity(localDate = "2027-01-01", status = CommitmentReportStatus.NOT_MAINTAINED, updatedAtMillis = 100L),
            DailyReportEntity(localDate = "2027-01-01", status = CommitmentReportStatus.MAINTAINED, updatedAtMillis = 200L)
        )
        // Selected app usage recorded on 2026-12-31 and an unreported day 2027-01-02
        val usageDates = setOf("2026-12-31", "2027-01-02")

        val eval = StreakEngine.evaluate(reports, usageDates, prefs, emptyList())
        assertEquals(3, eval.streakRecord.currentStreak)
        assertEquals(CalendarDayState.CONFIRMED_CLEAN, eval.dayStates["2026-12-30"])
        assertEquals(CalendarDayState.CONFIRMED_WITH_USAGE, eval.dayStates["2026-12-31"])
        assertEquals(CalendarDayState.CONFIRMED_CLEAN, eval.dayStates["2027-01-01"])
        // Telemetry on unreported day 2027-01-02 never creates a lapse or reported success
        assertNull(eval.dayStates["2027-01-02"])
        assertEquals(CalendarDayState.UNREPORTED, StreakEngine.resolveDayState(null, hadUsageOnDate = true))
    }

    @Test
    fun `overlapping lookback query replaying prior exit before active session does not reset stage`() {
        val idGen = nextIdGen()
        val t0 = 8_000_000L

        // Poll 1 processed App A@t0 -> Launcher@t0+500 -> App A@t0+1000
        val poll1 = UsageStateProcessor.process(
            previousState = MonitoringSessionStateEntity(),
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0),
                UsageTransitionEvent("com.android.launcher", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0 + 500L),
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0 + 1_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 1_200L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        val afterStage1 = poll1.nextState.copy(currentStage = 1, lastReminderMillis = t0 + 1_200L, activeUsageEventId = 77L)
        val originalSessionId = afterStage1.sessionId

        // Poll 2 at +62s receives overlapping 5s lookback including Launcher@t0+500 and App A@t0+1000
        val poll2 = UsageStateProcessor.process(
            previousState = afterStage1,
            rawEvents = listOf(
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0),
                UsageTransitionEvent("com.android.launcher", "Home", UsageTransitionType.FOREGROUND_RESUMED, t0 + 500L),
                UsageTransitionEvent("com.social.a", "Main", UsageTransitionType.FOREGROUND_RESUMED, t0 + 1_000L)
            ),
            selectedApps = selected,
            nowMillis = t0 + 62_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )

        assertTrue(poll2.closedSessions.isEmpty())
        assertEquals(originalSessionId, poll2.nextState.sessionId)
        assertEquals(MonitoringTrackingState.ACTIVE_LAST_KNOWN, poll2.nextState.trackingState)
        assertEquals(2, poll2.notificationStageToRequest)
    }

    @Test
    fun `deselecting active app closes its session cleanly even when another app stays selected`() {
        val idGen = nextIdGen()
        val t0 = 9_000_000L
        val activeState = MonitoringSessionStateEntity(
            trackingState = MonitoringTrackingState.ACTIVE_CONFIRMED,
            activePackageName = "com.social.a",
            activeAppLabel = "Social A",
            sessionId = "session-active",
            sessionStartMillis = t0,
            activeUsageEventId = 88L,
            lastSuccessfulMonitoringMillis = t0 + 5_000L,
            lastObservedTransitionMillis = t0,
            lastObservedEventTimestampMillis = t0,
            lastPolledEndMillis = t0 + 5_000L,
            protectionActiveWindow = true,
            currentStage = 2,
            lastReminderMillis = t0 + 60_000L
        )

        val partialDeselect = UsageStateProcessor.process(
            previousState = activeState,
            rawEvents = emptyList(),
            selectedApps = mapOf("com.video.b" to "Video B"),
            nowMillis = t0 + 65_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, partialDeselect.nextState.trackingState)
        assertNull(partialDeselect.nextState.activePackageName)
        assertTrue(partialDeselect.shouldCancelNotification)
        assertEquals(1, partialDeselect.closedSessions.size)
        assertEquals("com.social.a", partialDeselect.closedSessions.first().packageName)

        val fullDeselect = UsageStateProcessor.process(
            previousState = activeState,
            rawEvents = emptyList(),
            selectedApps = emptyMap(),
            nowMillis = t0 + 65_000L,
            querySucceeded = true,
            hasUsageAccess = true,
            isProtectionWindowActive = true,
            repeatIntervalSeconds = 60,
            quietHoursActive = false,
            sessionIdGenerator = idGen
        )
        assertEquals(MonitoringTrackingState.INACTIVE_CONFIRMED, fullDeselect.nextState.trackingState)
        assertEquals(1, fullDeselect.closedSessions.size)
        assertTrue(fullDeselect.shouldCancelNotification)
    }
}
