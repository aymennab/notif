package com.example.system

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.example.core.domain.ScheduleEngine
import com.example.data.local.AppUsageEventEntity
import com.example.data.local.NotificationEventEntity
import com.example.data.repository.NeverBackRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Queries UsageStatsManager using supported Android APIs ONLY during active protection periods.
 * Never intercepts app launches, never creates blocking overlays, never hides apps.
 * Clearly marks usage durations as estimated.
 */
object UsageMonitorEngine {

    private const val PREFS_MONITOR_STATE = "neverback_monitor_state"
    private const val KEY_ACTIVE_PKG = "active_pkg"
    private const val KEY_ACTIVE_OPENED_AT = "active_opened_at"
    private const val KEY_ACTIVE_STAGE = "active_stage"
    private const val KEY_LAST_NOTIF_AT = "last_notif_at"
    private const val KEY_LAST_QUERY_AT = "last_query_at"
    private const val KEY_LAST_EXITED_PKG = "last_exited_pkg"

    data class ForegroundSnapshot(
        val activeSelectedPackage: String?,
        val activeSelectedLabel: String?,
        val openedAtMillis: Long?,
        val exitedPackage: String?,
        val exitedAtMillis: Long?
    )

    suspend fun evaluateAndIntervene(
        context: Context,
        repository: NeverBackRepository,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!PermissionHelper.hasUsageAccess(context)) return

        val settings = repository.preferencesManager.getSnapshot()
        val periods = repository.getAllPeriods()
        val nowZoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
        val isActiveWindow = ScheduleEngine.isProtectionActiveAt(periods, nowZoned, settings.protectionEnabled)

        val statePrefs = context.getSharedPreferences(PREFS_MONITOR_STATE, Context.MODE_PRIVATE)

        if (!isActiveWindow) {
            // Outside active protection periods: stop monitoring/reminders cleanly, preserve historical data
            clearActiveSession(statePrefs)
            NotificationHelper.cancelInterventionNotification(context)
            return
        }

        val selectedApps = repository.getSelectedApps().associateBy { it.packageName }
        if (selectedApps.isEmpty()) {
            clearActiveSession(statePrefs)
            return
        }

        val lastQuery = statePrefs.getLong(KEY_LAST_QUERY_AT, nowMillis - 120_000L)
            .coerceAtLeast(nowMillis - 3_600_000L)

        val snapshot = queryRecentSelectedAppActivity(
            context = context,
            beginMillis = lastQuery,
            endMillis = nowMillis,
            selectedLabels = selectedApps.mapValues { it.value.appLabel }
        )
        statePrefs.edit().putLong(KEY_LAST_QUERY_AT, nowMillis).apply()

        val prevActivePkg = statePrefs.getString(KEY_ACTIVE_PKG, null)
        val prevOpenedAt = statePrefs.getLong(KEY_ACTIVE_OPENED_AT, 0L)
        val prevStage = statePrefs.getInt(KEY_ACTIVE_STAGE, 0)
        val lastNotifAt = statePrefs.getLong(KEY_LAST_NOTIF_AT, 0L)

        // Check if user exited previously active selected app
        if (prevActivePkg != null && (snapshot.activeSelectedPackage == null || snapshot.activeSelectedPackage != prevActivePkg)) {
            val exitTime = snapshot.exitedAtMillis ?: nowMillis
            val existingEvent = repository.findUsageEvent(prevActivePkg, prevOpenedAt)
            if (existingEvent != null) {
                val estDurationSec = ((exitTime - existingEvent.openedAtMillis) / 1000L).coerceAtLeast(1L)
                repository.updateAppUsageEvent(
                    existingEvent.copy(
                        exitedAtMillis = exitTime,
                        estimatedDurationSeconds = estDurationSec,
                        isEstimated = true,
                        leftAfterReminder = if (existingEvent.reminderDisplayed) true else existingEvent.leftAfterReminder
                    )
                )
            }
            NotificationHelper.cancelInterventionNotification(context)
            statePrefs.edit()
                .remove(KEY_ACTIVE_PKG)
                .remove(KEY_ACTIVE_OPENED_AT)
                .putInt(KEY_ACTIVE_STAGE, 0)
                .putString(KEY_LAST_EXITED_PKG, prevActivePkg)
                .apply()
        }

        // Handle currently active selected app
        val activePkg = snapshot.activeSelectedPackage ?: return
        val activeLabel = snapshot.activeSelectedLabel ?: activePkg
        val openedAt = snapshot.openedAtMillis ?: nowMillis
        val today = LocalDate.now().toString()

        val isNewOpening = prevActivePkg != activePkg || prevOpenedAt == 0L
        val lastExitedPkg = statePrefs.getString(KEY_LAST_EXITED_PKG, null)
        val returnedToApp = isNewOpening && lastExitedPkg == activePkg

        val effectiveOpenedAt = if (isNewOpening) openedAt else prevOpenedAt

        var usageEvent = repository.findUsageEvent(activePkg, effectiveOpenedAt)
        if (usageEvent == null) {
            val newId = repository.recordAppUsageEvent(
                AppUsageEventEntity(
                    packageName = activePkg,
                    appLabel = activeLabel,
                    localDate = today,
                    openedAtMillis = effectiveOpenedAt,
                    estimatedDurationSeconds = ((nowMillis - effectiveOpenedAt) / 1000L).coerceAtLeast(1L),
                    isEstimated = true,
                    reminderDisplayed = false,
                    reminderStage = 0,
                    returnedToApp = returnedToApp
                )
            )
            usageEvent = repository.findUsageEvent(activePkg, effectiveOpenedAt)?.copy(id = newId)
        } else {
            repository.updateAppUsageEvent(
                usageEvent.copy(
                    estimatedDurationSeconds = ((nowMillis - effectiveOpenedAt) / 1000L).coerceAtLeast(1L)
                )
            )
        }

        // Quiet hours check (records telemetry, suppresses audible/banner notification)
        val inQuietHours = if (settings.quietHoursEnabled) {
            val min = nowZoned.hour * 60 + nowZoned.minute
            if (settings.quietStartMinute < settings.quietEndMinute) {
                min in settings.quietStartMinute until settings.quietEndMinute
            } else {
                min >= settings.quietStartMinute || min < settings.quietEndMinute
            }
        } else false

        if (inQuietHours) return

        val repeatIntervalMs = settings.repeatIntervalSeconds.coerceAtLeast(15) * 1000L
        val shouldDeliverNow = isNewOpening || (nowMillis - lastNotifAt >= repeatIntervalMs)
        if (!shouldDeliverNow) return

        val nextStage = if (isNewOpening) 1 else (prevStage + 1).coerceIn(1, 5)
        val message = repository.selectInterventionMessage(nextStage)

        val notifEventId = repository.recordNotificationEvent(
            NotificationEventEntity(
                packageName = activePkg,
                appLabel = activeLabel,
                localDate = today,
                deliveredAtMillis = nowMillis,
                stage = message.stage,
                soundLevel = message.soundLevel,
                messageId = message.messageId,
                messageTitle = message.title,
                messageBody = message.body
            )
        )

        val delivered = NotificationHelper.showInterventionNotification(
            context = context,
            notificationEventId = notifEventId,
            appLabel = activeLabel,
            message = message,
            soundMode = settings.soundMode,
            sameSoundLevel = settings.sameSoundLevel,
            finalStrongAlertEnabled = settings.finalStrongAlertEnabled,
            vibrationPreset = settings.vibrationPreset,
            hideSensitiveContent = settings.notificationPrivacyHideContent
        )

        if (delivered) {
            usageEvent?.let {
                repository.updateAppUsageEvent(
                    it.copy(
                        reminderDisplayed = true,
                        reminderStage = maxOf(it.reminderStage, message.stage)
                    )
                )
            }
            statePrefs.edit()
                .putString(KEY_ACTIVE_PKG, activePkg)
                .putLong(KEY_ACTIVE_OPENED_AT, effectiveOpenedAt)
                .putInt(KEY_ACTIVE_STAGE, message.stage)
                .putLong(KEY_LAST_NOTIF_AT, nowMillis)
                .apply()
        }
    }

    fun queryRecentSelectedAppActivity(
        context: Context,
        beginMillis: Long,
        endMillis: Long,
        selectedLabels: Map<String, String>
    ): ForegroundSnapshot {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return ForegroundSnapshot(null, null, null, null, null)

        val events = usm.queryEvents(beginMillis, endMillis) ?: return ForegroundSnapshot(null, null, null, null, null)
        val event = UsageEvents.Event()

        var currentForegroundPkg: String? = null
        var currentOpenedAt: Long? = null
        var lastExitedPkg: String? = null
        var lastExitedAt: Long? = null

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResumed = event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && event.eventType == UsageEvents.Event.ACTIVITY_RESUMED)
            val isPaused = event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && event.eventType == UsageEvents.Event.ACTIVITY_PAUSED)

            if (isResumed) {
                currentForegroundPkg = event.packageName
                currentOpenedAt = event.timeStamp
            } else if (isPaused && event.packageName == currentForegroundPkg) {
                if (selectedLabels.containsKey(event.packageName)) {
                    lastExitedPkg = event.packageName
                    lastExitedAt = event.timeStamp
                }
                currentForegroundPkg = null
                currentOpenedAt = null
            }
        }

        val activeLabel = currentForegroundPkg?.let { selectedLabels[it] }
        return if (activeLabel != null) {
            ForegroundSnapshot(
                activeSelectedPackage = currentForegroundPkg,
                activeSelectedLabel = activeLabel,
                openedAtMillis = currentOpenedAt,
                exitedPackage = lastExitedPkg,
                exitedAtMillis = lastExitedAt
            )
        } else {
            ForegroundSnapshot(
                activeSelectedPackage = null,
                activeSelectedLabel = null,
                openedAtMillis = null,
                exitedPackage = lastExitedPkg,
                exitedAtMillis = lastExitedAt
            )
        }
    }

    private fun clearActiveSession(prefs: android.content.SharedPreferences) {
        prefs.edit()
            .remove(KEY_ACTIVE_PKG)
            .remove(KEY_ACTIVE_OPENED_AT)
            .putInt(KEY_ACTIVE_STAGE, 0)
            .apply()
    }
}
