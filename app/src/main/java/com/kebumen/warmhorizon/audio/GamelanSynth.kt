package com.kebumen.warmhorizon.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.*
import kotlin.math.*

class GamelanSynth {
    private val sampleRate = 22050
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var ambientJob: Job? = null
    @Volatile var enabled: Boolean = true

    fun startAmbient() {
        if (ambientJob?.isActive == true) return
        val slendroNotes = doubleArrayOf(261.6, 293.7, 329.6, 392.0, 440.0, 523.3)
        ambientJob = scope.launch {
            var idx = 0
            while (isActive) {
                if (enabled) {
                    val freq = slendroNotes[idx % slendroNotes.size]
                    playTone(freq, 0.9f, 0.06f)
                    idx += if (idx % 3 == 0) 2 else 1
                }
                delay(1850)
            }
        }
    }

    fun playSfx(type: String) {
        if (!enabled) return
        scope.launch {
            when (type) {
                "harvest" -> {
                    playTone(587.3, 0.14f, 0.14f)
                    delay(75)
                    playTone(880.0, 0.25f, 0.14f)
                }
                "splash" -> playTone(210.0, 0.16f, 0.12f)
                "shutter" -> playTone(1200.0, 0.045f, 0.16f)
            }
        }
    }

    private fun playTone(freqHz: Double, durationSec: Float, volume: Float) {
        val count = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 4.5)
            val s = (sin(2.0 * PI * freqHz * t) + 0.25 * sin(4.0 * PI * freqHz * t)) * env * volume
            pcm[i] = (s.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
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
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((durationSec * 1000).toLong() + 40)
            track.release()
        }
    }

    fun release() {
        ambientJob?.cancel()
        scope.cancel()
    }
}
