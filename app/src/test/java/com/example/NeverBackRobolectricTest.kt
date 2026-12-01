package com.example

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.data.repository.NeverBackRepository
import com.example.system.HealthCheckState
import com.example.system.PermissionHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class NeverBackRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: NeverBackDatabase
    private lateinit var repo: NeverBackRepository

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NeverBackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val app = context.applicationContext as NeverBackApplication
        repo = NeverBackRepository(db, app.preferencesManager)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `seed defaults and daily report submission audit and duplicate prevention`() = runTest {
        NeverBackDatabase.seedDefaults(db)
        val periods = repo.getAllPeriods()
        assertEquals(2, periods.size)
        assertTrue(periods.any { it.startMinuteOfDay == 19 * 60 && it.endMinuteOfDay == 2 * 60 })
        assertTrue(periods.any { it.startMinuteOfDay == 12 * 60 && it.endMinuteOfDay == 16 * 60 })

        val msgs = repo.allMessagesFlow.first()
        assertTrue(msgs.any { it.surahName?.contains("Al-Hashr") == true })

        // Submit late report then edit it -> audit record saved, no duplicate row
        repo.submitDailyReport("2026-11-10", CommitmentReportStatus.MAINTAINED, "First note", todayDate = "2026-11-15")
        repo.submitDailyReport("2026-11-10", CommitmentReportStatus.NOT_MAINTAINED, "Updated note", todayDate = "2026-11-15")

        val allReports = repo.allReportsFlow.first()
        assertEquals(1, allReports.size)
        assertTrue(allReports.first().isEdited)
        assertEquals(CommitmentReportStatus.NOT_MAINTAINED, allReports.first().status)

        val audits = repo.observeAuditsForDate("2026-11-10").first()
        assertEquals(1, audits.size)
        assertEquals(CommitmentReportStatus.MAINTAINED, audits.first().previousStatus)
        assertEquals(CommitmentReportStatus.NOT_MAINTAINED, audits.first().newStatus)
    }

    @Test
    fun `protection health honestly reports missing permissions`() {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        Shadows.shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_DEFAULT
        )

        val health = PermissionHelper.buildProtectionHealthStatus(
            context = context,
            protectionMasterEnabled = true,
            hasEnabledSchedulePeriods = true,
            hasSelectedApps = true,
            isCurrentlyInActiveWindow = true,
            lastMonitoringEventMillis = 0L,
            lastNotificationMillis = 0L,
            lastRebootRecoveryMillis = 0L
        )
        // Without Usage Access granted, it must never falsely report WORKING
        assertEquals(HealthCheckState.PERMISSION_MISSING, health.usageAccessState)
        assertEquals(HealthCheckState.MONITORING_UNAVAILABLE, health.monitoringServiceState)
        assertFalse(health.isProtectionCurrentlyActive)
    }

    @Test
    fun `compose navigation and daily report CUJ updates streak immediately`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_current_streak_value").assertIsDisplayed()

        // Open daily report dialog on Home and submit maintained commitment
        composeRule.onNodeWithTag("home_submit_report_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_choice_maintained").performScrollTo().performClick()
        composeRule.onNodeWithTag("submit_daily_report_confirm_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_current_streak_value")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("1")

        // Navigate across all 5 main bottom nav items
        composeRule.onNodeWithTag("nav_calendar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("calendar_prev_month").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_statistics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stats_tab_Weekly").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_library").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_search_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_protection_switch").assertIsDisplayed()
    }
}
