package com.example.core.domain

import com.example.data.local.AchievementEntity
import com.example.data.local.CommitmentReportStatus
import com.example.data.local.DailyReportEntity
import com.example.data.local.PointsTransactionEntity
import com.example.data.local.StreakRecordEntity
import com.example.data.local.UserPreferencesEntity

enum class CalendarDayState {
    CONFIRMED_CLEAN,      // Green + Check
    CONFIRMED_WITH_USAGE, // Amber + Check (still contributes to Streak!)
    REPORTED_LAPSE,       // Red + X (resets current Streak)
    UNREPORTED            // Grey + Dot (does not add or reset Streak)
}

data class StreakEvaluationResult(
    val streakRecord: StreakRecordEntity,
    val dayStates: Map<String, CalendarDayState>,
    val transactions: List<PointsTransactionEntity>,
    val newlyUnlockedMilestones: List<Int>
)

object StreakEngine {

    fun evaluate(
        reports: List<DailyReportEntity>,
        datesWithSelectedAppUsage: Set<String>,
        preferences: UserPreferencesEntity,
        existingAchievements: List<AchievementEntity>
    ): StreakEvaluationResult {
        val sortedReports = reports
            .groupBy { it.localDate }
            .values
            .map { sameDate -> sameDate.maxByOrNull { it.updatedAtMillis } ?: sameDate.first() }
            .sortedBy { it.localDate }

        var currentStreak = 0
        var bestStreak = 0
        var confirmedCleanCount = 0
        var confirmedAmberCount = 0
        var lapseCount = 0
        var unsureCount = 0
        var totalPoints = 0
        var lastEvaluatedDate: String? = null

        val dayStates = mutableMapOf<String, CalendarDayState>()
        val transactions = mutableListOf<PointsTransactionEntity>()

        for (report in sortedReports) {
            lastEvaluatedDate = report.localDate
            val hadUsage = report.hadSelectedAppActivity || datesWithSelectedAppUsage.contains(report.localDate)

            when (report.status) {
                CommitmentReportStatus.MAINTAINED -> {
                    currentStreak += 1
                    if (currentStreak > bestStreak) {
                        bestStreak = currentStreak
                    }
                    if (hadUsage) {
                        confirmedAmberCount += 1
                        dayStates[report.localDate] = CalendarDayState.CONFIRMED_WITH_USAGE
                        val pts = preferences.amberDayBonusPoints.coerceAtLeast(0)
                        totalPoints += pts
                        transactions.add(
                            PointsTransactionEntity(
                                localDate = report.localDate,
                                delta = pts,
                                reason = "Commitment confirmed (selected-app activity recorded)",
                                createdAtMillis = report.updatedAtMillis
                            )
                        )
                    } else {
                        confirmedCleanCount += 1
                        dayStates[report.localDate] = CalendarDayState.CONFIRMED_CLEAN
                        val pts = preferences.confirmedDayPoints.coerceAtLeast(0)
                        totalPoints += pts
                        transactions.add(
                            PointsTransactionEntity(
                                localDate = report.localDate,
                                delta = pts,
                                reason = "Commitment confirmed (clean day)",
                                createdAtMillis = report.updatedAtMillis
                            )
                        )
                    }
                }
                CommitmentReportStatus.NOT_MAINTAINED -> {
                    currentStreak = 0
                    lapseCount += 1
                    dayStates[report.localDate] = CalendarDayState.REPORTED_LAPSE
                    val pts = preferences.lapseDayPoints.coerceAtLeast(0)
                    totalPoints += pts
                    // Historical totalPoints and bestStreak are preserved
                }
                CommitmentReportStatus.UNSURE_OR_SKIPPED -> {
                    unsureCount += 1
                    dayStates[report.localDate] = CalendarDayState.UNREPORTED
                    // Unreported neither adds to nor resets currentStreak
                }
            }
        }

        val newlyUnlocked = existingAchievements
            .filter { !it.isUnlocked && bestStreak >= it.milestoneDays }
            .map { it.milestoneDays }

        return StreakEvaluationResult(
            streakRecord = StreakRecordEntity(
                id = 1,
                currentStreak = currentStreak,
                bestStreak = bestStreak,
                totalConfirmedDays = confirmedCleanCount + confirmedAmberCount,
                totalAmberDays = confirmedAmberCount,
                totalLapseDays = lapseCount,
                totalUnreportedDays = unsureCount,
                totalPoints = totalPoints,
                lastEvaluatedDate = lastEvaluatedDate,
                updatedAtMillis = System.currentTimeMillis()
            ),
            dayStates = dayStates,
            transactions = transactions,
            newlyUnlockedMilestones = newlyUnlocked
        )
    }

    fun resolveDayState(
        report: DailyReportEntity?,
        hadUsageOnDate: Boolean
    ): CalendarDayState {
        if (report == null) return CalendarDayState.UNREPORTED
        return when (report.status) {
            CommitmentReportStatus.MAINTAINED -> {
                if (report.hadSelectedAppActivity || hadUsageOnDate) {
                    CalendarDayState.CONFIRMED_WITH_USAGE
                } else {
                    CalendarDayState.CONFIRMED_CLEAN
                }
            }
            CommitmentReportStatus.NOT_MAINTAINED -> CalendarDayState.REPORTED_LAPSE
            CommitmentReportStatus.UNSURE_OR_SKIPPED -> CalendarDayState.UNREPORTED
        }
    }
}
