package com.example.core.domain

import com.example.data.local.PersonalCommitmentEntity
import com.example.data.local.PersonalMessageEntity
import kotlin.random.Random

data class SelectedInterventionMessage(
    val messageId: Long?,
    val stage: Int,
    val soundLevel: Int,
    val title: String,
    val body: String,
    val arabicVerse: String? = null,
    val sourceAttribution: String? = null
)

object MessageRotationEngine {

    /**
     * Selects the best non-repeating message for [stage] (1..5), supporting:
     * - Stage 3 personal commitment injection if user wrote one
     * - Stage 4 verified Quran verse with Surah/Ayah/source attribution
     * - Priority weighting and avoidance of immediate repetition
     * - Optional random selection among eligible least-recently-shown candidates
     */
    fun selectMessage(
        stage: Int,
        allEnabledMessages: List<PersonalMessageEntity>,
        commitment: PersonalCommitmentEntity?,
        useRandomSelection: Boolean = false,
        customTitleOverride: String = "",
        customBodyOverride: String = "",
        hideSensitiveContent: Boolean = false,
        finalStrongAlertEnabled: Boolean = true
    ): SelectedInterventionMessage {
        val effectiveStage = stage.coerceIn(1, 5)
        val soundLevel = when (effectiveStage) {
            1, 2 -> 1
            3, 4 -> 2
            else -> if (finalStrongAlertEnabled) 3 else 2
        }

        if (hideSensitiveContent) {
            return SelectedInterventionMessage(
                messageId = null,
                stage = effectiveStage,
                soundLevel = soundLevel,
                title = "NeverBack",
                body = "Pause for a moment and check your intention.",
                arabicVerse = null,
                sourceAttribution = null
            )
        }

        if (customTitleOverride.isNotBlank() && customBodyOverride.isNotBlank() && effectiveStage == 1) {
            return SelectedInterventionMessage(
                messageId = null,
                stage = 1,
                soundLevel = soundLevel,
                title = customTitleOverride,
                body = customBodyOverride
            )
        }

        // Stage 3: prioritize user's own Personal Commitment if written and not blank
        if (effectiveStage == 3 && commitment != null && !commitment.keepPrivate) {
            val personalText = listOf(
                commitment.whyStarted,
                commitment.rememberInHardMoments,
                commitment.commitmentMeaning
            ).firstOrNull { it.isNotBlank() }

            if (!personalText.isNullOrBlank()) {
                return SelectedInterventionMessage(
                    messageId = null,
                    stage = 3,
                    soundLevel = soundLevel,
                    title = "Your Personal Commitment",
                    body = personalText
                )
            }
        }

        val stageCandidates = allEnabledMessages.filter { it.stage == effectiveStage }
        val pool = stageCandidates.ifEmpty { allEnabledMessages }

        if (pool.isEmpty()) {
            return defaultFallback(effectiveStage, soundLevel)
        }

        // Avoid immediate repetition: prefer items with oldest lastShownAtMillis
        val minShown = pool.minOf { it.lastShownAtMillis }
        val leastRecentlyShown = pool.filter { it.lastShownAtMillis == minShown }

        val chosen = if (useRandomSelection && leastRecentlyShown.size > 1) {
            leastRecentlyShown[Random.nextInt(leastRecentlyShown.size)]
        } else {
            leastRecentlyShown.maxByOrNull { it.priority } ?: pool.first()
        }

        val formattedBody = buildString {
            append(chosen.content)
            if (!chosen.translation.isNullOrBlank()) {
                append("\n")
                append(chosen.translation)
            }
            if (!chosen.verifiedSource.isNullOrBlank()) {
                append("\n(")
                append(chosen.verifiedSource)
                append(")")
            }
        }

        return SelectedInterventionMessage(
            messageId = chosen.id,
            stage = effectiveStage,
            soundLevel = soundLevel,
            title = chosen.title.ifBlank { defaultTitleForStage(effectiveStage) },
            body = formattedBody,
            arabicVerse = if (chosen.surahName != null) chosen.content else null,
            sourceAttribution = chosen.verifiedSource
        )
    }

    private fun defaultTitleForStage(stage: Int): String = when (stage) {
        1 -> "Gentle Awareness"
        2 -> "Personal Reminder"
        3 -> "Personal Commitment"
        4 -> "Reflection"
        else -> "Conscious Decision"
    }

    private fun defaultFallback(stage: Int, soundLevel: Int): SelectedInterventionMessage {
        val (title, body) = when (stage) {
            1 -> "Gentle Awareness" to "Take a moment. Remember the decision you made."
            2 -> "Personal Reminder" to "You made this decision for a reason. Give yourself a moment to think."
            3 -> "Personal Commitment" to "Remember why you started."
            4 -> "Quiet Reflection" to "Return to stillness before making your next choice."
            else -> "Conscious Decision" to "Stop for a moment. Make this decision consciously. You are still in control."
        }
        return SelectedInterventionMessage(
            messageId = null,
            stage = stage,
            soundLevel = soundLevel,
            title = title,
            body = body
        )
    }
}
