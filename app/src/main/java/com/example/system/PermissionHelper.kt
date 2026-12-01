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

enum class HealthCheckState {
    WORKING,
    NEEDS_ATTENTION,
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
    val rebootRecoveryState: HealthCheckState,
    val isProtectionCurrentlyActive: Boolean,
    val isDoNotDisturbActive: Boolean,
    val lastMonitoringEventMillis: Long,
    val lastNotificationMillis: Long,
    val lastRebootRecoveryMillis: Long
) {
    val overallSummaryState: HealthCheckState
        get() = when {
            scheduleState == HealthCheckState.DISABLED -> HealthCheckState.DISABLED
            usageAccessState != HealthCheckState.WORKING || notificationState != HealthCheckState.WORKING ->
                HealthCheckState.NEEDS_ATTENTION
            exactAlarmState == HealthCheckState.NEEDS_ATTENTION || batteryOptimizationState == HealthCheckState.NEEDS_ATTENTION ->
                HealthCheckState.NEEDS_ATTENTION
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
        lastRebootRecoveryMillis: Long
    ): ProtectionHealthStatus {
        val usageGranted = hasUsageAccess(context)
        val notifGranted = hasNotificationPermission(context)
        val exactAlarmGranted = canScheduleExactAlarms(context)
        val batteryUnrestricted = isIgnoringBatteryOptimizations(context)

        val usageState = if (usageGranted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION
        val notifState = if (notifGranted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION
        val exactState = if (exactAlarmGranted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION
        val batteryState = if (batteryUnrestricted) HealthCheckState.WORKING else HealthCheckState.NEEDS_ATTENTION

        val scheduleState = when {
            !protectionMasterEnabled -> HealthCheckState.DISABLED
            !hasEnabledSchedulePeriods -> HealthCheckState.NEEDS_ATTENTION
            else -> HealthCheckState.WORKING
        }

        val monitoringState = when {
            !protectionMasterEnabled -> HealthCheckState.DISABLED
            !usageGranted -> HealthCheckState.NEEDS_ATTENTION
            !hasSelectedApps -> HealthCheckState.NEEDS_ATTENTION
            !hasEnabledSchedulePeriods -> HealthCheckState.NEEDS_ATTENTION
            else -> HealthCheckState.WORKING
        }

        val rebootState = if (lastRebootRecoveryMillis > 0L) {
            HealthCheckState.WORKING
        } else {
            HealthCheckState.UNKNOWN
        }

        return ProtectionHealthStatus(
            usageAccessState = usageState,
            notificationState = notifState,
            exactAlarmState = exactState,
            batteryOptimizationState = batteryState,
            scheduleState = scheduleState,
            monitoringServiceState = monitoringState,
            rebootRecoveryState = rebootState,
            isProtectionCurrentlyActive = protectionMasterEnabled && usageGranted && hasSelectedApps && isCurrentlyInActiveWindow,
            isDoNotDisturbActive = isDoNotDisturbActive(context),
            lastMonitoringEventMillis = lastMonitoringEventMillis,
            lastNotificationMillis = lastNotificationMillis,
            lastRebootRecoveryMillis = lastRebootRecoveryMillis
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
