package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "neverback_settings")

enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    ARABIC("ar")
}

data class AppSettingsState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val highContrast: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val protectionEnabled: Boolean = true,
    val soundMode: SoundMode = SoundMode.PROGRESSIVE,
    val sameSoundLevel: Int = 1,
    val finalStrongAlertEnabled: Boolean = true,
    val vibrationPreset: VibrationPreset = VibrationPreset.MEDIUM,
    val repeatIntervalSeconds: Int = 60,
    val notificationPrivacyHideContent: Boolean = false,
    val customNotificationTitle: String = "",
    val customNotificationText: String = "",
    val quietHoursEnabled: Boolean = false,
    val quietStartMinute: Int = 23 * 60,
    val quietEndMinute: Int = 6 * 60,
    val dailyReportReminderEnabled: Boolean = true,
    val dailyReportReminderHour: Int = 21,
    val dailyReportReminderMinute: Int = 0,
    val pinHash: String = "",
    val pinSalt: String = "",
    val biometricEnabled: Boolean = false,
    val encryptBackupsByDefault: Boolean = true,
    val useRandomMessageRotation: Boolean = false,
    val journalIncludeByDefault: Boolean = true,
    val lastMonitoringEventMillis: Long = 0L,
    val lastNotificationDeliveredMillis: Long = 0L,
    val lastRebootRecoveryMillis: Long = 0L,
    val lastMonitoringAttemptMillis: Long = 0L,
    val lastSuccessfulUsageQueryMillis: Long = 0L,
    val lastSuccessfulEventProcessingMillis: Long = 0L,
    val lastScheduleBoundaryMillis: Long = 0L,
    val lastHealthWorkerRunMillis: Long = 0L,
    val lastHealthWorkerSucceeded: Boolean = false
) {
    val isPinEnabled: Boolean get() = pinHash.isNotEmpty() && pinSalt.isNotEmpty()
}

class PreferencesManager(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val LANGUAGE = stringPreferencesKey("language")
        val PROTECTION_ENABLED = booleanPreferencesKey("protection_enabled")
        val SOUND_MODE = stringPreferencesKey("sound_mode")
        val SAME_SOUND_LEVEL = intPreferencesKey("same_sound_level")
        val FINAL_STRONG_ALERT = booleanPreferencesKey("final_strong_alert")
        val VIBRATION_PRESET = stringPreferencesKey("vibration_preset")
        val REPEAT_INTERVAL_SECONDS = intPreferencesKey("repeat_interval_seconds")
        val NOTIFICATION_PRIVACY = booleanPreferencesKey("notification_privacy")
        val CUSTOM_NOTIF_TITLE = stringPreferencesKey("custom_notif_title")
        val CUSTOM_NOTIF_TEXT = stringPreferencesKey("custom_notif_text")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_MINUTE = intPreferencesKey("quiet_start_minute")
        val QUIET_END_MINUTE = intPreferencesKey("quiet_end_minute")
        val DAILY_REMINDER_ENABLED = booleanPreferencesKey("daily_reminder_enabled")
        val DAILY_REMINDER_HOUR = intPreferencesKey("daily_reminder_hour")
        val DAILY_REMINDER_MINUTE = intPreferencesKey("daily_reminder_minute")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val ENCRYPT_BACKUPS = booleanPreferencesKey("encrypt_backups")
        val RANDOM_MESSAGE_ROTATION = booleanPreferencesKey("random_message_rotation")
        val JOURNAL_INCLUDE_DEFAULT = booleanPreferencesKey("journal_include_default")
        val LAST_MONITORING_MILLIS = longPreferencesKey("last_monitoring_millis")
        val LAST_NOTIFICATION_MILLIS = longPreferencesKey("last_notification_millis")
        val LAST_REBOOT_RECOVERY_MILLIS = longPreferencesKey("last_reboot_recovery_millis")
        val LAST_MONITORING_ATTEMPT_MILLIS = longPreferencesKey("last_monitoring_attempt_millis")
        val LAST_USAGE_QUERY_MILLIS = longPreferencesKey("last_usage_query_millis")
        val LAST_EVENT_PROCESSING_MILLIS = longPreferencesKey("last_event_processing_millis")
        val LAST_SCHEDULE_BOUNDARY_MILLIS = longPreferencesKey("last_schedule_boundary_millis")
        val LAST_HEALTH_WORKER_MILLIS = longPreferencesKey("last_health_worker_millis")
        val LAST_HEALTH_WORKER_SUCCEEDED = booleanPreferencesKey("last_health_worker_succeeded")
    }

    val settingsFlow: Flow<AppSettingsState> = context.dataStore.data.map { prefs ->
        AppSettingsState(
            themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.SYSTEM,
            highContrast = prefs[Keys.HIGH_CONTRAST] ?: false,
            language = AppLanguage.entries.firstOrNull { it.code == prefs[Keys.LANGUAGE] } ?: AppLanguage.SYSTEM,
            protectionEnabled = prefs[Keys.PROTECTION_ENABLED] ?: true,
            soundMode = SoundMode.entries.firstOrNull { it.name == prefs[Keys.SOUND_MODE] } ?: SoundMode.PROGRESSIVE,
            sameSoundLevel = prefs[Keys.SAME_SOUND_LEVEL] ?: 1,
            finalStrongAlertEnabled = prefs[Keys.FINAL_STRONG_ALERT] ?: true,
            vibrationPreset = VibrationPreset.entries.firstOrNull { it.name == prefs[Keys.VIBRATION_PRESET] } ?: VibrationPreset.MEDIUM,
            repeatIntervalSeconds = (prefs[Keys.REPEAT_INTERVAL_SECONDS] ?: 60).coerceAtLeast(15),
            notificationPrivacyHideContent = prefs[Keys.NOTIFICATION_PRIVACY] ?: false,
            customNotificationTitle = prefs[Keys.CUSTOM_NOTIF_TITLE] ?: "",
            customNotificationText = prefs[Keys.CUSTOM_NOTIF_TEXT] ?: "",
            quietHoursEnabled = prefs[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietStartMinute = prefs[Keys.QUIET_START_MINUTE] ?: (23 * 60),
            quietEndMinute = prefs[Keys.QUIET_END_MINUTE] ?: (6 * 60),
            dailyReportReminderEnabled = prefs[Keys.DAILY_REMINDER_ENABLED] ?: true,
            dailyReportReminderHour = prefs[Keys.DAILY_REMINDER_HOUR] ?: 21,
            dailyReportReminderMinute = prefs[Keys.DAILY_REMINDER_MINUTE] ?: 0,
            pinHash = prefs[Keys.PIN_HASH] ?: "",
            pinSalt = prefs[Keys.PIN_SALT] ?: "",
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            encryptBackupsByDefault = prefs[Keys.ENCRYPT_BACKUPS] ?: true,
            useRandomMessageRotation = prefs[Keys.RANDOM_MESSAGE_ROTATION] ?: false,
            journalIncludeByDefault = prefs[Keys.JOURNAL_INCLUDE_DEFAULT] ?: true,
            lastMonitoringEventMillis = prefs[Keys.LAST_MONITORING_MILLIS] ?: 0L,
            lastNotificationDeliveredMillis = prefs[Keys.LAST_NOTIFICATION_MILLIS] ?: 0L,
            lastRebootRecoveryMillis = prefs[Keys.LAST_REBOOT_RECOVERY_MILLIS] ?: 0L,
            lastMonitoringAttemptMillis = prefs[Keys.LAST_MONITORING_ATTEMPT_MILLIS] ?: 0L,
            lastSuccessfulUsageQueryMillis = prefs[Keys.LAST_USAGE_QUERY_MILLIS] ?: 0L,
            lastSuccessfulEventProcessingMillis = prefs[Keys.LAST_EVENT_PROCESSING_MILLIS] ?: 0L,
            lastScheduleBoundaryMillis = prefs[Keys.LAST_SCHEDULE_BOUNDARY_MILLIS] ?: 0L,
            lastHealthWorkerRunMillis = prefs[Keys.LAST_HEALTH_WORKER_MILLIS] ?: 0L,
            lastHealthWorkerSucceeded = prefs[Keys.LAST_HEALTH_WORKER_SUCCEEDED] ?: false
        )
    }

    suspend fun getSnapshot(): AppSettingsState = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setHighContrast(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIGH_CONTRAST] = enabled }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setProtectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PROTECTION_ENABLED] = enabled }
    }

    suspend fun setSoundSettings(mode: SoundMode, sameLevel: Int, finalAlertEnabled: Boolean) {
        context.dataStore.edit {
            it[Keys.SOUND_MODE] = mode.name
            it[Keys.SAME_SOUND_LEVEL] = sameLevel.coerceIn(1, 3)
            it[Keys.FINAL_STRONG_ALERT] = finalAlertEnabled
        }
    }

    suspend fun setVibrationPreset(preset: VibrationPreset) {
        context.dataStore.edit { it[Keys.VIBRATION_PRESET] = preset.name }
    }

    suspend fun setRepeatIntervalSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.REPEAT_INTERVAL_SECONDS] = seconds.coerceAtLeast(15) }
    }

    suspend fun setNotificationPrivacy(hideContent: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATION_PRIVACY] = hideContent }
    }

    suspend fun setCustomNotificationCopy(title: String, body: String) {
        context.dataStore.edit {
            it[Keys.CUSTOM_NOTIF_TITLE] = title
            it[Keys.CUSTOM_NOTIF_TEXT] = body
        }
    }

    suspend fun setQuietHours(enabled: Boolean, startMinute: Int, endMinute: Int) {
        context.dataStore.edit {
            it[Keys.QUIET_HOURS_ENABLED] = enabled
            it[Keys.QUIET_START_MINUTE] = startMinute
            it[Keys.QUIET_END_MINUTE] = endMinute
        }
    }

    suspend fun setDailyReminder(enabled: Boolean, hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.DAILY_REMINDER_ENABLED] = enabled
            it[Keys.DAILY_REMINDER_HOUR] = hour.coerceIn(0, 23)
            it[Keys.DAILY_REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setPinCredential(hash: String, salt: String) {
        context.dataStore.edit {
            it[Keys.PIN_HASH] = hash
            it[Keys.PIN_SALT] = salt
        }
    }

    suspend fun clearPinCredential() {
        context.dataStore.edit {
            it[Keys.PIN_HASH] = ""
            it[Keys.PIN_SALT] = ""
            it[Keys.BIOMETRIC_ENABLED] = false
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setEncryptBackupsByDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENCRYPT_BACKUPS] = enabled }
    }

    suspend fun setRandomRotation(enabled: Boolean) {
        context.dataStore.edit { it[Keys.RANDOM_MESSAGE_ROTATION] = enabled }
    }

    suspend fun setJournalIncludeDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.JOURNAL_INCLUDE_DEFAULT] = enabled }
    }

    suspend fun recordMonitoringEvent(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_MONITORING_MILLIS] = millis }
    }

    suspend fun recordNotificationDelivered(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_NOTIFICATION_MILLIS] = millis }
    }

    suspend fun recordRebootRecovery(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_REBOOT_RECOVERY_MILLIS] = millis }
    }

    suspend fun recordMonitoringAttempt(
        attemptMillis: Long,
        usageQueryMillis: Long?,
        eventProcessingMillis: Long?
    ) {
        context.dataStore.edit {
            it[Keys.LAST_MONITORING_ATTEMPT_MILLIS] = attemptMillis
            if (usageQueryMillis != null) {
                it[Keys.LAST_USAGE_QUERY_MILLIS] = usageQueryMillis
            }
            if (eventProcessingMillis != null) {
                it[Keys.LAST_EVENT_PROCESSING_MILLIS] = eventProcessingMillis
            }
        }
    }

    suspend fun recordScheduleBoundaryExecution(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_SCHEDULE_BOUNDARY_MILLIS] = millis }
    }

    suspend fun recordHealthWorkerRun(millis: Long, succeeded: Boolean) {
        context.dataStore.edit {
            it[Keys.LAST_HEALTH_WORKER_MILLIS] = millis
            it[Keys.LAST_HEALTH_WORKER_SUCCEEDED] = succeeded
        }
    }

    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }
}
