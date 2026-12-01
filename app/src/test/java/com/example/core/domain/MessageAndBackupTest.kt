package com.example.core.domain

import com.example.data.backup.*
import com.example.data.local.*
import com.example.data.security.CryptoManager
import com.example.system.AudioAlertPlayer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class MessageAndBackupTest {

    @Test
    fun `message rotation avoids immediate repetition and respects stage 3 commitment`() {
        val msgs = listOf(
            PersonalMessageEntity(id = 1, categoryId = 1, stage = 1, title = "G1", content = "First gentle", priority = 3, lastShownAtMillis = 100L),
            PersonalMessageEntity(id = 2, categoryId = 1, stage = 1, title = "G2", content = "Second gentle", priority = 2, lastShownAtMillis = 0L)
        )
        val picked = MessageRotationEngine.selectMessage(
            stage = 1,
            allEnabledMessages = msgs,
            commitment = null
        )
        assertEquals(2L, picked.messageId)
        assertEquals(1, picked.soundLevel)

        val commitment = PersonalCommitmentEntity(
            whyStarted = "Stay present with family",
            keepPrivate = false
        )
        val stage3 = MessageRotationEngine.selectMessage(
            stage = 3,
            allEnabledMessages = msgs,
            commitment = commitment
        )
        assertEquals("Stay present with family", stage3.body)
        assertEquals(2, stage3.soundLevel)
    }

    @Test
    fun `notification privacy hides personal commitment content`() {
        val commitment = PersonalCommitmentEntity(whyStarted = "Private secret reason", keepPrivate = false)
        val picked = MessageRotationEngine.selectMessage(
            stage = 3,
            allEnabledMessages = emptyList(),
            commitment = commitment,
            hideSensitiveContent = true
        )
        assertFalse(picked.body.contains("Private secret reason"))
    }

    @Test
    fun `progressive audio level resolution handles silent and disabled final alert`() {
        assertEquals(1, AudioAlertPlayer.resolveEffectiveSoundLevel(1, SoundMode.PROGRESSIVE, 1, true))
        assertEquals(3, AudioAlertPlayer.resolveEffectiveSoundLevel(5, SoundMode.PROGRESSIVE, 1, true))
        assertEquals(2, AudioAlertPlayer.resolveEffectiveSoundLevel(3, SoundMode.PROGRESSIVE, 1, false))
        assertEquals(2, AudioAlertPlayer.resolveEffectiveSoundLevel(1, SoundMode.SAME_SOUND, 2, true))
        assertNull(AudioAlertPlayer.resolveEffectiveSoundLevel(3, SoundMode.SILENT, 1, true))
    }

    @Test
    fun `pin hashing verifies valid pin and rejects wrong pin`() {
        val salt = CryptoManager.generateSaltBase64()
        val hash = CryptoManager.hashPin("2580", salt)
        assertTrue(CryptoManager.verifyPin("2580", salt, hash))
        assertFalse(CryptoManager.verifyPin("1234", salt, hash))
    }

    @Test
    fun `encrypted backup roundtrip and UTF-8 Arabic txt import duplicate detection`() {
        val payload = NeverBackBackupPayload(
            pointsConfig = BackupPointsConfigDto(10, 3, 0, 0),
            schedulePeriods = listOf(BackupSchedulePeriodDto("Night", 19 * 60, 2 * 60, 127, true)),
            selectedApps = emptyList(),
            categories = listOf(BackupCategoryDto("Quran Verses", "آيات قرآنية", "QURAN_VERSES", true, 1)),
            messages = listOf(BackupMessageDto("Quran Verses", 4, "Test", "تذكير هادئ")),
            commitment = null,
            dailyReports = listOf(BackupDailyReportDto("2026-11-01", "MAINTAINED", false, "", "UTC", false, false, 1L, 1L)),
            achievements = emptyList(),
            journalEntries = emptyList(),
            alternativeActions = emptyList(),
            bestStreak = 1
        )
        val encrypted = BackupManager.serializeEncrypted(payload, "CalmPass#2026")
        assertTrue(CryptoManager.isEncryptedBackup(encrypted))

        val (restored, wasEncrypted) = BackupManager.parsePayload(encrypted, "CalmPass#2026")
        assertTrue(wasEncrypted)
        assertEquals(1, restored.dailyReports.size)
        assertEquals("تذكير هادئ", restored.messages.first().content)

        val existing = listOf(PersonalMessageEntity(categoryId = 1, title = "E", content = "تذكير هادئ"))
        val txtLines = BackupManager.parseTxtLibrary("\nتذكير هادئ\n  \nتوقف لحظة وتذكر هدفك\nتوقف لحظة وتذكر هدفك\n", existing)
        assertEquals(3, txtLines.size)
        assertTrue(txtLines[0].isDuplicate)
        assertFalse(txtLines[1].isDuplicate)
        assertTrue(txtLines[2].isDuplicate)
    }

    @Test
    fun `bounded stream reader accepts valid content and rejects oversized streams`() {
        val small = ByteArrayInputStream("hello\nworld".toByteArray(Charsets.UTF_8))
        assertEquals("hello\nworld", BackupManager.readStreamBounded(small, maxBytes = 64))

        val oversized = ByteArrayInputStream(ByteArray(128) { 'a'.code.toByte() })
        try {
            BackupManager.readStreamBounded(oversized, maxBytes = 64)
            fail("Expected IllegalArgumentException for oversized input stream")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
