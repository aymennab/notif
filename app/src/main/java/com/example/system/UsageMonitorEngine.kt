package com.example.system

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.example.core.domain.ScheduleEngine
import com.example.core.domain.UsageProcessingResult
import com.example.core.domain.UsageStateProcessor
import com.example.core.domain.UsageTransitionEvent
import com.example.core.domain.UsageTransitionType
import com.example.data.local.MonitoringTrackingState
import com.example.data.local.NotificationEventEntity
import com.example.data.repository.NeverBackRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Queries UsageStatsManager using supported Android APIs ONLY during active protection periods.
 * Never intercepts app launches, never creates blocking overlays, never hides apps.
 * Persists session state in Room via [UsageStateProcessor] to prevent false exits on empty queries.
 */
object UsageMonitorEngine {

    private val monitorMutex = Mutex()
    private const val OVERLAP_LOOKBACK_MS = 5_000L
    private const val INITIAL_LOOKBACK_MS = 120_000L
    private const val MAX_LOOKBACK_MS = 3_600_000L

    suspend fun evaluateAndIntervene(
        context: Context,
        repository: NeverBackRepository,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): UsageProcessingResult {
        return evaluateWithEvents(
            context = context,
            repository = repository,
            eventsProvider = { beginMillis, endMillis ->
                queryUsageTransitionEvents(context, beginMillis, endMillis)
            },
            nowMillis = nowMillis,
            zoneId = zoneId
        )
    }

    internal suspend fun evaluateWithEvents(
        context: Context,
        repository: NeverBackRepository,
        eventsProvider: suspend (beginMillis: Long, endMillis: Long) -> Pair<Boolean, List<UsageTransitionEvent>>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        hasUsageAccessOverride: Boolean? = null
    ): UsageProcessingResult = monitorMutex.withLock {
        val settings = repository.preferencesManager.getSnapshot()
        val periods = repository.getAllPeriods()
        val selectedApps = repository.getSelectedApps().associate { it.packageName to it.appLabel }
        val prevState = repository.getMonitoringSessionState()

        val nowZoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val isActiveWindow = ScheduleEngine.isProtectionActiveAt(periods, nowZoned, settings.protectionEnabled)
        val hasUsageAccess = hasUsageAccessOverride ?: PermissionHelper.hasUsageAccess(context)

        val (querySucceeded, events) = if (hasUsageAccess && isActiveWindow && selectedApps.isNotEmpty()) {
            val anchor = when {
                prevState.lastPolledEndMillis in 1L..nowMillis ->
                    prevState.lastPolledEndMillis - OVERLAP_LOOKBACK_MS
                prevState.lastSuccessfulMonitoringMillis in 1L..nowMillis ->
                    prevState.lastSuccessfulMonitoringMillis - OVERLAP_LOOKBACK_MS
                else -> nowMillis - INITIAL_LOOKBACK_MS
            }
            val beginMillis = anchor.coerceAtLeast(nowMillis - MAX_LOOKBACK_MS).coerceAtMost(nowMillis)
            eventsProvider(beginMillis, nowMillis)
        } else {
            Pair(false, emptyList())
        }

        val inQuietHours = if (settings.quietHoursEnabled) {
            val min = nowZoned.hour * 60 + nowZoned.minute
            if (settings.quietStartMinute < settings.quietEndMinute) {
                min in settings.quietStartMinute until settings.quietEndMinute
            } else {
                min >= settings.quietStartMinute || min < settings.quietEndMinute
            }
        } else {
            false
        }

        val result = UsageStateProcessor.process(
            previousState = prevState,
            rawEvents = events,
            selectedApps = selectedApps,
            nowMillis = nowMillis,
            querySucceeded = querySucceeded,
            hasUsageAccess = hasUsageAccess,
            isProtectionWindowActive = isActiveWindow,
            repeatIntervalSeconds = settings.repeatIntervalSeconds,
            quietHoursActive = inQuietHours
        )

        val activeUsageId = repository.applyMonitoringResult(result, zoneId)

        val querySucceededTimestamp = if (hasUsageAccess && isActiveWindow && selectedApps.isNotEmpty() && querySucceeded) {
            nowMillis
        } else if (hasUsageAccess && (!isActiveWindow || selectedApps.isEmpty())) {
            // Standby evaluations still confirm processing health
            null
        } else {
            null
        }

        val processingSucceededTimestamp = if (hasUsageAccess && (querySucceeded || !isActiveWindow || selectedApps.isEmpty())) {
            nowMillis
        } else {
            null
        }

        repository.preferencesManager.recordMonitoringAttempt(
            attemptMillis = nowMillis,
            usageQueryMillis = querySucceededTimestamp,
            eventProcessingMillis = processingSucceededTimestamp
        )

        if (result.shouldCancelNotification) {
            NotificationHelper.cancelInterventionNotification(context)
        }

        var finalState = result.nextState.copy(activeUsageEventId = activeUsageId)

        val requestedStage = result.notificationStageToRequest
        val activeSession = result.activeSession
        if (requestedStage != null && activeSession != null && PermissionHelper.hasNotificationPermission(context)) {
            val message = repository.selectInterventionMessage(requestedStage)
            val todayStr = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toString()
            val notifEventId = repository.recordNotificationRequested(
                event = NotificationEventEntity(
                    packageName = activeSession.packageName,
                    appLabel = activeSession.appLabel,
                    localDate = todayStr,
                    deliveredAtMillis = nowMillis,
                    stage = message.stage,
                    soundLevel = message.soundLevel,
                    messageId = message.messageId,
                    messageTitle = message.title,
                    messageBody = message.body,
                    sessionId = activeSession.sessionId
                ),
                sessionId = activeSession.sessionId,
                nextStage = message.stage,
                requestedAtMillis = nowMillis,
                activeUsageEventId = activeUsageId
            )

            val shown = NotificationHelper.showInterventionNotification(
                context = context,
                notificationEventId = notifEventId,
                sessionId = activeSession.sessionId,
                appLabel = activeSession.appLabel,
                message = message,
                soundMode = settings.soundMode,
                sameSoundLevel = settings.sameSoundLevel,
                finalStrongAlertEnabled = settings.finalStrongAlertEnabled,
                vibrationPreset = settings.vibrationPreset,
                hideSensitiveContent = settings.notificationPrivacyHideContent
            )

            if (shown) {
                finalState = finalState.copy(
                    currentStage = message.stage,
                    lastReminderMillis = nowMillis
                )
            } else {
                repository.markNotificationAction(
                    notificationId = notifEventId,
                    action = "OS_BLOCKED",
                    sessionId = activeSession.sessionId,
                    nowMillis = nowMillis
                )
            }
        }

        if (result.shouldCancelMonitorPulse ||
            !hasUsageAccess ||
            !isActiveWindow ||
            selectedApps.isEmpty() ||
            finalState.trackingState == MonitoringTrackingState.MONITORING_UNAVAILABLE
        ) {
            ProtectionScheduler.cancelMonitorPulse(context)
        } else {
            ProtectionScheduler.syncMonitorPulseForState(
                context = context,
                isActiveWindow = isActiveWindow,
                hasUsageAccess = hasUsageAccess,
                hasSelectedApps = selectedApps.isNotEmpty(),
                repeatIntervalSeconds = settings.repeatIntervalSeconds,
                sessionState = finalState,
                nowMillis = nowMillis
            )
        }

        result.copy(nextState = finalState)
    }

    fun queryUsageTransitionEvents(
        context: Context,
        beginMillis: Long,
        endMillis: Long
    ): Pair<Boolean, List<UsageTransitionEvent>> {
        if (endMillis < beginMillis) return Pair(false, emptyList())
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return Pair(false, emptyList())

        return try {
            val events = usm.queryEvents(beginMillis, endMillis) ?: return Pair(false, emptyList())
            val event = UsageEvents.Event()
            val transitions = mutableListOf<UsageTransitionEvent>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val transitionType = mapUsageEventType(event.eventType) ?: continue
                transitions.add(
                    UsageTransitionEvent(
                        packageName = event.packageName.orEmpty(),
                        className = event.className,
                        type = transitionType,
                        timestampMillis = event.timeStamp
                    )
                )
            }
            Pair(true, transitions)
        } catch (_: SecurityException) {
            Pair(false, emptyList())
        } catch (_: Exception) {
            Pair(false, emptyList())
        }
    }

    fun mapUsageEventType(eventType: Int): UsageTransitionType? {
        if (eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
            return UsageTransitionType.FOREGROUND_RESUMED
        }
        if (eventType == UsageEvents.Event.MOVE_TO_BACKGROUND) {
            return UsageTransitionType.BACKGROUND_PAUSED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                return UsageTransitionType.FOREGROUND_RESUMED
            }
            if (eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                eventType == UsageEvents.Event.ACTIVITY_STOPPED
            ) {
                return UsageTransitionType.BACKGROUND_PAUSED
            }
        }
        return when (eventType) {
            16, // SCREEN_NON_INTERACTIVE
            17, // KEYGUARD_SHOWN
            26  // DEVICE_SHUTDOWN
            -> UsageTransitionType.SCREEN_OFF_OR_LOCKED
            15, // SCREEN_INTERACTIVE
            18  // KEYGUARD_HIDDEN
            -> UsageTransitionType.SCREEN_ON_OR_UNLOCKED
            else -> null
        }
    }
}
