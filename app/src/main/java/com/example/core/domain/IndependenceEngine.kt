package com.example.core.domain

import com.example.data.local.CommitmentReportStatus
import com.example.data.local.DailyReportEntity
import com.example.data.local.IndependenceMetricEntity
import com.example.data.local.IndependenceStage
import com.example.data.local.NotificationEventEntity

data class IndependenceSummary(
    val currentStage: IndependenceStage,
    val suggestedEligibleStage: IndependenceStage,
    val consciousDecisionsAfterReminder: Int,
    val userReportedDecisionsBeforeReminder: Int,
    val decisionsWithoutIntervention: Int,
    val consistencyPercent: Int,
    val reminderDependenceRatio: Float,
    val latestConfidenceRating: Int?,
    val reducedFrequencyOptIn: Boolean,
    val canOfferStage3Reduction: Boolean
)

object IndependenceEngine {

    /**
     * Evaluates independence metrics honestly.
     * - Distinguishes user-reported decisions from measured notification exits.
     * - Never treats disabled permissions as independence success.
     * - Never automatically reduces protection or changes stages without user consent.
     */
    fun computeSummary(
        metric: IndependenceMetricEntity,
        reports: List<DailyReportEntity>,
        notifications: List<NotificationEventEntity>,
        permissionsAvailable: Boolean
    ): IndependenceSummary {
        val recentReports = reports.takeLast(30)
        val confirmedRecent = recentReports.count { it.status == CommitmentReportStatus.MAINTAINED }
        val consistencyPercent = if (recentReports.isEmpty()) 0 else {
            ((confirmedRecent * 100f) / recentReports.size).toInt().coerceIn(0, 100)
        }

        val cleanConfirmedDays = reports.count {
            it.status == CommitmentReportStatus.MAINTAINED && !it.hadSelectedAppActivity
        }
        val measuredExitsAfterReminder = notifications.count {
            it.userAction == "LEFT_APP" || it.userAction == "PAUSED"
        }

        val afterReminderTotal = maxOf(metric.decisionsAfterReminderCount, measuredExitsAfterReminder)
        val beforeReminderTotal = metric.decisionsBeforeReminderCount
        val withoutInterventionTotal = cleanConfirmedDays + metric.unpromptedPauseCount

        val totalDecisions = afterReminderTotal + beforeReminderTotal + withoutInterventionTotal
        val dependenceRatio = if (totalDecisions == 0) 0f else {
            (afterReminderTotal.toFloat() / totalDecisions.toFloat()).coerceIn(0f, 1f)
        }

        val eligibleStage = when {
            !permissionsAvailable && confirmedRecent < 7 -> IndependenceStage.AWARENESS
            confirmedRecent >= 28 && consistencyPercent >= 80 && beforeReminderTotal + withoutInterventionTotal >= 15 ->
                IndependenceStage.MAINTENANCE
            confirmedRecent >= 14 && consistencyPercent >= 70 && beforeReminderTotal + withoutInterventionTotal >= 6 ->
                IndependenceStage.INDEPENDENCE
            confirmedRecent >= 5 ->
                IndependenceStage.LEARNING
            else -> IndependenceStage.AWARENESS
        }

        return IndependenceSummary(
            currentStage = metric.currentStage,
            suggestedEligibleStage = eligibleStage,
            consciousDecisionsAfterReminder = afterReminderTotal,
            userReportedDecisionsBeforeReminder = beforeReminderTotal,
            decisionsWithoutIntervention = withoutInterventionTotal,
            consistencyPercent = consistencyPercent,
            reminderDependenceRatio = dependenceRatio,
            latestConfidenceRating = metric.latestConfidenceRating,
            reducedFrequencyOptIn = metric.reducedFrequencyOptIn,
            canOfferStage3Reduction = eligibleStage.stageNumber >= IndependenceStage.INDEPENDENCE.stageNumber
        )
    }
}
