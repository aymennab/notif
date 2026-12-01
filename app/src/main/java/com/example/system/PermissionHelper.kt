package com.example.system

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.local.MonitoringTrackingState

enum class HealthCheckState {
    WORKING,
    NEEDS_ATTENTION,
    PERMISSION_MISSING,
    MONITORING_DELAYED,
    MONITORING_UNAVAILABLE,
    DISABLED,
    UNKNOWN
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

data class ProtectionHealthStatus(
    val usageAccessState: HealthCheckState,
    val notificationState: HealthCheckState,
    val exactAlarmState: HealthCheckState,
    val batteryOptimizationState: HealthCheckState,
    val scheduleState: HealthCheckState,
    val monitoringServiceState: HealthCheckState,
    val workerState: HealthCheckState,
    val rebootRecoveryState: HealthCheckState,
    val trackingState: MonitoringTrackingState,
    val isProtectionCurrentlyActive: Boolean,
    val isCurrentlyInScheduledWindow: Boolean,
    val isDoNotDisturbActive: Boolean,
    val notificationDeliveryObservable: Boolean,
    val lastMonitoringEventMillis: Long,
    val lastMonitoringAttemptMillis: Long,
    val lastSuccessfulUsageQueryMillis: Long,
    val lastSuccessfulEventProcessingMillis: Long,
    val lastScheduleBoundaryMillis: Long,
    val lastNotificationMillis: Long,
    val lastHealthWorkerRunMillis: Long,
    val lastRebootRecoveryMillis: Long,
    val lastUpdatedMillis: Long
) {
    val overallSummaryState: HealthCheckState
        get() = when {
            scheduleState == HealthCheckState.DISABLED -> HealthCheckState.DISABLED
            usageAccessState == HealthCheckState.PERMISSION_MISSING ||
                notificationState == HealthCheckState.PERMISSION_MISSING -> HealthCheckState.PERMISSION_MISSING
            monitoringServiceState == HealthCheckState.MONITORING_UNAVAILABLE -> HealthCheckState.MONITORING_UNAVAILABLE
            monitoringServiceState == HealthCheckState.MONITORING_DELAYED -> HealthCheckState.MONITORING_DELAYED
            monitoringServiceState == HealthCheckState.NEEDS_ATTENTION ||
                scheduleState == HealthCheckState.NEEDS_ATTENTION ||
                exactAlarmState == HealthCheckState.NEEDS_ATTENTION ||
                batteryOptimizationState == HealthCheckState.NEEDS_ATTENTION -> HealthCheckState.NEEDS_ATTENTION
            monitoringServiceState == HealthCheckState.UNKNOWN -> HealthCheckState.UNKNOWN
            else -> HealthCheckState.WORKING
        }
}

object PermissionHelper {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun buildProtectionHealthStatus(
        context: Context,
        protectionMasterEnabled: Boolean,
        hasEnabledSchedulePeriods: Boolean,
        hasSelectedApps: Boolean,
        isCurrentlyInActiveWindow: Boolean,
        lastMonitoringEventMillis: Long,
        lastNotificationMillis: Long,
        lastRebootRecoveryMillis: Long,
        trackingState: MonitoringTrackingState = MonitoringTrackingState.UNKNOWN,
        lastMonitoringAttemptMillis: Long = 0L,
        lastSuccessfulUsageQueryMillis: Long = 0L,
        lastSuccessfulEventProcessingMillis: Long = 0L,
        lastScheduleBoundaryMillis: Long = 0L,
        lastHealthWorkerRunMillis: Long = 0L,
        lastHealthWorkerSucceeded: Boolean = false,
        repeatIntervalSeconds: Int = 60,
        nowMillis: Long = System.currentTimeMillis()
    ): ProtectionHealthStatus {
        val usageGranted = hasUsageAccess(context)
        val notifGranted = hasNotificationPermission(context)
        val exactAlarmGranted = canScheduleExactAlarms(context)
        val batteryUnrestricted = isIgnoringBatteryOptimizations(context)

        val usageState = if (usageGranted) HealthCheckState.WORKING else HealthCheckState.PERMISSION_MISSING
        val notifState = if (notifGranted) HealthCheckState.WORKING else HealthCheckState.PERMISSION_MISSING
        val exactState = if (exactAlarmGranted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION
        val batteryState = if (batteryUnrestricted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION

        val scheduleState = when {
            !protectionMasterEnabled -> HealthCheckState.DISABLED
            !hasEnabledSchedulePeriods -> HealthCheckState.NEEDS_ATTENTION
            else -> HealthCheckState.WORKING
        }

        val freshnessWindowMs = maxOf(repeatIntervalSeconds.coerceAtLeast(15) * 3_000L, 180_000L)
        val hasRecentSuccessfulQuery = lastSuccessfulUsageQueryMillis > 0L &&
            nowMillis >= lastSuccessfulUsageQueryMillis &&
            (nowMillis - lastSuccessfulUsageQueryMillis) <= freshnessWindowMs
        val hasEverQueriedSuccessfully = lastSuccessfulUsageQueryMillis > 0L

        val monitoringState = when {
            !protectionMasterEnabled -> HealthCheckState.DISABLED
            !usageGranted -> HealthCheckState.MONITORING_UNAVAILABLE
            !hasSelectedApps || !hasEnabledSchedulePeriods -> HealthCheckState.NEEDS_ATTENTION
            trackingState == MonitoringTrackingState.MONITORING_UNAVAILABLE -> HealthCheckState.MONITORING_UNAVAILABLE
            isCurrentlyInActiveWindow -> when {
                hasRecentSuccessfulQuery &&
                    lastSuccessfulEventProcessingMillis > 0L &&
                    trackingState != MonitoringTrackingState.UNKNOWN -> HealthCheckState.WORKING
                hasEverQueriedSuccessfully || lastMonitoringAttemptMillis > 0L -> HealthCheckState.MONITORING_DELAYED
                else -> HealthCheckState.UNKNOWN
            }
            else -> when {
                hasEverQueriedSuccessfully || lastHealthWorkerSucceeded -> HealthCheckState.WORKING
                lastMonitoringAttemptMillis > 0L -> HealthCheckState.MONITORING_DELAYED
                else -> HealthCheckState.UNKNOWN
            }
        }

        val workerState = when {
            !protectionMasterEnabled -> HealthCheckState.DISABLED
            lastHealthWorkerRunMillis <= 0L -> HealthCheckState.UNKNOWN
            !lastHealthWorkerSucceeded -> HealthCheckState.MONITORING_DELAYED
            nowMillis >= lastHealthWorkerRunMillis && (nowMillis - lastHealthWorkerRunMillis) > 30 * 60_000L ->
                HealthCheckState.MONITORING_DELAYED
            else -> HealthCheckState.WORKING
        }

        val rebootState = if (lastRebootRecoveryMillis > 0L) {
            HealthCheckState.WORKING
        } else {
            HealthCheckState.UNKNOWN
        }

        // Never claim monitoring/protection is active solely because permissions are granted!
        val protectionVerifiedActive = protectionMasterEnabled &&
            usageGranted &&
            hasSelectedApps &&
            hasEnabledSchedulePeriods &&
            isCurrentlyInActiveWindow &&
            hasRecentSuccessfulQuery &&
            lastSuccessfulEventProcessingMillis > 0L &&
            trackingState != MonitoringTrackingState.MONITORING_UNAVAILABLE &&
            trackingState != MonitoringTrackingState.UNKNOWN

        return ProtectionHealthStatus(
            usageAccessState = usageState,
            notificationState = notifState,
            exactAlarmState = exactState,
            batteryOptimizationState = batteryState,
            scheduleState = scheduleState,
            monitoringServiceState = monitoringState,
            workerState = workerState,
            rebootRecoveryState = rebootState,
            trackingState = if (!usageGranted) MonitoringTrackingState.MONITORING_UNAVAILABLE else trackingState,
            isProtectionCurrentlyActive = protectionVerifiedActive,
            isCurrentlyInScheduledWindow = isCurrentlyInActiveWindow,
            isDoNotDisturbActive = isDoNotDisturbActive(context),
            notificationDeliveryObservable = false,
            lastMonitoringEventMillis = lastMonitoringEventMillis,
            lastMonitoringAttemptMillis = lastMonitoringAttemptMillis,
            lastSuccessfulUsageQueryMillis = lastSuccessfulUsageQueryMillis,
            lastSuccessfulEventProcessingMillis = lastSuccessfulEventProcessingMillis,
            lastScheduleBoundaryMillis = lastScheduleBoundaryMillis,
            lastNotificationMillis = lastNotificationMillis,
            lastHealthWorkerRunMillis = lastHealthWorkerRunMillis,
            lastRebootRecoveryMillis = lastRebootRecoveryMillis,
            lastUpdatedMillis = nowMillis
        )
    }

    fun listInstalledLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        return resolveInfos
            .asSequence()
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                InstalledAppInfo(packageName = pkg, label = label, icon = icon)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun openUsageAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
