package com.example.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.domain.SelectedInterventionMessage
import com.example.data.local.SoundMode
import com.example.data.local.VibrationPreset

object NotificationHelper {
    const val CHANNEL_GENTLE = "neverback_gentle_v1"
    const val CHANNEL_FIRM = "neverback_firm_v1"
    const val CHANNEL_FINAL_ALERT = "neverback_final_alert_v1"
    const val CHANNEL_SILENT = "neverback_silent_v1"
    const val CHANNEL_DAILY_REPORT = "neverback_daily_report_v1"

    const val INTERVENTION_NOTIFICATION_ID = 4101
    const val DAILY_REPORT_NOTIFICATION_ID = 4102

    const val EXTRA_NAV_DESTINATION = "extra_nav_destination"
    const val DEST_PAUSE_SCREEN = "pause_screen"
    const val DEST_DAILY_REPORT = "daily_report"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channels = listOf(
            NotificationChannel(
                CHANNEL_GENTLE,
                "Gentle Awareness Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Stage 1 & 2 calm self-control awareness notifications."
                setSound(AudioAlertPlayer.soundUriForLevel(context, 1), audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_FIRM,
                "Firm & Commitment Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Stage 3 & 4 personal commitment and reflection notifications."
                setSound(AudioAlertPlayer.soundUriForLevel(context, 2), audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_FINAL_ALERT,
                "Final Conscious Decision Alert",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Stage 5 firm final alert with distinctive non-startling tone."
                setSound(AudioAlertPlayer.soundUriForLevel(context, 3), audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_SILENT,
                "Silent Visual Reminders",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent mode self-control reminders without sound."
                setSound(null, null)
                enableVibration(false)
            },
            NotificationChannel(
                CHANNEL_DAILY_REPORT,
                "Daily Commitment Check-in",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Gentle daily reminder to record your commitment report."
                setSound(AudioAlertPlayer.soundUriForLevel(context, 1), audioAttrs)
            }
        )

        nm.createNotificationChannels(channels)
    }

    fun showInterventionNotification(
        context: Context,
        notificationEventId: Long,
        sessionId: String?,
        appLabel: String,
        message: SelectedInterventionMessage,
        soundMode: SoundMode,
        sameSoundLevel: Int,
        finalStrongAlertEnabled: Boolean,
        vibrationPreset: VibrationPreset,
        hideSensitiveContent: Boolean
    ): Boolean {
        if (!PermissionHelper.hasNotificationPermission(context)) return false
        ensureChannels(context)

        val effectiveLevel = AudioAlertPlayer.resolveEffectiveSoundLevel(
            requestedLevel = message.soundLevel,
            soundMode = soundMode,
            sameSoundLevel = sameSoundLevel,
            finalStrongAlertEnabled = finalStrongAlertEnabled
        )

        val channelId = when (effectiveLevel) {
            null -> CHANNEL_SILENT
            1 -> CHANNEL_GENTLE
            2 -> CHANNEL_FIRM
            else -> CHANNEL_FINAL_ALERT
        }

        val openPauseIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_DESTINATION, DEST_PAUSE_SCREEN)
        }
        val pausePendingIntent = PendingIntent.getActivity(
            context,
            101,
            openPauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val leftAppIntent = Intent(context, InterventionActionReceiver::class.java).apply {
            action = InterventionActionReceiver.ACTION_LEFT_APP
            putExtra(InterventionActionReceiver.EXTRA_EVENT_ID, notificationEventId)
            if (sessionId != null) {
                putExtra(InterventionActionReceiver.EXTRA_SESSION_ID, sessionId)
            }
        }
        val leftAppPendingIntent = PendingIntent.getBroadcast(
            context,
            102,
            leftAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, InterventionActionReceiver::class.java).apply {
            action = InterventionActionReceiver.ACTION_DISMISS
            putExtra(InterventionActionReceiver.EXTRA_EVENT_ID, notificationEventId)
            if (sessionId != null) {
                putExtra(InterventionActionReceiver.EXTRA_SESSION_ID, sessionId)
            }
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            103,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val displayTitle = if (hideSensitiveContent) {
            "NeverBack • Stage ${message.stage}"
        } else {
            "${message.title} ($appLabel)"
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(displayTitle)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(
                if (effectiveLevel == null) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_HIGH
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(
                if (hideSensitiveContent) NotificationCompat.VISIBILITY_PRIVATE
                else NotificationCompat.VISIBILITY_PUBLIC
            )
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(pausePendingIntent)
            .addAction(0, "Take a Pause", pausePendingIntent)
            .addAction(0, "I Stepped Back", leftAppPendingIntent)
            .setDeleteIntent(dismissPendingIntent)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        nm.notify(INTERVENTION_NOTIFICATION_ID, builder.build())

        if (vibrationPreset != VibrationPreset.OFF && effectiveLevel != null) {
            AudioAlertPlayer.triggerVibration(context, vibrationPreset)
        }
        return true
    }

    fun showDailyReportReminder(context: Context) {
        if (!PermissionHelper.hasNotificationPermission(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_DESTINATION, DEST_DAILY_REPORT)
        }
        val pending = PendingIntent.getActivity(
            context,
            201,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_DAILY_REPORT)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Evening Reflection")
            .setContentText("Take a quiet moment to record your daily commitment report.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(DAILY_REPORT_NOTIFICATION_ID, notification)
    }

    fun cancelInterventionNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(INTERVENTION_NOTIFICATION_ID)
    }
}
