package com.example.frontbypasscamera.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Zero-dependency PCM audio cues for UPI QR and document scans.
 * Routes both chimes strictly to the phone built-in speaker (TYPE_BUILTIN_SPEAKER)
 * using USAGE_ALARM + setPreferredDevice so ColorOS 13 / Android 10-14 plays them
 * out of the phone loudspeaker instead of connected wired or Bluetooth earphones,
 * without disrupting Bluetooth media or active phone calls.
 * Creates short one-shot AudioTracks on demand and releases them immediately after playback
 * so no background audio focus, MediaSession, or ForegroundService is ever held.
 */
class ScanSoundHelper(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val sampleRate = 24_000
    private var activeTrack: AudioTrack? = null

    private fun findBuiltInSpeaker(): AudioDeviceInfo? =
        audioManager
            ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    fun playUpiSuccessSound() {
        val notes = listOf(523.25 to 0.0, 659.25 to 0.07, 783.99 to 0.14, 1046.50 to 0.21)
        playSequence(notes, noteDurationSec = 0.24, volume = 0.52f)
        vibrate(longArrayOf(0, 18, 42, 26))
    }

    fun playDocumentScanSound() {
        val notes = listOf(880.0 to 0.04, 1174.66 to 0.11)
        playSequence(notes, noteDurationSec = 0.18, volume = 0.48f, withClick = true)
        vibrate(longArrayOf(0, 30))
    }

    private fun playSequence(notes: List<Pair<Double, Double>>, noteDurationSec: Double, volume: Float, withClick: Boolean = false) {
        release()
        val totalSec = (notes.maxOfOrNull { it.second + noteDurationSec } ?: 0.3) + 0.04
        val totalSamples = (totalSec * sampleRate).toInt()
        val pcm = ShortArray(totalSamples)

        if (withClick) {
            val clickLen = (0.028 * sampleRate).toInt()
            for (i in 0 until minOf(clickLen, totalSamples)) {
                val t = i.toDouble() / sampleRate
                val env = exp(-t * 140.0)
                val snap = sin(2.0 * PI * (1800.0 - t * 28000.0) * t) * env * 0.45
                pcm[i] = (pcm[i] + (snap * volume * Short.MAX_VALUE)).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        for ((freq, startSec) in notes) {
            val startIdx = (startSec * sampleRate).toInt()
            val len = (noteDurationSec * sampleRate).toInt()
            for (i in 0 until len) {
                val idx = startIdx + i
                if (idx >= totalSamples) break
                val t = i.toDouble() / sampleRate
                val attack = minOf(1.0, t / 0.008)
                val decay = exp(-t * 9.5)
                val wave = (sin(2.0 * PI * freq * t) + 0.2 * sin(2.0 * PI * freq * 2.0 * t)) * attack * decay
                val sample = (pcm[idx] + wave * volume * 0.65 * Short.MAX_VALUE).toInt()
                pcm[idx] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        // Force built-in phone loudspeaker for both QR and document scan cues only.
        findBuiltInSpeaker()?.let { speaker ->
            runCatching { track.setPreferredDevice(speaker) }
        }
        track.write(pcm, 0, pcm.size)
        track.setNotificationMarkerPosition(pcm.size)
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack?) { runCatching { t?.release() }; if (activeTrack === t) activeTrack = null }
            override fun onPeriodicNotification(t: AudioTrack?) = Unit
        })
        activeTrack = track
        runCatching { track.play() }
    }

    private fun vibrate(pattern: LongArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, -1)
            }
        }
    }

    /** Call in ON_PAUSE / ON_STOP to guarantee zero background audio resources. */
    fun release() {
        activeTrack?.let { runCatching { it.stop(); it.release() } }
        activeTrack = null
    }
}