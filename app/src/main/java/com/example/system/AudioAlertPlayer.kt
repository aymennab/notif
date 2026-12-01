package com.example.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.R
import com.example.data.local.SoundMode
import com.example.data.local.VibrationPreset

object AudioAlertPlayer {

    fun soundUriForLevel(context: Context, level: Int): Uri {
        val resId = when (level) {
            1 -> R.raw.sound_level1_gentle
            2 -> R.raw.sound_level2_firm
            else -> R.raw.sound_level3_alert
        }
        return Uri.parse("android.resource://${context.packageName}/$resId")
    }

    fun resolveEffectiveSoundLevel(
        requestedLevel: Int,
        soundMode: SoundMode,
        sameSoundLevel: Int,
        finalStrongAlertEnabled: Boolean
    ): Int? {
        return when (soundMode) {
            SoundMode.SILENT -> null
            SoundMode.SAME_SOUND -> sameSoundLevel.coerceIn(1, 3)
            SoundMode.PROGRESSIVE -> {
                if (requestedLevel >= 3 && !finalStrongAlertEnabled) 2
                else requestedLevel.coerceIn(1, 3)
            }
        }
    }

    /**
     * Plays an original locally bundled notification chime respecting Android's ringer mode and DND.
     * Never forcibly overrides silent mode or Do Not Disturb.
     */
    fun playSoundLevel(context: Context, level: Int, ignoreSilentCheckForExplicitPreview: Boolean = false) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (!ignoreSilentCheckForExplicitPreview) {
            if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            if (PermissionHelper.isDoNotDisturbActive(context)) return
        }

        val resId = when (level) {
            1 -> R.raw.sound_level1_gentle
            2 -> R.raw.sound_level2_firm
            else -> R.raw.sound_level3_alert
        }

        runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                val afd = context.resources.openRawResourceFd(resId)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setOnCompletionListener { it.release() }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    true
                }
                prepare()
                start()
            }
            // Release safety handled in listeners
            player.hashCode()
        }
    }

    fun triggerVibration(context: Context, preset: VibrationPreset) {
        if (preset == VibrationPreset.OFF) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator ?: return
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        }
        if (!vibrator.hasVibrator()) return

        val effect = when (preset) {
            VibrationPreset.OFF -> return
            VibrationPreset.LIGHT -> VibrationEffect.createOneShot(90L, 90)
            VibrationPreset.MEDIUM -> VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 120), intArrayOf(0, 140, 0, 160), -1)
            VibrationPreset.STRONG -> VibrationEffect.createWaveform(longArrayOf(0, 180, 90, 180, 90, 220), intArrayOf(0, 220, 0, 220, 0, 255), -1)
        }
        runCatching { vibrator.vibrate(effect) }
    }
}
