package com.example.core.domain

import com.example.data.local.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakEngineTest {

    private val defaultPrefs = UserPreferencesEntity(
        confirmedDayPoints = 10,
        amberDayBonusPoints = 3,
        lapseDayPoints = 0,
        unreportedDayPoints = 0
    )

    private fun baseAchievements(): List<AchievementEntity> = listOf(
        AchievementEntity(title = "3 Days", titleAr = "٣", description = "", descriptionAr = "", milestoneDays = 3),
        AchievementEntity(title = "7 Days", titleAr = "٧", description = "", descriptionAr = "", milestoneDays = 7)
    )

    @Test
    fun `first successful day sets streak to 1 and awards 10 points`() {
        val reports = listOf(
            DailyReportEntity(localDate = "2026-11-01", status = CommitmentReportStatus.MAINTAINED)
        )
        val result = StreakEngine.evaluate(reports, emptySet(), defaultPrefs, baseAchievements())
        assertEquals(1, result.streakRecord.currentStreak)
        assertEquals(1, result.streakRecord.bestStreak)
        assertEquals(10, result.streakRecord.totalPoints)
        assertEquals(CalendarDayState.CONFIRMED_CLEAN, result.dayStates["2026-11-01"])
    }

    @Test
    fun `consecutive successful days increment streak and unlock milestone`() {
        val reports = listOf(
            DailyReportEntity(localDate = "2026-11-01", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-02", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-03", status = CommitmentReportStatus.MAINTAINED)
        )
        val result = StreakEngine.evaluate(reports, emptySet(), defaultPrefs, baseAchievements())
        assertEquals(3, result.streakRecord.currentStreak)
        assertEquals(3, result.streakRecord.bestStreak)
        assertEquals(30, result.streakRecord.totalPoints)
        assertTrue(result.newlyUnlockedMilestones.contains(3))
    }

    @Test
    fun `amber successful day contributes to streak and awards configurable partial bonus`() {
        val reports = listOf(
            DailyReportEntity(localDate = "2026-11-01", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-02", status = CommitmentReportStatus.MAINTAINED, hadSelectedAppActivity = true)
        )
        val result = StreakEngine.evaluate(reports, setOf("2026-11-02"), defaultPrefs, baseAchievements())
        assertEquals(2, result.streakRecord.currentStreak)
        assertEquals(1, result.streakRecord.totalAmberDays)
        assertEquals(13, result.streakRecord.totalPoints)
        assertEquals(CalendarDayState.CONFIRMED_WITH_USAGE, result.dayStates["2026-11-02"])
    }

    @Test
    fun `user reported lapse resets current streak but preserves best streak and cumulative points`() {
        val reports = listOf(
            DailyReportEntity(localDate = "2026-11-01", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-02", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-03", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-04", status = CommitmentReportStatus.NOT_MAINTAINED),
            DailyReportEntity(localDate = "2026-11-05", status = CommitmentReportStatus.MAINTAINED)
        )
        val result = StreakEngine.evaluate(reports, emptySet(), defaultPrefs, baseAchievements())
        assertEquals(1, result.streakRecord.currentStreak)
        assertEquals(3, result.streakRecord.bestStreak)
        assertEquals(40, result.streakRecord.totalPoints)
        assertEquals(1, result.streakRecord.totalLapseDays)
        assertEquals(CalendarDayState.REPORTED_LAPSE, result.dayStates["2026-11-04"])
    }

    @Test
    fun `unreported or unsure day neither increments nor resets streak`() {
        val reports = listOf(
            DailyReportEntity(localDate = "2026-11-01", status = CommitmentReportStatus.MAINTAINED),
            DailyReportEntity(localDate = "2026-11-02", status = CommitmentReportStatus.UNSURE_OR_SKIPPED),
            DailyReportEntity(localDate = "2026-11-03", status = CommitmentReportStatus.MAINTAINED)
        )
        val result = StreakEngine.evaluate(reports, emptySet(), defaultPrefs, baseAchievements())
        assertEquals(2, result.streakRecord.currentStreak)
        assertEquals(20, result.streakRecord.totalPoints)
        assertEquals(1, result.streakRecord.totalUnreportedDays)
        assertEquals(CalendarDayState.UNREPORTED, result.dayStates["2026-11-02"])
    }
}
