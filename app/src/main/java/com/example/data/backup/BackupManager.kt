package com.example.data.backup

import com.example.data.local.*
import com.example.data.security.CryptoManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream

@Serializable
data class BackupSchedulePeriodDto(
    val label: String,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val daysOfWeekMask: Int,
    val isEnabled: Boolean
)

@Serializable
data class BackupSelectedAppDto(
    val packageName: String,
    val appLabel: String,
    val isSelected: Boolean
)

@Serializable
data class BackupCategoryDto(
    val name: String,
    val nameAr: String,
    val type: String,
    val isSystem: Boolean,
    val sortOrder: Int
)

@Serializable
data class BackupMessageDto(
    val categoryName: String,
    val stage: Int,
    val title: String,
    val content: String,
    val translation: String? = null,
    val surahName: String? = null,
    val ayahNumber: Int? = null,
    val verifiedSource: String? = null,
    val priority: Int = 1,
    val sortOrder: Int = 0,
    val isEnabled: Boolean = true,
    val isPrivate: Boolean = false
)

@Serializable
data class BackupCommitmentDto(
    val whyStarted: String,
    val whatToImprove: String,
    val commitmentMeaning: String,
    val rememberInHardMoments: String,
    val keepPrivate: Boolean
)

@Serializable
data class BackupDailyReportDto(
    val localDate: String,
    val status: String,
    val hadSelectedAppActivity: Boolean,
    val note: String,
    val timeZoneId: String,
    val isLateReport: Boolean,
    val isEdited: Boolean,
    val reportedAtMillis: Long,
    val updatedAtMillis: Long
)

@Serializable
data class BackupAchievementDto(
    val title: String,
    val titleAr: String,
    val description: String,
    val descriptionAr: String,
    val milestoneDays: Int,
    val isUnlocked: Boolean,
    val unlockedAtMillis: Long? = null,
    val isCustomFutureMilestone: Boolean = false
)

@Serializable
data class BackupJournalDto(
    val localDate: String,
    val triggerCategory: String,
    val note: String,
    val madeConsciousPause: Boolean,
    val confidenceRating: Int? = null,
    val createdAtMillis: Long
)

@Serializable
data class BackupAlternativeActionDto(
    val title: String,
    val titleAr: String,
    val category: String,
    val isEnabled: Boolean,
    val sortOrder: Int
)

@Serializable
data class BackupPointsConfigDto(
    val confirmedDayPoints: Int,
    val amberDayBonusPoints: Int,
    val lapseDayPoints: Int,
    val unreportedDayPoints: Int
)

@Serializable
data class NeverBackBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val pointsConfig: BackupPointsConfigDto,
    val schedulePeriods: List<BackupSchedulePeriodDto>,
    val selectedApps: List<BackupSelectedAppDto>,
    val categories: List<BackupCategoryDto>,
    val messages: List<BackupMessageDto>,
    val commitment: BackupCommitmentDto?,
    val dailyReports: List<BackupDailyReportDto>,
    val achievements: List<BackupAchievementDto>,
    val journalEntries: List<BackupJournalDto>,
    val alternativeActions: List<BackupAlternativeActionDto>,
    val bestStreak: Int = 0
)

data class BackupPreviewSummary(
    val payload: NeverBackBackupPayload,
    val isEncrypted: Boolean,
    val duplicateReportsCount: Int,
    val duplicateMessagesCount: Int,
    val duplicatePeriodsCount: Int
)

data class TxtImportLinePreview(
    val lineText: String,
    val isDuplicate: Boolean
)

object BackupManager {
    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun serializePayload(payload: NeverBackBackupPayload): String =
        json.encodeToString(payload)

    fun serializeEncrypted(payload: NeverBackBackupPayload, passphrase: String): String =
        CryptoManager.encryptWithPassphrase(serializePayload(payload), passphrase)

    fun parsePayload(rawContent: String, passphrase: String? = null): Pair<NeverBackBackupPayload, Boolean> {
        val isEncrypted = CryptoManager.isEncryptedBackup(rawContent)
        val jsonText = if (isEncrypted) {
            require(!passphrase.isNullOrBlank()) { "Passphrase required for encrypted backup" }
            CryptoManager.decryptWithPassphrase(rawContent, passphrase)
        } else {
            rawContent
        }
        val payload = json.decodeFromString<NeverBackBackupPayload>(jsonText)
        require(payload.schemaVersion >= 1) { "Unsupported backup schema version" }
        return payload to isEncrypted
    }

    fun parseTxtLibrary(rawTxt: String, existingMessages: List<PersonalMessageEntity>): List<TxtImportLinePreview> {
        val existingSet = existingMessages.map { it.content.trim().lowercase() }.toSet()
        val seenInFile = mutableSetOf<String>()
        return rawTxt
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val normalized = line.lowercase()
                val isDup = existingSet.contains(normalized) || !seenInFile.add(normalized)
                TxtImportLinePreview(lineText = line, isDuplicate = isDup)
            }
            .toList()
    }

    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024 // 5 MB safety cap for local backup/TXT imports

    fun readStreamBounded(stream: InputStream, maxBytes: Int = MAX_IMPORT_BYTES): String {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            require(total <= maxBytes) {
                "Selected file is too large (maximum ${maxBytes / (1024 * 1024)} MB)."
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun exportMessagesToTxt(messages: List<PersonalMessageEntity>): String =
        messages.joinToString(separator = "\n") { it.content.replace("\n", " ").trim() }
}
