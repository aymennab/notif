# NeverBack — Personal Self-Control & Discipline System

**Philosophy:** *Self-Control, Not Restriction.*

NeverBack is a 100% offline-first native Android application built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager, AlarmManager, `UsageStatsManager`, `BiometricPrompt`, and Android Keystore.

---

## Core Architecture

- **UI & Design System (`ui/theme/`, `ui/components/`, `ui/screens/`)**: Calm Discipline palette (`#245B59`, `#5D8790`, `#F1F6F3`, `#D6A85F`, `#2F7D62`, `#D69A36`, `#C65B55`, `#1B2A30`, `#26383E`), light/dark/high-contrast modes, adaptive `NavigationBar` / `NavigationRail`, and full Arabic RTL support with locally bundled `IBM Plex Sans Arabic`, `Noto Sans Arabic`, and `Plus Jakarta Sans`.
- **Domain Engines (`core/domain/`)**:
  - `StreakEngine`: Evaluates `MAINTAINED` (Green/Amber), `NOT_MAINTAINED` (Red), and `UNSURE_OR_SKIPPED` (Grey) daily reports. Amber days count toward Streak and award configurable partial bonus points.
  - `ScheduleEngine`: Supports normal, overnight (e.g., `19:00–02:00`), overlapping, and per-day schedules with boundary prediction.
  - `MessageRotationEngine`: 5-stage escalating sequence (Gentle Awareness → Personal Reminder → Personal Commitment → Verified Quran Verse / Reflection → Firm Final Reminder) with non-repeating rotation and privacy masking.
  - `IndependenceEngine`: Tracks user-reported vs telemetry decisions across 4 stages (`AWARENESS`, `LEARNING`, `INDEPENDENCE`, `MAINTENANCE`), always under explicit user control.
- **Persistence & Security (`data/local/`, `data/security/`, `data/backup/`, `data/repository/`)**:
  - 18 normalized Room entities with indices, foreign keys, audit trails, and transactional updates.
  - DataStore Preferences for theme, language, audio/notification settings, and PBKDF2-SHA256 PIN verification.
  - Android Keystore AES-256-GCM local encryption + passphrase-encrypted `.nbk` backups, JSON backups, and UTF-8 Arabic TXT message library import/export.
- **Android System Layer (`system/`)**:
  - `UsageMonitorEngine` (`UsageStatsManager`), `ProtectionScheduler` (`AlarmManager` + `WorkManager` + `BootAndTimeChangeReceiver`), `NotificationHelper` (5 channels), `AudioAlertPlayer` (3 bundled progressive `.wav` tones), `BiometricHelper`, and `PermissionHelper`.

---

## Permissions & Compatibility

| Permission | Purpose | Play-Compliant Behavior |
|---|---|---|
| `PACKAGE_USAGE_STATS` | Detects selected-app foreground transitions during active schedule windows. | User grants manually in System Settings; never blocks or hides apps. |
| `POST_NOTIFICATIONS` | Delivers 5-stage reminders and optional daily check-in prompts. | Requested at runtime on Android 13+; respects silent mode & DND. |
| `VIBRATE` | Optional tactile feedback presets (`LIGHT`, `MEDIUM`, `STRONG`). | Install-time permission; respects silent mode. |
| `SCHEDULE_EXACT_ALARM` | Fires schedule start/end boundaries precisely. | Gracefully falls back to `setAndAllowWhileIdle` if revoked. |
| `RECEIVE_BOOT_COMPLETED` | Re-schedules active boundaries after reboot or timezone change. | Handled via `BootAndTimeChangeReceiver`. |
| `USE_BIOMETRIC` | Optional `BiometricPrompt` unlock when PIN is configured. | Optional; local only. |
| `<queries>` (`ACTION_MAIN` + `CATEGORY_LAUNCHER`) | Lists launchable installed apps for user selection. | Avoids `QUERY_ALL_PACKAGES` broad permission. |

**Zero `INTERNET` permission** is declared in `AndroidManifest.xml`.

---

## Known Technical Limitations

1. **Android Background & OEM Limits**: Aggressive OEM battery savers (Doze, App Standby Buckets, manufacturer background killers) can delay `AlarmManager` or `WorkManager` checks. The Protection Health dashboard exposes battery optimization status honestly.
2. **Estimated Usage Duration**: `UsageStatsManager.queryEvents()` provides foreground/background transition events; durations are explicitly marked as *estimated* when system events are delayed or coalesced.
3. **Do Not Disturb & Silent Mode**: NeverBack intentionally never overrides Android Silent Mode or Do Not Disturb.
4. **Device Testing Note**: Automated verification in this environment uses JUnit and Robolectric JVM tests (`gradle :app:testDebugUnitTest`). Physical OEM hardware testing is recommended for validating manufacturer-specific background behavior.

---

## Build & Release Instructions

### Build & Run Tests
```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

### Signed Release APK / AAB
Configure `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` environment variables (or configure AI Studio signing secrets), then run:
```bash
gradle :app:assembleRelease
# or for Google Play App Bundle:
gradle :app:bundleRelease
```
