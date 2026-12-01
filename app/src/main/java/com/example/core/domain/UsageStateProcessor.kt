package com.example.core.domain

import com.example.data.local.MonitoringSessionStateEntity
import com.example.data.local.MonitoringTrackingState
import java.util.UUID

enum class UsageTransitionType(val sortOrder: Int) {
    SCREEN_OFF_OR_LOCKED(0),
    BACKGROUND_PAUSED(1),
    FOREGROUND_RESUMED(2),
    SCREEN_ON_OR_UNLOCKED(3)
}

data class UsageTransitionEvent(
    val packageName: String,
    val className: String? = null,
    val type: UsageTransitionType,
    val timestampMillis: Long
)

data class ClosedUsageSessionRecord(
    val usageEventId: Long?,
    val packageName: String,
    val appLabel: String,
    val openedAtMillis: Long,
    val exitedAtMillis: Long?,
    val estimatedDurationSeconds: Long,
    val leftAfterReminder: Boolean,
    val returnedToApp: Boolean,
    val reminderDisplayed: Boolean,
    val reminderStage: Int
)

data class ActiveUsageSessionRecord(
    val existingUsageEventId: Long?,
    val packageName: String,
    val appLabel: String,
    val sessionId: String,
    val openedAtMillis: Long,
    val estimatedDurationSeconds: Long,
    val returnedToApp: Boolean
)

data class UsageProcessingResult(
    val nextState: MonitoringSessionStateEntity,
    val closedSessions: List<ClosedUsageSessionRecord>,
    val activeSession: ActiveUsageSessionRecord?,
    val notificationStageToRequest: Int?,
    val shouldCancelNotification: Boolean,
    val shouldCancelMonitorPulse: Boolean
)

object UsageStateProcessor {

    const val DEFAULT_MULTI_ACTIVITY_GRACE_MS = 1_500L
    const val DEFAULT_MAX_POLL_GAP_MS = 5 * 60_000L
    const val DEFAULT_MAX_UNCONFIRMED_ACTIVE_MS = 15 * 60_000L
    const val DEFAULT_MIN_REPEAT_INTERVAL_SECONDS = 15

    fun process(
        previousState: MonitoringSessionStateEntity,
        rawEvents: List<UsageTransitionEvent>,
        selectedApps: Map<String, String>,
        nowMillis: Long,
        querySucceeded: Boolean,
        hasUsageAccess: Boolean,
        isProtectionWindowActive: Boolean,
        repeatIntervalSeconds: Int,
        quietHoursActive: Boolean,
        multiActivityGraceMs: Long = DEFAULT_MULTI_ACTIVITY_GRACE_MS,
        maxPollGapMs: Long = DEFAULT_MAX_POLL_GAP_MS,
        maxUnconfirmedActiveMs: Long = DEFAULT_MAX_UNCONFIRMED_ACTIVE_MS,
        sessionIdGenerator: () -> String = { UUID.randomUUID().toString() }
    ): UsageProcessingResult {
        val repeatIntervalMs = repeatIntervalSeconds.coerceAtLeast(DEFAULT_MIN_REPEAT_INTERVAL_SECONDS) * 1000L
        val effectiveMaxPollGapMs = maxOf(maxPollGapMs, repeatIntervalMs * 3L)

        // 1. Permission missing or revoked -> stop claims, clear live session, preserve history
        if (!hasUsageAccess) {
            val hadActive = previousState.activePackageName != null || previousState.sessionId != null
            return UsageProcessingResult(
                nextState = previousState.copy(
                    trackingState = MonitoringTrackingState.MONITORING_UNAVAILABLE,
                    activePackageName = null,
                    activeAppLabel = null,
                    activeClassName = null,
                    sessionId = null,
                    sessionStartMillis = 0L,
                    activeUsageEventId = null,
                    protectionActiveWindow = isProtectionWindowActive,
                    currentStage = 0,
                    lastReminderMillis = 0L,
                    updatedAtMillis = nowMillis
                ),
                closedSessions = emptyList(),
                activeSession = null,
                notificationStageToRequest = null,
                shouldCancelNotification = hadActive,
                shouldCancelMonitorPulse = true
            )
        }

        // 2. Outside protection period or master protection disabled -> end active session cleanly
        if (!isProtectionWindowActive) {
            val closed = mutableListOf<ClosedUsageSessionRecord>()
            if (previousState.activePackageName != null &&
                (previousState.trackingState == MonitoringTrackingState.ACTIVE_CONFIRMED ||
                    previousState.trackingState == MonitoringTrackingState.ACTIVE_LAST_KNOWN)
            ) {
                val safeExit = maxOf(nowMillis, previousState.sessionStartMillis + 1000L)
                val estSec = ((safeExit - previousState.sessionStartMillis) / 1000L).coerceAtLeast(1L)
                closed.add(
                    ClosedUsageSessionRecord(
                        usageEventId = previousState.activeUsageEventId,
                        packageName = previousState.activePackageName,
                        appLabel = previousState.activeAppLabel ?: previousState.activePackageName,
                        openedAtMillis = previousState.sessionStartMillis,
                        exitedAtMillis = safeExit,
                        estimatedDurationSeconds = estSec,
                        leftAfterReminder = previousState.currentStage > 0,
                        returnedToApp = false,
                        reminderDisplayed = previousState.currentStage > 0,
                        reminderStage = previousState.currentStage
                    )
                )
            }
            return UsageProcessingResult(
                nextState = previousState.copy(
                    trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
                    activePackageName = null,
                    activeAppLabel = null,
                    activeClassName = null,
                    sessionId = null,
                    sessionStartMillis = 0L,
                    activeUsageEventId = null,
                    protectionActiveWindow = false,
                    currentStage = 0,
                    lastReminderMillis = 0L,
                    lastExitedPackageName = previousState.activePackageName ?: previousState.lastExitedPackageName,
                    lastExitedAtMillis = if (closed.isNotEmpty()) nowMillis else previousState.lastExitedAtMillis,
                    updatedAtMillis = nowMillis
                ),
                closedSessions = closed,
                activeSession = null,
                notificationStageToRequest = null,
                shouldCancelNotification = true,
                shouldCancelMonitorPulse = true
            )
        }

        // 3. No selected apps configured -> close any live session, inactive, cancel notifications
        if (selectedApps.isEmpty()) {
            val closed = mutableListOf<ClosedUsageSessionRecord>()
            if (previousState.activePackageName != null &&
                (previousState.trackingState == MonitoringTrackingState.ACTIVE_CONFIRMED ||
                    previousState.trackingState == MonitoringTrackingState.ACTIVE_LAST_KNOWN)
            ) {
                val safeExit = maxOf(nowMillis, previousState.sessionStartMillis + 1000L)
                val estSec = ((safeExit - previousState.sessionStartMillis) / 1000L).coerceAtLeast(1L)
                closed.add(
                    ClosedUsageSessionRecord(
                        usageEventId = previousState.activeUsageEventId,
                        packageName = previousState.activePackageName,
                        appLabel = previousState.activeAppLabel ?: previousState.activePackageName,
                        openedAtMillis = previousState.sessionStartMillis,
                        exitedAtMillis = safeExit,
                        estimatedDurationSeconds = estSec,
                        leftAfterReminder = previousState.currentStage > 0,
                        returnedToApp = false,
                        reminderDisplayed = previousState.currentStage > 0,
                        reminderStage = previousState.currentStage
                    )
                )
            }
            return UsageProcessingResult(
                nextState = previousState.copy(
                    trackingState = MonitoringTrackingState.INACTIVE_CONFIRMED,
                    activePackageName = null,
                    activeAppLabel = null,
                    activeClassName = null,
                    sessionId = null,
                    sessionStartMillis = 0L,
                    activeUsageEventId = null,
                    protectionActiveWindow = true,
                    currentStage = 0,
                    lastReminderMillis = 0L,
                    lastExitedPackageName = previousState.activePackageName ?: previousState.lastExitedPackageName,
                    lastExitedAtMillis = if (closed.isNotEmpty()) nowMillis else previousState.lastExitedAtMillis,
                    updatedAtMillis = nowMillis
                ),
                closedSessions = closed,
                activeSession = null,
                notificationStageToRequest = null,
                shouldCancelNotification = true,
                shouldCancelMonitorPulse = true
            )
        }

        // 4. Clock rolled backwards significantly -> invalidate stale foreground state honestly
        if (previousState.lastSuccessfulMonitoringMillis > nowMillis + 60_000L) {
            return UsageProcessingResult(
                nextState = previousState.copy(
                    trackingState = MonitoringTrackingState.UNKNOWN,
                    activePackageName = null,
                    activeAppLabel = null,
                    activeClassName = null,
                    sessionId = null,
                    sessionStartMillis = 0L,
                    activeUsageEventId = null,
                    lastSuccessfulMonitoringMillis = nowMillis,
                    lastPolledEndMillis = nowMillis,
                    protectionActiveWindow = true,
                    currentStage = 0,
                    lastReminderMillis = 0L,
                    updatedAtMillis = nowMillis
                ),
                closedSessions = emptyList(),
                activeSession = null,
                notificationStageToRequest = null,
                shouldCancelNotification = true,
                shouldCancelMonitorPulse = false
            )
        }

        // 5. Query failure -> handle staleness honestly, never fabricate exit or repeat indefinitely
        if (!querySucceeded) {
            val pollGap = if (previousState.lastSuccessfulMonitoringMillis > 0L) {
                nowMillis - previousState.lastSuccessfulMonitoringMillis
            } else Long.MAX_VALUE
            val isStale = pollGap > effectiveMaxPollGapMs
            val nextTracking = when {
                isStale -> MonitoringTrackingState.UNKNOWN
                previousState.activePackageName != null -> MonitoringTrackingState.ACTIVE_LAST_KNOWN
                else -> MonitoringTrackingState.UNKNOWN
            }
            return UsageProcessingResult(
                nextState = previousState.copy(
                    trackingState = nextTracking,
                    activePackageName = if (isStale) null else previousState.activePackageName,
                    activeAppLabel = if (isStale) null else previousState.activeAppLabel,
                    activeClassName = if (isStale) null else previousState.activeClassName,
                    sessionId = if (isStale) null else previousState.sessionId,
                    sessionStartMillis = if (isStale) 0L else previousState.sessionStartMillis,
                    activeUsageEventId = if (isStale) null else previousState.activeUsageEventId,
                    protectionActiveWindow = true,
                    currentStage = if (isStale) 0 else previousState.currentStage,
                    lastReminderMillis = if (isStale) 0L else previousState.lastReminderMillis,
                    updatedAtMillis = nowMillis
                ),
                closedSessions = emptyList(),
                activeSession = null,
                notificationStageToRequest = null,
                shouldCancelNotification = isStale,
                shouldCancelMonitorPulse = false
            )
        }

        // 6. Check if an active state from a previous poll was already stale due to delayed worker/alarm
        var activePkg: String? = null
        var activeLabel: String? = null
        var activeClass: String? = null
        var activeSessionId: String? = null
        var activeSessionStart = 0L
        var activeUsageEventId: Long? = null
        var activeStage = 0
        var activeLastReminder = 0L
        var activeReturnedToApp = false
        var lastTransitionAt = previousState.lastObservedTransitionMillis
        var lastExitedPkg = previousState.lastExitedPackageName
        var lastExitedAt = previousState.lastExitedAtMillis

        val closedSessions = mutableListOf<ClosedUsageSessionRecord>()
        val priorPollWasFresh = previousState.lastSuccessfulMonitoringMillis == 0L ||
            (nowMillis - previousState.lastSuccessfulMonitoringMillis) <= effectiveMaxPollGapMs

        if (previousState.activePackageName != null &&
            (previousState.trackingState == MonitoringTrackingState.ACTIVE_CONFIRMED ||
                previousState.trackingState == MonitoringTrackingState.ACTIVE_LAST_KNOWN)
        ) {
            if (priorPollWasFresh) {
                val stillSelectedLabel = selectedApps[previousState.activePackageName]
                if (stillSelectedLabel != null) {
                    activePkg = previousState.activePackageName
                    activeLabel = previousState.activeAppLabel ?: stillSelectedLabel
                    activeClass = previousState.activeClassName
                    activeSessionId = previousState.sessionId ?: sessionIdGenerator()
                    activeSessionStart = previousState.sessionStartMillis
                    activeUsageEventId = previousState.activeUsageEventId
                    activeStage = previousState.currentStage
                    activeLastReminder = previousState.lastReminderMillis
                } else {
                    val safeExit = maxOf(nowMillis, previousState.sessionStartMillis + 1000L)
                    val estSec = ((safeExit - previousState.sessionStartMillis) / 1000L).coerceAtLeast(1L)
                    closedSessions.add(
                        ClosedUsageSessionRecord(
                            usageEventId = previousState.activeUsageEventId,
                            packageName = previousState.activePackageName,
                            appLabel = previousState.activeAppLabel ?: previousState.activePackageName,
                            openedAtMillis = previousState.sessionStartMillis,
                            exitedAtMillis = safeExit,
                            estimatedDurationSeconds = estSec,
                            leftAfterReminder = previousState.currentStage > 0,
                            returnedToApp = false,
                            reminderDisplayed = previousState.currentStage > 0,
                            reminderStage = previousState.currentStage
                        )
                    )
                    lastExitedPkg = previousState.activePackageName
                    lastExitedAt = nowMillis
                }
            }
        }

        // 7. Normalize, deduplicate, and chronologically sort events
        val sortedEvents = rawEvents
            .asSequence()
            .filter { it.timestampMillis > 0L && it.timestampMillis <= nowMillis + 5_000L }
            .map { ev ->
                if (ev.timestampMillis > nowMillis) ev.copy(timestampMillis = nowMillis) else ev
            }
            .distinctBy { Triple(it.packageName, it.type, it.timestampMillis) to it.className }
            .sortedWith(compareBy<UsageTransitionEvent> { it.timestampMillis }.thenBy { it.type.sortOrder })
            .toList()

        var confirmedInCurrentCycle = false
        var latestEventTimestamp = previousState.lastObservedEventTimestampMillis
        val previousWatermarkMillis = maxOf(
            previousState.lastObservedTransitionMillis,
            previousState.lastObservedEventTimestampMillis
        )

        for (idx in sortedEvents.indices) {
            val event = sortedEvents[idx]

            // Skip events at or before the previous poll's committed watermark so overlap
            // lookback queries cannot replay earlier exit/pause transitions and corrupt active sessions.
            if (previousWatermarkMillis > 0L && event.timestampMillis <= previousWatermarkMillis) {
                continue
            }

            // Duplicate foreground event guard for same package before or at already-recorded transition
            if (event.type == UsageTransitionType.FOREGROUND_RESUMED &&
                event.packageName == activePkg &&
                event.timestampMillis <= lastTransitionAt
            ) {
                continue
            }

            // Duplicate background event guard when already inactive at that timestamp
            if (event.type == UsageTransitionType.BACKGROUND_PAUSED &&
                activePkg == null &&
                event.timestampMillis <= lastTransitionAt
            ) {
                continue
            }

            if (event.timestampMillis > latestEventTimestamp) {
                latestEventTimestamp = event.timestampMillis
            }

            when (event.type) {
                UsageTransitionType.FOREGROUND_RESUMED -> {
                    val selectedLabel = selectedApps[event.packageName]
                    if (selectedLabel != null) {
                        if (activePkg == event.packageName) {
                            // Same selected package (duplicate resume or another Activity inside same package)
                            if (!event.className.isNullOrBlank()) {
                                activeClass = event.className
                            }
                            lastTransitionAt = maxOf(lastTransitionAt, event.timestampMillis)
                            confirmedInCurrentCycle = true
                        } else {
                            // If switching directly from selected app A -> selected app B, close A first
                            if (activePkg != null) {
                                val exitTs = maxOf(activeSessionStart + 1000L, event.timestampMillis)
                                val estSec = ((exitTs - activeSessionStart) / 1000L).coerceAtLeast(1L)
                                closedSessions.add(
                                    ClosedUsageSessionRecord(
                                        usageEventId = activeUsageEventId,
                                        packageName = activePkg,
                                        appLabel = activeLabel ?: activePkg,
                                        openedAtMillis = activeSessionStart,
                                        exitedAtMillis = exitTs,
                                        estimatedDurationSeconds = estSec,
                                        leftAfterReminder = activeStage > 0,
                                        returnedToApp = activeReturnedToApp,
                                        reminderDisplayed = activeStage > 0,
                                        reminderStage = activeStage
                                    )
                                )
                                lastExitedPkg = activePkg
                                lastExitedAt = event.timestampMillis
                            }

                            // Start new session for selected package
                            activeReturnedToApp = (lastExitedPkg == event.packageName)
                            activePkg = event.packageName
                            activeLabel = selectedLabel
                            activeClass = event.className
                            activeSessionId = sessionIdGenerator()
                            activeSessionStart = event.timestampMillis
                            activeUsageEventId = null
                            activeStage = 0
                            activeLastReminder = 0L
                            lastTransitionAt = event.timestampMillis
                            confirmedInCurrentCycle = true
                        }
                    } else {
                        // Resumed a non-selected app or home launcher -> closes active selected app session
                        if (activePkg != null) {
                            val exitTs = maxOf(activeSessionStart + 1000L, event.timestampMillis)
                            val estSec = ((exitTs - activeSessionStart) / 1000L).coerceAtLeast(1L)
                            closedSessions.add(
                                ClosedUsageSessionRecord(
                                    usageEventId = activeUsageEventId,
                                    packageName = activePkg,
                                    appLabel = activeLabel ?: activePkg,
                                    openedAtMillis = activeSessionStart,
                                    exitedAtMillis = exitTs,
                                    estimatedDurationSeconds = estSec,
                                    leftAfterReminder = activeStage > 0,
                                    returnedToApp = activeReturnedToApp,
                                    reminderDisplayed = activeStage > 0,
                                    reminderStage = activeStage
                                )
                            )
                            lastExitedPkg = activePkg
                            lastExitedAt = event.timestampMillis
                            activePkg = null
                            activeLabel = null
                            activeClass = null
                            activeSessionId = null
                            activeSessionStart = 0L
                            activeUsageEventId = null
                            activeStage = 0
                            activeLastReminder = 0L
                            activeReturnedToApp = false
                            lastTransitionAt = event.timestampMillis
                            confirmedInCurrentCycle = true
                        }
                    }
                }

                UsageTransitionType.BACKGROUND_PAUSED -> {
                    if (activePkg != null && event.packageName == activePkg) {
                        // Guard against internal Activity1 -> Activity2 transition within the same package
                        val upcomingSamePkgResume = (idx + 1 until sortedEvents.size).any { nextIdx ->
                            val nextEv = sortedEvents[nextIdx]
                            nextEv.type == UsageTransitionType.FOREGROUND_RESUMED &&
                                nextEv.packageName == event.packageName &&
                                (nextEv.timestampMillis - event.timestampMillis) <= multiActivityGraceMs
                        }
                        val differentClassJustResumed = !event.className.isNullOrBlank() &&
                            !activeClass.isNullOrBlank() &&
                            event.className != activeClass &&
                            (event.timestampMillis - lastTransitionAt) <= multiActivityGraceMs

                        if (!upcomingSamePkgResume && !differentClassJustResumed) {
                            val exitTs = maxOf(activeSessionStart + 1000L, event.timestampMillis)
                            val estSec = ((exitTs - activeSessionStart) / 1000L).coerceAtLeast(1L)
                            closedSessions.add(
                                ClosedUsageSessionRecord(
                                    usageEventId = activeUsageEventId,
                                    packageName = activePkg,
                                    appLabel = activeLabel ?: activePkg,
                                    openedAtMillis = activeSessionStart,
                                    exitedAtMillis = exitTs,
                                    estimatedDurationSeconds = estSec,
                                    leftAfterReminder = activeStage > 0,
                                    returnedToApp = activeReturnedToApp,
                                    reminderDisplayed = activeStage > 0,
                                    reminderStage = activeStage
                                )
                            )
                            lastExitedPkg = activePkg
                            lastExitedAt = event.timestampMillis
                            activePkg = null
                            activeLabel = null
                            activeClass = null
                            activeSessionId = null
                            activeSessionStart = 0L
                            activeUsageEventId = null
                            activeStage = 0
                            activeLastReminder = 0L
                            activeReturnedToApp = false
                            lastTransitionAt = event.timestampMillis
                            confirmedInCurrentCycle = true
                        }
                    }
                }

                UsageTransitionType.SCREEN_OFF_OR_LOCKED -> {
                    if (activePkg != null) {
                        val exitTs = maxOf(activeSessionStart + 1000L, event.timestampMillis)
                        val estSec = ((exitTs - activeSessionStart) / 1000L).coerceAtLeast(1L)
                        closedSessions.add(
                            ClosedUsageSessionRecord(
                                usageEventId = activeUsageEventId,
                                packageName = activePkg,
                                appLabel = activeLabel ?: activePkg,
                                openedAtMillis = activeSessionStart,
                                exitedAtMillis = exitTs,
                                estimatedDurationSeconds = estSec,
                                leftAfterReminder = activeStage > 0,
                                returnedToApp = activeReturnedToApp,
                                reminderDisplayed = activeStage > 0,
                                reminderStage = activeStage
                            )
                        )
                        lastExitedPkg = activePkg
                        lastExitedAt = event.timestampMillis
                        activePkg = null
                        activeLabel = null
                        activeClass = null
                        activeSessionId = null
                        activeSessionStart = 0L
                        activeUsageEventId = null
                        activeStage = 0
                        activeLastReminder = 0L
                        activeReturnedToApp = false
                        lastTransitionAt = event.timestampMillis
                        confirmedInCurrentCycle = true
                    }
                }

                UsageTransitionType.SCREEN_ON_OR_UNLOCKED -> Unit
            }
        }

        // 8. Evaluate final state & staleness for ACTIVE_LAST_KNOWN when query had no new active confirmation
        val nextTrackingState: MonitoringTrackingState
        if (activePkg != null) {
            if (confirmedInCurrentCycle) {
                nextTrackingState = MonitoringTrackingState.ACTIVE_CONFIRMED
            } else {
                val unconfirmedAge = nowMillis - lastTransitionAt
                if (unconfirmedAge > maxUnconfirmedActiveMs) {
                    // Exceeded maximum unconfirmed foreground threshold -> avoid indefinite stale reminders
                    nextTrackingState = MonitoringTrackingState.UNKNOWN
                    activePkg = null
                    activeLabel = null
                    activeClass = null
                    activeSessionId = null
                    activeSessionStart = 0L
                    activeUsageEventId = null
                    activeStage = 0
                    activeLastReminder = 0L
                } else {
                    nextTrackingState = MonitoringTrackingState.ACTIVE_LAST_KNOWN
                }
            }
        } else {
            nextTrackingState = if (!priorPollWasFresh && previousState.activePackageName != null && !confirmedInCurrentCycle) {
                MonitoringTrackingState.UNKNOWN
            } else {
                MonitoringTrackingState.INACTIVE_CONFIRMED
            }
        }

        // 9. Determine whether a notification should be requested now
        var stageToRequest: Int? = null
        if ((nextTrackingState == MonitoringTrackingState.ACTIVE_CONFIRMED ||
                nextTrackingState == MonitoringTrackingState.ACTIVE_LAST_KNOWN) &&
            !quietHoursActive
        ) {
            if (activeStage == 0) {
                stageToRequest = 1
            } else if (nowMillis - activeLastReminder >= repeatIntervalMs) {
                stageToRequest = (activeStage + 1).coerceIn(1, 5)
            }
        }

        val activeRecord = if (activePkg != null && activeSessionId != null) {
            ActiveUsageSessionRecord(
                existingUsageEventId = activeUsageEventId,
                packageName = activePkg,
                appLabel = activeLabel ?: activePkg,
                sessionId = activeSessionId,
                openedAtMillis = activeSessionStart,
                estimatedDurationSeconds = ((nowMillis - activeSessionStart) / 1000L).coerceAtLeast(1L),
                returnedToApp = activeReturnedToApp
            )
        } else null

        val shouldCancelNotif = (nextTrackingState == MonitoringTrackingState.INACTIVE_CONFIRMED ||
            nextTrackingState == MonitoringTrackingState.UNKNOWN ||
            nextTrackingState == MonitoringTrackingState.MONITORING_UNAVAILABLE) &&
            (previousState.activePackageName != null || closedSessions.isNotEmpty() || previousState.currentStage > 0)

        val nextState = MonitoringSessionStateEntity(
            id = 1,
            trackingState = nextTrackingState,
            activePackageName = activePkg,
            activeAppLabel = activeLabel,
            activeClassName = activeClass,
            sessionId = activeSessionId,
            sessionStartMillis = activeSessionStart,
            activeUsageEventId = activeUsageEventId,
            lastSuccessfulMonitoringMillis = nowMillis,
            lastObservedTransitionMillis = lastTransitionAt,
            lastObservedEventTimestampMillis = latestEventTimestamp,
            lastPolledEndMillis = nowMillis,
            protectionActiveWindow = true,
            currentStage = activeStage,
            lastReminderMillis = activeLastReminder,
            lastExitedPackageName = lastExitedPkg,
            lastExitedAtMillis = lastExitedAt,
            updatedAtMillis = nowMillis
        )

        return UsageProcessingResult(
            nextState = nextState,
            closedSessions = closedSessions,
            activeSession = activeRecord,
            notificationStageToRequest = stageToRequest,
            shouldCancelNotification = shouldCancelNotif,
            shouldCancelMonitorPulse = false
        )
    }
}
