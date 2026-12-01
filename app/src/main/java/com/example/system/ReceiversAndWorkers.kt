package com.example.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.NeverBackApplication
import com.example.core.domain.ScheduleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object ProtectionScheduler {
    private const val REQ_BOUNDARY = 3001
    private const val REQ_MONITOR_PULSE = 3002
    private const val REQ_DAILY_REMINDER = 3003
    private const val WORK_HEALTH_CHECK = "neverback_protection_health_work"

    suspend fun syncAllSchedules(context: Context) {
        val app = context.applicationContext as? NeverBackApplication ?: return
        val repo = app.repository
        val settings = repo.preferencesManager.getSnapshot()
        val periods = repo.getAllPeriods()
        val now = ZonedDateTime.now()

        schedulePeriodicRecoveryWorker(context)
        scheduleDailyReportAlarm(
            context = context,
            enabled = settings.dailyReportReminderEnabled,
            hour = settings.dailyReportReminderHour,
            minute = settings.dailyReportReminderMinute
        )

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val boundaryIntent = PendingIntent.getBroadcast(
            context,
            REQ_BOUNDARY,
            Intent(context, ScheduleBoundaryReceiver::class.java).apply { action = ScheduleBoundaryReceiver.ACTION_BOUNDARY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!settings.protectionEnabled) {
            alarmManager.cancel(boundaryIntent)
            cancelMonitorPulse(context)
            return
        }

        val nextBoundary = ScheduleEngine.nextBoundaryAfter(periods, now)
        if (nextBoundary != null) {
            scheduleAllowWhileIdle(alarmManager, nextBoundary.toInstant().toEpochMilli(), boundaryIntent, context)
        }

        val activeNow = ScheduleEngine.isProtectionActiveAt(periods, now, settings.protectionEnabled)
        if (activeNow && PermissionHelper.hasUsageAccess(context)) {
            scheduleNextMonitorPulse(context, settings.repeatIntervalSeconds)
        } else {
            cancelMonitorPulse(context)
        }
    }

    fun scheduleNextMonitorPulse(context: Context, intervalSeconds: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pulseIntent = PendingIntent.getBroadcast(
            context,
            REQ_MONITOR_PULSE,
            Intent(context, ScheduleBoundaryReceiver::class.java).apply { action = ScheduleBoundaryReceiver.ACTION_PULSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val delayMs = intervalSeconds.coerceIn(15, 300) * 1000L
        val triggerAt = System.currentTimeMillis() + delayMs
        scheduleAllowWhileIdle(alarmManager, triggerAt, pulseIntent, context)
    }

    fun cancelMonitorPulse(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pulseIntent = PendingIntent.getBroadcast(
            context,
            REQ_MONITOR_PULSE,
            Intent(context, ScheduleBoundaryReceiver::class.java).apply { action = ScheduleBoundaryReceiver.ACTION_PULSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pulseIntent)
    }

    fun scheduleDailyReportAlarm(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = PendingIntent.getBroadcast(
            context,
            REQ_DAILY_REMINDER,
            Intent(context, DailyReportReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        val now = ZonedDateTime.now()
        var target = now.withHour(hour.coerceIn(0, 23)).withMinute(minute.coerceIn(0, 59)).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        scheduleAllowWhileIdle(alarmManager, target.toInstant().toEpochMilli(), pending, context)
    }

    fun schedulePeriodicRecoveryWorker(context: Context) {
        if (!WorkManager.isInitialized()) {
            val provider = context.applicationContext as? androidx.work.Configuration.Provider
            val config = provider?.workManagerConfiguration ?: androidx.work.Configuration.Builder().build()
            runCatching { WorkManager.initialize(context.applicationContext, config) }
        }
        val request = PeriodicWorkRequestBuilder<ProtectionHealthWorker>(15, TimeUnit.MINUTES).build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_HEALTH_CHECK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    private fun scheduleAllowWhileIdle(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
        context: Context
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }
}

class ScheduleBoundaryReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_BOUNDARY = "com.example.action.SCHEDULE_BOUNDARY"
        const val ACTION_PULSE = "com.example.action.MONITOR_PULSE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? NeverBackApplication
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                UsageMonitorEngine.evaluateAndIntervene(context, app.repository)
                ProtectionScheduler.syncAllSchedules(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class DailyReportReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? NeverBackApplication
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = app.repository
                val today = LocalDate.now().toString()
                val report = repo.getReportForDate(today)
                if (report == null) {
                    NotificationHelper.showDailyReportReminder(context)
                }
                val settings = repo.preferencesManager.getSnapshot()
                ProtectionScheduler.scheduleDailyReportAlarm(
                    context,
                    settings.dailyReportReminderEnabled,
                    settings.dailyReportReminderHour,
                    settings.dailyReportReminderMinute
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class InterventionActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_LEFT_APP = "com.example.action.INTERVENTION_LEFT_APP"
        const val ACTION_DISMISS = "com.example.action.INTERVENTION_DISMISS"
        const val EXTRA_EVENT_ID = "extra_notification_event_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val eventId = intent.getLongExtra(EXTRA_EVENT_ID, -1L)
        val userAction = when (intent.action) {
            ACTION_LEFT_APP -> "LEFT_APP"
            ACTION_DISMISS -> "DISMISSED"
            else -> null
        }
        NotificationHelper.cancelInterventionNotification(context)

        val app = context.applicationContext as? NeverBackApplication
        if (app == null || eventId <= 0L || userAction == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.repository.markNotificationAction(eventId, userAction)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootAndTimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? NeverBackApplication
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.repository.preferencesManager.recordRebootRecovery(System.currentTimeMillis())
                NotificationHelper.ensureChannels(context)
                ProtectionScheduler.syncAllSchedules(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class ProtectionHealthWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? NeverBackApplication ?: return Result.success()
        return try {
            UsageMonitorEngine.evaluateAndIntervene(applicationContext, app.repository)
            ProtectionScheduler.syncAllSchedules(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
